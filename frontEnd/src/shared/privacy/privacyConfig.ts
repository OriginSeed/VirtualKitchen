/** PostHog (session replay). Both are public values: the project key only lets a browser send data in. */
export const POSTHOG_HOST: string = import.meta.env.VITE_POSTHOG_HOST ?? ''
export const POSTHOG_KEY: string = import.meta.env.VITE_POSTHOG_KEY ?? ''

/**
 * Session replay is only offered once PostHog is configured: asking for consent to something we don't run would be
 * misleading.
 */
export const REPLAY_AVAILABLE = Boolean(POSTHOG_HOST && POSTHOG_KEY)
