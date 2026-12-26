/**
 * The AI chats, AI recipe search and the user's diet & health profile.
 * There is one thread per recipe version (scope RECIPE) and one for writing a new recipe (scope CREATE). Sending a
 * message runs one AI call and returns the reply.
 */

import { apiDelete, apiGet, apiPost, apiPut } from './client'
import { LONG_TIMEOUT_MS } from './config'
import { API } from './endpoints'

/** RECIPE: one recipe version; CREATE: writing a new recipe. */
export type AssistantScope = 'RECIPE' | 'CREATE'

export type RecipeIdeaSource = 'EXISTING' | 'CLASSIC' | 'NEW'

/** A recipe idea from the recipe creator. EXISTING ideas link a recipe the user can open. */
export interface RecipeIdea {
  id: string
  title: string
  summary: string | null
  whyItFits: string | null
  source: RecipeIdeaSource
  recipeId: number | null
  recipeName: string | null
}

export interface DraftIngredient {
  name: string
  quantity: string | null
  unit: string | null
  note: string | null
}

/** The whole recipe as the creator chat has worked it out so far. */
export interface RecipeDraft {
  title: string
  description: string | null
  servings: number | null
  totalMinutes: number | null
  ingredients: DraftIngredient[]
  steps: string[]
  tips: string[]
}

/** The options picked in the recipe creator, sent with every creator message. All optional. */
export interface CreatorPreferences {
  mealType?: string | null
  mood?: string | null
  style?: string | null
  maxMinutes?: number | null
  servings?: number | null
  skill?: string | null
  diet?: string[]
  haveIngredients?: string[]
}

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

/** Stands for a message's whole recipe (`draft`) in `AssistantApplied.suggestionIds`. */
export const APPLIED_DRAFT_ID = 'draft'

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
  /** ASSISTANT: recipe ideas; in a recipe's thread, other ways to make it (or another dish, see differentDish). */
  ideas?: RecipeIdea[]
  /** ASSISTANT, creator and recipe threads: the whole recipe after this reply, or null. */
  draft?: RecipeDraft | null
  /** ASSISTANT, recipe threads: the reply is about another dish, so it can only become a new recipe. */
  differentDish?: boolean
  /** ASSISTANT: the message was not about food or cooking, and the reply declined it. */
  offTopic?: boolean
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
  /** CREATE only: which of the user's new recipes this chat is about. */
  conversationId?: string
  text: string
  focus?: string[]
  /** CREATE only. */
  preferences?: CreatorPreferences
  /** Sent again with the same id, because the answer never arrived, a message isn't asked (or paid for) twice. */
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

/** Which chat: the one about a recipe, or (CREATE) the one about a new recipe being written. */
export type AssistantThreadKey = { scope: AssistantScope; recipeId?: number | null; conversationId?: string }

const threadParams = ({ scope, recipeId, conversationId }: AssistantThreadKey): Record<string, string | number> => ({
  scope,
  ...(scope === 'RECIPE' && recipeId != null ? { recipeId } : {}),
  ...(scope === 'CREATE' && conversationId ? { conversationId } : {}),
})

export const AssistantApi = {
  async getThread(key: AssistantThreadKey): Promise<AssistantThread> {
    return apiGet<AssistantThread>(API.assistant.threads, { params: threadParams(key) })
  },

  /** "New chat": forgets the thread. */
  async clearThread(key: AssistantThreadKey): Promise<void> {
    await apiDelete<void>(API.assistant.threads, { params: threadParams(key) })
  },

  async send(message: SendAssistantMessage): Promise<AssistantExchange> {
    return apiPost<AssistantExchange>(API.assistant.messages, message, { uiAction: 'assistant.send', timeout: LONG_TIMEOUT_MS })
  },

  /** Records which of a reply's suggestions were applied, and to which recipe version. */
  async markApplied(recipeId: number, messageId: string, suggestionIds: string[], versionId?: number | null): Promise<AssistantMessage> {
    return apiPut<AssistantMessage>(API.assistant.applied(messageId), { recipeId, suggestionIds, versionId: versionId ?? null })
  },
}

/** A recipe the AI search picked, and why. */
export interface RecipeSearchMatch {
  recipeId: number
  name: string
  mine: boolean
  reason: string | null
}

export interface RecipeSearchResult {
  /** One sentence about what was found, or what would fit when nothing does. */
  summary: string | null
  /** Best first, up to 15. */
  matches: RecipeSearchMatch[]
}

export const RecipeSearchApi = {
  /** Finds recipes for a question in the user's own words, over their own and the public ones. One AI call. */
  async ask(question: string, requestId: string): Promise<RecipeSearchResult> {
    return apiPost<RecipeSearchResult>(API.assistant.recipeSearch, { question, requestId },
      { uiAction: 'recipes.aiSearch', timeout: LONG_TIMEOUT_MS })
  },
}

export const HealthProfileApi = {
  async get(): Promise<HealthProfile> {
    return apiGet<HealthProfile>(API.healthProfile.mine)
  },

  /** Saves only the `changed` fields, so what another device changed meanwhile stays. */
  async save(profile: HealthProfileUpdate, changed: (keyof HealthProfileUpdate)[]): Promise<HealthProfile> {
    return apiPut<HealthProfile>(API.healthProfile.mine, { ...profile, changed }, { uiAction: 'settings.healthProfile.save' })
  },
}
