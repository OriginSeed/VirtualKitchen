import { useState } from 'react'
import { parseAmount } from '@vk/core/format/parseAmount'
import '../../../../styles/flow-ui.css'
import '../../styles/RecipePropertiesPanel.css'
import { RecipeDetailApi } from '../../../../api'
import type { DerivedNutrition, NutritionInfo, NutritionValues } from '../../../../types/recipe'
import { useNotifications } from '../../../../shared/components/notifications/notificationContext'
import { draftKeys } from '../../../../shared/drafts/draftStore'
import { useDraft } from '../../../../shared/drafts/useDraft'
import DraftRestoredNote from '../../../../shared/drafts/DraftRestoredNote'
import { useConfirmDiscard } from '../../../../shared/components/confirm/useConfirmDiscard'
import { errorMessage } from '../../../../shared/errors'

type NutritionEditorProps = {
  recipeId: number
  nutrition: NutritionInfo | null | undefined
  /** The values calculated from the ingredients, shown as each empty field's placeholder. */
  derived?: NutritionValues | null
  onSaved: (nutrition: NutritionInfo | null, derived?: DerivedNutrition | null) => void
  onCancel: () => void
}

type NutritionFormState = {
  calories: string
  proteinGrams: string
  carbohydratesGrams: string
  fatGrams: string
  fiberGrams: string
  sodiumMilligrams: string
  servings: string
}

const FIELDS: { key: keyof NutritionFormState; label: string; unit: string }[] = [
  { key: 'calories', label: 'Calories', unit: 'kcal' },
  { key: 'proteinGrams', label: 'Protein', unit: 'g' },
  { key: 'carbohydratesGrams', label: 'Carbohydrates', unit: 'g' },
  { key: 'fatGrams', label: 'Fat', unit: 'g' },
  { key: 'fiberGrams', label: 'Fiber', unit: 'g' },
  { key: 'sodiumMilligrams', label: 'Sodium', unit: 'mg' },
  { key: 'servings', label: 'Servings', unit: '' },
]

const toFormState = (nutrition: NutritionInfo | null | undefined): NutritionFormState => ({
  calories: nutrition?.calories?.toString() ?? '',
  proteinGrams: nutrition?.proteinGrams?.toString() ?? '',
  carbohydratesGrams: nutrition?.carbohydratesGrams?.toString() ?? '',
  fatGrams: nutrition?.fatGrams?.toString() ?? '',
  fiberGrams: nutrition?.fiberGrams?.toString() ?? '',
  sodiumMilligrams: nutrition?.sodiumMilligrams?.toString() ?? '',
  servings: nutrition?.servings?.toString() ?? '',
})

const toNutritionPayload = (form: NutritionFormState): NutritionInfo => ({
  calories: parseAmount(form.calories) ?? undefined,
  proteinGrams: parseAmount(form.proteinGrams) ?? undefined,
  carbohydratesGrams: parseAmount(form.carbohydratesGrams) ?? undefined,
  fatGrams: parseAmount(form.fatGrams) ?? undefined,
  fiberGrams: parseAmount(form.fiberGrams) ?? undefined,
  sodiumMilligrams: parseAmount(form.sodiumMilligrams) ?? undefined,
  servings: parseAmount(form.servings) ?? undefined,
})

/**
 * The recipe owner's nutrition form, opened from the Recipe Process's Nutrition section. Each value
 * entered here overrides the one calculated from the ingredients (shown as the placeholder); a field
 * left empty keeps using the calculated value. Saved independently of the Recipe Editor's process save.
 */
export default function NutritionEditor({ recipeId, nutrition, derived, onSaved, onCancel }: NutritionEditorProps) {
  const { notifySuccess, notifyError } = useNotifications()
  // Unsaved edits are kept as a draft until they're saved (or the user cancels), so leaving the
  // panel or the page doesn't lose them. No draft = the saved values, untouched.
  const draft = useDraft<NutritionFormState | null>(draftKeys.nutrition(recipeId), null)
  const form = draft.value ?? toFormState(nutrition)
  const dirty = draft.value != null
  const [saving, setSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)

  const handleChange = (key: keyof NutritionFormState, value: string) => {
    draft.setValue((current) => ({ ...(current ?? toFormState(nutrition)), [key]: value }))
  }

  const confirmDiscard = useConfirmDiscard()
  const handleCancel = () => {
    if (!dirty) {
      onCancel()
      return
    }
    void confirmDiscard('nutrition changes', () => {
      draft.clear()
      onCancel()
    })
  }

  const handleSave = async () => {
    const notANumber = FIELDS.find(({ key }) => form[key].trim() !== '' && parseAmount(form[key]) === null)
    if (notANumber) {
      setSaveError(`${notANumber.label} must be a number, like 12 or 1.5.`)
      return
    }
    setSaving(true)
    setSaveError(null)
    try {
      const updated = await RecipeDetailApi.updateNutrition(recipeId, toNutritionPayload(form))
      draft.clear()
      onSaved(updated.nutrition ?? null, updated.derivedNutrition ?? null)
      notifySuccess('Nutrition saved')
    } catch (error) {
      const message = errorMessage(error, 'Unable to save nutrition')
      setSaveError(message)
      notifyError(message)
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="flex flex-col gap-3">
      {draft.restored && <DraftRestoredNote label="Restored your unsaved nutrition changes." onDiscard={() => void confirmDiscard('nutrition changes', draft.clear)} />}
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
        {FIELDS.map(({ key, label, unit }) => (
          <div key={key} className="flow-properties-field">
            <label className="flow-properties-label" htmlFor={`nutrition-${key}`}>{label}{unit ? ` (${unit})` : ''}</label>
            <input
              id={`nutrition-${key}`}
              className="flow-properties-input"
              value={form[key]}
              onChange={(e) => handleChange(key, e.target.value)}
              placeholder={key !== 'servings' && derived ? `≈ ${Math.round(derived[key] * 10) / 10}` : '—'}
              inputMode="decimal"
            />
          </div>
        ))}
      </div>

      <div className="flex flex-wrap items-center gap-3">
        <button
          type="button"
          onClick={handleSave}
          disabled={!dirty || saving}
          style={{
            padding: '7px 16px', borderRadius: 8, border: '1px solid var(--flow-accent)',
            background: dirty ? 'var(--flow-accent)' : 'var(--flow-surface-muted)',
            color: dirty ? 'white' : 'var(--flow-text-muted)',
            fontSize: 12, fontWeight: 700, cursor: !dirty || saving ? 'default' : 'pointer',
          }}
        >
          {saving ? 'Saving…' : 'Save Nutrition'}
        </button>
        <button
          type="button"
          onClick={handleCancel}
          disabled={saving}
          style={{
            padding: '7px 16px', borderRadius: 8, border: '1px solid var(--flow-border)',
            background: 'var(--flow-surface)', color: 'var(--flow-text-muted)',
            fontSize: 12, fontWeight: 700, cursor: saving ? 'default' : 'pointer',
          }}
        >
          Cancel
        </button>
        {dirty && !saving && <span style={{ fontSize: 11, color: 'var(--flow-warning)', fontWeight: 600 }}>● Unsaved changes</span>}
        {saveError && <span style={{ fontSize: 11, color: '#dc2626', fontWeight: 600 }}>{saveError}</span>}
      </div>
    </div>
  )
}
