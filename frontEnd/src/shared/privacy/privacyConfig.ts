/**
 * Usage analytics and everything that asks about it (the banner, Account → Privacy). Off while the app is only used
 * internally: nobody is asked and nothing is recorded, whatever was chosen before. To bring it back, set this and the
 * server's `VK_ANALYTICS_ENABLED` to true.
 */
export const ANALYTICS_ENABLED = import.meta.env.VITE_ANALYTICS_ENABLED === 'true'

/** PostHog (session replay). Both are public values: the project key only lets a browser send data in. */
export const POSTHOG_HOST: string = import.meta.env.VITE_POSTHOG_HOST ?? ''
export const POSTHOG_KEY: string = import.meta.env.VITE_POSTHOG_KEY ?? ''

/**
 * Session replay is only offered once PostHog is configured: asking for consent to something we don't run would be
 * misleading.
 */
export const REPLAY_AVAILABLE = ANALYTICS_ENABLED && Boolean(POSTHOG_HOST && POSTHOG_KEY)
