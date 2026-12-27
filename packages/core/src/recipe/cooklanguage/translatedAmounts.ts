/** Amounts, heat and times in Cook mode's language. The numbers always come from the recipe, never from the AI. */
import type { CookTexts } from '../../types/cookTranslation.ts'
import { formatFraction, formatNumber } from '../../format/number.ts'
import type { TranslatedCookWords } from './cookWords.ts'

/** Measured on a scale or in a jug, so read as decimals: "1.5 kg", not "1½ kg". */
const DECIMAL_UNITS = new Set(['mg', 'g', 'kg', 'ml', 'l', 'cm'])
const WITHOUT_NUMBER = new Set(['to-taste', 'as-needed'])
const CUSTOM = 'custom'

/** The translated name of an ingredient or of a unit, cut or note the cook wrote; the English one when there is none. */
export const translatedName = (texts: CookTexts, english: string): string => {
  const name = english.replace(/\s+/g, ' ').trim()
  return texts[`name:${name.toLowerCase()}`]?.name ?? name
}

export const translatedAmount = (
  words: TranslatedCookWords, texts: CookTexts, quantity: number | null, unit: string, customUnit = '',
): string => {
  if (WITHOUT_NUMBER.has(unit)) return words.units[unit]
  if (quantity == null) return ''
  // Less than the smallest spoon holds, as in English.
  if (unit === 'tsp' && quantity > 0 && quantity < 0.1) return `1 ${words.units.pinch}`
  const count = DECIMAL_UNITS.has(unit) ? formatNumber(quantity) : formatFraction(quantity)
  const unitName = unit === CUSTOM ? translatedName(texts, customUnit) : words.units[unit] ?? ''
  return unitName ? `${count} ${unitName}` : count
}

export const translatedCut = (words: TranslatedCookWords, texts: CookTexts, styleId: string, customStyle = ''): string =>
  (styleId === CUSTOM ? translatedName(texts, customStyle) : words.cuts[styleId] ?? '')

export type StepAmounts = {
  ingredients: readonly {
    name: string
    quantity: number | null
    unit: string
    customUnit?: string
    styleId?: string
    customStyle?: string
    notes?: string
  }[]
  /** Results of earlier steps it uses, already translated ("marinated chicken"), with the step that makes them. */
  products: readonly { name: string; stepNumber?: number }[]
  heatId: string
  customHeat: string
  /** "180°C", or ''. */
  temperature: string
  duration: { value: string; unit: string }
  interval: { value: string; unit: string }
}

/** What a step takes, one entry each: "ఉల్లిపాయ 2 (సన్నగా తరిగినవి)", "మధ్యస్థ మంట", "8 నిమి.". */
export const stepAmountTexts = (words: TranslatedCookWords, texts: CookTexts, step: StepAmounts): string[] => {
  const time = ({ value, unit }: { value: string; unit: string }) => (value && words.time[unit] ? `${value} ${words.time[unit]}` : '')
  const interval = time(step.interval)
  return [
    ...step.products.map(({ name, stepNumber }) => (stepNumber ? `${name} (${words.step(stepNumber)})` : name)),
    ...step.ingredients.map((entry) => {
      const extra = [
        translatedCut(words, texts, entry.styleId ?? '', entry.customStyle),
        entry.notes?.trim() ? translatedName(texts, entry.notes) : '',
      ].filter(Boolean).join(', ')
      return [
        translatedName(texts, entry.name),
        translatedAmount(words, texts, entry.quantity, entry.unit, entry.customUnit),
        extra && `(${extra})`,
      ].filter(Boolean).join(' ')
    }),
    step.heatId === CUSTOM ? translatedName(texts, step.customHeat) : words.heat[step.heatId] ?? '',
    step.temperature,
    time(step.duration),
    interval && words.every(interval),
  ].filter(Boolean)
}
