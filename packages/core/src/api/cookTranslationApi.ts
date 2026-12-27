/** Cook mode in Telugu or Hindi. Reading never makes anything; `make` waits for the words, for the recipe's owner only;
 * their voice is then made in the background. */
import { apiGet, apiPost } from './client'
import { LONG_TIMEOUT_MS } from './config'
import { API } from './endpoints'
import type { CookTranslation } from '../types/cookTranslation'
import type { StepNarration } from '../types/narration'

export const CookTranslationApi = {
  async get(recipeId: number, language: string): Promise<CookTranslation> {
    return apiGet<CookTranslation>(API.cookTranslation(recipeId, language))
  },

  /** The voice of every step that has one, by recipe-wide step id. */
  async voice(recipeId: number, language: string): Promise<StepNarration[]> {
    return apiGet<StepNarration[]>(API.cookTranslationVoice(recipeId, language))
  },

  async make(recipeId: number, language: string): Promise<CookTranslation> {
    return apiPost<CookTranslation>(API.cookTranslation(recipeId, language), {}, { uiAction: 'cook.translate', timeout: LONG_TIMEOUT_MS })
  },
}
