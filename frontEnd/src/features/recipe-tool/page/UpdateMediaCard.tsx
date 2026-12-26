import { RecipeAiWorkflowApi } from '../../../api/recipeAiWorkflowApi'
import { useApiData } from '../../../shared/hooks/useApiData'
import type { ReadinessIssue } from '../model/recipeReadiness'
import { useRecipeSession } from '../session/sessionContext'
import { useRecipeReadiness } from '../session/useRecipeReadiness'
import { useRecipeAiWorkflow } from '../workflow/useRecipeAiWorkflow'
import { creditHint } from '../workflow/model/makingRecipe'
import type { MediaUpdate } from '../workflow/model/mediaUpdate'
import { toTaskSelectionRequest } from '../workflow/model/workflowSelection'
import './MakingRecipeCard.css'

type UpdateMediaCardProps = {
  recipeId: number
  /** See useMediaUpdate. */
  kind: NonNullable<MediaUpdate>
  onShowIssue: (issue: ReadinessIssue) => void
}

const MEDIA_ONLY = toTaskSelectionRequest({ PROCESS: false, VISUALS: true, NARRATION: true })

/**
 * Owners: one button that adds the recipe's pictures and voice, or brings both up to date after the steps changed.
 * They are never made separately.
 */
export default function UpdateMediaCard({ recipeId, kind, onShowIssue }: UpdateMediaCardProps) {
  const ai = useRecipeAiWorkflow(recipeId)
  const blockers = useRecipeReadiness()?.blockers ?? []
  const revision = useRecipeSession()?.getPersistedRevision() ?? 0
  const estimate = useApiData(`recipe-media-cost:${recipeId}:${revision}`, () => RecipeAiWorkflowApi.estimate(recipeId, MEDIA_ONLY))
  const cost = creditHint(estimate.data)
  const busy = ai.busy === 'update'
  return (
    <section className="making-card" aria-label="Pictures and voice">
      <div className="making-card-head">
        <h2>{kind === 'update' ? 'Your steps changed' : 'Add pictures and voice'}</h2>
      </div>
      <p className="making-card-message">
        {blockers.length > 0
          ? `First finish ${blockers.length === 1 ? 'one thing' : `${blockers.length} things`} in the steps: ${blockers[0].message}`
          : kind === 'update'
            ? 'The pictures and voice no longer match them. All pictures are drawn together, so steps you didn’t change can get a new picture too.'
            : 'AI draws a picture for the steps and reads them aloud while you cook.'}
      </p>
      {ai.error && <p className="making-card-error" role="alert">{ai.error}</p>}
      <div className="making-card-actions">
        {blockers.length > 0 ? (
          <button type="button" className="vk-btn vk-btn-secondary" onClick={() => onShowIssue(blockers[0])}>Show me</button>
        ) : (
          <button type="button" className="vk-btn vk-btn-primary" disabled={busy} onClick={() => void ai.updateMedia()}>
            {busy ? 'Starting…' : kind === 'update' ? 'Update pictures & voice' : 'Add pictures & voice'}
            {cost && !busy && <span className="making-cost" title="Your AI credits">{cost}</span>}
          </button>
        )}
      </div>
    </section>
  )
}
