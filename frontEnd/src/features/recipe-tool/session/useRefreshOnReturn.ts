import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { useOnReturn } from '../../../shared/hooks/useOnReturn'
import type { JobTracker } from '../jobs/jobTracker'

/**
 * Coming back to this tab (or phone) after working on the recipe elsewhere: takes over what was saved there, and picks
 * up AI work started there. Without it the page would keep showing the old steps until the first save fails with a
 * conflict.
 */
export function useRefreshOnReturn({ enabled, recipeId, jobTracker, refresh }: {
  enabled: boolean
  recipeId: number
  jobTracker: JobTracker
  refresh: () => Promise<boolean>
}) {
  const { notifyInfo } = useNotifications()

  useOnReturn(() => {
    refresh()
      .then((loadedNewer) => {
        if (loadedNewer) notifyInfo('This recipe was changed in another tab or on another device. You now see the newest version.')
      })
      // Not worth a message: what is on screen still works, and a save would say so if it is out of date.
      .catch((error) => console.error('Unable to check for a newer version of this recipe:', error))
    void jobTracker.discover(recipeId)
  }, enabled)
}
