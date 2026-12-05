import type { AiCapability, ModelDefinition, QualityLevel, QualityLevelView, QualityTiersView } from '../api/aiApi.ts'

const LEVELS: QualityLevel[] = ['LOW', 'MEDIUM', 'HIGH']

/** How a model's price reads in the picker, e.g. "⚡ 2 credits" or "free". */
export function creditLabel(model: Pick<ModelDefinition, 'creditCost' | 'tier'>): string {
  const cost = model.tier === 'OPEN_SOURCE' ? 0 : model.creditCost
  if (cost <= 0) return 'free'
  return `⚡ ${cost} credit${cost === 1 ? '' : 's'}`
}

export const QUALITY_LABELS: Record<QualityLevel, string> = { LOW: 'Low', MEDIUM: 'Medium', HIGH: 'High' }

/** A level's price, e.g. "⚡ 2 per request" or "⚡ 1 per 5 steps". */
export function levelPriceLabel(level: Pick<QualityLevelView, 'creditCost' | 'chargeUnit'>): string {
  return `⚡ ${level.creditCost} per ${level.chargeUnit}`
}

/** The levels offered for `capability`, LOW to HIGH. */
export function levelsFor(tiers: QualityTiersView | null | undefined, capability: AiCapability): QualityLevelView[] {
  const levels = tiers?.capabilities.find(entry => entry.capability === capability)?.levels ?? []
  return [...levels].sort((a, b) => LEVELS.indexOf(a.level) - LEVELS.indexOf(b.level))
}

export interface ModelOption {
  value: string
  label: string
  description?: string
}

/**
 * Picker options for one capability: first "Default", which follows whatever the admin makes the default (named
 * when it is offered to users), then every model the user may choose.
 */
export function modelOptions(models: ModelDefinition[]): ModelOption[] {
  const fallback = models.find(model => model.defaultModel)
  const options: ModelOption[] = [{
    value: '',
    label: fallback ? `Default (${fallback.displayName} · ${creditLabel(fallback)})` : 'Default',
    description: 'Follows the default model your administrator picks.',
  }]
  for (const model of models) {
    options.push({ value: model.key, label: `${model.displayName} · ${creditLabel(model)}` })
  }
  return options
}

/**
 * Options for choosing the quality of one run: first "Account setting", which keeps the user's level (named with its
 * price), then each level with its credit cost. Never names a model: every AI call site offers Low / Medium / High
 * only (admins pin specific models in Account Settings, not per run). Values are a level name ("HIGH") or ''.
 */
export function runQualityOptions(
  tiers: QualityTiersView | null | undefined,
  capability: AiCapability,
  effectiveLevel: QualityLevel | null | undefined,
): ModelOption[] {
  const levels = levelsFor(tiers, capability)
  const current = levels.find(level => level.level === effectiveLevel)
  const accountLabel = current
    ? `Account setting (${QUALITY_LABELS[current.level]} · ${levelPriceLabel(current)})`
    : 'Account setting'
  return [
    { value: '', label: accountLabel },
    ...levels.map(level => ({
      value: level.level,
      label: `${QUALITY_LABELS[level.level]} · ${levelPriceLabel(level)}${level.available ? '' : ' (unavailable)'}`,
    })),
  ]
}

/**
 * Options for choosing a model for one run: first "Account setting", which keeps whatever the user's requests run on
 * now (`effectiveKey`, named when it is offered), then every model the user may choose.
 */
export function runModelOptions(models: ModelDefinition[], effectiveKey: string | null | undefined): ModelOption[] {
  const current = models.find(model => model.key === effectiveKey)
  return [
    { value: '', label: current ? `Account setting (${current.displayName} · ${creditLabel(current)})` : 'Account setting' },
    ...models.map(model => ({ value: model.key, label: `${model.displayName} · ${creditLabel(model)}` })),
  ]
}
