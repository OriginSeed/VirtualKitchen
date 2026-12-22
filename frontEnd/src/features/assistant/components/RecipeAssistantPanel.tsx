import { useCallback } from 'react'
import { useNavigate } from 'react-router-dom'
import { AssistantApi, RecipeApi, RecipeVersionApi } from '../../../api'
import { APPLIED_DRAFT_ID, type AssistantMessage, type RecipeDraft } from '../../../api/assistantApi'
import type { RecipeDetail } from '../../../types/recipe'
import { useRecipeSession } from '../../recipe-tool/session/sessionContext'
import { generationJobKey, isTrackedJobActive, isWorkflowOpen, workflowJobKey } from '../../recipe-tool/jobs/jobTracker'
import { useJobTracker, useTrackedJob } from '../../recipe-tool/jobs/useJobTracker'
import { recipeToolPath, recipeWorkView } from '../../recipe-tool/recipeToolRoutes'
import { seedAiRecipeCreation } from '../../recipe-tool/workflow/seedAiRecipeCreation'
import { useStartCreateRecipe } from '../../recipes/components/useStartCreateRecipe'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { useRecipeEditorUnsupported } from '../../../shared/hooks/useViewport'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { errorMessage } from '../../../shared/errors'
import { buildEditInstruction, improvedVersionLabel } from '../model/editInstruction'
import { draftGenerationText, draftVersionLabel } from '../model/applyDraft'
import { leavePendingAiEdit, type PendingAiEdit } from '../model/pendingAiEdit'
import AssistantDrawer from './AssistantDrawer'
import type { ApplyTarget } from './SuggestionPicker'

type RecipeAssistantPanelProps = {
  recipe: RecipeDetail
  isOwner: boolean
  onClose: () => void
  /**
   * Runs an AI edit on this version, reviewed like any "Edit with AI" change (in the editor, or on the recipe page on
   * phones). False when it can't be shown right now, so nothing was started.
   */
  onEditThisVersion: (edit: PendingAiEdit) => boolean
}

/**
 * The recipe assistant inside the Recipe Tool. Saves the open version before each message (so the AI reads what is
 * on screen) and applies picked improvements through the editor's own "Edit with AI" review:
 * - into a new version (copied from this one), which then opens;
 * - into this version, undoable;
 * - for someone else's public recipe, into the reader's own copy.
 * A recipe card (another way to make the dish) goes to the same places, but as a whole new flow: AI writes the steps
 * from the card in the background and they replace the target's steps as one undoable change. A card for a different
 * dish can only become a new recipe.
 */
export default function RecipeAssistantPanel({ recipe, isOwner, onClose, onEditThisVersion }: RecipeAssistantPanelProps) {
  const session = useRecipeSession()
  const navigate = useNavigate()
  const { notifyError, notifyInfo } = useNotifications()
  const confirm = useConfirm()
  const jobTracker = useJobTracker()
  const editorUnsupported = useRecipeEditorUnsupported()
  const workView = recipeWorkView(editorUnsupported)
  const editRunning = isTrackedJobActive(useTrackedJob(generationJobKey(recipe.id)))
  const workflow = useTrackedJob(workflowJobKey(recipe.id))?.job

  const beforeSend = useCallback(async () => {
    if (session?.canEdit) await session.saveNow()
  }, [session])

  const startCreate = useStartCreateRecipe({ onStart: beforeSend })

  const applyDraft = async ({ message, draft, target }: { message: AssistantMessage; draft: RecipeDraft; target: ApplyTarget }) => {
    const recipeText = draftGenerationText(draft)
    if (target === 'THIS_VERSION') {
      if (workflow && isWorkflowOpen(workflow)) {
        notifyInfo('AI Recipe Creation is still open for this recipe. Finish or discard it first, or apply this as a new version.')
        return
      }
      const ok = await confirm({
        eyebrow: 'Apply here',
        title: 'Replace the steps of this version?',
        message: `AI will write the steps for “${draft.title}” and replace the ones in this version, including their pictures and narration. You can Undo it afterwards. To keep both, apply it as a new version instead.`,
        confirmLabel: 'Replace steps',
        tone: 'default',
      })
      if (!ok) return
    }
    try {
      if (session?.canEdit) {
        const saved = await session.saveNow()
        if (!saved.ok) throw new Error(`Your latest changes couldn’t be saved, so nothing was applied. ${saved.error ?? 'Please try again.'}`)
      }
      let targetId = recipe.id
      if (target === 'NEW_VERSION') {
        // Empty, so the old way's pictures and narration don't end up on the new steps.
        targetId = (await RecipeVersionApi.create(recipe.id, 'EMPTY', draftVersionLabel(draft))).id
      } else if (target === 'COPY') {
        targetId = (await RecipeApi.copyRecipe(recipe.id)).id
      }
      try {
        await jobTracker.startGeneration(targetId, { mode: 'CREATE', recipeText })
        AssistantApi.markApplied(recipe.id, message.id, [APPLIED_DRAFT_ID], targetId)
          .catch((error) => console.error('Unable to record the applied recipe:', error))
      } catch (error) {
        if (target === 'THIS_VERSION') throw error
        // The version or copy exists already: open it with the text waiting in its AI creation dialog.
        seedAiRecipeCreation(targetId, recipeText, { VISUALS: false, NARRATION: false }, {}, false)
        notifyError(`${errorMessage(error, 'Unable to reach the AI right now.')} The recipe text is waiting under AI Generate → Write or change steps.`)
      }
      onClose()
      navigate(recipeToolPath(targetId, workView))
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to apply this recipe right now'))
    }
  }

  return (
    <AssistantDrawer
      scope="RECIPE"
      recipe={{ id: recipe.id, name: recipe.name, access: isOwner ? 'owner' : 'reader' }}
      onClose={onClose}
      beforeSend={beforeSend}
      applyBusy={editRunning}
      editorUnsupported={editorUnsupported}
      onApplyDraft={applyDraft}
      onStartCreate={(draft) => void startCreate(draft)}
      onApply={async ({ message, picked, note, target, profile }) => {
        const edit: PendingAiEdit = {
          instruction: buildEditInstruction(picked, note, profile),
          source: { recipeId: recipe.id, messageId: message.id, suggestionIds: picked.map((s) => s.id) },
        }
        try {
          if (target === 'THIS_VERSION') {
            await beforeSend()
            if (onEditThisVersion(edit)) onClose()
            return
          }
          let targetId: number
          if (target === 'NEW_VERSION') {
            await beforeSend()
            const created = await RecipeVersionApi.create(recipe.id, 'THIS_VERSION', improvedVersionLabel(picked))
            targetId = created.id
            notifyInfo(`Created ${created.versionNumber ? `version ${created.versionNumber}` : 'a new version'} — the AI is preparing the changes for you to review.`)
          } else {
            const copy = await RecipeApi.copyRecipe(recipe.id)
            targetId = copy.id
            notifyInfo('Added a copy to your recipes — the AI is preparing the changes for you to review.')
          }
          leavePendingAiEdit(targetId, edit)
          navigate(recipeToolPath(targetId, workView))
        } catch (error) {
          notifyError(errorMessage(error, 'Unable to apply the improvements right now'))
        }
      }}
    />
  )
}
