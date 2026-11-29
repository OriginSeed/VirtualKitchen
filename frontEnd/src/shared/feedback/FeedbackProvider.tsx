import { useCallback, useMemo, useState, type ReactNode } from 'react'
import { isAuthenticated } from '../../api/authToken'
import { track } from '../analytics/tracker'
import { FEEDBACK_PARAM, FEEDBACK_SETTINGS_PATH, FeedbackContext, type FeedbackContextValue, type OpenFeedbackOptions } from './feedbackContext'
import FeedbackDialog from './FeedbackDialog'

/**
 * Hosts the app's single feedback dialog; components call {@link useFeedback}. Feedback needs an account (so
 * people can follow up on their reports), so a signed-out visitor is sent to sign in and comes back to Settings,
 * where the dialog opens.
 */
export function FeedbackProvider({ children }: { children: ReactNode }) {
  const [open, setOpen] = useState<OpenFeedbackOptions | null>(null)
  const [sentCount, setSentCount] = useState(0)

  const openFeedback = useCallback((options: OpenFeedbackOptions) => {
    if (!isAuthenticated()) {
      const back = `${FEEDBACK_SETTINGS_PATH}?${FEEDBACK_PARAM}=${options.type ?? 'open'}`
      window.location.assign(`/auth?from=${encodeURIComponent(back)}`)
      return
    }
    track('feedback.opened', { source: options.source, ...(options.type ? { type: options.type } : {}) })
    setOpen(options)
  }, [])

  const value = useMemo<FeedbackContextValue>(() => ({ openFeedback, sentCount }), [openFeedback, sentCount])

  return (
    <FeedbackContext.Provider value={value}>
      {children}
      {open && (
        <FeedbackDialog
          options={open}
          onClose={() => setOpen(null)}
          onSent={() => setSentCount(count => count + 1)}
        />
      )}
    </FeedbackContext.Provider>
  )
}
