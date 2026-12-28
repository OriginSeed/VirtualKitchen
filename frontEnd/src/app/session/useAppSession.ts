import { useCallback, useEffect, useRef, useState } from 'react'
import { AuthenticationApi, KitchenApi } from '../../api'
import {
  clearStoredToken, getStoredToken, isAuthenticated, onSessionExpired, onTokenChangedElsewhere, tokenUserId,
} from '../../api/authToken'
import { setReplayUser } from '../../shared/analytics/posthog'
import { flushEvents } from '../../shared/analytics/tracker'
import { clearAllDrafts } from '../../shared/drafts/draftStore'
import { stopRecoveries } from '../../features/recipe-tool/session/persistence/recoveryStore'
import { errorMessage } from '../../shared/errors'
import { forgetConsentAccount, syncConsentOnSignIn } from '../../shared/privacy/consentSync'
import { ANALYTICS_ENABLED } from '../../shared/privacy/privacyConfig'
import type { Kitchen } from '../../types/kitchen'
import type { User } from '../../types/User'
import { claimLocalWork, clearLocalWork } from './localWork'
import { isTemporaryFailure } from './restoreFailure'
import { DEFAULT_SIGNED_IN_PATH } from './returnPath'
import type { SignedInSession } from './signedIn'

/** The shop is gone: removes the carts it left in this browser. Can go once everyone has signed in or out since. */
const clearOldCarts = () => {
  try {
    Object.keys(localStorage).filter((key) => key.startsWith('virtual-kitchen.cart.')).forEach((key) => localStorage.removeItem(key))
  } catch {
    // Storage is blocked: nothing was kept.
  }
}

/** Set when the user logs out themself, so the app's other tabs can tell it from a session that ran out. */
const LOGGED_OUT_KEY = 'virtual-kitchen.session.loggedOut'

const markLoggedOut = (loggedOut: boolean) => {
  try {
    if (loggedOut) localStorage.setItem(LOGGED_OUT_KEY, '1')
    else localStorage.removeItem(LOGGED_OUT_KEY)
  } catch {
    // Storage is blocked, so there is nothing to share with other tabs.
  }
}

const isLoggedOut = () => {
  try {
    return localStorage.getItem(LOGGED_OUT_KEY) !== null
  } catch {
    return false
  }
}

/**
 * Starts the app over at `path`. A page load only ever serves one user: whatever screens and caches still hold of
 * theirs (recipes, credits, running AI work) is gone before anyone else signs in.
 */
const startOver = (path: string) => window.location.replace(path)

const loadSession = async (): Promise<SignedInSession> => {
  // The token already names the user, so both are asked for at once.
  const userId = tokenUserId(getStoredToken())
  const [user, ownKitchens] = await Promise.all([
    AuthenticationApi.me(),
    userId === null ? null : KitchenApi.getKitchenByOwnerId(userId),
  ])
  const kitchensData = ownKitchens ?? await KitchenApi.getKitchenByOwnerId(user.id)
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
 * The app's tabs share one login: signing in or out in one is followed by the others.
 */
export function useAppSession() {
  const [session, setSession] = useState<SignedInSession | null>(null)
  const [restoring, setRestoring] = useState(isAuthenticated)
  const [restoreProblem, setRestoreProblem] = useState<string | null>(null)
  const [restoreAttempt, setRestoreAttempt] = useState(0)
  // Why the user is signed out when it wasn't their choice; the sign-in form shows it until they sign in.
  const [notice, setNotice] = useState<string | null>(null)
  /** Who this page has shown a kitchen to; kept when their session expires. */
  const pageUser = useRef<number | null>(null)

  const startSession = useCallback((next: SignedInSession) => {
    pageUser.current = next.user.id
    claimLocalWork(next.user.id)
    stopRecoveries(false)
    markLoggedOut(false)
    setSession(next)
    setReplayUser(next.user.id)
    if (ANALYTICS_ENABLED) void syncConsentOnSignIn(next.user.id)
  }, [])

  useEffect(() => {
    clearAllDrafts(undefined, { onlyExpired: true })
    clearOldCarts()
  }, [])

  useEffect(() => {
    if (!isAuthenticated()) return
    let cancelled = false
    loadSession()
      .then((restored) => {
        if (!cancelled) startSession(restored)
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
  }, [restoreAttempt, startSession])

  const retryRestore = useCallback(() => {
    setRestoreProblem(null)
    // Logged out in another tab meanwhile: nothing is left to restore, so the sign-in page is next.
    if (!isAuthenticated()) {
      setRestoring(false)
      return
    }
    setRestoring(true)
    setRestoreAttempt((attempt) => attempt + 1)
  }, [])

  // Logging out also removes the user's drafts and recovery copies (full steps of possibly private recipes), so the
  // next person on a shared browser can't find them, and starts the app over on the home page.
  const logout = useCallback(() => {
    // Starts sending queued usage events while the token is still there.
    void flushEvents()
    stopRecoveries(true)
    clearLocalWork()
    clearOldCarts()
    markLoggedOut(true)
    clearStoredToken()
    setReplayUser(null)
    startOver('/')
  }, [])

  /** The session is over, but not by the user's choice: their drafts and unsaved steps wait for them to sign back in. */
  const endSession = useCallback((why: string) => {
    forgetConsentAccount()
    setReplayUser(null)
    setRestoring(false)
    setRestoreProblem(null)
    setSession(null)
    setNotice(why)
  }, [])

  useEffect(() => onSessionExpired(() => endSession('Your session has expired. Please log in again.')), [endSession])

  /** `kitchen` is null when it couldn't be opened yet: the user is signed in, and opening it is tried again. */
  const login = useCallback((user: User, kitchen: Kitchen | null) => {
    if (pageUser.current !== null && pageUser.current !== user.id) {
      stopRecoveries(true)
      startOver(DEFAULT_SIGNED_IN_PATH)
      return
    }
    setNotice(null)
    if (kitchen) startSession({ user, kitchen })
    else retryRestore()
  }, [retryRestore, startSession])

  useEffect(() => onTokenChangedElsewhere((token) => {
    if (token === null) {
      if (isLoggedOut()) {
        stopRecoveries(true)
        // On the home page or a shared recipe nothing of theirs is on screen.
        if (pageUser.current !== null) startOver('/')
      } else if (pageUser.current !== null) {
        endSession('You were signed out. Please log in again.')
      }
      return
    }
    const userId = tokenUserId(token)
    if (pageUser.current !== null && pageUser.current !== userId) {
      stopRecoveries(true)
      startOver(DEFAULT_SIGNED_IN_PATH)
      return
    }
    // Signed in from another tab: this one follows, unless it is signed in already.
    if (!session) {
      setNotice(null)
      retryRestore()
    }
  }), [endSession, retryRestore, session])

  return { session, restoring, restoreProblem, retryRestore, notice, login, logout }
}
