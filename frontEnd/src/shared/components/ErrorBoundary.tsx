import { Component, type ErrorInfo, type ReactNode } from 'react'
import { FEEDBACK_PARAM, FEEDBACK_SETTINGS_PATH, PENDING_ERROR_KEY } from '../feedback/feedbackContext'
import './page/page.css'

/** `resetKey`: the page being shown. After a crash, going to another page shows that page again. */
type ErrorBoundaryProps = { children: ReactNode; resetKey?: string }
type ErrorBoundaryState = { failed: boolean; message?: string }

/**
 * A rendering crash, or a page that couldn't be downloaded: instead of a blank page, users get a short apology and a way out
 * (reload, go home, or report it). The error goes to the console, and into a bug report only if the user sends one.
 * The app's providers sit inside this boundary, so reporting goes through Account, which opens the feedback dialog.
 */
export default class ErrorBoundary extends Component<ErrorBoundaryProps, ErrorBoundaryState> {
  state: ErrorBoundaryState = { failed: false }

  static getDerivedStateFromError(error: unknown): ErrorBoundaryState {
    return { failed: true, message: error instanceof Error ? `${error.name}: ${error.message}` : undefined }
  }

  private report = () => {
    try {
      const page = window.location.pathname
      sessionStorage.setItem(PENDING_ERROR_KEY, `${this.state.message ?? 'Page crashed'} (on ${page})`)
    } catch {
      // Storage can be blocked; the report just goes without the error text.
    }
    window.location.assign(`${FEEDBACK_SETTINGS_PATH}?${FEEDBACK_PARAM}=BUG`)
  }

  componentDidUpdate(previous: ErrorBoundaryProps) {
    if (this.state.failed && previous.resetKey !== this.props.resetKey) this.setState({ failed: false, message: undefined })
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error('Unhandled rendering error', error, info.componentStack)
  }

  render() {
    if (!this.state.failed) return this.props.children
    return (
      <div className="vk-state vk-state-error" role="alert" style={{ minHeight: '60vh', justifyContent: 'center' }}>
        <div className="vk-state-icon" aria-hidden="true">⚠️</div>
        <h3 className="vk-state-title">Something went wrong</h3>
        <p className="vk-state-text">
          This page ran into a problem. Your saved work is safe. Reload the page to continue, or go back to the home page.
        </p>
        <div className="vk-state-actions">
          <button type="button" className="vk-btn vk-btn-primary" onClick={() => window.location.reload()}>
            Reload page
          </button>
          <button type="button" className="vk-btn vk-btn-secondary" onClick={() => window.location.assign('/')}>
            Go to home
          </button>
          <button type="button" className="vk-btn vk-btn-ghost" onClick={this.report}>
            Report this problem
          </button>
        </div>
      </div>
    )
  }
}
