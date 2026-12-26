import { useState } from 'react'
import SearchableSelect from '../../../../shared/components/SearchableSelect'
import { useNotifications } from '../../../../shared/components/notifications/notificationContext'
import { ErrorState } from '../../../../shared/components/page'
import { errorMessage } from '../../../../shared/errors'
import { useApiData } from '../../../../shared/hooks/useApiData'
import {
  QualityTierAdminApi,
  type ModelCapability,
  type QualityLevel,
  type QualityModelSummary,
  type QualityTiersAdminView,
  type QualityTierView,
} from '../api/adminConfigApi'

const CAPABILITIES: { id: ModelCapability; label: string }[] = [
  { id: 'TEXT_TO_TEXT', label: 'Text' },
  { id: 'TEXT_TO_IMAGE', label: 'Image' },
  { id: 'TEXT_TO_SPEECH', label: 'Narration voice' },
]
const LEVELS: QualityLevel[] = ['LOW', 'MEDIUM', 'HIGH']
const LEVEL_LABEL: Record<QualityLevel, string> = { LOW: 'Low', MEDIUM: 'Medium', HIGH: 'High' }
const MIN_COST = 1
const MAX_COST = 20

interface TierDraft {
  creditCost: string
  modelKeys: string[]
  activeModelKey: string
  fallbackModelKeys: string[]
}

interface SettingsDraft {
  defaultLevels: Record<ModelCapability, QualityLevel>
  speechStepsPerCharge: string
}

const cellKey = (capability: ModelCapability, level: QualityLevel) => `${capability}:${level}`

const draftOf = (tier: QualityTierView | undefined): TierDraft => ({
  creditCost: String(tier?.creditCost ?? MIN_COST),
  modelKeys: tier?.modelKeys ?? [],
  activeModelKey: tier?.activeModelKey ?? '',
  fallbackModelKeys: tier?.fallbackModelKeys ?? [],
})

/** A copy of {@code record} without {@code key}. */
function without<T>(record: Record<string, T>, key: string): Record<string, T> {
  const next = { ...record }
  delete next[key]
  return next
}

const sameDraft = (a: TierDraft, b: TierDraft) => JSON.stringify(a) === JSON.stringify(b)

function costLabel(capability: ModelCapability, stepsPerCharge: number) {
  if (capability === 'TEXT_TO_IMAGE') return 'Credits per image'
  if (capability === 'TEXT_TO_SPEECH') {
    return stepsPerCharge <= 0 ? 'Credits per recipe' : `Credits per ${stepsPerCharge} step${stepsPerCharge === 1 ? '' : 's'}`
  }
  return 'Credits per request'
}

/** Client-side hints mirroring the backend rules; the server stays the authority. */
function draftProblem(draft: TierDraft, models: Map<string, QualityModelSummary>): string | null {
  const cost = Number(draft.creditCost)
  if (!Number.isInteger(cost) || cost < MIN_COST || cost > MAX_COST) return `Credits must be ${MIN_COST}–${MAX_COST}`
  if (draft.modelKeys.length === 0) return 'Add at least one model'
  if (!draft.activeModelKey || !draft.modelKeys.includes(draft.activeModelKey)) return 'Pick the active model'
  if (models.get(draft.activeModelKey)?.enabled === false) return 'The active model is disabled'
  return null
}

/** Moves the fallback at {@code index} one place up (-1) or down (+1). */
function moveFallback(list: string[], index: number, direction: -1 | 1) {
  const target = index + direction
  if (target < 0 || target >= list.length) return list
  const next = [...list]
  ;[next[index], next[target]] = [next[target], next[index]]
  return next
}

