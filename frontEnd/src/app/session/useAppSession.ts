import { useCallback, useEffect, useState } from 'react'
import { AuthenticationApi, KitchenApi } from '../../api'
import { clearStoredToken, isAuthenticated, onSessionExpired } from '../../api/authToken'
import { setReplayUser } from '../../shared/analytics/posthog'
import { flushEvents } from '../../shared/analytics/tracker'
import { clearAllCarts } from '../../shared/cart/cartStorage'
import { clearAllDrafts } from '../../shared/drafts/draftStore'
import { clearAllRecoveries } from '../../features/recipe-tool/session/persistence/recoveryStore'
import { syncConsentOnSignIn } from '../../shared/privacy/consentSync'
import type { Kitchen } from '../../types/kitchen'
import type { User } from '../../types/User'
import type { SignedInSession } from './signedIn'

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
 * login, cleared on logout or when the backend rejects the token (an expired session signs the user out).
 */
export function useAppSession() {
  const [session, setSession] = useState<SignedInSession | null>(null)
  const [restoring, setRestoring] = useState(isAuthenticated)
  // Why the user is signed out when it wasn't their choice; the sign-in form shows it until they sign in.
  const [notice, setNotice] = useState<string | null>(null)

  useEffect(() => {
    clearAllDrafts(undefined, { onlyExpired: true })
    if (!isAuthenticated()) return
    let cancelled = false
    loadSession()
      .then((restored) => {
        if (!cancelled) setSession(restored)
        setReplayUser(restored.user.id)
        void syncConsentOnSignIn()
      })
      .catch((error) => {
        console.error('Session restore failed:', error)
        clearStoredToken()
        if (!cancelled) setNotice('We couldn’t restore your session. Please log in again.')
      })
      .finally(() => {
        if (!cancelled) setRestoring(false)
      })
    return () => {
      cancelled = true
    }
  }, [])

  const endSession = useCallback(() => {
    // Starts sending queued usage events while the token is still there.
    void flushEvents()
    clearStoredToken()
    setReplayUser(null)
    // Unsent drafts may hold recipe content; the next person on this browser shouldn't see them.
    clearAllDrafts()
    setSession(null)
  }, [])

  // Signing out on purpose also removes the recipe recovery copies (full steps of possibly private recipes) and
  // saved carts, so the next person on a shared browser can't read them from storage.
  const logout = useCallback(() => {
    clearAllRecoveries()
    clearAllCarts()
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

  return { session, restoring, notice, login, logout }
}
