/**
 * Session replay is only offered once a replay tool (self-hosted PostHog) is configured: asking for consent to
 * something we don't run would be misleading.
 */
export const REPLAY_AVAILABLE = Boolean(import.meta.env.VITE_POSTHOG_HOST)
