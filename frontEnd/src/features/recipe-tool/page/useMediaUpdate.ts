import { StepNarrationApi } from '../../../api/narrationApi'
import { useApiData } from '../../../shared/hooks/useApiData'
import type { RecipeStoryboardResponse } from '../../../types/recipe'
import { useJobsFinishedSignal } from '../jobs/useJobTracker'
import { normalizeRecipeStepNodeData } from '../model/recipeStepData'
import { useRecipeSession } from '../session/sessionContext'
import { mediaUpdate, type MediaUpdate } from '../workflow/model/mediaUpdate'

/**
 * Whether the recipe can get pictures and voice, or an update of both after its steps changed. Null while they match
 * the steps, and while edits are still being saved.
 *
 * `storyboard`: the recipe's latest step pictures; undefined while they are loading.
 */
export function useMediaUpdate(recipeId: number, storyboard: RecipeStoryboardResponse | null | undefined, enabled: boolean): MediaUpdate {
  const session = useRecipeSession()
  const jobsFinished = useJobsFinishedSignal()

  const settled = Boolean(enabled && session && !session.loading && !session.anyDirty)
  const processes = session?.getProcesses() ?? []
  const steps = processes.flatMap((process) => process.nodes.filter((node) => node.kind === 'STEP'))
  const revision = session?.getPersistedRevision() ?? 0
  const voice = useApiData(settled && steps.length > 0 ? `recipe-voice:${recipeId}:${revision}:${jobsFinished}` : null, async () =>
    (await Promise.all(processes.map((process) => StepNarrationApi.list(recipeId, process.id)))).flat())

  if (!settled || storyboard === undefined || voice.loading || voice.error) return null
  return mediaUpdate({
    stepCount: steps.length,
    picturedSteps: steps.filter((node) => normalizeRecipeStepNodeData(node.data).visualization?.imageUrl).length,
    storyboard,
    narrations: voice.data,
  })
}
