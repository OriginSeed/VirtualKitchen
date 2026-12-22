/**
 * The Recipe Tool's two views, each its own route (`/kitchen/recipes/:recipeId/tool/:view`):
 * the Recipe Editor (build the process graph) and the Recipe Process (read and cook the recipe).
 */
const RECIPE_TOOL_VIEWS = ['editor', 'process'] as const

export type RecipeToolView = (typeof RECIPE_TOOL_VIEWS)[number]

export const isRecipeToolView = (value: unknown): value is RecipeToolView =>
  typeof value === 'string' && (RECIPE_TOOL_VIEWS as readonly string[]).includes(value)

export const recipeToolPath = (recipeId: number, view?: RecipeToolView) =>
  view ? `/kitchen/recipes/${recipeId}/tool/${view}` : `/kitchen/recipes/${recipeId}/tool`

/**
 * The view where the owner works on a recipe's steps, and so where AI changes are reviewed: the editor, or on phones
 * (which have no editor) the Recipe Process.
 */
export const recipeWorkView = (editorUnsupported: boolean): RecipeToolView => (editorUnsupported ? 'process' : 'editor')

/** The link to share a (public) recipe: its Recipe Process. Signed-out visitors sign in first and land on it. */
export const recipeShareUrl = (recipeId: number, origin: string = globalThis.location?.origin ?? '') =>
  `${origin}${recipeToolPath(recipeId, 'process')}`