function TierCell({ view, capability, level, draft, edited, saving, error, onChange, onSave, onReset }: {
  view: QualityTiersAdminView
  capability: ModelCapability
  level: QualityLevel
  draft: TierDraft
  edited: boolean
  saving: boolean
  error: string | null
  onChange: (draft: TierDraft) => void
  onSave: () => void
  onReset: () => void
}) {
  const tier = view.tiers.find(t => t.capability === capability && t.level === level)
  const candidates = view.candidates[capability] ?? []
  const models = new Map<string, QualityModelSummary>()
  for (const model of tier?.models ?? []) models.set(model.key, model)
  for (const model of candidates) models.set(model.key, model)

  const addable = candidates
    .filter(model => (model.level === null || model.level === level) && !draft.modelKeys.includes(model.key))
    .map(model => ({
      value: model.key,
      label: model.displayName,
      description: `${model.providerModelId}${model.enabled ? '' : ' · disabled'}`,
      keywords: [model.providerModelId, model.key],
    }))

  // Active first, then fallbacks in order, then the remaining members.
  const ordered = [
    ...draft.modelKeys.filter(key => key === draft.activeModelKey),
    ...draft.fallbackModelKeys.filter(key => draft.modelKeys.includes(key) && key !== draft.activeModelKey),
    ...draft.modelKeys.filter(key => key !== draft.activeModelKey && !draft.fallbackModelKeys.includes(key)),
  ]

  const add = (key: string) => {
    if (!key || draft.modelKeys.includes(key)) return
    onChange({
      ...draft,
      modelKeys: [...draft.modelKeys, key],
      activeModelKey: draft.activeModelKey || key,
    })
  }
  const remove = (key: string) => {
    const modelKeys = draft.modelKeys.filter(k => k !== key)
    const fallbackModelKeys = draft.fallbackModelKeys.filter(k => k !== key)
    const activeModelKey = draft.activeModelKey === key ? (modelKeys[0] ?? '') : draft.activeModelKey
    onChange({ ...draft, modelKeys, activeModelKey, fallbackModelKeys: fallbackModelKeys.filter(k => k !== activeModelKey) })
  }
  const makeActive = (key: string) =>
    onChange({ ...draft, activeModelKey: key, fallbackModelKeys: draft.fallbackModelKeys.filter(k => k !== key) })
  const toggleFallback = (key: string, on: boolean) =>
    onChange({
      ...draft,
      fallbackModelKeys: on ? [...draft.fallbackModelKeys, key] : draft.fallbackModelKeys.filter(k => k !== key),
    })

  const problem = draftProblem(draft, models)
  const idBase = `qlc-${capability}-${level}`

  return (
    <div className={`qlc-cell ${edited ? 'is-edited' : ''}`}>
      <h4 className="qlc-cell-title">{LEVEL_LABEL[level]}</h4>
      <div className="acf-field">
        <label className="acf-label" htmlFor={`${idBase}-cost`}>{costLabel(capability, view.speechStepsPerCharge)}</label>
        <input id={`${idBase}-cost`} type="number" className="qlc-number" min={MIN_COST} max={MAX_COST} step={1}
          value={draft.creditCost} disabled={saving}
          onChange={(event) => onChange({ ...draft, creditCost: event.target.value })} />
      </div>

      {ordered.length === 0
        ? <small className="aia-muted">No models in this level yet</small>
        : (
          <ul className="qlc-models">
            {ordered.map(key => {
              const model = models.get(key)
              const isActive = key === draft.activeModelKey
              const fallbackIndex = draft.fallbackModelKeys.indexOf(key)
              const isFallback = fallbackIndex >= 0
              return (
                <li key={key} className="qlc-model">
                  <div className="qlc-model-name">
                    <strong>{model?.displayName ?? key}</strong>
                    {model && !model.enabled && <span className="aia-badge aia-badge--bad acf-badge">disabled</span>}
                    {isFallback && <span className="aia-badge aia-badge--info acf-badge">fallback {fallbackIndex + 1}</span>}
                    <small className="aia-muted qlc-model-id">{model?.providerModelId ?? ''}</small>
                  </div>
                  <div className="qlc-model-actions">
                    <label className="acf-toggle">
                      <input type="radio" name={`${idBase}-active`} checked={isActive} disabled={saving}
                        onChange={() => makeActive(key)} />
                      <span>Active</span>
                    </label>
                    <label className="acf-toggle">
                      <input type="checkbox" checked={isFallback} disabled={saving || isActive}
                        onChange={(event) => toggleFallback(key, event.target.checked)} />
                      <span>In fallbacks</span>
                    </label>
                    {isFallback && (
                      <>
                        <button type="button" className="aia-link" aria-label="Move fallback up"
                          disabled={saving || fallbackIndex === 0}
                          onClick={() => onChange({ ...draft, fallbackModelKeys: moveFallback(draft.fallbackModelKeys, fallbackIndex, -1) })}>
                          ↑
                        </button>
                        <button type="button" className="aia-link" aria-label="Move fallback down"
                          disabled={saving || fallbackIndex === draft.fallbackModelKeys.length - 1}
                          onClick={() => onChange({ ...draft, fallbackModelKeys: moveFallback(draft.fallbackModelKeys, fallbackIndex, 1) })}>
                          ↓
                        </button>
                      </>
                    )}
                    <button type="button" className="aia-link" disabled={saving} onClick={() => remove(key)}>Remove</button>
                  </div>
                </li>
              )
            })}
          </ul>
        )}

      <div className="acf-field">
        <span className="acf-label">Add model</span>
        <SearchableSelect value="" onChange={add} options={addable} placeholder="Pick a model"
          emptyLabel="No free models for this capability" />
      </div>

      {error && <div className="aia-alert aia-alert--bad qlc-error" role="alert">{error}</div>}
      {!error && edited && problem && <small className="aia-muted">{problem}</small>}

      <div className="acf-inline-actions">
        <button type="button" className="aia-button aia-button--primary" disabled={!edited || saving} onClick={onSave}>
          {saving ? 'Saving…' : 'Save'}
        </button>
        <button type="button" className="aia-button" disabled={!edited || saving} onClick={onReset}>Reset</button>
      </div>
    </div>
  )
}

