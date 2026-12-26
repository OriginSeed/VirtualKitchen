/** Which recipes the Recipes page lists, and searching and sorting them. Pure, so it is unit-tested. */

/** The page's tabs: everything, the user's own, or other people's public ones. */
export type RecipesShown = 'all' | 'mine' | 'discover'

export const recipesShownOf = (value: string | null | undefined): RecipesShown =>
  value === 'mine' || value === 'discover' ? value : 'all'

export type RecipeSort = 'updated' | 'newest' | 'oldest' | 'name'

export const RECIPE_SORT_OPTIONS: Array<{ value: RecipeSort; label: string }> = [
  { value: 'newest', label: 'Newest first' },
  { value: 'oldest', label: 'Oldest first' },
  { value: 'updated', label: 'Recently updated' },
  { value: 'name', label: 'Name (A–Z)' },
]

export const isRecipeSort = (value: string | null | undefined): value is RecipeSort =>
  value === 'updated' || value === 'newest' || value === 'oldest' || value === 'name'

type Listable = {
  id: number
  name: string
  description?: string | null
  createdAt?: string | null
  updatedAt?: string | null
}

const time = (value: string | null | undefined) => {
  const parsed = value ? Date.parse(value) : Number.NaN
  return Number.isFinite(parsed) ? parsed : null
}

/** When the recipe was last changed: its update time, else its creation time (null when it has neither). */
export const recipeUpdatedTime = (recipe: { createdAt?: string | null; updatedAt?: string | null }) =>
  time(recipe.updatedAt) ?? time(recipe.createdAt)

/**
 * Orders two recipes oldest first by `when`. Recipes saved before the backend recorded dates have none; they were
 * all created before any dated recipe, so they come first, ordered by id (ids are assigned in creation order).
 */
export const compareByTime = (
  a: { id: number; time: number | null },
  b: { id: number; time: number | null },
): number => {
  if (a.time == null || b.time == null) {
    if (a.time == null && b.time == null) return a.id - b.id
    return a.time == null ? -1 : 1
  }
  return a.time - b.time || a.id - b.id
}

/**
 * The recipes of one tab. In "all", a public recipe the user already has a copy of is left out: their copy is there,
 * and two cards of one dish look like a mistake.
 */
export const recipesOf = <T extends { id: number; copiedFromRecipeId?: number | null }>(
  shown: RecipesShown,
  mine: T[],
  publicRecipes: T[],
): T[] => {
  if (shown === 'mine') return mine
  if (shown === 'discover') return publicRecipes
  const copied = new Set(mine.map((recipe) => recipe.copiedFromRecipeId))
  return [...mine, ...publicRecipes.filter((recipe) => !copied.has(recipe.id))]
}

/** The words of a search: punctuation is not part of them, so "dal (spicy)" finds what "dal spicy" does. */
const wordsOf = (text: string): string[] => text.toLowerCase().match(/[\p{L}\p{M}\p{N}]+/gu) ?? []

/** Recipes whose name or description contains every word of `query` (case-insensitive). */
export const searchRecipes = <T extends Listable>(recipes: T[], query: string): T[] => {
  const words = wordsOf(query)
  if (words.length === 0) return recipes
  return recipes.filter((recipe) => {
    const haystack = `${recipe.name} ${recipe.description ?? ''}`.toLowerCase()
    return words.every((word) => haystack.includes(word))
  })
}

/**
 * A sorted copy. 'newest'/'oldest' sort by creation date, 'updated' by last change (most recent first); undated
 * recipes count as older than every dated one and are ordered by id between themselves.
 */
export const sortRecipes = <T extends Listable>(recipes: T[], sort: RecipeSort): T[] => {
  const indexed = recipes.map((recipe, index) => ({
    recipe,
    index,
    id: recipe.id,
    time: sort === 'updated' ? recipeUpdatedTime(recipe) : time(recipe.createdAt),
  }))
  indexed.sort((a, b) => {
    if (sort === 'name') {
      return a.recipe.name.localeCompare(b.recipe.name, undefined, { sensitivity: 'base' }) || a.index - b.index
    }
    return sort === 'oldest' ? compareByTime(a, b) : compareByTime(b, a)
  })
  return indexed.map((entry) => entry.recipe)
}

/** Recipes matching a search in the chosen order, those with the words in their name before the others. */
export const findRecipes = <T extends Listable>(recipes: T[], query: string, sort: RecipeSort): T[] => {
  const found = sortRecipes(searchRecipes(recipes, query), sort)
  const words = wordsOf(query)
  if (words.length === 0) return found
  const inName = (recipe: T) => words.every((word) => recipe.name.toLowerCase().includes(word))
  return [...found.filter(inName), ...found.filter((recipe) => !inName(recipe))]
}
