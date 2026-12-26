import { PrivacyApi } from '../../api/privacyApi'
import {
  applyGpcDefault, clearConsent, getConsent, reconcileConsent, setConsent, setConsentAccount, setCurrentPolicyVersion,
  subscribeConsent, type ConsentChoice,
} from './consent'

/**
 * Keeps the browser's consent choice and the account's in step:
 * - on sign-in, the later of the two wins, so a choice follows the user across devices and one just made here isn't
 *   undone; a choice another account left in this browser is forgotten, and the user is asked;
 * - while signed in, every new choice is saved to the account (our proof of consent).
 */

let signedInUser: number | null = null
let syncing = false

const saveToAccount = (choice: ConsentChoice) =>
  PrivacyApi.saveConsent({ analytics: choice.analytics, replay: choice.replay, source: choice.source })

export async function syncConsentOnSignIn(userId: number): Promise<void> {
  signedInUser = userId
  setConsentAccount(userId)
  try {
    const server = await PrivacyApi.getConsent()
    if (signedInUser !== userId) return
    setCurrentPolicyVersion(server.currentPolicyVersion)
    const local = getConsent()
    const next = reconcileConsent(local, server, userId)
    if (next === 'ask') {
      clearConsent()
      applyGpcDefault()
      return
    }
    // Written again even when nothing changes: from now on the choice is known to be this account's.
    syncing = true
    if (next === 'use-account') {
      setConsent(server.analytics, server.replay, server.source === 'banner' || server.source === 'gpc' ? server.source : 'settings',
        server.updatedAt ?? undefined)
    } else if (local) {
      const choice = setConsent(local.analytics, local.replay, local.source, local.decidedAt)
      await saveToAccount(choice)
    }
  } catch {
    // The banner still works locally; the next sign-in tries again.
  } finally {
    syncing = false
  }
}

/** The session is over: choices made from now on are nobody's until someone signs in. */
export function forgetConsentAccount(): void {
  signedInUser = null
  setConsentAccount(null)
}

if (typeof window !== 'undefined') {
  subscribeConsent((choice) => {
    if (!choice || syncing || signedInUser === null) return
    void saveToAccount(choice).catch(() => { /* kept here; the next sign-in sees it is newer and saves it */ })
  })
}
