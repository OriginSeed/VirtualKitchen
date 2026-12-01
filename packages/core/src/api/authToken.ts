/**
 * The signed-in user's session token. Where it is kept is up to the app (`configureTokenStorage`): localStorage on
 * the web, the device's secure store on mobile. Native stores are asynchronous, so the token is also held in
 * memory; a store that can be read synchronously (`read`) is read on every call instead, so another browser tab
 * signing out is noticed.
 */

export type TokenStorage = {
  /** The saved token at startup (may be async on mobile). */
  load: () => string | null | Promise<string | null>
  save: (token: string) => void | Promise<void>
  clear: () => void | Promise<void>
  /** A synchronous read, when the store has one (web localStorage). */
  read?: () => string | null
}

const memoryStorage = (): TokenStorage => {
  let saved: string | null = null
  return {
    load: () => saved,
    save: (token) => { saved = token },
    clear: () => { saved = null },
  }
}

let storage: TokenStorage = memoryStorage()
let token: string | null = null

/** Sets where the token is kept and loads it; resolves once loaded (immediately for a synchronous store). */
export function configureTokenStorage(next: TokenStorage): Promise<void> {
  storage = next
  const loaded = next.load()
  if (loaded instanceof Promise) return loaded.then((value) => { token = value })
  token = loaded
  return Promise.resolve()
}

export function getStoredToken(): string | null {
  return storage.read ? storage.read() : token
}

export function setStoredToken(next: string): void {
  token = next
  void storage.save(next)
}

export function clearStoredToken(): void {
  token = null
  void storage.clear()
}

export function isAuthenticated(): boolean {
  return getStoredToken() !== null
}

const expiryListeners = new Set<() => void>()

/** Calls `listener` whenever the backend rejects the stored token; returns a function that unsubscribes it. */
export function onSessionExpired(listener: () => void): () => void {
  expiryListeners.add(listener)
  return () => {
    expiryListeners.delete(listener)
  }
}

/** The backend rejected the stored token (HTTP 401): forget it and tell the app, which signs the user out. */
export function expireSession(): void {
  clearStoredToken()
  expiryListeners.forEach((listener) => listener())
}
