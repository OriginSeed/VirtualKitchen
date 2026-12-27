import { useState, type ReactNode } from 'react'
import { englishCookWords, type CookLanguageCode, type TranslatedCookWords } from '@vk/core/recipe/cooklanguage/cookWords'
import { translatedAmount, translatedCut, translatedName } from '@vk/core/recipe/cooklanguage/translatedAmounts'
import { formatNumber } from '@vk/core/format/number'
import { amountsText } from '@vk/core/recipe/view/ingredientAmounts'
import BottomSheet from '../../../shared/components/BottomSheet'
import { PREPARATION_STYLE_CATALOG } from '../../../shared/catalog/preparationStyleCatalog'
import { formatQuantityWithUnit } from '../../../shared/catalog/unitCatalog'
import type { CookTexts } from '@vk/core/types/cookTranslation'
import type { RecipeIngredientLine } from '../view/model/recipeView'
import { SCALE_FACTORS, scaleLabel } from '../view/model/servingsScale'
import './CookPrepSheet.css'

type CookPrepSheetProps = {
  ingredients: RecipeIngredientLine[]
  /** How many the recipe serves, when it says (scaling then reads "8 servings" rather than "2×"). */
  servings?: number | null
  preview: boolean
  /** The row that chooses Cook mode's language. */
  languageRow: ReactNode
  /** Another language that is ready to cook in. */
  translated?: { language: CookLanguageCode; words: TranslatedCookWords; texts: CookTexts } | null
  /** English will open although another language is chosen, as that one isn't ready. */
  opensInEnglish: boolean
  /** With how many times the recipe is cooked. */
  onStart: (factor: number) => void
  onClose: () => void
}

/** An ingredient line names its cuts in English ("Finely Chopped"); the translation knows them by id. */
const cutName = (style: string, words: TranslatedCookWords, texts: CookTexts) => {
  const known = PREPARATION_STYLE_CATALOG.find(({ label }) => label === style)
  return known ? translatedCut(words, texts, known.id) : translatedName(texts, style)
}

/**
 * Before cook mode: gather everything first. A checklist of the recipe's ingredients, with the amounts scaled
 * for more or fewer servings. "Start cooking" opens the step-by-step walkthrough, whose steps use the same amounts.
 */
export default function CookPrepSheet({ ingredients, servings, preview, languageRow, translated, opensInEnglish, onStart, onClose }: CookPrepSheetProps) {
  const [factor, setFactor] = useState<number>(1)
  const [checked, setChecked] = useState<Set<string>>(() => new Set())
  const toggle = (key: string) => setChecked((current) => {
    const next = new Set(current)
    if (next.has(key)) next.delete(key)
    else next.add(key)
    return next
  })
  const allChecked = checked.size === ingredients.length
  const words = translated?.words ?? englishCookWords
  const amountOf = (line: RecipeIngredientLine) => amountsText(line.amounts, factor, translated
    ? (quantity, unit, customUnit) => translatedAmount(translated.words, translated.texts, quantity, unit, customUnit)
    : formatQuantityWithUnit)
  /** "8 servings" in the chosen language; null for "2×", which reads the same everywhere. */
  const translatedScale = (option: number) => {
    if (!translated || !servings || servings <= 0) return null
    return words.gather.servings(formatNumber(servings * option), servings * option === 1)
  }
  const startText = preview ? words.gather.preview
    : opensInEnglish ? 'Cook in English'
      : allChecked ? words.gather.start : words.gather.startAnyway

  return (
    <BottomSheet
      title={words.gather.title}
      header={<strong lang={translated?.language}>{words.gather.title}</strong>}
      onClose={onClose}
      footer={(
        <button type="button" lang={translated?.language} className="vk-btn vk-btn-primary cook-prep-start" onClick={() => onStart(factor)}>
          {preview ? '👁' : '👩‍🍳'} {startText}
        </button>
      )}
    >
      {languageRow}
      {ingredients.length > 0 && (
        <div lang={translated?.language}>
          <div className="cook-prep-scale" role="group" aria-label={words.gather.scale}>
            {SCALE_FACTORS.map((option) => (
              <button
                key={option}
                type="button"
                className={`cook-prep-scale-btn${factor === option ? ' is-active' : ''}`}
                aria-pressed={factor === option}
                onClick={() => setFactor(option)}
              >
                {translatedScale(option) ?? scaleLabel(option, servings)}
              </button>
            ))}
          </div>
          {factor !== 1 && (
            <p className="cook-prep-note">{words.gather.scaledNote}</p>
          )}

          <p className="cook-prep-progress" aria-live="polite">
            {words.gather.ready(checked.size, ingredients.length)}
          </p>
          <ul className="cook-prep-list">
            {ingredients.map((line) => {
              const isChecked = checked.has(line.key)
              const amount = amountOf(line)
              const preparations = translated
                ? line.preparations.map((style) => cutName(style, translated.words, translated.texts)) : line.preparations
              return (
                <li key={line.key}>
                  <label className={`cook-prep-item${isChecked ? ' is-checked' : ''}`}>
                    <input type="checkbox" checked={isChecked} onChange={() => toggle(line.key)} />
                    <span className="cook-prep-icon" aria-hidden="true">{line.icon}</span>
                    <span className="cook-prep-text">
                      <strong>{translated ? translatedName(translated.texts, line.name) : line.name}</strong>
                      {preparations.length > 0 && <small>{preparations.join(', ')}</small>}
                    </span>
                    {amount && <span className="cook-prep-amount">{amount}</span>}
                  </label>
                </li>
              )
            })}
          </ul>
        </div>
      )}
    </BottomSheet>
  )
}
