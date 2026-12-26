import { useCallback } from 'react'
import { useNavigate } from 'react-router-dom'
import { AssistantApi, RecipeApi, RecipeDetailApi, RecipeVersionApi } from '../../../api'
import { APPLIED_DRAFT_ID, type AssistantMessage, type RecipeDraft } from '../../../api/assistantApi'
import type { RecipeDetail } from '../../../types/recipe'
import { useRecipeSession } from '../../recipe-tool/session/sessionContext'
import { generationJobKey, isTrackedJobActive, isWorkflowOpen, workflowJobKey } from '../../recipe-tool/jobs/jobTracker'
import { useJobTracker, useTrackedJob } from '../../recipe-tool/jobs/useJobTracker'
import { recipeToolPath } from '../../recipe-tool/recipeToolRoutes'
import { createWorkflowTaskSelection, toTaskSelectionRequest } from '../../recipe-tool/workflow/model/workflowSelection'
import { useStartCreateRecipe } from '../../create-recipe/useStartCreateRecipe'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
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
  /** Has AI work out the exact edits for this version; the user checks them before they are made. */
  onEditThisVersion: (edit: PendingAiEdit) => void
}

/**
 * Ask AI inside a recipe. Saves the open version before each message (so the AI reads what is on screen). Picked
 * improvements are worked out as exact edits, which the user checks before they are made:
 * - in this version, undoable;
 * - in a new version (copied from this one), which then opens;
 * - for someone else's public recipe, in the reader's own copy.
 * A recipe card (another way to make the dish) goes to the same places as a whole new recipe: AI writes its steps, the
 * user checks them on the recipe page, then pictures and voice follow. A card for a different dish can only become a
 * new recipe.
 */
export default function RecipeAssistantPanel({ recipe, isOwner, onClose, onEditThisVersion }: RecipeAssistantPanelProps) {
  const session = useRecipeSession()
  const navigate = useNavigate()
  const { notifyError, notifyInfo } = useNotifications()
  const confirm = useConfirm()
  const jobTracker = useJobTracker()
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
        notifyInfo('AI is still making this recipe. Finish that first, or save this as a new version.')
        return
      }
      const ok = await confirm({
        eyebrow: 'Use this recipe',
        title: 'Replace the steps of this recipe?',
        message: `AI writes the steps for “${draft.title}” and puts them in place of the ones you have, with their pictures and voice. You can undo it. To keep both, save it as a new version instead.`,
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
        // Empty, so the old way's pictures and voice don't end up on the new steps.
        targetId = (await RecipeVersionApi.create(recipe.id, 'EMPTY', draftVersionLabel(draft))).id
      } else if (target === 'COPY') {
        targetId = (await RecipeApi.copyRecipe(recipe.id)).id
      }
      try {
        if (target === 'NEW_VERSION' && draft.servings) await RecipeDetailApi.updateNutrition(targetId, { servings: draft.servings })
        await jobTracker.startWorkflow(targetId, { selection: toTaskSelectionRequest(createWorkflowTaskSelection(true)), recipeText })
        AssistantApi.markApplied(recipe.id, message.id, [APPLIED_DRAFT_ID], targetId)
          .catch((error) => console.error('Unable to record the applied recipe:', error))
      } catch (error) {
        // The version made for this is still empty: don't leave it behind. (A copy may be one they already had.)
        if (target === 'NEW_VERSION') await RecipeVersionApi.delete(targetId).catch(() => {})
        throw error
      }
      onClose()
      navigate(recipeToolPath(targetId, 'process'))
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
            onEditThisVersion(edit)
            onClose()
            return
          }
          let targetId: number
          if (target === 'NEW_VERSION') {
            await beforeSend()
            const created = await RecipeVersionApi.create(recipe.id, 'THIS_VERSION', improvedVersionLabel(picked))
            targetId = created.id
            notifyInfo(`Created ${created.versionNumber ? `version ${created.versionNumber}` : 'a new version'}. AI is working out the changes for you to check.`)
          } else {
            const copy = await RecipeApi.copyRecipe(recipe.id)
            targetId = copy.id
            notifyInfo('Added a copy to your recipes. AI is working out the changes for you to check.')
          }
          leavePendingAiEdit(targetId, edit)
          navigate(recipeToolPath(targetId, 'process'))
        } catch (error) {
          notifyError(errorMessage(error, 'Unable to use these changes right now'))
        }
      }}
    />
  )
}
