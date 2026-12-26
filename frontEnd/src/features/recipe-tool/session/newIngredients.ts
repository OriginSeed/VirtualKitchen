import { isIngredientCatalogLoaded, isIngredientId, refreshIngredientCatalog } from '../../../shared/catalog/ingredientCatalog'
import type { Process } from '../../../types/process'

type StoredStep = { step?: { actionOn?: { ingredients?: { ingredientId?: unknown }[] } } }

const usesUnknownIngredient = (processes: readonly Process[]) => processes.some((process) => process.nodes?.some((node) =>
  ((node.data as StoredStep | undefined)?.step?.actionOn?.ingredients ?? [])
    .some(({ ingredientId }) => ingredientId != null && ingredientId !== '' && !isIngredientId(String(ingredientId)))))

/**
 * The ingredient list is loaded once per visit. When a recipe uses one that was added since (by someone else, or in
 * another tab), the list is loaded again, so the step shows its name. If that fails the step still keeps the ingredient.
 */
export const loadNewIngredientsOf = async (processes: readonly Process[]): Promise<void> => {
  if (isIngredientCatalogLoaded() && usesUnknownIngredient(processes)) await refreshIngredientCatalog().catch(() => undefined)
}
