/**
 * The recipe clip's running order: a title, one scene per step and an ending, with when each one starts, what is said
 * over it and which caption shows when. Pure, so the player, the saved video and the tests all agree.
 */

import { MIN_STEP_SECONDS, STEP_PAUSE_SECONDS } from '../walkthrough/narration/narrationPlayer.ts'

/** The part of a Cook mode slide the clip uses (see buildCookModeSlides). */
export type ClipSlide = {
  id: string
  title: string
  instruction?: string
  imageUrl?: string
  stepNumber?: number
  /** Checks: a clip shows the cooking itself, so they are left out. */
  silent?: boolean
}

/** One step's narration as the clip plays it: what is said, and how long that takes. */
export type ClipNarration = { text: string; durationSeconds: number }

export type ClipCaption = { text: string; start: number; end: number }

export type ClipScene = {
  kind: 'title' | 'step' | 'end'
  /** The step's slide id, on step scenes. */
  id: string
  start: number
  end: number
  heading: string
  stepNumber?: number
  imageUrl?: string
  /** The whole stretch this picture stays up: steps in a row that share a picture share its slow zoom too. */
  imageStart: number
  imageEnd: number
  /** Where this step's narration starts, when it has any. */
  audioStart?: number
  captions: ClipCaption[]
}

export type ClipTimeline = { scenes: ClipScene[]; duration: number; stepCount: number }

export const CARD_SECONDS = 2.2
/** Narration waits for the picture to arrive, and lets the last word land before the next one: together Cook mode's
 *  pause between two steps. */
const LEAD_SECONDS = 0.15
const TAIL_SECONDS = STEP_PAUSE_SECONDS - LEAD_SECONDS
const SILENT_MIN_SECONDS = 2
const SILENT_MAX_SECONDS = 3
const SILENT_SECONDS_PER_WORD = 0.25
const CAPTION_MAX_CHARS = 44

const clean = (text: string | undefined) => (text ?? '').replace(/\s+/g, ' ').trim()

/** A script in caption-sized phrases: broken after punctuation where possible, otherwise between words. */
export function captionPhrases(text: string): string[] {
  const phrases: string[] = []
  for (const clause of clean(text).split(/(?<=[.!?;:,])\s+/).filter(Boolean)) {
    const previous = phrases[phrases.length - 1]
    // Short clauses read better together ("Drain them well, then set aside."), but never across sentences.
    if (previous && !/[.!?]$/.test(previous) && previous.length + clause.length < CAPTION_MAX_CHARS) {
      phrases[phrases.length - 1] = `${previous} ${clause}`
      continue
    }
    if (clause.length <= CAPTION_MAX_CHARS) {
      phrases.push(clause)
      continue
    }
    // Lines of even length, rather than full ones and a single word left over.
    const words = clause.split(' ')
    const target = clause.length / Math.ceil(clause.length / CAPTION_MAX_CHARS)
    let line = ''
    for (const word of words) {
      if (line && line.length + word.length / 2 > target) {
        phrases.push(line)
        line = word
      } else {
        line = line ? `${line} ${word}` : word
      }
    }
    if (line) phrases.push(line)
  }
  return phrases
}

/** Shares the time out by length: close to how long each phrase takes to say. */
const timedCaptions = (text: string, start: number, seconds: number): ClipCaption[] => {
  const phrases = captionPhrases(text)
  const total = phrases.reduce((sum, phrase) => sum + phrase.length, 0)
  let at = start
  return phrases.map((phrase) => {
    const end = at + (seconds * phrase.length) / total
    const caption = { text: phrase, start: at, end }
    at = end
    return caption
  })
}

export function buildClipTimeline(
  recipeName: string,
  slides: ClipSlide[],
  narrations: ReadonlyMap<string, ClipNarration>,
): ClipTimeline {
  const steps = slides.filter((slide) => !slide.silent)
  const card = (kind: 'title' | 'end', start: number, imageUrl?: string): ClipScene => ({
    kind, id: kind, start, end: start + CARD_SECONDS, heading: recipeName, imageUrl, imageStart: start, imageEnd: start + CARD_SECONDS, captions: [],
  })

  // The finished dish is the best cover, and the last picture is the closest thing to it.
  const cover = steps.findLast((slide) => slide.imageUrl)?.imageUrl
  const scenes: ClipScene[] = [card('title', 0, cover)]
  let at = CARD_SECONDS
  for (const slide of steps) {
    const narration = narrations.get(slide.id)
    const spoken = narration != null && narration.durationSeconds > 0
    const text = clean(narration?.text) || clean(slide.instruction) || clean(slide.title)
    const words = text ? text.split(' ').length : 0
    const seconds = spoken
      ? Math.max(MIN_STEP_SECONDS, LEAD_SECONDS + narration.durationSeconds + TAIL_SECONDS)
      : Math.min(SILENT_MAX_SECONDS, Math.max(SILENT_MIN_SECONDS, words * SILENT_SECONDS_PER_WORD))
    const end = at + seconds
    scenes.push({
      kind: 'step',
      id: slide.id,
      start: at,
      end,
      heading: clean(slide.title),
      stepNumber: slide.stepNumber,
      imageUrl: slide.imageUrl,
      imageStart: at,
      imageEnd: end,
      audioStart: spoken ? at + LEAD_SECONDS : undefined,
      captions: spoken
        ? timedCaptions(text, at + LEAD_SECONDS, narration.durationSeconds)
        // Nothing to follow, and too little time for several captions: one that can be read.
        : text ? [{ text, start: at, end }] : [],
    })
    at = end
  }
  scenes.push(card('end', at, cover))

  for (let first = 0; first < scenes.length;) {
    let last = first
    while (scenes[first].imageUrl && scenes[last + 1]?.imageUrl === scenes[first].imageUrl) last += 1
    for (let i = first; i <= last; i += 1) {
      scenes[i].imageStart = scenes[first].start
      scenes[i].imageEnd = scenes[last].end
    }
    first = last + 1
  }
  // Counted as the recipe page does: the parts of one preparation share a step number.
  const stepCount = new Set(steps.map((slide) => slide.stepNumber ?? slide.id)).size
  return { scenes, duration: at + CARD_SECONDS, stepCount }
}

/** The scene showing at `time`; the last one from the end on. */
export function sceneIndexAt(timeline: ClipTimeline, time: number): number {
  const index = timeline.scenes.findIndex((scene) => time < scene.end)
  return index < 0 ? timeline.scenes.length - 1 : index
}

/** The narrations laid out on one track as long as the clip, so sound and picture share a single clock. */
export function buildClipTrack(timeline: ClipTimeline, audio: ReadonlyMap<string, Float32Array>, sampleRate: number): Float32Array<ArrayBuffer> {
  const track = new Float32Array(Math.ceil(timeline.duration * sampleRate))
  for (const scene of timeline.scenes) {
    const samples = scene.audioStart == null ? undefined : audio.get(scene.id)
    if (samples && scene.audioStart != null) track.set(samples, Math.round(scene.audioStart * sampleRate))
  }
  return track
}
