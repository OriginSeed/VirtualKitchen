import { useCallback, useEffect, useState } from 'react'
import { AuthenticationApi, KitchenApi } from '../../api'
import { clearStoredToken, isAuthenticated, onSessionExpired } from '../../api/authToken'
import { setReplayUser } from '../../shared/analytics/posthog'
import { flushEvents } from '../../shared/analytics/tracker'
import { clearAllDrafts } from '../../shared/drafts/draftStore'
import { clearAllRecoveries } from '../../features/recipe-tool/session/persistence/recoveryStore'
import { errorMessage } from '../../shared/errors'
import { syncConsentOnSignIn } from '../../shared/privacy/consentSync'
import type { Kitchen } from '../../types/kitchen'
import type { User } from '../../types/User'
import { isTemporaryFailure } from './restoreFailure'
import type { SignedInSession } from './signedIn'

/** The shop is gone: removes the carts it left in this browser. Can go once everyone has signed in or out since. */
const clearOldCarts = () => {
  try {
    Object.keys(localStorage).filter((key) => key.startsWith('virtual-kitchen.cart.')).forEach((key) => localStorage.removeItem(key))
  } catch {
    // Storage is blocked: nothing was kept.
  }
}

const loadSession = async (): Promise<SignedInSession> => {
  const user = await AuthenticationApi.me()
  const kitchensData = await KitchenApi.getKitchenByOwnerId(user.id)
  const kitchen = (Array.isArray(kitchensData) ? kitchensData : [kitchensData])[0]
  if (!kitchen) {
    throw new Error('No kitchen found for this user')
  }
  return { user, kitchen }
}

/**
 * The signed-in user and their kitchen for the whole app: restored from the stored token on start-up, set on
 * login, cleared on logout or when the backend rejects the token (an expired session signs the user out). A server
 * that can't answer right now doesn't sign anyone out: `restoreProblem` says so, and `retryRestore` tries again.
 */
export function useAppSession() {
  const [session, setSession] = useState<SignedInSession | null>(null)
  const [restoring, setRestoring] = useState(isAuthenticated)
  const [restoreProblem, setRestoreProblem] = useState<string | null>(null)
  const [restoreAttempt, setRestoreAttempt] = useState(0)
  // Why the user is signed out when it wasn't their choice; the sign-in form shows it until they sign in.
  const [notice, setNotice] = useState<string | null>(null)

  useEffect(() => {
    clearAllDrafts(undefined, { onlyExpired: true })
    clearOldCarts()
  }, [])

  useEffect(() => {
    if (!isAuthenticated()) return
    let cancelled = false
    loadSession()
      .then((restored) => {
        if (!cancelled) setSession(restored)
        setReplayUser(restored.user.id)
        void syncConsentOnSignIn()
      })
      .catch((error) => {
        if (cancelled) return
        console.error('Session restore failed:', error)
        if (isTemporaryFailure(error)) {
          setRestoreProblem(errorMessage(error, 'We couldn’t open your kitchen.'))
          return
        }
        clearStoredToken()
        // An expired session already said so (see onSessionExpired below).
        setNotice((current) => current ?? 'We couldn’t restore your session. Please log in again.')
      })
      .finally(() => {
        if (!cancelled) setRestoring(false)
      })
    return () => {
      cancelled = true
    }
  }, [restoreAttempt])

  const retryRestore = useCallback(() => {
    setRestoreProblem(null)
    // Logged out in another tab meanwhile: nothing is left to restore, so the sign-in page is next.
    if (!isAuthenticated()) return
    setRestoring(true)
    setRestoreAttempt((attempt) => attempt + 1)
  }, [])

  const endSession = useCallback(() => {
    // Starts sending queued usage events while the token is still there.
    void flushEvents()
    clearStoredToken()
    setReplayUser(null)
    // Unsent drafts may hold recipe content; the next person on this browser shouldn't see them.
    clearAllDrafts()
    clearOldCarts()
    setRestoreProblem(null)
    setSession(null)
  }, [])

  // Signing out on purpose also removes the recipe recovery copies (full steps of possibly private recipes), so the
  // next person on a shared browser can't read them from storage.
  const logout = useCallback(() => {
    clearAllRecoveries()
    endSession()
  }, [endSession])

  // An expired session keeps the recovery copies: the same person usually signs straight back in, and the copy is
  // what still holds their unsaved edits.
  useEffect(() => onSessionExpired(() => {
    endSession()
    setNotice('Your session has expired. Please log in again.')
  }), [endSession])

  const login = useCallback((user: User, kitchen: Kitchen) => {
    setNotice(null)
    setSession({ user, kitchen })
    setReplayUser(user.id)
    void syncConsentOnSignIn()
  }, [])

  return { session, restoring, restoreProblem, retryRestore, notice, login, logout }
}
