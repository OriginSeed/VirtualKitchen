/**
 * How much of an ingredient the whole recipe takes: the amounts its steps use, added up per unit, and as text for any
 * number of servings ("0.25 tsp + to taste"). Pure, so it is unit-tested.
 */

export type IngredientAmount = {
  /** Null for a unit that takes no number ("to taste"). */
  quantity: number | null
  unit: string
  /** The unit's own name when `unit` is the catalog's "custom" entry ("knob"). */
  customUnit: string
}

/** `amounts` with one more: added to the amount in the same unit, else listed after the others. */
export const addAmount = (amounts: readonly IngredientAmount[], added: IngredientAmount): IngredientAmount[] => {
  const isSameUnit = ({ unit, customUnit }: IngredientAmount) => unit === added.unit && customUnit === added.customUnit
  if (!amounts.some(isSameUnit)) return [...amounts, added]
  if (added.quantity == null) return [...amounts]
  const extra = added.quantity
  return amounts.map((amount) => (isSameUnit(amount) ? { ...amount, quantity: (amount.quantity ?? 0) + extra } : amount))
}

/**
 * The amounts for `factor` times the recipe: "400 g", "0.5 tsp + to taste", or '' when there are none. `format` is the
 * app's quantity formatter (formatQuantityWithUnit), passed in so this stays free of the catalog data.
 */
export const amountsText = (
  amounts: readonly IngredientAmount[],
  factor: number,
  format: (quantity: number | null, unit: string, customUnit: string) => string,
): string => amounts
  .map(({ quantity, unit, customUnit }) => format(quantity == null ? null : quantity * factor, unit, customUnit))
  .filter(Boolean)
  .join(' + ')
