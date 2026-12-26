/**
 * Cooking a recipe for more or fewer servings: the choices in cook mode's ingredient checklist (ingredientAmounts.ts
 * scales the amounts). Pure, so it is unit-tested.
 */
import { formatNumber } from '../../format/number.ts'

/** The multipliers the checklist offers. */
export const SCALE_FACTORS = [0.5, 1, 2, 3] as const

/** "4 servings" for the scaled recipe when the recipe says how many it serves, else "½×" / "2×". */
export const scaleLabel = (factor: number, baseServings?: number | null): string => {
  if (baseServings != null && baseServings > 0) {
    const servings = baseServings * factor
    return `${formatNumber(servings)} ${servings === 1 ? 'serving' : 'servings'}`
  }
  return factor === 0.5 ? '½×' : `${factor}×`
}
