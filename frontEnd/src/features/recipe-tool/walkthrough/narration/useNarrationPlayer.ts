import { useEffect, useState, useSyncExternalStore } from 'react'
import { CookTranslationApi } from '../../../../api'
import { StepNarrationApi } from '../../../../api/narrationApi'
import { createHtmlNarrationAudio } from './narrationAudio'
import { NarrationPlayer, PLAYBACK_RATES, type NarrationPlayerState, type NarrationSource, type PlayerStep } from './narrationPlayer'
import { createPreparedNarrations } from './preparedNarrations'
import type { StepNarration } from '../../../../types/narration'

const PREFS_KEY = 'recipeTool.narration.prefs.v1'

type NarrationPrefs = Pick<NarrationPlayerState, 'narrationEnabled' | 'muted' | 'playbackRate'>

/** Per-viewer playback preferences; storage can be unavailable (private mode), so every access is guarded. */
const loadPrefs = (): Partial<NarrationPrefs> => {
  try {
    const raw = window.localStorage.getItem(PREFS_KEY)
    if (!raw) return {}
    const parsed = JSON.parse(raw) as Partial<NarrationPrefs>
    return {
      narrationEnabled: typeof parsed.narrationEnabled === 'boolean' ? parsed.narrationEnabled : undefined,
      muted: typeof parsed.muted === 'boolean' ? parsed.muted : undefined,
      playbackRate: PLAYBACK_RATES.includes(parsed.playbackRate as (typeof PLAYBACK_RATES)[number])
        ? parsed.playbackRate
        : undefined,
    }
  } catch {
    return {}
  }
}

const savePrefs = (prefs: NarrationPrefs) => {
  try {
    window.localStorage.setItem(PREFS_KEY, JSON.stringify(prefs))
  } catch {
    // Preferences are a convenience only.
  }
}

/** A recipe-wide step id: the step's process and its node id, as `${processId}:${nodeId}`. */
const recipeStepId = (processId: number, nodeId: string) => `${processId}:${nodeId}`

const splitRecipeStepId = (id: string) => {
  const separator = id.indexOf(':')
  return { processId: Number(id.slice(0, separator)), stepId: id.slice(separator + 1) }
}

const silentNarration = (stepId: string): StepNarration => ({ stepId, status: 'NOT_GENERATED', narratable: false })

/**
 * Narration across every process of a recipe (Cook mode): step ids are recipe-wide
 * ({@link recipeStepId}), and each request goes to that step's own process. Steps in `silent`
 * (e.g. checks) are never narrated; a process that isn't saved yet (a temporary negative id) has
 * no narration to fetch. The processes are the ones the walkthrough opened with (it mounts per opening).
 * One that can't be read leaves only its own steps without a voice.
 */
const recipeWideList = (recipeId: number, steps: PlayerStep[], silent: ReadonlySet<string>) => {
  const processIds = [...new Set(steps.map((step) => splitRecipeStepId(step.id).processId))].filter((id) => id > 0)
  return async () => {
    const perProcess = await Promise.allSettled(processIds.map(async (processId) =>
      (await StepNarrationApi.list(recipeId, processId)).map((narration) => ({ ...narration, stepId: recipeStepId(processId, narration.stepId) }))))
    const read = perProcess.flatMap((result) => (result.status === 'fulfilled' ? [result.value] : []))
    const failed = perProcess.find((result) => result.status === 'rejected')
    if (failed && read.length === 0) throw failed.reason
    return [...read.flat().filter((narration) => !silent.has(narration.stepId)), ...[...silent].map(silentNarration)]
  }
}

/** Cook mode's voice in another language than English; it is listed for the whole recipe at once. */
const translatedList = (recipeId: number, language: string, silent: ReadonlySet<string>) => async () =>
  [...await CookTranslationApi.voice(recipeId, language), ...[...silent].map(silentNarration)]

export type UseNarrationPlayerOptions = {
  recipeId: number
  /**
   * The process whose steps are narrated, or null for a recipe-wide walkthrough (Cook mode), whose
   * step ids are then {@link recipeStepId}s spanning several processes.
   */
  processId: number | null
  steps: PlayerStep[]
  /** Steps that are never narrated (recipe-wide mode only), e.g. checks. */
  silentStepIds?: readonly string[]
  /** The language of the voice, when it isn't English (recipe-wide mode only). */
  language?: string
  /**
   * Resolves once the editor's pending changes are saved (true) or could not be (false). Narration
   * is generated from the *saved* step text, so nothing is requested from the backend before this
   * settles — otherwise a just-edited step would be narrated from its previous text.
   */
  ready?: Promise<boolean> | null
  /** Settles once a step's picture is here; its narration waits for it. */
  pictureOf?: (stepId: string) => Promise<void>
}

export type UseNarrationPlayerResult = {
  player: NarrationPlayer
  state: NarrationPlayerState
  /** Narration cannot be fetched at all (e.g. the process has never been saved). */
  unavailable: boolean
  /** The editor's latest changes could not be saved, so narration may lag what is on screen. */
  syncWarning: boolean
}

/**
 * One NarrationPlayer for the lifetime of the calling component (the slideshow mounts per opening,
 * and the canvas around it remounts per process, so the ids never change underneath it).
 */
export function useNarrationPlayer({
  recipeId, processId, steps, silentStepIds, language, ready, pictureOf,
}: UseNarrationPlayerOptions): UseNarrationPlayerResult {
  const unavailable = !(recipeId > 0 && (processId == null || processId > 0))
  const [{ player, gate, narrations }] = useState(() => {
    const gate = (ready ?? Promise.resolve(true)).catch(() => false)
    const narrations = createPreparedNarrations()
    const list = language ? translatedList(recipeId, language, new Set(silentStepIds)) : processId == null
      ? recipeWideList(recipeId, steps, new Set(silentStepIds))
      : () => StepNarrationApi.list(recipeId, processId)
    const source: NarrationSource | null = unavailable ? null : {
      list: async () => {
        await gate
        return (await list()).map(narrations.listed)
      },
      prepare: async (narration) => {
        const [prepared] = await Promise.all([narrations.prepare(narration), pictureOf?.(narration.stepId)])
        return prepared
      },
    }
    return {
      gate,
      narrations,
      player: new NarrationPlayer({ steps, source, audio: createHtmlNarrationAudio(), initial: loadPrefs() }),
    }
  })
  const [syncWarning, setSyncWarning] = useState(false)
  const stepsKey = steps.map((step) => `${step.id}\u0000${step.text ?? ''}`).join('\u0001')

  useEffect(() => {
    let active = true
    void gate.then((ok) => {
      if (active) setSyncWarning(!ok)
    })
    void player.init()
    const unsubscribe = player.subscribe(() => {
      const { narrationEnabled, muted, playbackRate } = player.getState()
      savePrefs({ narrationEnabled, muted, playbackRate })
    })
    return () => {
      active = false
      unsubscribe()
      player.halt()
      narrations.clear()
    }
  }, [player, gate, narrations])

  useEffect(() => {
    player.setSteps(steps)
    // Keyed on content, not array identity: the parent rebuilds the array on every render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [player, stepsKey])

  const state = useSyncExternalStore(player.subscribe, player.getState)

  return { player, state, unavailable, syncWarning }
}
