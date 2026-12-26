/**
 * Plugs the browser into packages/core: the API address from the Vite env, and the session token in localStorage.
 * Imported first by main.tsx, before anything can make a request. (The mobile app has its own platform setup.)
 */
import { configureApi } from '../../../packages/core/src/api/config.ts'
import { configureTokenStorage, tokenChangedElsewhere } from '../../../packages/core/src/api/authToken.ts'

const SESSION_TOKEN_KEY = 'virtual-kitchen.session.token'

// Browsers offer randomUUID only on https and localhost; opened by address (e.g. from a phone on the same network) the
// app would stop at the first id it needs.
if (typeof crypto !== 'undefined' && !crypto.randomUUID) {
  crypto.randomUUID = () => {
    const bytes = crypto.getRandomValues(new Uint8Array(16))
    bytes[6] = (bytes[6] & 0x0f) | 0x40
    bytes[8] = (bytes[8] & 0x3f) | 0x80
    const hex = [...bytes].map((byte) => byte.toString(16).padStart(2, '0')).join('')
    return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
  }
}

/** The token while localStorage can't keep it: signed in for this page only. */
let unsavedToken: string | null = null

/** localStorage, tolerating a blocked or unavailable store (private mode, disabled site data). */
const safeStorage = {
  get: () => {
    try { return localStorage.getItem(SESSION_TOKEN_KEY) ?? unsavedToken } catch { return unsavedToken }
  },
  set: (token: string) => {
    try {
      localStorage.setItem(SESSION_TOKEN_KEY, token)
      unsavedToken = null
    } catch {
      unsavedToken = token
    }
  },
  clear: () => {
    unsavedToken = null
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

// Only other tabs get this event; no key means the whole store was emptied.
window.addEventListener('storage', (event) => {
  if (event.key === SESSION_TOKEN_KEY || event.key === null) tokenChangedElsewhere()
})
