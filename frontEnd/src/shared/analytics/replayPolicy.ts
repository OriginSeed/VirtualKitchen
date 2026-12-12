/**
 * What session replay may see. Pure logic (no imports) so `node --test` can load it; posthog.ts applies it.
 */

/**
 * Pages never recorded, even with replay consent: sign-in, account / health profile / privacy settings, credits and
 * recipe orders (payment and delivery details), the admin area, and shared recipe links (the token in the URL is a
 * working link to someone's recipe).
 */
const BLOCKED_PATHS: RegExp[] = [
  /^\/auth(\/|$)/,
  /^\/r\//,
  /^\/kitchen\/settings(\/|$)/,
  /^\/kitchen\/credits(\/|$)/,
  /^\/kitchen\/recipe-orders(\/|$)/,
  /^\/kitchen\/admin(\/|$)/,
]

export function replayBlockedOn(pathname: string): boolean {
  return BLOCKED_PATHS.some((pattern) => pattern.test(pathname))
}

/** Properties PostHog fills from the browser's location and referrer. */
const URL_PROPS = ['$current_url', '$pathname']
const DROPPED_PROPS = [
  '$referrer', '$referring_domain', '$initial_referrer', '$initial_referring_domain',
  '$initial_current_url', '$initial_pathname', '$initial_host',
]

type Props = Record<string, unknown>

/**
 * Removes what a URL could leak (ids, share tokens, query strings, where the visitor came from) from a PostHog
 * event's properties and person updates: URLs become origin + route pattern, referrers are dropped.
 */
export function scrubEvent<T extends { properties?: Props; $set?: Props; $set_once?: Props }>(
  event: T,
  normalizePath: (path: string) => string,
): T {
  const scrub = (props: Props | undefined): Props | undefined => {
    if (!props) return props
    const out: Props = { ...props }
    for (const key of DROPPED_PROPS) delete out[key]
    for (const key of URL_PROPS) {
      const value = out[key]
      if (typeof value !== 'string') continue
      out[key] = key === '$pathname' ? normalizePath(value.split(/[?#]/)[0]) : scrubUrl(value, normalizePath)
    }
    return out
  }
  return { ...event, properties: scrub(event.properties), $set: scrub(event.$set), $set_once: scrub(event.$set_once) }
}

function scrubUrl(url: string, normalizePath: (path: string) => string): string {
  try {
    const parsed = new URL(url)
    return parsed.origin + normalizePath(parsed.pathname)
  } catch {
    return normalizePath(url.split(/[?#]/)[0])
  }
}
