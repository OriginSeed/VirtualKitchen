import { useState } from 'react'
import { amountsText } from '@vk/core/recipe/view/ingredientAmounts'
import BottomSheet from '../../../shared/components/BottomSheet'
import { formatQuantityWithUnit } from '../../../shared/catalog/unitCatalog'
import type { RecipeIngredientLine } from '../view/model/recipeView'
import { SCALE_FACTORS, scaleLabel } from '../view/model/servingsScale'
import './CookPrepSheet.css'

type CookPrepSheetProps = {
  ingredients: RecipeIngredientLine[]
  /** How many the recipe serves, when it says (scaling then reads "8 servings" rather than "2×"). */
  servings?: number | null
  preview: boolean
  /** With how many times the recipe is cooked. */
  onStart: (factor: number) => void
  onClose: () => void
}

/**
 * Before cook mode: gather everything first. A checklist of the recipe's ingredients, with the amounts scaled
 * for more or fewer servings. "Start cooking" opens the step-by-step walkthrough, whose steps use the same amounts.
 */
export default function CookPrepSheet({ ingredients, servings, preview, onStart, onClose }: CookPrepSheetProps) {
  const [factor, setFactor] = useState<number>(1)
  const [checked, setChecked] = useState<Set<string>>(() => new Set())
  const toggle = (key: string) => setChecked((current) => {
    const next = new Set(current)
    if (next.has(key)) next.delete(key)
    else next.add(key)
    return next
  })
  const allChecked = checked.size === ingredients.length

  return (
    <BottomSheet
      title="Gather your ingredients"
      onClose={onClose}
      footer={(
        <button type="button" className="vk-btn vk-btn-primary cook-prep-start" onClick={() => onStart(factor)}>
          {preview ? '👁 Start preview' : allChecked ? '👩‍🍳 Start cooking' : '👩‍🍳 Start cooking anyway'}
        </button>
      )}
    >
      <div className="cook-prep-scale" role="group" aria-label="Scale the recipe">
        {SCALE_FACTORS.map((option) => (
          <button
            key={option}
            type="button"
            className={`cook-prep-scale-btn${factor === option ? ' is-active' : ''}`}
            aria-pressed={factor === option}
            onClick={() => setFactor(option)}
          >
            {scaleLabel(option, servings)}
          </button>
        ))}
      </div>
      {factor !== 1 && (
        <p className="cook-prep-note">The steps use these amounts too. The voice may still say the original ones, and cooking times can differ.</p>
      )}

      <p className="cook-prep-progress" aria-live="polite">
        {checked.size} of {ingredients.length} ready
      </p>
      <ul className="cook-prep-list">
        {ingredients.map((line) => {
          const isChecked = checked.has(line.key)
          const amount = amountsText(line.amounts, factor, formatQuantityWithUnit)
          return (
            <li key={line.key}>
              <label className={`cook-prep-item${isChecked ? ' is-checked' : ''}`}>
                <input type="checkbox" checked={isChecked} onChange={() => toggle(line.key)} />
                <span className="cook-prep-icon" aria-hidden="true">{line.icon}</span>
                <span className="cook-prep-text">
                  <strong>{line.name}</strong>
                  {line.preparations.length > 0 && <small>{line.preparations.join(', ')}</small>}
                </span>
                {amount && <span className="cook-prep-amount">{amount}</span>}
              </label>
            </li>
          )
        })}
      </ul>
    </BottomSheet>
  )
}
