/**
 * Tidies a recorded narration for Cook mode and the clip, on plain mono samples (no Web Audio, so it runs in tests too):
 * dead air and filler are cut. The clip also mixes it at a faster pace here, which an audio element does by itself.
 */
import { withoutClosingFiller } from './spokenText.ts'

/** Plenty for speech, and what the narrations are recorded at. */
export const SPEECH_SAMPLE_RATE = 24_000

/** Below this level (of 1) a window counts as silence: quieter than any speech, louder than a recording's hiss. */
const SILENCE_LEVEL = 0.015
const WINDOW_SECONDS = 0.01
/** Kept on both sides, so a soft first or last consonant isn't clipped. */
const PADDING_SECONDS = 0.04
/** The longest pause left between two sentences: an unhurried breath. Recordings now and then leave over a second. */
const MAX_PAUSE_SECONDS = 0.5
/** A pause this long can be the end of a sentence. */
const SENTENCE_PAUSE_SECONDS = 0.25

type Stretch = { start: number; end: number }

/** Where somebody is speaking: the stretches between silences longer than `maxPause` samples. */
const speechIn = (samples: Float32Array, sampleRate: number, maxPause: number): Stretch[] => {
  const size = Math.max(1, Math.round(sampleRate * WINDOW_SECONDS))
  const stretches: Stretch[] = []
  for (let start = 0; start < samples.length; start += size) {
    const end = Math.min(samples.length, start + size)
    if (!samples.subarray(start, end).some((sample) => Math.abs(sample) >= SILENCE_LEVEL)) continue
    const last = stretches[stretches.length - 1]
    if (last && start - last.end <= maxPause) last.end = end
    else stretches.push({ start, end })
  }
  return stretches
}

/**
 * The speech up to the end of the sentence that `share` (0 to 1) of the script reaches, found by the pause that follows
 * it. All of it when no pause is near enough to be sure.
 */
const upToSentenceEnd = (samples: Float32Array, sampleRate: number, share: number): Float32Array => {
  const stretches = speechIn(samples, sampleRate, Math.round(sampleRate * SENTENCE_PAUSE_SECONDS))
  const total = stretches.reduce((sum, { start, end }) => sum + end - start, 0)
  // Talking time follows the length of the text closely; the pauses in between don't, so they aren't counted.
  const tolerance = Math.max(sampleRate * 0.6, total * 0.12)
  let spoken = 0
  let best: { at: number; pause: number } | null = null
  for (let i = 0; i < stretches.length - 1; i += 1) {
    spoken += stretches[i].end - stretches[i].start
    const pause = stretches[i + 1].start - stretches[i].end
    if (Math.abs(spoken - total * share) <= tolerance && pause > (best?.pause ?? 0)) best = { at: stretches[i].end, pause }
  }
  return best ? samples.subarray(0, best.at + Math.round(sampleRate * PADDING_SECONDS)) : samples
}

/**
 * The speech without the silence before and after it, and with its long pauses shortened; empty when it is all
 * silence. Only silence is ever removed.
 */
export function trimSilence(samples: Float32Array, sampleRate: number): Float32Array {
  const padding = Math.round(sampleRate * PADDING_SECONDS)
  const halfPause = Math.round((sampleRate * MAX_PAUSE_SECONDS) / 2)
  const kept = speechIn(samples, sampleRate, halfPause * 2)
  // Each stretch of speech keeps half a pause on either side; the very first and last only a little.
  const parts = kept.map(({ start, end }, index) => samples.subarray(
    Math.max(0, start - (index === 0 ? padding : halfPause)),
    Math.min(samples.length, end + (index === kept.length - 1 ? padding : halfPause)),
  ))
  const result = new Float32Array(parts.reduce((length, part) => length + part.length, 0))
  let at = 0
  for (const part of parts) {
    result.set(part, at)
    at += part.length
  }
  return result
}

