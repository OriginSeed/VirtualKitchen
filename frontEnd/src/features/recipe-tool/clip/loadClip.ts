import { StepNarrationApi } from '../../../api/narrationApi'
import { createClipPicture, type ClipPicture } from './clipRenderer'
import { buildClipTimeline, buildClipTrack, type ClipNarration, type ClipSlide, type ClipTimeline } from './clipTimeline'
import { speedUpSpeech, trimSilence } from './speechAudio'

/** Brisk but easy to follow; the narration is recorded at an unhurried pace. */
export const CLIP_SPEED = 1.25
/** Plenty for speech, and what the narrations are recorded at. */
export const CLIP_SAMPLE_RATE = 24_000

export type LoadedClip = {
  timeline: ClipTimeline
  pictures: Map<string, ClipPicture>
  /** Every narration on one track as long as the clip; silent where there is none. */
  track: Float32Array<ArrayBuffer>
  hasNarration: boolean
}

/**
 * The page may have cached a picture it showed without asking for cross-origin use, which the browser then refuses to
 * hand over here; asking the server again settles that.
 */
const fetchFile = async (url: string, signal: AbortSignal): Promise<Response> => {
  const response = await fetch(url, { signal }).catch(() => {
    signal.throwIfAborted()
    return fetch(url, { signal, cache: 'reload' })
  })
  if (!response.ok) throw new Error(`Unable to load ${response.status}`)
  return response
}

/** Everything the clip needs, loaded up front so it never stops to wait. A step whose picture or narration can't be
 *  loaded is shown without it. */
export async function loadClip(
  recipeId: number, recipeName: string, slides: ClipSlide[], signal: AbortSignal, onProgress: (fraction: number) => void,
): Promise<LoadedClip> {
  const steps = slides.filter((slide) => !slide.silent)
  // Slide ids are recipe-wide (`${processId}:${nodeId}`); a process that isn't saved yet has no narration.
  const processIds = [...new Set(steps.map((slide) => Number(slide.id.split(':')[0])))].filter((id) => id > 0)
  const listed = (await Promise.all(processIds.map(async (processId) =>
    (await StepNarrationApi.list(recipeId, processId, signal).catch(() => []))
      .map((narration) => ({ ...narration, stepId: `${processId}:${narration.stepId}` }))))).flat()
  signal.throwIfAborted()

  const stepIds = new Set(steps.map((slide) => slide.id))
  const spoken = listed.filter((narration) => stepIds.has(narration.stepId) && narration.status === 'READY' && narration.audioUrl)
  const imageUrls = [...new Set(steps.flatMap((slide) => slide.imageUrl ?? []))]

  let done = 0
  const step = <T,>(work: Promise<T>) => work.catch(() => undefined).finally(() => {
    done += 1
    onProgress(done / (spoken.length + imageUrls.length))
  })

  const pictures = new Map<string, ClipPicture>()
  const narrations = new Map<string, ClipNarration>()
  const audio = new Map<string, Float32Array>()
  // Only decodes; nothing is played through it.
  const decoder = new OfflineAudioContext(1, 1, CLIP_SAMPLE_RATE)
  await Promise.all([
    ...imageUrls.map((url) => step((async () => {
      const blob = await (await fetchFile(url, signal)).blob()
      pictures.set(url, createClipPicture(await createImageBitmap(blob)))
    })())),
    ...spoken.map((narration) => step((async () => {
      const response = await fetchFile(narration.audioUrl as string, signal)
      const decoded = await decoder.decodeAudioData(await response.arrayBuffer())
      const samples = speedUpSpeech(trimSilence(decoded.getChannelData(0), CLIP_SAMPLE_RATE), CLIP_SAMPLE_RATE, CLIP_SPEED)
      audio.set(narration.stepId, samples)
      narrations.set(narration.stepId, { text: narration.text ?? '', durationSeconds: samples.length / CLIP_SAMPLE_RATE })
    })())),
  ])
  signal.throwIfAborted()

  const timeline = buildClipTimeline(recipeName, slides, narrations)
  return { timeline, pictures, track: buildClipTrack(timeline, audio, CLIP_SAMPLE_RATE), hasNarration: audio.size > 0 }
}
