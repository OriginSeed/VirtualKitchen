import { useState } from 'react'
import { Link } from 'react-router-dom'
import { AiApi, type AiCapability, type AiPreferences, type ModelDefinition, type QualityLevel } from '../../api'
import SearchableSelect from '../../shared/components/SearchableSelect'
import { PhoneBackLink } from '../../shared/components/page'
import { useNotifications } from '../../shared/components/notifications/notificationContext'
import { errorMessage } from '../../shared/errors'
import { useApiData } from '../../shared/hooks/useApiData'
import { creditLabel, levelPriceLabel, levelsFor, QUALITY_LABELS } from '../../shared/format/modelOptions'
import './AccountSettingsPage.css'
import HealthProfileSection from './HealthProfileSection'
import HelpFeedbackSection from './HelpFeedbackSection'
import PrivacySection from './PrivacySection'

const CAPABILITIES: { capability: AiCapability; label: string; help: string }[] = [
  { capability: 'TEXT_TO_TEXT', label: 'Text', help: 'Writes recipe processes, edits and image prompts.' },
  { capability: 'TEXT_TO_IMAGE', label: 'Images', help: 'Draws the step images.' },
  {
    capability: 'TEXT_TO_SPEECH',
    label: 'Narration voice',
    help: 'Reads the steps aloud, charged per batch of steps. Existing narration is kept until a step changes or is regenerated.',
  },
]

const NO_MODELS: Record<AiCapability, ModelDefinition[]> = { TEXT_TO_TEXT: [], TEXT_TO_IMAGE: [], TEXT_TO_SPEECH: [] }

async function loadAiChoices() {
  const [preferences, tiers] = await Promise.all([AiApi.getMyPreferences(), AiApi.getQualityTiers()])
  let models = NO_MODELS
  if (preferences.canPinModels) {
    const [text, image, speech] = await Promise.all([
      AiApi.getModels('TEXT_TO_TEXT'),
      AiApi.getModels('TEXT_TO_IMAGE'),
      AiApi.getModels('TEXT_TO_SPEECH'),
    ])
    const enabled = (list: ModelDefinition[]) => list.filter(model => model.enabled)
    models = { TEXT_TO_TEXT: enabled(text), TEXT_TO_IMAGE: enabled(image), TEXT_TO_SPEECH: enabled(speech) }
  }
  return { preferences, tiers, models }
}

/** The signed-in account's own details, shown read-only at the top. */
type AccountSummary = { name: string; email: string }

/**
 * Account settings: the user's AI quality per capability (Low / Medium / High). Each AI request is charged the
 * level's credits; when the balance can't cover it, the request drops to a lower level. Admins can also pin a
 * specific model per capability, overriding the level.
 */
