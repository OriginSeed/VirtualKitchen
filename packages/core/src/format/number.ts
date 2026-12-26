/** Two decimals at most, but a tiny amount keeps its first digit instead of becoming 0: 1.5, 0.33, 0.004. */
const roundAmount = (value: number): number =>
  Math.abs(value) < 0.01 ? Number(value.toPrecision(1)) : Math.round(value * 100) / 100

/** Rounded for display, no trailing zeros: 1.5, 250, 0.33. `missing` when there is no finite value. */
export const formatNumber = (value: number | null | undefined, missing = '—'): string => {
  if (value == null || !Number.isFinite(value)) return missing
  return String(roundAmount(value))
}

const FRACTIONS: readonly (readonly [number, string])[] = [
  [1 / 8, '⅛'], [1 / 6, '⅙'], [1 / 4, '¼'], [1 / 3, '⅓'], [3 / 8, '⅜'], [1 / 2, '½'],
  [5 / 8, '⅝'], [2 / 3, '⅔'], [3 / 4, '¾'], [5 / 6, '⅚'], [7 / 8, '⅞'],
]

/** Fractions are often stored rounded (0.33), and three times the recipe triples what that leaves out. */
const ROUNDING = 0.016

/** A number the way recipes write it: 0.5 → "½", 1.25 → "1¼", 0.33 → "⅓". One that is no such fraction as formatNumber. */
export const formatFraction = (value: number): string => {
  const whole = Math.floor(value + ROUNDING)
  const rest = value - whole
  if (whole > 0 && rest <= ROUNDING) return String(whole)
  const fraction = FRACTIONS.find(([size]) => Math.abs(rest - size) <= ROUNDING)
  return fraction ? `${whole || ''}${fraction[1]}` : formatNumber(value)
}

/** "1 recipe", "3 recipes". */
export const plural = (count: number, noun: string, many = `${noun}s`): string => `${count} ${count === 1 ? noun : many}`