/**
 * Quality levels: users pick Low / Medium / High per capability; here admins decide which models are in each level,
 * which one runs, the ordered fallbacks and what the level costs.
 */
export default function QualityLevelsCard() {
  const quality = useApiData('quality-tiers', () => QualityTierAdminApi.get())
  const [drafts, setDrafts] = useState<Record<string, TierDraft>>({})
  const [cellErrors, setCellErrors] = useState<Record<string, string>>({})
  const [savingCell, setSavingCell] = useState<string | null>(null)
  const [settingsDraft, setSettingsDraft] = useState<SettingsDraft | null>(null)
  const [settingsError, setSettingsError] = useState<string | null>(null)
  const [savingSettings, setSavingSettings] = useState(false)
  const [warnings, setWarnings] = useState<string[]>([])
  const { notifySuccess, notifyError, notifyInfo } = useNotifications()

  const view = quality.data

  const applyResponse = (next: QualityTiersAdminView) => {
    quality.mutate(() => next)
    setWarnings(next.warnings)
    if (next.warnings.length > 0) notifyInfo(next.warnings.join(' · '))
  }

  const saveTier = async (capability: ModelCapability, level: QualityLevel, draft: TierDraft) => {
    const key = cellKey(capability, level)
    setSavingCell(key)
    setCellErrors(previous => without(previous, key))
    try {
      const next = await QualityTierAdminApi.updateTier(capability, level, {
        creditCost: Number(draft.creditCost),
        modelKeys: draft.modelKeys,
        activeModelKey: draft.activeModelKey,
        fallbackModelKeys: draft.fallbackModelKeys.filter(k => draft.modelKeys.includes(k) && k !== draft.activeModelKey),
      })
      applyResponse(next)
      setDrafts(previous => without(previous, key))
      notifySuccess(`Saved ${CAPABILITIES.find(c => c.id === capability)?.label ?? capability} · ${LEVEL_LABEL[level]}`)
    } catch (error) {
      const message = errorMessage(error, 'Could not save the quality level')
      setCellErrors(previous => ({ ...previous, [key]: message }))
      notifyError(message)
    } finally {
      setSavingCell(null)
    }
  }

  const settings: SettingsDraft | null = settingsDraft
    ?? (view ? { defaultLevels: view.defaultLevels, speechStepsPerCharge: String(view.speechStepsPerCharge) } : null)
  const settingsEdited = settingsDraft !== null && view !== null && (
    String(view.speechStepsPerCharge) !== settingsDraft.speechStepsPerCharge
    || CAPABILITIES.some(c => view.defaultLevels[c.id] !== settingsDraft.defaultLevels[c.id])
  )

  const saveSettings = async () => {
    if (!settings) return
    setSavingSettings(true)
    setSettingsError(null)
    try {
      const next = await QualityTierAdminApi.updateSettings({
        defaultLevels: settings.defaultLevels,
        speechStepsPerCharge: Number(settings.speechStepsPerCharge),
      })
      applyResponse(next)
      setSettingsDraft(null)
      notifySuccess('Saved quality level settings')
    } catch (error) {
      const message = errorMessage(error, 'Could not save the settings')
      setSettingsError(message)
      notifyError(message)
    } finally {
      setSavingSettings(false)
    }
  }

  return (
    <section className="aia-card acf-group qlc-card">
      <h3>Quality levels</h3>
      <small className="aia-muted acf-help">
        Users pick Low, Medium or High per capability. Each level runs its active model, then its fallbacks in order,
        and costs the credits set here.
      </small>
      {quality.error && <ErrorState compact message={quality.error} onRetry={quality.reload} />}
      {quality.loading && !view && <div className="aia-loading">Loading…</div>}
      {warnings.length > 0 && (
        <div className="aia-alert qlc-warnings" role="status">
          {warnings.map(warning => <div key={warning}>{warning}</div>)}
        </div>
      )}

      {view && CAPABILITIES.map(capability => (
        <div key={capability.id} className="qlc-capability">
          <h4 className="qlc-capability-title">{capability.label}</h4>
          <div className="qlc-cells">
            {LEVELS.map(level => {
              const key = cellKey(capability.id, level)
              const tier = view.tiers.find(t => t.capability === capability.id && t.level === level)
              const base = draftOf(tier)
              const draft = drafts[key] ?? base
              return (
                <TierCell key={key} view={view} capability={capability.id} level={level} draft={draft}
                  edited={key in drafts && !sameDraft(draft, base)}
                  saving={savingCell === key} error={cellErrors[key] ?? null}
                  onChange={(next) => setDrafts(previous => ({ ...previous, [key]: next }))}
                  onSave={() => void saveTier(capability.id, level, draft)}
                  onReset={() => {
                    setDrafts(previous => without(previous, key))
                    setCellErrors(previous => without(previous, key))
                  }} />
              )
            })}
          </div>
        </div>
      ))}

      {view && settings && (
        <div className="qlc-capability">
          <h4 className="qlc-capability-title">Settings</h4>
          <div className="qlc-settings">
            {CAPABILITIES.map(capability => (
              <div key={capability.id} className="acf-field">
                <label className="acf-label" htmlFor={`qlc-default-${capability.id}`}>Default · {capability.label}</label>
                <select id={`qlc-default-${capability.id}`} value={settings.defaultLevels[capability.id]}
                  disabled={savingSettings}
                  onChange={(event) => setSettingsDraft({
                    ...settings,
                    defaultLevels: { ...settings.defaultLevels, [capability.id]: event.target.value as QualityLevel },
                  })}>
                  {LEVELS.map(level => <option key={level} value={level}>{LEVEL_LABEL[level]}</option>)}
                </select>
              </div>
            ))}
            <div className="acf-field">
              <label className="acf-label" htmlFor="qlc-speech-steps">Narration steps per charge</label>
              <input id="qlc-speech-steps" type="number" className="qlc-number" min={0} max={20} step={1}
                value={settings.speechStepsPerCharge} disabled={savingSettings}
                onChange={(event) => setSettingsDraft({ ...settings, speechStepsPerCharge: event.target.value })} />
              <small className="aia-muted acf-help">0 = one charge covers the whole recipe.</small>
            </div>
          </div>
          {settingsError && <div className="aia-alert aia-alert--bad qlc-error" role="alert">{settingsError}</div>}
          <div className="acf-inline-actions">
            <button type="button" className="aia-button aia-button--primary" disabled={!settingsEdited || savingSettings}
              onClick={() => void saveSettings()}>
              {savingSettings ? 'Saving…' : 'Save settings'}
            </button>
            <button type="button" className="aia-button" disabled={!settingsEdited || savingSettings}
              onClick={() => { setSettingsDraft(null); setSettingsError(null) }}>
              Reset
            </button>
          </div>
        </div>
      )}
    </section>
  )
}
