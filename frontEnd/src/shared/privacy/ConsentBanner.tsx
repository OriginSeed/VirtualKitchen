import { useEffect, useState } from 'react'
import '../components/page/page.css'
import { applyGpcDefault, getConsent, setConsent, subscribeConsent } from './consent'
import { REPLAY_AVAILABLE } from './privacyConfig'
import './ConsentBanner.css'

/**
 * The cookie / analytics banner, shown to every visitor until they choose (and again when the privacy policy
 * changes). "Essential only" is as easy to pick as "Accept all", and nothing optional runs before a choice.
 * Browsers sending Global Privacy Control are treated as "Essential only" without asking.
 */
export default function ConsentBanner() {
  const [open, setOpen] = useState(() => {
    applyGpcDefault()
    return getConsent() == null
  })
  const [customizing, setCustomizing] = useState(false)
  const [analytics, setAnalytics] = useState(false)
  const [replay, setReplay] = useState(false)

  useEffect(() => subscribeConsent((choice) => setOpen(choice == null)), [])

  if (!open) return null

  const choose = (allowAnalytics: boolean, allowReplay: boolean) => {
    setConsent(allowAnalytics, REPLAY_AVAILABLE && allowReplay, 'banner')
  }

  return (
    <section className="consent-banner" role="dialog" aria-modal="false" aria-labelledby="consent-title">
      <div className="consent-banner-body">
        <h2 id="consent-title">Your privacy</h2>
        <p>
          We use essential storage to keep you signed in. With your permission we also record how the app is used
          (which features, where people get stuck) to improve it. We never sell your data, and you can change your
          mind any time in Settings → Privacy.
        </p>

        {customizing && (
          <div className="consent-banner-options">
            <label>
              <input type="checkbox" checked disabled /> <strong>Essential</strong>
              <span>Signing in and security. Always on.</span>
            </label>
            <label>
              <input type="checkbox" checked={analytics} onChange={(event) => setAnalytics(event.target.checked)} />{' '}
              <strong>Usage analytics</strong>
              <span>Which features are used and where people drop off, linked to your account id only.</span>
            </label>
            {REPLAY_AVAILABLE && (
              <label>
                <input type="checkbox" checked={analytics && replay} disabled={!analytics}
                  onChange={(event) => setReplay(event.target.checked)} />{' '}
                <strong>Session replay</strong>
                <span>Recordings of clicks and scrolling, with everything you type hidden.</span>
              </label>
            )}
          </div>
        )}
      </div>

      <div className="consent-banner-actions">
        {customizing ? (
          <button type="button" className="vk-btn vk-btn-primary" onClick={() => choose(analytics, replay)}>
            Save choices
          </button>
        ) : (
          <button type="button" className="vk-btn vk-btn-secondary" onClick={() => setCustomizing(true)}>
            Customize
          </button>
        )}
        <button type="button" className="vk-btn vk-btn-secondary" onClick={() => choose(false, false)}>
          Essential only
        </button>
        <button type="button" className="vk-btn vk-btn-primary" onClick={() => choose(true, true)}>
          Accept all
        </button>
      </div>
    </section>
  )
}
