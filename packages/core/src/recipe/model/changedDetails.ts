export type RecipeDetails = { name: string; description?: string | null }

/**
 * Only what the user changed in the name/description form, compared with what the form opened with. Sending the rest
 * too would put it back to what this page knew, over a change made on another device meanwhile.
 */
export const changedDetails = (before: RecipeDetails, after: RecipeDetails): Partial<{ name: string; description: string }> => ({
  ...(after.name !== before.name ? { name: after.name } : {}),
  ...((after.description ?? '') !== (before.description ?? '') ? { description: after.description ?? '' } : {}),
})
