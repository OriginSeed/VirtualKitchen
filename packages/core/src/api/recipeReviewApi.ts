/**
 * Recipe review API
 * Readers' 1-5 star ratings and optional comments on a recipe. Every call answers with the recipe's updated summary.
 */

import { apiDelete, apiGet, apiPut } from './client'
import { API } from './endpoints'

/** Longest review comment (mirrors the backend's RecipeReviewDtos.COMMENT_MAX). */
export const REVIEW_COMMENT_MAX = 1000

export interface RecipeReview {
  id: string
  /** The author's short display name ("Priya S."). */
  authorName: string
  rating: number
  comment?: string | null
  /** Whether the signed-in user wrote it. */
  mine: boolean
  createdAt?: string
  updatedAt?: string
}

export interface RecipeReviewSummary {
  /** Average rating rounded to one decimal; 0 when there are no reviews. */
  average: number
  count: number
  /** The signed-in user's own review, if any. */
  mine: RecipeReview | null
  /** Whether the signed-in user may leave a review (signed in and not the owner). */
  canReview: boolean
  /** The newest reviews (up to 50). */
  reviews: RecipeReview[]
}

export const RecipeReviewApi = {
  async list(recipeId: number): Promise<RecipeReviewSummary> {
    return apiGet<RecipeReviewSummary>(API.recipeReviews.list(recipeId))
  },

  /** Create or replace the signed-in user's review. */
  async saveMine(recipeId: number, rating: number, comment: string | null): Promise<RecipeReviewSummary> {
    return apiPut<RecipeReviewSummary>(API.recipeReviews.mine(recipeId), { rating, comment })
  },

  async deleteMine(recipeId: number): Promise<RecipeReviewSummary> {
    return apiDelete<RecipeReviewSummary>(API.recipeReviews.mine(recipeId))
  },

  /** The recipe's owner removes someone's review. */
  async deleteReview(recipeId: number, reviewId: string): Promise<RecipeReviewSummary> {
    return apiDelete<RecipeReviewSummary>(API.recipeReviews.byId(recipeId, reviewId))
  },
}
