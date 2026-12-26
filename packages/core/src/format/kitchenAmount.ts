/** Amounts as recipes write them: "1½ cups", "8 leaves", "250 g". Pure and catalog-free, so it is unit-tested. */
import { formatFraction, formatNumber } from './number.ts'
import { pluralOf } from './words.ts'

/** A unit as the catalog names it: "Cup" / "cup", "Tablespoon (tbsp)" / "tbsp". */
export type AmountUnit = { id: string; label: string; shortLabel: string }

/** Measured on a scale or in a jug, so read as decimals: "1.5 kg", not "1½ kg". */
const DECIMAL_UNITS = new Set(['mg', 'g', 'kg', 'ml', 'l', 'cm'])

/** Whether the unit is shown as a word ("cups") rather than an abbreviation ("tbsp"). */
const isWord = ({ label, shortLabel }: AmountUnit) =>
  label.split(/ [(/]/)[0].toLowerCase() === shortLabel.toLowerCase() && /[a-z]{3}$/.test(shortLabel)

/** The amount with its unit; without a unit it is a plain count ("2", "½"). */
export const formatKitchenAmount = (quantity: number, unit: AmountUnit | null): string => {
  if (!unit?.shortLabel) return formatFraction(quantity)
  if (DECIMAL_UNITS.has(unit.id)) return `${formatNumber(quantity)} ${unit.shortLabel}`
  // Less than the smallest spoon holds (half a recipe with ⅛ tsp pepper).
  if (unit.id === 'tsp' && quantity > 0 && quantity < 0.1) return '1 pinch'
  const count = formatFraction(quantity)
  return `${count} ${quantity > 1 && count !== '1' && isWord(unit) ? pluralOf(unit.shortLabel) : unit.shortLabel}`
}