/** A recorded script without its dead air and closing filler, and the words that are left. */
export function tidySpeech(samples: Float32Array, sampleRate: number, script: string): { samples: Float32Array; text: string } {
  const { text, share } = withoutClosingFiller(script)
  const said = share < 1 ? upToSentenceEnd(samples, sampleRate, share) : samples
  return { samples: trimSilence(said, sampleRate), text: said.length < samples.length ? text : script }
}

/** The samples as a WAV file (16 bits, one channel), which every browser plays. */
export function encodeWav(samples: Float32Array, sampleRate: number): Uint8Array<ArrayBuffer> {
  const headerBytes = 44
  const file = new Uint8Array(headerBytes + samples.length * 2)
  const view = new DataView(file.buffer)
  const text = (at: number, value: string) => [...value].forEach((letter, i) => view.setUint8(at + i, letter.charCodeAt(0)))
  text(0, 'RIFF')
  view.setUint32(4, file.length - 8, true)
  text(8, 'WAVEfmt ')
  view.setUint32(16, 16, true) // size of the format block
  view.setUint16(20, 1, true) // plain PCM
  view.setUint16(22, 1, true) // one channel
  view.setUint32(24, sampleRate, true)
  view.setUint32(28, sampleRate * 2, true) // bytes a second
  view.setUint16(32, 2, true) // bytes a sample
  view.setUint16(34, 16, true) // bits a sample
  text(36, 'data')
  view.setUint32(40, samples.length * 2, true)
  samples.forEach((sample, i) => {
    view.setInt16(headerBytes + i * 2, Math.round(Math.max(-1, Math.min(1, sample)) * 0x7fff), true)
  })
  return file
}

const FRAME_SECONDS = 0.04
const SEARCH_SECONDS = 0.01

/** How alike `length` samples at `a` and `b` are; `stride` looks at every nth only, for a first rough pass. */
const similarity = (samples: Float32Array, a: number, b: number, length: number, stride: number) => {
  let product = 0
  let energy = 1e-9
  for (let i = 0; i < length; i += stride) {
    product += samples[a + i] * samples[b + i]
    energy += samples[b + i] * samples[b + i]
  }
  return product / Math.sqrt(energy)
}

/**
 * Speech `speed` times faster at the same pitch. Resampling would raise the voice, so short overlapping frames are
 * taken from further and further ahead in the original and faded into each other; each frame is shifted by up to a
 * few milliseconds to where its wave lines up best with the previous one (the overlap-add technique known as WSOLA).
 */
export function speedUpSpeech(samples: Float32Array, sampleRate: number, speed: number): Float32Array {
  const hop = Math.round((sampleRate * FRAME_SECONDS) / 2)
  const frame = hop * 2
  const search = Math.round(sampleRate * SEARCH_SECONDS)
  if (speed === 1 || samples.length < frame + search * 2) return samples

  const length = Math.round(samples.length / speed)
  const output = new Float32Array(length + frame)
  const lastStart = samples.length - frame
  output.set(samples.subarray(0, hop))
  // Where the previous frame came from: carrying straight on from it would be seamless, so that is what to match.
  let previous = 0
  for (let at = hop; at < length; at += hop) {
    const wanted = Math.min(lastStart, Math.round((at - hop) * speed) + hop)
    const natural = Math.min(lastStart, previous + hop)
    let best = wanted
    let bestScore = Number.NEGATIVE_INFINITY
    const consider = (candidate: number, stride: number) => {
      if (candidate < 0 || candidate > lastStart) return
      const score = similarity(samples, natural, candidate, hop, stride)
      if (score > bestScore) {
        bestScore = score
        best = candidate
      }
    }
    for (let offset = -search; offset <= search; offset += 4) consider(wanted + offset, 4)
    const rough = best
    bestScore = Number.NEGATIVE_INFINITY
    for (let offset = -3; offset <= 3; offset += 1) consider(rough + offset, 1)

    for (let i = 0; i < hop; i += 1) {
      const fade = i / hop
      output[at + i] = samples[natural + i] * (1 - fade) + samples[best + i] * fade
    }
    previous = best
  }
  return output.subarray(0, length)
}
