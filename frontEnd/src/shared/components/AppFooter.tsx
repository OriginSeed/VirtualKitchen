import { useFeedback } from '../feedback/feedbackContext'
import './AppFooter.css'

// Privacy, terms and contact pages come back once they exist; until then the footer offers feedback only.
export default function AppFooter() {
  const { openFeedback } = useFeedback()
  return (
    <footer className="app-footer">
      <div className="app-footer-content">
        <p>&copy; {new Date().getFullYear()} Virtual Kitchen. All rights reserved.</p>
        <div className="app-footer-links">
          <button type="button" onClick={() => openFeedback({ source: 'footer', type: 'BUG' })}>Report a problem</button>
          <span aria-hidden="true">·</span>
          <button type="button" onClick={() => openFeedback({ source: 'footer', type: 'IMPROVEMENT' })}>Suggest an idea</button>
        </div>
      </div>
    </footer>
  )
}
