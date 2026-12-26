import { StepNarrationApi } from '../../../api/narrationApi'
import { fetchFile } from '../../../shared/fetchFile'
import { loadSpeech } from '../walkthrough/narration/loadSpeech'
import { NARRATION_PACE } from '../walkthrough/narration/narrationPlayer'
import { SPEECH_SAMPLE_RATE, speedUpSpeech } from '../walkthrough/narration/speechAudio'
import { createClipPicture, type ClipPicture } from './clipRenderer'
import { buildClipTimeline, buildClipTrack, type ClipNarration, type ClipSlide, type ClipTimeline } from './clipTimeline'

export type LoadedClip = {
  timeline: ClipTimeline
  pictures: Map<string, ClipPicture>
  /** Every narration on one track as long as the clip; silent where there is none. */
  track: Float32Array<ArrayBuffer>
  hasNarration: boolean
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
  await Promise.all([
    ...imageUrls.map((url) => step((async () => {
      const blob = await (await fetchFile(url, signal)).blob()
      pictures.set(url, createClipPicture(await createImageBitmap(blob)))
    })())),
    ...spoken.map((narration) => step((async () => {
      const speech = await loadSpeech(narration.audioUrl as string, narration.text ?? '', signal)
      // The pace of Cook mode, so a recipe sounds the same in both.
      const samples = speedUpSpeech(speech.samples, SPEECH_SAMPLE_RATE, NARRATION_PACE)
      audio.set(narration.stepId, samples)
      narrations.set(narration.stepId, { text: speech.text, durationSeconds: samples.length / SPEECH_SAMPLE_RATE })
    })())),
  ])
  signal.throwIfAborted()

  const timeline = buildClipTimeline(recipeName, slides, narrations)
  return { timeline, pictures, track: buildClipTrack(timeline, audio, SPEECH_SAMPLE_RATE), hasNarration: audio.size > 0 }
}
