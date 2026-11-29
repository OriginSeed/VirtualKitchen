import { useContext } from 'react'
import { FeedbackContext } from '../../feedback/feedbackContext'
import './page.css'

/** Something failed to load: say what, show the reason, and offer to try again or report it. */
export default function ErrorState({ title = 'Something went wrong', message, onRetry, compact = false }: {
  title?: string
  message?: string
  onRetry?: () => void
  compact?: boolean
}) {
  // Optional: error states can render outside the app's providers (e.g. in isolated previews).
  const feedback = useContext(FeedbackContext)
  const report = feedback && !compact
    ? () => feedback.openFeedback({ source: 'error_state', type: 'BUG', error: [title, message].filter(Boolean).join(': ') })
    : null
  return (
    <div className={`vk-state vk-state-error${compact ? ' vk-state-compact' : ''}`} role="alert">
      <div className="vk-state-icon" aria-hidden="true">⚠️</div>
      <h3 className="vk-state-title">{title}</h3>
      {message && <p className="vk-state-text">{message}</p>}
      {(onRetry || report) && (
        <div className="vk-state-actions">
          {onRetry && <button type="button" className="vk-btn vk-btn-secondary" onClick={onRetry}>Try again</button>}
          {report && <button type="button" className="vk-btn vk-btn-ghost" onClick={report}>Report this problem</button>}
        </div>
      )}
    </div>
  )
}
