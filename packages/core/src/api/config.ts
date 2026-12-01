/**
 * API configuration shared by every client. Each app sets its own values at startup with `configureApi` (the web
 * app from its Vite env in frontEnd/src/platform/webPlatform.ts; the mobile app from its Expo config).
 */

export const API_CONFIG = {
  baseURL: 'http://localhost:8080',
  timeout: 300000,
  headers: {
    'Content-Type': 'application/json',
  },
}

export function configureApi(options: { baseURL?: string; timeout?: number }): void {
  if (options.baseURL) API_CONFIG.baseURL = options.baseURL
  if (options.timeout) API_CONFIG.timeout = options.timeout
}
