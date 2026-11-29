import { PrivacyApi } from '../../api/privacyApi'
import { isAuthenticated } from '../../api/authToken'
import { getConsent, setConsent, setCurrentPolicyVersion, subscribeConsent } from './consent'

/**
 * Keeps the browser's consent choice and the account's in step:
 * - on sign-in, a choice the account already holds (for the current policy) wins, so it follows the user across
 *   devices; otherwise the choice made in this browser before signing in is saved to the account;
 * - while signed in, every new choice is saved to the account (our proof of consent).
 */

let syncing = false

export async function syncConsentOnSignIn(): Promise<void> {
  try {
    const server = await PrivacyApi.getConsent()
    setCurrentPolicyVersion(server.currentPolicyVersion)
    syncing = true
    if (server.decided) {
      const local = getConsent()
      if (!local || local.analytics !== server.analytics || local.replay !== server.replay) {
        setConsent(server.analytics, server.replay, server.source === 'banner' || server.source === 'gpc' ? server.source : 'settings',
          server.updatedAt ?? undefined)
      }
      return
    }
    const local = getConsent()
    if (local) {
      await PrivacyApi.saveConsent({ analytics: local.analytics, replay: local.replay, source: local.source })
    }
  } catch {
    // The banner still works locally; the next sign-in tries again.
  } finally {
    syncing = false
  }
}

if (typeof window !== 'undefined') {
  subscribeConsent((choice) => {
    if (!choice || syncing || !isAuthenticated()) return
    void PrivacyApi.saveConsent({ analytics: choice.analytics, replay: choice.replay, source: choice.source })
      .catch(() => { /* kept locally; saved on the next sign-in */ })
  })
}
