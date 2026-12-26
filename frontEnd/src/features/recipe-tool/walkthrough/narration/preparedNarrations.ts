import type { StepNarration } from '../../../../types/narration'
import { loadSpeech } from './loadSpeech'
import { encodeWav, SPEECH_SAMPLE_RATE } from './speechAudio'
import { withoutClosingFiller } from './spokenText'

/**
 * The narrations of an open walkthrough, fetched and tidied ahead of their step and kept until `clear`, so a step starts
 * speaking the moment it shows.
 */
export function createPreparedNarrations() {
  /** What each recording says word for word, by its address. */
  const scripts = new Map<string, string>()
  const prepared = new Map<string, Promise<StepNarration>>()
  let files: string[] = []
  let closing = new AbortController()

  const load = async (narration: StepNarration, url: string, script: string, signal: AbortSignal): Promise<StepNarration> => {
    const { samples, text } = await loadSpeech(url, script, signal)
    signal.throwIfAborted()
    if (samples.length === 0) throw new Error('The recording is silent')
    const audioUrl = URL.createObjectURL(new Blob([encodeWav(samples, SPEECH_SAMPLE_RATE)], { type: 'audio/wav' }))
    files.push(audioUrl)
    return { ...narration, text, audioUrl, mimeType: 'audio/wav', durationSeconds: samples.length / SPEECH_SAMPLE_RATE }
  }

  return {
    /** A narration as listed by the backend, showing only the words that will be heard. */
    listed(narration: StepNarration): StepNarration {
      if (!narration.text) return narration
      if (narration.audioUrl) scripts.set(narration.audioUrl, narration.text)
      return { ...narration, text: withoutClosingFiller(narration.text).text }
    },

    /** The narration with its audio here; the recording as it is when it can't be tidied. */
    prepare(narration: StepNarration): Promise<StepNarration> {
      const url = narration.audioUrl
      const script = url ? scripts.get(url) : undefined
      if (!url || script == null) return Promise.resolve(narration)
      const known = prepared.get(url)
      if (known) return known
      const work = load(narration, url, script, closing.signal).catch(() => ({ ...narration, text: script }))
      prepared.set(url, work)
      return work
    },

    /** Forgets everything and frees its memory; it can be used again afterwards. */
    clear() {
      closing.abort()
      closing = new AbortController()
      for (const file of files) URL.revokeObjectURL(file)
      files = []
      prepared.clear()
    },
  }
}
