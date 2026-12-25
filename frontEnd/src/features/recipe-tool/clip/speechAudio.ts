/**
 * Speech tidying for the recipe clip, on plain mono samples (no Web Audio, so it runs in tests too): the silence
 * around a narration is cut, and it is played faster at its own pitch.
 */

/** Below this level (of 1) a window counts as silence: quieter than any speech, louder than a recording's hiss. */
const SILENCE_LEVEL = 0.015
const WINDOW_SECONDS = 0.01
/** Kept on both sides, so a soft first or last consonant isn't clipped. */
const PADDING_SECONDS = 0.04
/** The longest pause left between two sentences. */
const MAX_PAUSE_SECONDS = 0.24

/**
 * The speech without the silence before and after it, and with its long pauses shortened; empty when it is all
 * silence. Only silence is ever removed.
 */
export function trimSilence(samples: Float32Array, sampleRate: number): Float32Array {
  const size = Math.max(1, Math.round(sampleRate * WINDOW_SECONDS))
  const padding = Math.round(sampleRate * PADDING_SECONDS)
  const halfPause = Math.round((sampleRate * MAX_PAUSE_SECONDS) / 2)
  const kept: { start: number; end: number }[] = []
  for (let start = 0; start < samples.length; start += size) {
    const end = Math.min(samples.length, start + size)
    if (!samples.subarray(start, end).some((sample) => Math.abs(sample) >= SILENCE_LEVEL)) continue
    const last = kept[kept.length - 1]
    if (last && start - last.end <= halfPause * 2) last.end = end
    else kept.push({ start, end })
  }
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
