import { PrivacyApi } from '../../api/privacyApi'
import { isAuthenticated } from '../../api/authToken'
import { analyticsAllowed, subscribeConsent } from '../privacy/consent'
import { ANALYTICS_ENABLED } from '../privacy/privacyConfig'
import { attributionFrom, EventQueue, type QueuedEvent } from './eventQueue'
import { replaySessionId } from './posthog'

/**
 * Browser-side product events (things the server can't see: cook mode, narration, page views). Sent in batches to
 * `POST /api/v1/events`, and only while the user is signed in AND has allowed analytics; otherwise `track` does
 * nothing. Never put names, emails, free text or health details in props: ids, counts and choices only.
 */

const FLUSH_DELAY_MS = 5_000

const queue = new EventQueue((batch) => PrivacyApi.sendEvents(batch, flushingOnHide))
let timer: number | null = null
let flushingOnHide = false

/** Campaign info from the landing URL, held in memory only and sent once tracking is allowed. */
let pendingAttribution = typeof window === 'undefined'
  ? null
  : attributionFrom(window.location.search, document.referrer, window.location.host)

function sessionId(): string {
  // While a session replay runs, use its id so each event can be matched to the replay in PostHog.
  const replay = replaySessionId()
  if (replay) return replay
  const key = 'virtual-kitchen.analytics.session'
  try {
    let id = sessionStorage.getItem(key)
    if (!id) {
      id = crypto.randomUUID()
      sessionStorage.setItem(key, id)
    }
    return id
  } catch {
    return 'no-session-storage'
  }
}

function scheduleFlush(): void {
  if (timer != null) return
  timer = window.setTimeout(() => {
    timer = null
    void queue.flush()
  }, FLUSH_DELAY_MS)
}

export function track(name: string, props?: QueuedEvent['props']): void {
  if (!ANALYTICS_ENABLED || !analyticsAllowed() || !isAuthenticated()) return
  if (pendingAttribution) {
    const attribution = pendingAttribution
    pendingAttribution = null
    track('attribution.captured', attribution)
  }
  const full = queue.push({ name, props, sessionId: sessionId(), ts: new Date().toISOString() })
  if (full) {
    void queue.flush()
  } else {
    scheduleFlush()
  }
}

/** Sends what's queued now, before signing out: after that the token is gone, and the page may be too. */
export function flushEvents(): Promise<void> {
  flushingOnHide = true
  return queue.flush().finally(() => { flushingOnHide = false })
}

if (typeof window !== 'undefined') {
  // Tabs are often closed rather than navigated away from: send the last batch as the page hides.
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden' && queue.size > 0) {
      flushingOnHide = true
      void queue.flush().finally(() => { flushingOnHide = false })
    }
  })
  // Consent withdrawn: drop anything not yet sent.
  subscribeConsent((choice) => {
    if (!choice?.analytics) queue.clear()
  })
}
