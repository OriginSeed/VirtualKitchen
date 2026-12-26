import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  buildClipTimeline, buildClipTrack, CARD_SECONDS, captionPhrases, sceneIndexAt, type ClipSlide,
} from '../src/features/recipe-tool/clip/clipTimeline.ts'
import { speedUpSpeech, trimSilence } from '../src/features/recipe-tool/clip/speechAudio.ts'

const RATE = 24_000
const near = (actual: number, expected: number, tolerance: number, message?: string) =>
  assert.ok(Math.abs(actual - expected) <= tolerance, `${message ?? 'value'}: ${actual} is not within ${tolerance} of ${expected}`)

const slides: ClipSlide[] = [
  { id: '1:a', title: 'Boil potatoes', instruction: 'Boil the potatoes.', imageUrl: '/1.png', stepNumber: 1 },
  { id: '1:b', title: 'Drain', instruction: 'Drain them.', imageUrl: '/1.png', stepNumber: 2 },
  { id: '1:check', title: '', instruction: 'Are they tender?', silent: true },
  { id: '2:c', title: 'Fry', instruction: 'Fry until golden.', stepNumber: 3 },
]
const narrations = new Map([['1:a', { text: 'Boil the potatoes until just tender.', durationSeconds: 4 }]])

describe('recipe clip timeline', () => {
  const timeline = buildClipTimeline('Potato fry', slides, narrations)
  const [title, a, b, c, end] = timeline.scenes

  it('runs title, steps, ending back to back, without the checks', () => {
    assert.deepEqual(timeline.scenes.map((scene) => scene.id), ['title', '1:a', '1:b', '2:c', 'end'])
    timeline.scenes.slice(1).forEach((scene, index) => assert.equal(scene.start, timeline.scenes[index].end))
    assert.equal(timeline.stepCount, 3)
    assert.equal(timeline.duration, end.end)
    near(timeline.duration, CARD_SECONDS * 2 + 4.35 + 2 + 2, 1e-9)
  })

  it('gives a narrated step its narration, and a silent one time to read', () => {
    assert.ok(a.audioStart != null && a.audioStart > a.start && a.audioStart + 4 < a.end)
    assert.equal(b.audioStart, undefined)
    assert.deepEqual(b.captions.map((caption) => caption.text), ['Drain them.'])
    const wordy = buildClipTimeline('x', [{ id: '1:z', title: '', instruction: 'word '.repeat(60) }], new Map())
    assert.equal(wordy.scenes[1].end - wordy.scenes[1].start, 3)
  })

  it('keeps one slow zoom across scenes in a row that share a picture', () => {
    // The title too: its cover is the picture of the steps that follow it here.
    for (const scene of [title, a, b]) assert.deepEqual([scene.imageStart, scene.imageEnd], [0, b.end])
    assert.deepEqual([c.imageStart, c.imageEnd], [c.start, c.end])
    assert.equal(title.imageUrl, '/1.png', 'the last picture there is becomes the cover')
  })

  it('finds the scene for any moment', () => {
    assert.equal(sceneIndexAt(timeline, 0), 0)
    assert.equal(sceneIndexAt(timeline, a.start), 1)
    assert.equal(sceneIndexAt(timeline, timeline.duration + 5), 4)
  })

  it('lays the narration on a track as long as the clip', () => {
    const track = buildClipTrack(timeline, new Map([['1:a', new Float32Array(4 * RATE).fill(0.5)]]), RATE)
    near(track.length / RATE, timeline.duration, 0.001)
    assert.equal(track[Math.round((a.start + 1) * RATE)], 0.5)
    assert.equal(track[Math.round((b.start + 1) * RATE)], 0)
  })

  it('counts the parts of one preparation as one step, as the recipe page does', () => {
    const parts = [{ id: '1:a', title: 'Boil', stepNumber: 1 }, { id: '1:b', title: 'Drain', stepNumber: 1 }]
    assert.equal(buildClipTimeline('x', parts, new Map()).stepCount, 1)
  })

  it('still works for a recipe without steps or pictures', () => {
    assert.equal(buildClipTimeline('Empty', [], new Map()).duration, CARD_SECONDS * 2)
  })
})

describe('clip captions', () => {
  it('breaks a script into short phrases without losing a word', () => {
    const text = 'Put the potato cubes in a saucepan and cover them with water. Boil them for 8 to 10 minutes, until they are just tender but still hold their shape.'
    const phrases = captionPhrases(text)
    assert.equal(phrases.join(' '), text)
    assert.ok(phrases.length > 2)
    for (const phrase of phrases) assert.ok(phrase.length <= 50, phrase)
  })

  it('never joins two sentences', () => {
    assert.deepEqual(captionPhrases('Stir. Serve hot.'), ['Stir.', 'Serve hot.'])
  })
})

/** A voice-like tone: a pitch with overtones. */
const tone = (hertz: number, seconds: number) => Float32Array.from({ length: seconds * RATE }, (_, i) => {
  const phase = (2 * Math.PI * hertz * i) / RATE
  return 0.3 * Math.sin(phase) + 0.15 * Math.sin(2 * phase) + 0.08 * Math.sin(3 * phase)
})

/** The pitch, from the shift at which the wave best repeats itself. */
const pitchOf = (samples: Float32Array) => {
  const from = Math.floor(samples.length / 2)
  let best = 0
  let bestScore = -Infinity
  for (let lag = Math.round(RATE / 400); lag <= Math.round(RATE / 100); lag += 1) {
    let score = 0
    for (let i = 0; i < 2400; i += 1) score += samples[from + i] * samples[from + i + lag]
    if (score > bestScore) [best, bestScore] = [lag, score]
  }
  return RATE / best
}

describe('clip narration audio', () => {
  it('cuts the silence around speech and shortens long pauses, keeping short ones', () => {
    const spoken = (pause: number) => {
      const samples = new Float32Array(RATE * 3)
      samples.set(tone(180, 0.5), RATE * 0.5)
      samples.set(tone(180, 0.5), Math.round(RATE * (1 + pause)))
      return trimSilence(samples, RATE).length / RATE
    }
    near(spoken(1), 0.5 + 0.24 + 0.5 + 0.08, 0.03, 'long pause')
    near(spoken(0.1), 0.5 + 0.1 + 0.5 + 0.08, 0.03, 'short pause')
    assert.equal(trimSilence(new Float32Array(RATE), RATE).length, 0)
  })

  it('speeds speech up without raising its pitch or its volume', () => {
    const samples = tone(180, 2)
    const faster = speedUpSpeech(samples, RATE, 1.25)
    near(faster.length / RATE, 1.6, 0.01, 'length')
    near(pitchOf(faster), pitchOf(samples), 3, 'pitch')
    const rms = (values: Float32Array) => Math.sqrt(values.reduce((sum, value) => sum + value * value, 0) / values.length)
    near(rms(faster), rms(samples), 0.02, 'volume')
  })

  it('leaves audio too short to stretch as it is', () => {
    const blip = tone(180, 0.02)
    assert.equal(speedUpSpeech(blip, RATE, 1.25), blip)
  })
})
