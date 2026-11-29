import { apiDelete, apiGet, apiPost, apiPut } from './client'
import { API } from './endpoints'

export type ServerConsent = {
  /** False when the user hasn't chosen for the current policy version: ask again. */
  decided: boolean
  analytics: boolean
  replay: boolean
  policyVersion: string | null
  currentPolicyVersion: string
  source: string | null
  updatedAt: string | null
}

export type ConsentUpdate = { analytics: boolean; replay: boolean; source: 'banner' | 'settings' | 'gpc' }

export type WebEvent = {
  name: string
  props?: Record<string, string | number | boolean>
  sessionId: string
  ts: string
}

export const PrivacyApi = {
  async getConsent(): Promise<ServerConsent> {
    return apiGet<ServerConsent>(API.privacy.consent)
  },

  async saveConsent(update: ConsentUpdate): Promise<ServerConsent> {
    return apiPut<ServerConsent>(API.privacy.consent, update)
  },

  /** Everything we hold about the user's product usage, as JSON. */
  async exportMyData(): Promise<unknown> {
    return apiGet<unknown>(API.privacy.myAnalytics, { timeout: 60_000 })
  },

  async deleteMyData(): Promise<{ removed: number }> {
    return apiDelete<{ removed: number }>(API.privacy.myAnalytics, { uiAction: 'settings.privacy.delete' })
  },

  /** Product events from the browser. `keepalive` lets the last batch go out while the tab closes. */
  async sendEvents(events: WebEvent[], keepalive = false): Promise<unknown> {
    return apiPost<unknown>(API.privacy.events, { events }, { keepalive })
  },
}