export default function AccountSettingsPage({ account }: { account?: AccountSummary }) {
  const choices = useApiData('ai-quality-choices', loadAiChoices)
  const credits = useApiData('ai-credits', () => AiApi.getMyCredits())
  const [saving, setSaving] = useState<AiCapability | null>(null)
  const { notifySuccess, notifyError } = useNotifications()

  const loaded = choices.data

  const apply = (updated: AiPreferences) => choices.mutate(data => ({ ...data, preferences: updated }))

  const saveLevel = async (capability: AiCapability, level: QualityLevel) => {
    setSaving(capability)
    try {
      apply(await AiApi.saveMyQualityLevels({ [capability]: level }))
      notifySuccess(`${QUALITY_LABELS[level]} quality saved`)
    } catch (error) {
      notifyError(errorMessage(error, 'Could not save your quality setting'))
    } finally {
      setSaving(null)
    }
  }

  const savePin = async (capability: AiCapability, key: string) => {
    setSaving(capability)
    try {
      apply(await AiApi.saveMyPreferences({ [capability]: key || null }))
      notifySuccess(key ? 'Model pinned' : 'Pin removed: the quality level applies again')
    } catch (error) {
      notifyError(errorMessage(error, 'Could not save the model pin'))
    } finally {
      setSaving(null)
    }
  }

  return (
    <div className="account-settings">
      <header>
        <PhoneBackLink to="/kitchen" label="Home" />
        <h1>Account settings</h1>
        <p className="account-settings-muted">Your account, and the quality of the AI your recipes use. Higher quality costs more credits per request.</p>
      </header>

      {account && (
        <section className="account-settings-card account-settings-profile" aria-label="Your account">
          <span className="account-settings-avatar" aria-hidden="true">{account.name.trim().charAt(0).toUpperCase() || 'U'}</span>
          <span>
            <strong>{account.name}</strong>
            <span className="account-settings-muted">{account.email}</span>
          </span>
        </section>
      )}

      <section className="account-settings-card account-settings-credits">
        <div className="account-settings-credits-info">
          <h2>AI credits</h2>
          {credits.data
            ? (
              <p>
                <strong>⚡ {credits.data.availableBalance}</strong> available · credits never expire
                {credits.data.reservedBalance > 0 && <> · {credits.data.reservedBalance} held by running requests</>}
              </p>
            )
            : <p className="account-settings-muted">{credits.error ?? 'Loading…'}</p>}
        </div>
        <Link className="vk-btn vk-btn-primary account-settings-buy" to="/kitchen/credits">⚡ Buy credits</Link>
      </section>

      <section className="account-settings-card">
        <h2>AI quality</h2>
        {choices.error && <p className="account-settings-error" role="alert">{choices.error}</p>}
        {!choices.data && !choices.error && <p className="account-settings-muted">Loading…</p>}
        {loaded && CAPABILITIES.map(({ capability, label, help }) => {
          const levels = levelsFor(loaded.tiers, capability)
          const defaultLevel = loaded.tiers.capabilities.find(entry => entry.capability === capability)?.defaultLevel
          const chosen = loaded.preferences.qualityLevels?.[capability] ?? defaultLevel
          // What requests are charged at now: lower than the choice while the chosen level has no enabled model.
          const effective = loaded.preferences.effectiveLevels?.[capability] ?? null
          const selected = effective ?? chosen
          const pinned = loaded.preferences.modelKeys?.[capability] ?? ''
          return (
            <div key={capability} className={`account-settings-field${saving === capability ? ' is-saving' : ''}`}>
              <span className="account-settings-label" id={`quality-${capability}`}>{label}</span>
              <div className="account-settings-levels" role="radiogroup" aria-labelledby={`quality-${capability}`}>
                {levels.map(level => {
                  const active = level.level === selected
                  return (
                    <button
                      key={level.level}
                      type="button"
                      role="radio"
                      aria-checked={active}
                      className={`account-settings-level${active ? ' is-active' : ''}`}
                      disabled={!level.available || saving === capability}
                      title={level.available ? undefined : 'Not available right now'}
                      onClick={() => { if (!active) void saveLevel(capability, level.level) }}
                    >
                      <strong>{QUALITY_LABELS[level.level]}</strong>
                      <span>{levelPriceLabel(level)}</span>
                      {/* Said on the button, not only in a hover tooltip, so touch screens see it too. */}
                      {!level.available ? <em>unavailable</em> : level.level === defaultLevel && <em>default</em>}
                    </button>
                  )
                })}
              </div>
              {chosen && effective && chosen !== effective && !pinned && (
                <p className="account-settings-note" role="status">
                  {QUALITY_LABELS[chosen]} quality isn&apos;t available right now, so {QUALITY_LABELS[effective]} is used.
                </p>
              )}
              <small className="account-settings-muted">{help}</small>
              {loaded.preferences.canPinModels && (
                <div className="account-settings-pin">
                  <span className="account-settings-label">Admin override: pin a model</span>
                  <SearchableSelect
                    value={pinned}
                    onChange={(value) => { if (value !== pinned) void savePin(capability, value) }}
                    options={[
                      { value: '', label: `No pin (use ${selected ? QUALITY_LABELS[selected] : 'the'} quality level)` },
                      ...loaded.models[capability].map(model => ({
                        value: model.key,
                        label: `${model.displayName} · ${creditLabel(model)}`,
                      })),
                    ]}
                  />
                  {pinned && (
                    <small className="account-settings-muted">Your requests run on this model at its own price, ignoring the level.</small>
                  )}
                </div>
              )}
            </div>
          )
        })}
      </section>

      <HealthProfileSection />

      <PrivacySection />

      <HelpFeedbackSection />
    </div>
  )
}
