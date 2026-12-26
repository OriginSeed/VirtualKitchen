/**
 * API configuration shared by every client. Each app sets its own values at startup with `configureApi` (the web
 * app from its Vite env in frontEnd/src/platform/webPlatform.ts; the mobile app from its Expo config).
 */

/** For calls that wait for an AI answer or copy many files; anything else that takes this long is stuck. */
export const LONG_TIMEOUT_MS = 300_000

export const API_CONFIG = {
  baseURL: 'http://localhost:8080',
  /** How long an ordinary call may take, up to the last byte of its answer. */
  timeout: 60_000,
  headers: {
    'Content-Type': 'application/json',
  },
}

export function configureApi(options: { baseURL?: string; timeout?: number }): void {
  if (options.baseURL) API_CONFIG.baseURL = options.baseURL
  if (options.timeout) API_CONFIG.timeout = options.timeout
}
