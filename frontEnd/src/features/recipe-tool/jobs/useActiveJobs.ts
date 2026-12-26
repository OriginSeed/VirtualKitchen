import { useCallback, useMemo, useSyncExternalStore } from 'react'
import { activeJobsKey, parseActiveJobsKey, type ActiveJobInfo } from './activeJobsSummary'
import { isTrackedJobActive } from './jobTracker'
import { useJobTracker } from './useJobTracker'

/** The AI jobs running now (or waiting for the user's check), across all recipes. */
export function useActiveJobs(): ActiveJobInfo[] {
  const tracker = useJobTracker()
  // The snapshot is a string, so it only changes (and re-renders) when what is shown would.
  const getKey = useCallback(() => activeJobsKey(
    tracker.all().filter(isTrackedJobActive).map((tracked): ActiveJobInfo => ({
      kind: tracked.kind,
      recipeId: tracked.recipeId,
      waitingForApproval: tracked.kind === 'workflow' && tracked.job.status === 'WAITING_FOR_APPROVAL',
    })),
  ), [tracker])
  const key = useSyncExternalStore(tracker.subscribe, getKey)
  return useMemo(() => parseActiveJobsKey(key), [key])
}
