/**
 * Share API
 * Public share links to recipes, and the read-only recipe a link opens (no sign-in needed).
 */

import { apiGet, apiPost } from './client'
import { API } from './endpoints'

/** A recipe's public share link. `shareUrl` is the one to post: it shows a rich preview on social networks. */
export interface ShareLink {
  token: string
  shareUrl: string
  /** The app's public recipe page the share URL leads to. */
  appUrl: string
}

export interface PublicRecipeIngredient {
  name: string
  amount?: string | null
  preparation?: string | null
}

export interface PublicRecipeStep {
  number: number
  action: string
  instruction: string
  ingredients: string[]
  duration?: string | null
  imageUrl?: string | null
}

export interface PublicRecipeNutrition {
  calories?: number | null
  proteinGrams?: number | null
  carbohydratesGrams?: number | null
  fatGrams?: number | null
  fiberGrams?: number | null
  sodiumMilligrams?: number | null
  servings?: number | null
}

/** The read-only view of a shared public recipe. */
export interface PublicRecipe {
  token: string
  shareUrl: string
  name: string
  description?: string | null
  imageUrl?: string | null
  /** The author's first name. */
  authorName?: string | null
  ingredients: PublicRecipeIngredient[]
  preparation: PublicRecipeStep[]
  steps: PublicRecipeStep[]
  nutrition?: PublicRecipeNutrition | null
}

export const ShareApi = {
  /** The recipe's share link, created on first use. Only public recipes can be shared (409 otherwise). */
  async getShareLink(recipeId: number): Promise<ShareLink> {
    return apiPost<ShareLink>(API.recipes.shareLink(recipeId))
  },

  /** The public recipe a share token opens; 404 once the link is revoked or the recipe made private. */
  async getPublicRecipe(token: string, signal?: AbortSignal): Promise<PublicRecipe> {
    return apiGet<PublicRecipe>(API.publicRecipes.byToken(token), { signal })
  },
}
