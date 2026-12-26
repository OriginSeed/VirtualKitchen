/**
 * What the Kitchen home shows, worked out from the lists the API returns. Pure (no React, no
 * fetching) so it is unit-tested.
 */
import { compareByTime, recipeUpdatedTime } from '../../recipes/recipeListing.ts'

/**
 * The `limit` most recently updated recipes (last change, else creation; recipes saved before dates were recorded
 * come after every dated one, highest id first).
 */
export const recentRecipes = <T extends { id: number; createdAt?: string | null; updatedAt?: string | null }>(
  recipes: T[],
  limit = 4,
): T[] =>
  recipes
    .map((recipe) => ({ recipe, id: recipe.id, time: recipeUpdatedTime(recipe) }))
    .sort((a, b) => compareByTime(b, a))
    .slice(0, limit)
    .map((entry) => entry.recipe)

/** "Good morning" etc. for the welcome line, from the local hour. */
export const greetingFor = (hour: number): string => {
  if (hour < 5) return 'Welcome back'
  if (hour < 12) return 'Good morning'
  if (hour < 18) return 'Good afternoon'
  return 'Good evening'
}

export const firstName = (name: string | null | undefined): string => name?.trim().split(/\s+/)[0] ?? ''
