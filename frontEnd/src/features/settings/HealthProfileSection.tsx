import { useState } from 'react'
import { HealthProfileApi, type HealthProfile, type HealthProfileUpdate } from '../../api'
import { useNotifications } from '../../shared/components/notifications/notificationContext'
import { errorMessage } from '../../shared/errors'
import { useApiData } from '../../shared/hooks/useApiData'
import { useOnReturn } from '../../shared/hooks/useOnReturn'

const ALLERGY_PRESETS = ['Peanuts', 'Tree nuts', 'Milk', 'Eggs', 'Gluten', 'Soy', 'Shellfish', 'Fish', 'Sesame']
const CONDITION_PRESETS = ['Diabetes', 'High blood pressure', 'High cholesterol', 'Heart disease', 'Kidney disease',
  'Celiac disease', 'PCOS', 'Thyroid']
const GOAL_PRESETS = ['Weight loss', 'Muscle gain', 'High protein', 'Low sodium', 'Low sugar', 'Low fat', 'High fiber',
  'Balanced diet']

const toUpdate = (p: HealthProfile): HealthProfileUpdate => ({
  dietPattern: p.dietPattern, allergies: p.allergies, conditions: p.conditions, goals: p.goals,
  dailyCalorieTarget: p.dailyCalorieTarget, notes: p.notes, useInAi: p.useInAi,
})

const sameItem = (a: string, b: string) => a.trim().toLowerCase() === b.trim().toLowerCase()

/** Preset chips plus the user's own entries; clicking toggles, "Add" takes free text. */
function ChipList({ label, presets, values, onChange, disabled }: {
  label: string
  presets: string[]
  values: string[]
  onChange: (next: string[]) => void
  disabled: boolean
}) {
  const [custom, setCustom] = useState('')
  const extras = values.filter((value) => !presets.some((preset) => sameItem(preset, value)))
  const toggle = (item: string) => onChange(values.some((value) => sameItem(value, item))
    ? values.filter((value) => !sameItem(value, item))
    : [...values, item])
  const add = () => {
    const item = custom.trim()
    if (item && !values.some((value) => sameItem(value, item))) onChange([...values, item])
    setCustom('')
  }
  return (
    <div className="account-settings-field" style={{ maxWidth: 'none' }}>
      <span className="account-settings-label">{label}</span>
      <div className="health-chips" role="group" aria-label={label}>
        {[...presets, ...extras].map((item) => {
          const on = values.some((value) => sameItem(value, item))
          return (
            <button key={item} type="button" className={`health-chip${on ? ' is-on' : ''}`} aria-pressed={on}
              onClick={() => toggle(item)} disabled={disabled}>
              {on ? '✓ ' : ''}{item}
            </button>
          )
        })}
      </div>
      <div className="health-add">
        <input value={custom} maxLength={60} onChange={(event) => setCustom(event.target.value)} disabled={disabled}
          onKeyDown={(event) => { if (event.key === 'Enter') { event.preventDefault(); add() } }}
          placeholder="Add another…" aria-label={`Add to ${label.toLowerCase()}`} />
        <button type="button" className="vk-btn vk-btn-secondary" onClick={add} disabled={disabled || !custom.trim()}>Add</button>
      </div>
    </div>
  )
}

/**
 * Account → Diet & allergies: what the AI chat and AI search should keep in mind (diet, allergies, conditions, goals).
 * Sent to the AI provider only with those, and only while the switch is on.
 */
export default function HealthProfileSection() {
  const loaded = useApiData('health-profile', () => HealthProfileApi.get())
  const { notifySuccess, notifyError } = useNotifications()
  /** Only the fields changed here; the others keep following what is stored, e.g. changes from another device. */
  const [draft, setDraft] = useState<Partial<HealthProfileUpdate> | null>(null)
  const [saving, setSaving] = useState(false)
  const current = loaded.data ? { ...toUpdate(loaded.data), ...draft } : null
  const dirty = draft != null
  useOnReturn(loaded.reload)

  const patch = (change: Partial<HealthProfileUpdate>) => setDraft((before) => ({ ...before, ...change }))

  const save = async () => {
    if (!draft || !current) return
    setSaving(true)
    try {
      const saved = await HealthProfileApi.save(current, Object.keys(draft) as (keyof HealthProfileUpdate)[])
      loaded.mutate(() => saved)
      setDraft(null)
      notifySuccess('Diet and allergies saved.')
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to save your profile'))
    } finally {
      setSaving(false)
    }
  }

  return (
    <section className="account-settings-card" id="diet-health" aria-labelledby="diet-health-title">
      <h2 id="diet-health-title">Diet &amp; allergies</h2>
      <p className="account-settings-muted">
        The AI chat and AI search use this to find and write recipes that suit you. It is sent to our AI provider only
        when you use them. AI suggestions aren’t medical advice.
      </p>
      {loaded.error && !loaded.data && (
        <p className="account-settings-error" role="alert">
          {loaded.error} <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" onClick={loaded.reload}>Try again</button>
        </p>
      )}
      {!current && !loaded.error && <p className="account-settings-muted">Loading…</p>}
      {current && loaded.data && (
        <>
          <label className="health-toggle">
            <input type="checkbox" checked={current.useInAi} disabled={saving}
              onChange={(event) => patch({ useInAi: event.target.checked })} />
            <span>Use in AI chat and search</span>
          </label>

          <label className="account-settings-field">
            <span className="account-settings-label">Diet</span>
            <select value={current.dietPattern ?? ''} disabled={saving}
              onChange={(event) => patch({ dietPattern: event.target.value || null })}>
              <option value="">No particular diet</option>
              {loaded.data.dietPatterns.map((diet) => (
                <option key={diet} value={diet}>{diet.charAt(0).toUpperCase() + diet.slice(1)}</option>
              ))}
            </select>
          </label>

          <ChipList label="Allergies & foods to avoid" presets={ALLERGY_PRESETS} values={current.allergies}
            onChange={(allergies) => patch({ allergies })} disabled={saving} />
          <ChipList label="Health conditions" presets={CONDITION_PRESETS} values={current.conditions}
            onChange={(conditions) => patch({ conditions })} disabled={saving} />
          <ChipList label="Goals" presets={GOAL_PRESETS} values={current.goals}
            onChange={(goals) => patch({ goals })} disabled={saving} />

          <label className="account-settings-field">
            <span className="account-settings-label">Daily calorie target (optional)</span>
            <input type="number" min={800} max={6000} step={50} value={current.dailyCalorieTarget ?? ''} disabled={saving}
              onChange={(event) => patch({ dailyCalorieTarget: event.target.value === '' ? null : Number(event.target.value) })} />
          </label>

          <label className="account-settings-field" style={{ maxWidth: 'none' }}>
            <span className="account-settings-label">Notes (optional)</span>
            <textarea rows={2} maxLength={500} value={current.notes ?? ''} disabled={saving}
              placeholder="e.g. I don't like coriander; cooking for a toddler"
              onChange={(event) => patch({ notes: event.target.value || null })} />
          </label>

          <div className="health-actions">
            <button type="button" className="vk-btn vk-btn-primary" onClick={() => void save()} disabled={!dirty || saving}>
              {saving ? 'Saving…' : 'Save'}
            </button>
            {dirty && (
              <button type="button" className="vk-btn vk-btn-secondary" onClick={() => setDraft(null)} disabled={saving}>Cancel</button>
            )}
          </div>
        </>
      )}
    </section>
  )
}
