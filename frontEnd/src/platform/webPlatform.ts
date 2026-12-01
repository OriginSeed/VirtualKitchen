/**
 * Plugs the browser into packages/core: the API address from the Vite env, and the session token in localStorage.
 * Imported first by main.tsx, before anything can make a request. (The mobile app has its own platform setup.)
 */
import { configureApi } from '../../../packages/core/src/api/config.ts'
import { configureTokenStorage } from '../../../packages/core/src/api/authToken.ts'

const SESSION_TOKEN_KEY = 'virtual-kitchen.session.token'

/** localStorage, tolerating a blocked or unavailable store (private mode, disabled site data). */
const safeStorage = {
  get: () => {
    try { return localStorage.getItem(SESSION_TOKEN_KEY) } catch { return null }
  },
  set: (token: string) => {
    try { localStorage.setItem(SESSION_TOKEN_KEY, token) } catch { /* not saved: signed in for this page only */ }
  },
  clear: () => {
    try { localStorage.removeItem(SESSION_TOKEN_KEY) } catch { /* nothing to clear */ }
  },
}

configureApi({ baseURL: import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080' })

void configureTokenStorage({
  load: safeStorage.get,
  read: safeStorage.get,
  save: safeStorage.set,
  clear: safeStorage.clear,
})
