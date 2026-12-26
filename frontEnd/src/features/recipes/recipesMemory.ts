/**
 * What the Recipes page was showing (tab, words typed, AI picks), so coming back from a recipe finds it as it was: AI
 * picks were paid for and shouldn't need asking again. In memory only, for this tab.
 */
import type { RecipeSearchResult } from '../../api'
import type { RecipesShown, RecipeSort } from './recipeListing'

export const RECIPES_PATH = '/kitchen/recipes'

export type AiPicks = { question: string; result: RecipeSearchResult; shown: number }

export type RecipesView = { search: string; sort: RecipeSort; ai: AiPicks | null }

/** What another page can hand to the Recipes page along with the navigation. */
export type RecipesLocationState = {
  /** Words to search for. */
  search?: string
  /** A question to ask the AI straight away. */
  ask?: string
  /** Coming back from a recipe: show what was there. */
  restore?: boolean
}

type Remembered = RecipesView & { userId: number; historyKey: string; shown: RecipesShown }

let last: Remembered | null = null

export const rememberRecipes = (view: Remembered) => {
  last = view
}

/** The view to start with: the remembered one on the same history entry, or when asked to restore it. */
export const recallRecipes = (userId: number, historyKey: string, restore: boolean): RecipesView | null =>
  last && last.userId === userId && (restore || last.historyKey === historyKey) ? last : null

/** Where one tab of the Recipes page lives. */
export const recipesPath = (shown: RecipesShown) => (shown === 'all' ? RECIPES_PATH : `${RECIPES_PATH}?show=${shown}`)

/** Where "back" from a recipe goes: the list as it was. */
export const recipesReturn = (): { to: string; state: RecipesLocationState } =>
  ({ to: recipesPath(last?.shown ?? 'all'), state: { restore: true } })
