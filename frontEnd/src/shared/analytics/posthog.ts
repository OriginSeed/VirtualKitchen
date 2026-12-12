import type { PostHog } from 'posthog-js'
import { isAuthenticated } from '../../api/authToken'
import { replayAllowed, subscribeConsent } from '../privacy/consent'
import { POSTHOG_HOST, POSTHOG_KEY, REPLAY_AVAILABLE } from '../privacy/privacyConfig'
import { normalizePath } from './eventQueue'
import { replayBlockedOn, scrubEvent } from './replayPolicy'

/**
 * Session replay in PostHog, and nothing else from the browser: product events go through our backend, which
 * forwards them (see PostHogForwarder on the server).
 *
 * PostHog is loaded only for a signed-in user who allowed replay; for everyone else this module never fetches the
 * library and sets nothing in the browser. While loaded:
 * - every automatic feature is off (autocapture, page views, heatmaps, surveys, web vitals, exceptions, flags);
 * - replays mask every input and every piece of text, and stop on the pages in replayPolicy.ts;
 * - the user is the numeric account id only, never an email or name;
 * - URLs are reduced to route patterns and referrers dropped before anything is sent.
 */

let client: PostHog | null = null
let loading: Promise<PostHog | null> | null = null
let userId: string | null = null
let pathname = typeof window === 'undefined' ? '/' : window.location.pathname

function wanted(): boolean {
  return REPLAY_AVAILABLE && userId != null && isAuthenticated() && replayAllowed()
}

async function load(): Promise<PostHog | null> {
  if (client) return client
  loading ??= import('posthog-js')
    .then(({ default: posthog }) => {
      posthog.init(POSTHOG_KEY, {
        api_host: POSTHOG_HOST,
        opt_out_capturing_by_default: true,
        // Per tab and gone when it closes: no cookie, nothing left behind in localStorage.
        persistence: 'sessionStorage',
        person_profiles: 'identified_only',
        autocapture: false,
        capture_pageview: false,
        capture_pageleave: false,
        rageclick: false,
        capture_dead_clicks: false,
        capture_heatmaps: false,
        capture_performance: false,
        capture_exceptions: false,
        disable_surveys: true,
        disable_product_tours: true,
        disable_conversations: true,
        disable_web_experiments: true,
        // Keeps the remote config replay needs, without evaluating feature flags.
        advanced_disable_feature_flags: true,
        save_referrer: false,
        save_campaign_params: false,
        mask_personal_data_properties: true,
        disable_session_recording: true,
        session_recording: {
          maskAllInputs: true,
          maskTextSelector: '*',
        },
        before_send: (event) => (event ? scrubEvent(event, normalizePath) : event),
      })
      client = posthog
      return posthog
    })
    .catch((error) => {
      console.warn('Session replay could not start:', error)
      loading = null
      return null
    })
  return loading
}

/** Brings PostHog in line with consent, sign-in and the current page. Safe to call any time. */
async function sync(): Promise<void> {
  if (!wanted()) {
    if (client) {
      client.stopSessionRecording()
      client.opt_out_capturing()
    }
    return
  }
  const posthog = await load()
  if (!posthog || !wanted()) return
  if (posthog.get_distinct_id() !== userId) {
    // A different account on this tab: start clean before identifying (reset also clears the opt-in).
    posthog.reset()
    posthog.identify(userId!)
  }
  if (!posthog.has_opted_in_capturing()) posthog.opt_in_capturing()
  if (replayBlockedOn(pathname)) {
    posthog.stopSessionRecording()
  } else {
    posthog.startSessionRecording()
  }
}

/** Call with the account id on sign-in / session restore, and null on sign-out. */
export function setReplayUser(id: number | string | null): void {
  const next = id == null ? null : String(id)
  if (next === userId) return
  if (next == null && client) {
    client.stopSessionRecording()
    client.reset()
  }
  userId = next
  void sync()
}

/** Call on every route change: recording pauses on pages that must never be recorded. */
export function replayRouteChanged(nextPathname: string): void {
  pathname = nextPathname
  if (client) void sync()
}

/** PostHog's session id while a replay is running, so browser events can be matched to it; otherwise null. */
export function replaySessionId(): string | null {
  if (!client || !wanted()) return null
  try {
    return client.get_session_id() || null
  } catch {
    return null
  }
}

if (typeof window !== 'undefined') {
  subscribeConsent(() => {
    void sync()
  })
}
