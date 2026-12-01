/**
 * Scaling a recipe's ingredient amounts for more or fewer servings (cook mode's ingredient checklist). Pure, so
 * it is unit-tested. Amounts that aren't numbers ("to taste") stay as they are.
 */
/** The part of an ingredient line (recipeView's RecipeIngredientLine) that scaling reads. */
type ScalableLine = {
  amount: string
  quantity?: number | null
  unit?: string
  customUnit?: string
}

/** The multipliers the checklist offers. */
export const SCALE_FACTORS = [0.5, 1, 2, 3] as const

/** 2 decimals at most, without trailing zeros: 1.5, 0.33, 4. */
export const roundQuantity = (value: number): number => Math.round(value * 100) / 100

type FormatQuantity<Unit extends string> = (quantity: number, unit: Unit, customUnit: string) => string

/**
 * The line's amount for `factor` times the recipe ("200 g" × 2 → "400 g"). `format` is the app's quantity
 * formatter (formatQuantityWithUnit), passed in so this stays free of the catalog data.
 */
export const scaledAmount = <Unit extends string>(
  line: ScalableLine & { unit?: Unit },
  factor: number,
  format: FormatQuantity<Unit>,
): string => {
  if (factor === 1 || line.quantity == null || line.unit === undefined) return line.amount
  return format(roundQuantity(line.quantity * factor), line.unit, line.customUnit ?? '')
}

/** "4 servings" for the scaled recipe when the recipe says how many it serves, else "½×" / "2×". */
export const scaleLabel = (factor: number, baseServings?: number | null): string => {
  if (baseServings != null && baseServings > 0) {
    const servings = roundQuantity(baseServings * factor)
    return `${servings} ${servings === 1 ? 'serving' : 'servings'}`
  }
  return factor === 0.5 ? '½×' : `${factor}×`
}
