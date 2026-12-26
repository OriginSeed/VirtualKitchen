import { useEffect } from 'react'
import { useSearchParams } from 'react-router-dom'
import { FeedbackApi } from '../../api'
import { FEEDBACK_PARAM, PENDING_ERROR_KEY, useFeedback } from '../../shared/feedback/feedbackContext'
import { FEEDBACK_STATUS_LABELS, FEEDBACK_TYPE_LABELS, FEEDBACK_TYPES } from '../../shared/feedback/feedbackLabels'
import { ErrorState } from '../../shared/components/page'
import { formatDate } from '../../shared/format/date'
import { useApiData } from '../../shared/hooks/useApiData'

/** Pops the crash text the error screen saved for the report, if any. */
function takePendingError(): string | undefined {
  try {
    const error = sessionStorage.getItem(PENDING_ERROR_KEY) ?? undefined
    sessionStorage.removeItem(PENDING_ERROR_KEY)
    return error
  } catch {
    return undefined
  }
}

/**
 * Account → Help & feedback: send a report, and follow the ones already sent (status and our reply).
 * `?feedback=<TYPE|open>` opens the dialog on arrival (used by the crash screen and after signing in).
 */
export default function HelpFeedbackSection() {
  const { openFeedback, sentCount } = useFeedback()
  const [params, setParams] = useSearchParams()
  const requested = params.get(FEEDBACK_PARAM)
  const reports = useApiData(`my-feedback:${sentCount}`, () => FeedbackApi.mine())

  useEffect(() => {
    if (!requested) return
    const type = FEEDBACK_TYPES.find(value => value === requested)
    openFeedback({ source: 'settings_link', type, error: takePendingError() })
    setParams(current => {
      const next = new URLSearchParams(current)
      next.delete(FEEDBACK_PARAM)
      return next
    }, { replace: true })
  }, [requested, openFeedback, setParams])

  return (
    <section className="account-settings-card" id="help" aria-labelledby="help-title">
      <h2 id="help-title">Help &amp; feedback</h2>
      <p className="account-settings-muted">
        Found a bug, have an idea, or something didn’t go well? Tell us. You’ll see our answer here.
      </p>
      <div className="health-actions">
        <button type="button" className="vk-btn vk-btn-primary" onClick={() => openFeedback({ source: 'settings' })}>
          Send feedback
        </button>
      </div>

      {reports.error && <ErrorState compact title="Couldn’t load your reports" message={reports.error} onRetry={reports.reload} />}
      {reports.data && reports.data.length > 0 && (
        <>
          <h3 className="feedback-mine-title">Your reports</h3>
          <ul className="feedback-mine">
            {reports.data.map(report => (
              <li key={report.id} className="feedback-mine-item">
                <div className="feedback-mine-head">
                  <span>{FEEDBACK_TYPE_LABELS[report.type]}</span>
                  <strong>{report.title}</strong>
                  <span className={`vk-chip feedback-status feedback-status-${report.status.toLowerCase()}`}>
                    {FEEDBACK_STATUS_LABELS[report.status]}
                  </span>
                </div>
                <span className="account-settings-muted feedback-mine-date">Sent {formatDate(report.createdAt)}</span>
                {report.adminReply && (
                  <p className="feedback-mine-reply"><strong>Our reply:</strong> {report.adminReply}</p>
                )}
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  )
}
