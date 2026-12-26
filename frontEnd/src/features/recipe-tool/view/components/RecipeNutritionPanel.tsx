import { useState } from 'react'
import type { DerivedNutrition, NutritionInfo, NutritionSkipReason, NutritionValues } from '../../../../types/recipe'
import NutritionEditor from './NutritionEditor'
import { draftKeys, readDraft } from '../../../../shared/drafts/draftStore'
import { plural } from '../../../../shared/format/number'

type RecipeNutritionPanelProps = {
  recipeId: number
  nutrition: NutritionInfo | null | undefined
  derived?: DerivedNutrition | null
  isOwner: boolean
  onSaved: (nutrition: NutritionInfo | null, derived?: DerivedNutrition | null) => void
}

type NutrientKey = Exclude<keyof NutritionInfo, 'servings'>

const NUTRIENTS: { key: NutrientKey; label: string; unit: string; color?: string }[] = [
  { key: 'calories', label: 'Calories', unit: 'kcal' },
  { key: 'proteinGrams', label: 'Protein', unit: 'g', color: 'var(--rp-macro-protein)' },
  { key: 'carbohydratesGrams', label: 'Carbs', unit: 'g', color: 'var(--rp-macro-carbs)' },
  { key: 'fatGrams', label: 'Fat', unit: 'g', color: 'var(--rp-macro-fat)' },
  { key: 'fiberGrams', label: 'Fiber', unit: 'g' },
  { key: 'sodiumMilligrams', label: 'Sodium', unit: 'mg' },
]

// Energy per gram, used only to show how the stated macros split the calories.
const MACROS: { key: 'proteinGrams' | 'carbohydratesGrams' | 'fatGrams'; label: string; kcalPerGram: number; color: string }[] = [
  { key: 'proteinGrams', label: 'Protein', kcalPerGram: 4, color: 'var(--rp-macro-protein)' },
  { key: 'carbohydratesGrams', label: 'Carbs', kcalPerGram: 4, color: 'var(--rp-macro-carbs)' },
  { key: 'fatGrams', label: 'Fat', kcalPerGram: 9, color: 'var(--rp-macro-fat)' },
]

const SKIP_REASONS: Record<NutritionSkipReason, string> = {
  CUSTOM_INGREDIENT: "not in the ingredient catalog",
  UNKNOWN_INGREDIENT: 'no longer in the ingredient catalog',
  NO_QUANTITY: 'no amount given',
  UNCONVERTIBLE_UNIT: "its unit can't be weighed",
  NUTRITION_PENDING: 'nutrition not estimated yet',
  NUTRITION_UNAVAILABLE: 'no nutrition data available',
}

const formatNumber = (value: number) => (Number.isInteger(value) ? String(value) : value.toFixed(1))

type Shown = { key: NutrientKey; label: string; unit: string; color?: string; value: number; estimated: boolean }

/**
 * Nutrition as the last part of the recipe. Values the author entered are shown as they are; any
 * field they left empty falls back to the value calculated from the steps' ingredients, with how much
 * of the recipe that estimate covers. Missing values are never shown as zeros.
 */
