import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  buildClipTimeline, buildClipTrack, CARD_SECONDS, captionPhrases, sceneIndexAt, type ClipSlide,
} from '../src/features/recipe-tool/clip/clipTimeline.ts'
import { MIN_STEP_SECONDS, NARRATION_PACE, STEP_PAUSE_SECONDS } from '../src/features/recipe-tool/walkthrough/narration/narrationPlayer.ts'
import { encodeWav, SPEECH_SAMPLE_RATE, speedUpSpeech, tidySpeech, trimSilence } from '../src/features/recipe-tool/walkthrough/narration/speechAudio.ts'
import { withoutClosingFiller } from '../src/features/recipe-tool/walkthrough/narration/spokenText.ts'

const RATE = SPEECH_SAMPLE_RATE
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
    near(timeline.duration, CARD_SECONDS * 2 + 4 + STEP_PAUSE_SECONDS + 2 + 2, 1e-9)
  })

  it('gives a narrated step its narration, and a silent one time to read', () => {
    assert.ok(a.audioStart != null && a.audioStart > a.start && a.audioStart + 4 < a.end)
    assert.equal(b.audioStart, undefined)
    assert.deepEqual(b.captions.map((caption) => caption.text), ['Drain them.'])
    const wordy = buildClipTimeline('x', [{ id: '1:z', title: '', instruction: 'word '.repeat(60) }], new Map())
    assert.equal(wordy.scenes[1].end - wordy.scenes[1].start, 3)
  })

  it('shows a step with very little to say long enough to take in', () => {
    const [, short] = buildClipTimeline('x', slides, new Map([['1:a', { text: 'Boil them.', durationSeconds: 0.8 }]])).scenes
    near(short.end - short.start, MIN_STEP_SECONDS, 1e-9)
    near(short.captions[0].end - short.captions[0].start, 0.8, 1e-9)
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
const tone = (hertz: number, seconds: number) => Float32Array.from({ length: Math.round(seconds * RATE) }, (_, i) => {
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

describe('closing filler', () => {
  const left = (script: string) => withoutClosingFiller(script).text

  it('leaves out that something is ready', () => {
    assert.equal(left('Chop the tomato. Your chopped tomato is ready.'), 'Chop the tomato.')
    assert.equal(left('Roughly chop the onions. The chopped onions are ready for the masala base.'), 'Roughly chop the onions.')
    assert.equal(left('Mince the garlic finely; it is ready to stir into the soup.'), 'Mince the garlic finely.')
    assert.equal(left('Cut the paneer into 1-inch cubes. You should have evenly sized cubes ready to soak.'), 'Cut the paneer into 1-inch cubes.')
    assert.equal(left('Drain them well. They’re ready. Your potatoes are ready to fry.'), 'Drain them well.')
  })

  it('keeps what the cook has to hear', () => {
    for (const script of [
      'Turn the potatoes now and then. They are ready when tender and lightly browned.',
      'Boil two eggs for nine minutes. They are ready to cool once the boiling time is up.',
      'Slice the green chili. Your sliced green chili is ready; remove its seeds beforehand if you want less heat.',
      'Chop the coriander leaves. Keep them ready to garnish the curry.',
      'Heat the oil in a pan. Once the fat is hot, you are ready to add the spices.',
      'Scatter the leaves over the curry. Your paneer butter masala is ready to serve hot.',
      'Serve hot.',
      'Your onions are ready.',
      '',
    ]) assert.equal(left(script), script)
  })
})

describe('narration audio', () => {
  /** Speech-like stretches with silences in between, in seconds: speech, silence, speech, ... */
  const recording = (...seconds: number[]) => {
    const samples = new Float32Array(Math.round(seconds.reduce((sum, part) => sum + part, 0) * RATE))
    let at = 0
    seconds.forEach((part, index) => {
      if (index % 2 === 0) samples.set(tone(180, part), at)
      at += Math.round(part * RATE)
    })
    return samples
  }

  it('cuts the silence around speech and shortens long pauses, keeping short ones', () => {
    const spoken = (pause: number) => trimSilence(recording(0, 0.5, 0.5, pause, 0.5, 1), RATE).length / RATE
    near(spoken(1.2), 0.5 + 0.5 + 0.5 + 0.08, 0.03, 'long pause')
    near(spoken(0.4), 0.5 + 0.4 + 0.5 + 0.08, 0.03, 'short pause')
    assert.equal(trimSilence(new Float32Array(RATE), RATE).length, 0)
  })

  it('cuts a closing filler sentence at the pause before it', () => {
    const script = 'Chop the tomato. Your chopped tomato is ready.'
    // A comma's worth of pause inside the filler must not be mistaken for the end of the first sentence.
    const { samples, text } = tidySpeech(recording(1, 0.45, 1.2, 0.26, 0.7), RATE, script)
    assert.equal(text, 'Chop the tomato.')
    near(samples.length / RATE, 1.04, 0.03)
  })

  it('leaves the recording whole when it is not clear where the filler starts', () => {
    const script = 'Chop the tomato. Your chopped tomato is ready.'
    const noPause = tidySpeech(recording(3), RATE, script)
    assert.equal(noPause.text, script)
    near(noPause.samples.length / RATE, 3, 0.03)
    const elsewhere = tidySpeech(recording(2.7, 0.4, 0.3), RATE, script)
    assert.equal(elsewhere.text, script)
    near(elsewhere.samples.length / RATE, 3.4, 0.03)
  })

  it('writes a WAV file browsers can play', () => {
    const file = encodeWav(Float32Array.from([0, 1, -1, 2]), RATE)
    const view = new DataView(file.buffer)
    assert.equal(new TextDecoder().decode(file.slice(0, 4)), 'RIFF')
    assert.equal(view.getUint32(4, true), file.length - 8)
    assert.equal(view.getUint32(24, true), RATE)
    assert.equal(view.getUint32(40, true), 8)
    assert.deepEqual([44, 46, 48, 50].map((at) => view.getInt16(at, true)), [0, 32767, -32767, 32767])
  })

  it('speeds speech up without raising its pitch or its volume', () => {
    const samples = tone(180, 2)
    const faster = speedUpSpeech(samples, RATE, NARRATION_PACE)
    near(faster.length / RATE, 2 / NARRATION_PACE, 0.01, 'length')
    near(pitchOf(faster), pitchOf(samples), 3, 'pitch')
    const rms = (values: Float32Array) => Math.sqrt(values.reduce((sum, value) => sum + value * value, 0) / values.length)
    near(rms(faster), rms(samples), 0.02, 'volume')
  })

  it('leaves audio too short to stretch as it is', () => {
    const blip = tone(180, 0.02)
    assert.equal(speedUpSpeech(blip, RATE, NARRATION_PACE), blip)
  })
})
