/**
 * Recipe assistant chat and the user's diet & health profile.
 * The assistant has one general thread (scope GLOBAL, over every recipe the user can open) and one thread per recipe
 * version (scope RECIPE). Sending a message runs one AI call and returns the reply.
 */

import { apiDelete, apiGet, apiPost, apiPut } from './client'
import { API } from './endpoints'

export type AssistantScope = 'GLOBAL' | 'RECIPE'

export type SuggestionKind = 'REDUCE' | 'REPLACE' | 'REMOVE' | 'ADD' | 'METHOD' | 'PORTION' | 'OTHER'

/** One improvement the assistant proposes for a recipe; the user picks some and applies them. */
export interface AssistantSuggestion {
  id: string
  title: string
  kind: SuggestionKind
  rationale: string | null
  impact: string | null
}

/** A recipe the general assistant talks about; always one the user can open. */
export interface AssistantRecipeRef {
  recipeId: number
  name: string
  mine: boolean
  reason: string | null
}

export interface AssistantApplied {
  suggestionIds: string[]
  versionId: number | null
  versionNumber: number | null
  at: string
}

export interface AssistantMessage {
  id: string
  role: 'USER' | 'ASSISTANT'
  text: string
  /** USER: the focus chips sent with the message. */
  context: string[]
  suggestions: AssistantSuggestion[]
  recipeRefs: AssistantRecipeRef[]
  followUps: string[]
  applied: AssistantApplied | null
  createdAt: string
}

export interface AssistantThread {
  scope: AssistantScope
  recipeId: number | null
  messages: AssistantMessage[]
  updatedAt: string | null
}

export interface AssistantExchange {
  userMessage: AssistantMessage
  reply: AssistantMessage
}

export interface SendAssistantMessage {
  scope: AssistantScope
  recipeId?: number | null
  text: string
  focus?: string[]
  clientMessageId: string
  /** e.g. `{ TEXT_TO_TEXT: 'HIGH' }`; empty uses the account setting. */
  modelKeys?: Record<string, string>
}

export interface HealthProfile {
  dietPattern: string | null
  allergies: string[]
  conditions: string[]
  goals: string[]
  dailyCalorieTarget: number | null
  notes: string | null
  useInAi: boolean
  updatedAt: string | null
  /** The diets the server accepts. */
  dietPatterns: string[]
}

export type HealthProfileUpdate = Omit<HealthProfile, 'updatedAt' | 'dietPatterns'>

const threadParams = (scope: AssistantScope, recipeId?: number | null): Record<string, string | number> =>
  (scope === 'RECIPE' && recipeId != null ? { scope, recipeId } : { scope })

export const AssistantApi = {
  async getThread(scope: AssistantScope, recipeId?: number | null): Promise<AssistantThread> {
    return apiGet<AssistantThread>(API.assistant.threads, { params: threadParams(scope, recipeId) })
  },

  /** "New chat": forgets the thread. */
  async clearThread(scope: AssistantScope, recipeId?: number | null): Promise<void> {
    await apiDelete<void>(API.assistant.threads, { params: threadParams(scope, recipeId) })
  },

  async send(message: SendAssistantMessage): Promise<AssistantExchange> {
    return apiPost<AssistantExchange>(API.assistant.messages, message, { uiAction: 'assistant.send' })
  },

  /** Records which of a reply's suggestions were applied, and to which recipe version. */
  async markApplied(recipeId: number, messageId: string, suggestionIds: string[], versionId?: number | null): Promise<AssistantMessage> {
    return apiPut<AssistantMessage>(API.assistant.applied(messageId), { recipeId, suggestionIds, versionId: versionId ?? null })
  },
}

export const HealthProfileApi = {
  async get(): Promise<HealthProfile> {
    return apiGet<HealthProfile>(API.healthProfile.mine)
  },

  async save(profile: HealthProfileUpdate): Promise<HealthProfile> {
    return apiPut<HealthProfile>(API.healthProfile.mine, profile, { uiAction: 'settings.healthProfile.save' })
  },
}
