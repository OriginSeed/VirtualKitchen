/**
 * The context attached to a feedback report, built from what the browser already knows. Coarse on purpose (browser
 * family, OS family, device class, viewport): enough to reproduce a bug, never enough to identify anyone. It is
 * shown to the user before sending and is sent only with a report they choose to submit.
 */

export interface FeedbackEnvironment {
  /** The page's path, e.g. "/kitchen/recipes/12/tool/editor" (no query or hash: they can carry personal data). */
  path: string
  userAgent: string
  viewportWidth: number
  viewportHeight: number
  theme?: string
  language?: string
  recipeId?: number
  /** A crash or error message to report (e.g. from an error screen). */
  error?: string
}

const ERROR_MAX = 300

export function browserOf(userAgent: string): string {
  if (/Edg\//.test(userAgent)) return 'Edge'
  if (/OPR\/|Opera/.test(userAgent)) return 'Opera'
  if (/SamsungBrowser/.test(userAgent)) return 'Samsung Internet'
  if (/Firefox\/|FxiOS/.test(userAgent)) return 'Firefox'
  if (/Chrome\/|CriOS/.test(userAgent)) return 'Chrome'
  if (/Safari\//.test(userAgent)) return 'Safari'
  return 'Other'
}

export function osOf(userAgent: string): string {
  if (/iPhone|iPad|iPod/.test(userAgent)) return 'iOS'
  if (/Android/.test(userAgent)) return 'Android'
  if (/Windows/.test(userAgent)) return 'Windows'
  if (/Mac OS X|Macintosh/.test(userAgent)) return 'macOS'
  if (/CrOS/.test(userAgent)) return 'ChromeOS'
  if (/Linux/.test(userAgent)) return 'Linux'
  return 'Other'
}

export function deviceOf(viewportWidth: number, userAgent: string): string {
  if (/iPad|Tablet/.test(userAgent)) return 'tablet'
  if (/Mobi|iPhone|Android.+Mobile/.test(userAgent) || viewportWidth < 640) return 'phone'
  if (viewportWidth < 1024) return 'tablet'
  return 'desktop'
}

/** The context entries sent with a report, as display-ready strings, in display order. */
export function buildFeedbackContext(env: FeedbackEnvironment): Record<string, string> {
  const context: Record<string, string> = {
    page: env.path.split(/[?#]/)[0] || '/',
    browser: browserOf(env.userAgent),
    os: osOf(env.userAgent),
    device: deviceOf(env.viewportWidth, env.userAgent),
    viewport: `${Math.round(env.viewportWidth)}×${Math.round(env.viewportHeight)}`,
  }
  if (env.theme) context.theme = env.theme
  if (env.language) context.language = env.language
  if (env.recipeId != null) context.recipeId = String(env.recipeId)
  if (env.error) {
    const error = env.error.replace(/\s+/g, ' ').trim()
    context.error = error.length > ERROR_MAX ? `${error.slice(0, ERROR_MAX - 1)}…` : error
  }
  return context
}

/** Labels for the "Info we'll attach" list. */
export const CONTEXT_LABELS: Record<string, string> = {
  page: 'Page',
  browser: 'Browser',
  os: 'System',
  device: 'Device',
  viewport: 'Screen size',
  theme: 'Theme',
  language: 'Language',
  recipeId: 'Recipe',
  error: 'Error',
}

/** Accepted screenshot types and size, mirroring the backend (FeedbackService). */
export const SCREENSHOT_TYPES = ['image/png', 'image/jpeg', 'image/webp'] as const
export const SCREENSHOT_MAX_BYTES = 2 * 1024 * 1024

/** Why a file can't be attached, or null when it can. */
export function screenshotProblem(file: { type: string; size: number }): string | null {
  if (!(SCREENSHOT_TYPES as readonly string[]).includes(file.type)) return 'Attach a PNG, JPEG or WebP image.'
  if (file.size > SCREENSHOT_MAX_BYTES) return 'Screenshots can be up to 2 MB.'
  return null
}
