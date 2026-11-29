import { useCallback } from 'react'
import { useNavigate } from 'react-router-dom'
import { RecipeApi, RecipeVersionApi } from '../../../api'
import type { RecipeDetail } from '../../../types/recipe'
import { useRecipeSession } from '../../recipe-tool/session/sessionContext'
import { generationJobKey, isTrackedJobActive } from '../../recipe-tool/jobs/jobTracker'
import { useTrackedJob } from '../../recipe-tool/jobs/useJobTracker'
import { recipeToolPath } from '../../recipe-tool/recipeToolRoutes'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { errorMessage } from '../../../shared/errors'
import { buildEditInstruction, improvedVersionLabel } from '../model/editInstruction'
import { leavePendingAiEdit, type PendingAiEdit } from '../model/pendingAiEdit'
import AssistantDrawer from './AssistantDrawer'

type RecipeAssistantPanelProps = {
  recipe: RecipeDetail
  isOwner: boolean
  onClose: () => void
  /** Runs an AI edit on this version: the editor opens and reviews it like any "Edit with AI" change. */
  onEditThisVersion: (edit: PendingAiEdit) => void
}

/**
 * The recipe assistant inside the Recipe Tool. Saves the open version before each message (so the AI reads what is
 * on screen) and applies picked improvements through the editor's own "Edit with AI" review:
 * - into a new version (copied from this one), which then opens in the editor;
 * - into this version, undoable in the editor;
 * - for someone else's public recipe, into the reader's own copy.
 */
export default function RecipeAssistantPanel({ recipe, isOwner, onClose, onEditThisVersion }: RecipeAssistantPanelProps) {
  const session = useRecipeSession()
  const navigate = useNavigate()
  const { notifyError, notifyInfo } = useNotifications()
  const editRunning = isTrackedJobActive(useTrackedJob(generationJobKey(recipe.id)))

  const beforeSend = useCallback(async () => {
    if (session?.canEdit) await session.saveNow()
  }, [session])

  return (
    <AssistantDrawer
      scope="RECIPE"
      recipe={{ id: recipe.id, name: recipe.name, access: isOwner ? 'owner' : 'reader' }}
      onClose={onClose}
      beforeSend={beforeSend}
      applyBusy={editRunning}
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
            notifyInfo(`Created ${created.versionNumber ? `version ${created.versionNumber}` : 'a new version'} — the AI is preparing the changes for you to review.`)
          } else {
            const copy = await RecipeApi.copyRecipe(recipe.id)
            targetId = copy.id
            notifyInfo('Added a copy to your recipes — the AI is preparing the changes for you to review.')
          }
          leavePendingAiEdit(targetId, edit)
          navigate(recipeToolPath(targetId, 'editor'))
        } catch (error) {
          notifyError(errorMessage(error, 'Unable to apply the improvements right now'))
        }
      }}
    />
  )
}
