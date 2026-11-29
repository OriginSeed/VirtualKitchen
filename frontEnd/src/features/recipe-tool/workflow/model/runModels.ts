/**
 * Picking the AI quality for one run, shared by every editor action that starts AI work (AI Recipe Creation and its
 * approval/retries, Edit Process with AI, Generate Step Visuals). '' keeps the user's account setting
 * (Account Settings), which each select shows as its first option with the level and price it resolves to. Values
 * are a level ("HIGH"), or for admins a specific model key; the backend accepts both as the run's `modelKeys`.
 */
import { AiApi, type AiCapability, type ModelDefinition } from '../../../../api/aiApi'
import type { RunModelCapability } from '../../../../types/recipeAiWorkflow'
import { useApiData } from '../../../../shared/hooks/useApiData'
import type { RunModels } from './workflowSelection'

export const RUN_MODEL_LABELS: Record<RunModelCapability, string> = {
  TEXT_TO_TEXT: 'Text quality',
  TEXT_TO_IMAGE: 'Image quality',
  TEXT_TO_SPEECH: 'Narration quality',
}

const NO_MODELS: Record<AiCapability, ModelDefinition[]> = { TEXT_TO_TEXT: [], TEXT_TO_IMAGE: [], TEXT_TO_SPEECH: [] }

/**
 * What the run quality picker offers: the levels with their prices, and what the user's requests use now. Admins
 * also get every enabled model, to run on one specific model.
 */
export async function loadRunModelChoices() {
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
  return {
    tiers,
    effective: preferences.effective ?? {},
    effectiveLevels: preferences.effectiveLevels ?? {},
    canPinModels: preferences.canPinModels,
    models,
  }
}

export type RunModelChoices = Awaited<ReturnType<typeof loadRunModelChoices>>

export const useRunModelChoices = () => useApiData('run-model-choices', loadRunModelChoices)

/** Only the capabilities asked for, without blanks: what a start request sends. */
export const pickRunModels = (models: RunModels, capabilities: RunModelCapability[]): RunModels => {
  const picked: RunModels = {}
  for (const capability of capabilities) {
    const key = models[capability]
    if (key) picked[capability] = key
  }
  return picked
}

/**
 * Every capability asked for, '' where the account setting was kept: for approval and retry, where '' must clear
 * a choice the run was started with (the backend treats blank as "account setting").
 */
export const runModelsFor = (models: RunModels, capabilities: RunModelCapability[]): RunModels =>
  Object.fromEntries(capabilities.map((capability) => [capability, models[capability] ?? ''])) as RunModels

/** Models a retry of one task runs on: the text model writes prompts and processes, then images or speech. */
export const taskRunModelCapabilities = (task: 'PROCESS' | 'VISUALS' | 'NARRATION'): RunModelCapability[] =>
  task === 'PROCESS' ? ['TEXT_TO_TEXT'] : task === 'VISUALS' ? ['TEXT_TO_TEXT', 'TEXT_TO_IMAGE'] : ['TEXT_TO_SPEECH']