export default function RecipeNutritionPanel({ recipeId, nutrition, derived, isOwner, onSaved }: RecipeNutritionPanelProps) {
  // Unsaved nutrition edits from an earlier visit reopen the editor, so they're seen, not forgotten.
  const [editing, setEditing] = useState(() => isOwner && readDraft(draftKeys.nutrition(recipeId)) != null)

  const hasDerived = derived != null && derived.countedLines > 0
  const derivedValues: NutritionValues | null = hasDerived ? (derived.perServing ?? derived.total) : null
  const perServing = hasDerived && derived.perServing != null

  const shown: Shown[] = NUTRIENTS.flatMap((nutrient): Shown[] => {
    const manual = nutrition?.[nutrient.key]
    if (manual != null) return [{ ...nutrient, value: manual, estimated: false }]
    if (derivedValues) return [{ ...nutrient, value: derivedValues[nutrient.key], estimated: true }]
    return []
  })
  const anyEstimated = shown.some((item) => item.estimated)
  // Estimated values are marked one by one only among entered ones; otherwise the sentence above them covers all.
  const mixed = anyEstimated && shown.some((item) => !item.estimated)
  const valueOf = (key: NutrientKey) => shown.find((item) => item.key === key)?.value ?? 0
  const macros = MACROS
    .map((macro) => ({ ...macro, kcal: valueOf(macro.key) * macro.kcalPerGram }))
    .filter((macro) => macro.kcal > 0)
  const macroTotal = macros.reduce((sum, macro) => sum + macro.kcal, 0)

  if (editing) {
    return (
      <div className="rp-nutrition-card">
        <NutritionEditor
          recipeId={recipeId}
          nutrition={nutrition}
          derived={derivedValues}
          onCancel={() => setEditing(false)}
          onSaved={(saved, savedDerived) => {
            onSaved(saved, savedDerived)
            setEditing(false)
          }}
        />
      </div>
    )
  }

  if (shown.length === 0) {
    const estimating = derived != null && !derived.complete
    return (
      <div className="rp-empty-card">
        <span className="rp-empty-card-icon" aria-hidden>📊</span>
        {estimating
          ? "Nutrition for this recipe's ingredients hasn't been estimated yet."
          : "Nutrition information hasn't been added for this recipe."}
        {isOwner && (
          <button type="button" className="rp-button" onClick={() => setEditing(true)}>Add nutrition</button>
        )}
      </div>
    )
  }

  return (
    <div className="rp-nutrition-card">
      {anyEstimated && derived && (
        <p className="rp-nutrition-basis">
          {perServing ? `Per serving (${plural(derived.servings ?? 1, 'serving')})` : 'For the whole recipe'}
          {' · '}
          {mixed ? <><span className="rp-estimated-badge">Est.</span> values are estimated from </> : 'Estimated from '}
          {derived.countedLines === derived.totalLines
            ? 'all of its ingredients'
            : `${derived.countedLines} of the ${derived.totalLines} ingredient amounts in its steps`}
          {!perServing && isOwner && ' — set the servings to see values per serving'}.
        </p>
      )}

      <dl className="rp-nutrition-grid">
        {shown.map(({ key, label, unit, color, value, estimated }) => (
          <div key={key} className={`rp-nutrient${key === 'calories' ? ' is-calories' : ''}${mixed && estimated ? ' is-estimated' : ''}`}>
            <dt>
              {color && <span className="rp-dot" style={{ background: color }} aria-hidden />}
              {label}
              {mixed && estimated && <span className="rp-estimated-badge" title="Estimated from the ingredients">est.</span>}
            </dt>
            <dd>
              {formatNumber(value)}
              <small>{unit}</small>
            </dd>
          </div>
        ))}
      </dl>

      {macros.length >= 2 && (
        <div className="rp-macro">
          <span className="rp-macro-title">Where the calories come from</span>
          <div className="rp-macro-bar" role="img" aria-label={macros.map((macro) => `${macro.label} ${Math.round((macro.kcal / macroTotal) * 100)}%`).join(', ')}>
            {macros.map((macro) => (
              <span key={macro.key} style={{ width: `${(macro.kcal / macroTotal) * 100}%`, background: macro.color }} />
            ))}
          </div>
          <div className="rp-macro-legend">
            {macros.map((macro) => (
              <span key={macro.key}>
                <span className="rp-dot" style={{ background: macro.color }} aria-hidden />
                {macro.label} <strong>{Math.round((macro.kcal / macroTotal) * 100)}%</strong>
              </span>
            ))}
          </div>
        </div>
      )}

      {anyEstimated && derived && (derived.skipped.length > 0 || derived.lowConfidence.length > 0 || !derived.complete) && (
        <details className="rp-nutrition-details">
          <summary>How this was estimated</summary>
          {!derived.complete && <p>Some ingredients' nutrition isn't estimated yet; these values update when it is.</p>}
          {derived.skipped.length > 0 && (
            <>
              <p>Not included:</p>
              <ul>
                {derived.skipped.map((item) => (
                  <li key={`${item.name}-${item.reason}`}>{item.name} — {SKIP_REASONS[item.reason] ?? item.reason}</li>
                ))}
              </ul>
            </>
          )}
          {derived.lowConfidence.length > 0 && (
            <p>Rough amounts or values for: {derived.lowConfidence.join(', ')}.</p>
          )}
          <p>Deep-frying oil, salt in boiling water and drained marinades count only the part that stays in the food.</p>
        </details>
      )}

      {isOwner && (
        <div>
          <button type="button" className="rp-button rp-button-ghost" onClick={() => setEditing(true)}>✏️ Edit nutrition</button>
        </div>
      )}
    </div>
  )
}
