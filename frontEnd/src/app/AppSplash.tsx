import { LOGO_URL } from '../shared/brand'
import './AppSplash.css'

interface AppSplashProps {
  /** Why the kitchen can't be opened right now; the user stays signed in and can try again. */
  problem?: string | null
  onRetry: () => void
  onLogout: () => void
}

/** Shown while a stored session is being restored, instead of a blank page, and when the server can't answer. */
export default function AppSplash({ problem, onRetry, onLogout }: AppSplashProps) {
  return (
    <div className={`app-splash${problem ? ' has-problem' : ''}`} role="status" aria-live="polite">
      <img className="app-splash-logo" src={LOGO_URL} alt="" />
      <span className="app-splash-name">Virtual Kitchen</span>
      {problem ? (
        <>
          <span className="app-splash-text">{problem} You are still signed in.</span>
          <div className="app-splash-actions">
            <button type="button" className="vk-btn vk-btn-primary" onClick={onRetry}>Try again</button>
            <button type="button" className="vk-btn vk-btn-ghost" onClick={onLogout}>Log out</button>
          </div>
        </>
      ) : <span className="app-splash-text">Opening your kitchen…</span>}
    </div>
  )
}
