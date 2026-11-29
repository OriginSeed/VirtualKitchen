/**
 * AI model registry & credits API
 * Self-service view of the current user's AI credit balance/history and model
 * choices, and the read-only AI model registry.
 */

import { apiGet, apiPut } from './client'
import { API } from './endpoints'

export type ModelTier = 'PAID' | 'OPEN_SOURCE'
export type AiCapability = 'TEXT_TO_TEXT' | 'TEXT_TO_IMAGE' | 'TEXT_TO_SPEECH'

export interface ModelDefinition {
  key: string
  capability: AiCapability
  tier: ModelTier
  providerModelId: string
  creditCost: number
  enabled: boolean
  displayName: string
  userSelectable: boolean
  /** What runs when the user hasn't chosen a model. */
  defaultModel: boolean
}

/** The quality a user picks per capability; admins decide which models serve each level and its price. */
export type QualityLevel = 'LOW' | 'MEDIUM' | 'HIGH'

export const QUALITY_LEVELS: QualityLevel[] = ['LOW', 'MEDIUM', 'HIGH']

/** One level of one capability as users see it: its price and what one charge covers. Never names a model. */
export interface QualityLevelView {
  level: QualityLevel
  creditCost: number
  /** What one charge covers: "request", "image", or e.g. "5 steps" for narration. */
  chargeUnit: string
  /** False while every model of the level is disabled (requests then use a lower level). */
  available: boolean
}

export interface CapabilityQualityTiers {
  capability: AiCapability
  defaultLevel: QualityLevel
  levels: QualityLevelView[]
}

export interface QualityTiersView {
  capabilities: CapabilityQualityTiers[]
  speechStepsPerCharge: number
}

/** The user's own AI choices: a quality level per capability, charged at the level's price. */
export interface AiPreferences {
  /** Admins only: their pinned model per capability (null = none). Always null for other users. */
  modelKeys: Partial<Record<AiCapability, string | null>>
  /** Admins only: the model each capability's requests run on right now. Null for other users. */
  effective: Partial<Record<AiCapability, string | null>>
  /** A saved model choice is no longer offered (only before quality levels existed). */
  staleChoice: boolean
  /** The user's saved level per capability; null means the default level. */
  qualityLevels: Partial<Record<AiCapability, QualityLevel | null>>
  /** The level each capability's requests are charged at now (null when an admin pinned a model). */
  effectiveLevels: Partial<Record<AiCapability, QualityLevel | null>>
  /** The user is an admin and may pin specific models next to the levels. */
  canPinModels: boolean
}

export interface UserAiCredit {
  userId: number
  /** Spendable credits. Credits never expire; negative only while a refunded purchase is being paid off. */
  availableBalance: number
  /** Credits held by requests still running. */
  reservedBalance: number
  /** Total credits ever bought. */
  lifetimePurchasedCredits: number
}

/** At or below this balance the credits read as running low (AI then starts dropping to lower quality levels). */
export const LOW_CREDIT_THRESHOLD = 10

export type CreditTransactionType =
  | 'RESERVE'
  | 'CONSUME'
  | 'RELEASE'
  | 'MONTHLY_GRANT'
  | 'ADMIN_ADJUSTMENT'
  | 'SIGNUP_GRANT'
  | 'PURCHASE'
  | 'PURCHASE_REVERSAL'
  | 'DISPUTE_REINSTATE'

export interface AiCreditTransaction {
  id: string
  requestId?: string
  type: CreditTransactionType
  amount: number
  balanceAfter: number
  capability?: AiCapability
  modelKey?: string
  tier?: ModelTier
  qualityLevel?: QualityLevel
  createdAt: string
}

export const AiApi = {
  async getModels(capability?: AiCapability): Promise<ModelDefinition[]> {
    return apiGet<ModelDefinition[]>(API.ai.models, { params: capability ? { capability } : undefined })
  },

  /** Models the user may choose for `capability` (enabled and offered to users by the admin). */
  async getSelectableModels(capability: AiCapability): Promise<ModelDefinition[]> {
    return apiGet<ModelDefinition[]>(API.ai.selectableModels, { params: { capability } })
  },

  async getMyPreferences(): Promise<AiPreferences> {
    return apiGet<AiPreferences>(API.ai.myPreferences)
  },

  /** The quality levels users choose from, with each level's price. */
  async getQualityTiers(): Promise<QualityTiersView> {
    return apiGet<QualityTiersView>(API.ai.qualityTiers)
  },

  /** A null level clears the choice (back to the default level). */
  async saveMyQualityLevels(qualityLevels: Partial<Record<AiCapability, QualityLevel | null>>): Promise<AiPreferences> {
    return apiPut<AiPreferences>(API.ai.myPreferences, { qualityLevels })
  },

  /** Admins only: pins a specific model per capability; a null key removes the pin (back to the level). */
  async saveMyPreferences(modelKeys: Partial<Record<AiCapability, string | null>>): Promise<AiPreferences> {
    return apiPut<AiPreferences>(API.ai.myPreferences, { modelKeys })
  },

  async getMyCredits(): Promise<UserAiCredit> {
    return apiGet<UserAiCredit>(API.ai.myCredits)
  },

  async getMyCreditHistory(): Promise<AiCreditTransaction[]> {
    return apiGet<AiCreditTransaction[]>(API.ai.myCreditHistory)
  },
}
