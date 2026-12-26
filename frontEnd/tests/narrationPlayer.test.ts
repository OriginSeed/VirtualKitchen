import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  NARRATION_PACE,
  NarrationPlayer,
  type NarrationAudio,
  type NarrationPlayerOptions,
  type NarrationSource,
  type PlayerStep,
} from '../src/features/recipe-tool/walkthrough/narration/narrationPlayer.ts'
import type { StepNarration } from '../src/types/narration.ts'
import { FakeClock, deferred, flushMicrotasks } from './fakeClock.ts'

/** Records what the player does to the audio element and lets the test fire its events. */
class FakeAudio implements NarrationAudio {
  src: string | null = null
  playing = false
  muted = false
  rate = 1
  rewinds = 0
  loads: string[] = []
  rejectNextPlay: Error | null = null
  private handlers: { onEnded: () => void; onError: () => void } | null = null

  load(url: string) {
    this.src = url
    this.loads.push(url)
  }
  play() {
    if (this.rejectNextPlay) {
      const error = this.rejectNextPlay
      this.rejectNextPlay = null
      return Promise.reject(error)
    }
    this.playing = true
    return Promise.resolve()
  }
  pause() {
    this.playing = false
  }
  rewind() {
    this.rewinds += 1
  }
  stop() {
    this.playing = false
    this.src = null
  }
  setMuted(muted: boolean) {
    this.muted = muted
  }
  setPlaybackRate(rate: number) {
    this.rate = rate
  }
  setHandlers(handlers: { onEnded: () => void; onError: () => void }) {
    this.handlers = handlers
  }
  seeks: number[] = []
  seek(seconds: number) {
    this.seeks.push(seconds)
  }
  getProgress() {
    return { currentTime: 0, duration: Number.NaN }
  }
  subscribeProgress() {
    return () => {}
  }
  /** The narration reached its end. */
  end() {
    this.playing = false
    this.handlers?.onEnded()
  }
  fail() {
    this.handlers?.onError()
  }
}

const ready = (stepId: string): StepNarration => ({
  stepId, status: 'READY', narratable: true, audioUrl: `https://audio.example/${stepId}.wav`,
})
const generating = (stepId: string): StepNarration => ({ stepId, status: 'GENERATING', narratable: true })
const missing = (stepId: string): StepNarration => ({ stepId, status: 'NOT_GENERATED', narratable: true })

/**
 * A backend whose narration state the test sets per step; counts every call. It can only be read: the player's
 * source has no way to generate narration, so playing can never spend credits on it.
 */
class FakeSource implements NarrationSource {
  narrations = new Map<string, StepNarration>()
  listCalls = 0

  async list() {
    this.listCalls += 1
    return Array.from(this.narrations.values())
  }
}

const STEPS: PlayerStep[] = [
  { id: 'a', text: 'Heat the oil' },
  { id: 'b', text: 'Add the onions' },
  { id: 'c', text: 'Stir until golden brown and fragrant' },
]

const setup = (overrides: Partial<NarrationPlayerOptions> = {}) => {
  const clock = new FakeClock()
  const audio = new FakeAudio()
  const source = new FakeSource()
  const player = new NarrationPlayer({
    steps: STEPS,
    source,
    audio,
    dwellMs: 500,
    minStepMs: 0,
    silentDwellMinMs: 2000,
    silentMsPerWord: 400,
    pollMs: 1000,
    generationTimeoutMs: 10_000,
    now: () => clock.now,
    setTimer: clock.setTimer,
    clearTimer: clock.clearTimer,
    ...overrides,
  })
  return { clock, audio, source, player, state: () => player.getState() }
}

describe('NarrationPlayer', () => {
  it('plays each step and advances when its narration ends, stopping after the last step', async () => {
    const { clock, audio, source, player, state } = setup()
    for (const step of STEPS) source.narrations.set(step.id, ready(step.id))
    await player.init()

    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'playing')
    assert.equal(audio.src, 'https://audio.example/a.wav')

    audio.end()
    assert.equal(state().phase, 'ended')
    assert.equal(state().index, 0, 'waits for the dwell before moving on')
    await clock.advance(500)
    assert.equal(state().index, 1)
    assert.equal(state().phase, 'playing')
    assert.equal(audio.src, 'https://audio.example/b.wav')

    audio.end()
    await clock.advance(500)
    audio.end()
    await clock.advance(500)

    assert.equal(state().index, 2)
    assert.equal(state().finished, true)
    assert.equal(state().autoplay, false)
  })

  it('keeps a step with very little to say on screen long enough to take in', async () => {
    const { clock, audio, source, player, state } = setup({ minStepMs: 2200 })
    for (const step of STEPS) source.narrations.set(step.id, ready(step.id))
    await player.init()
    player.play()
    await clock.advance(900)
    audio.end()
    await clock.advance(1299)
    assert.equal(state().index, 0)
    await clock.advance(1)
    assert.equal(state().index, 1)

    await clock.advance(4000)
    audio.end()
    await clock.advance(500)
    assert.equal(state().index, 2, 'a longer one is followed after the usual pause')
  })

  it('pauses and resumes the same audio without reloading it', async () => {
    const { audio, source, player, state } = setup()
    source.narrations.set('a', ready('a'))
    await player.init()
    player.play()
    await flushMicrotasks()

    player.pause()
    assert.equal(state().phase, 'paused')
    assert.equal(state().autoplay, false)
    assert.equal(audio.playing, false)

    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'playing')
    assert.equal(audio.loads.length, 1, 'resume continues the loaded audio')
  })

  it('replays the current narration from the start', async () => {
    const { audio, source, player, state } = setup()
    source.narrations.set('a', ready('a'))
    await player.init()
    player.play()
    await flushMicrotasks()
    audio.end()

    player.replay()
    await flushMicrotasks()
    assert.equal(state().phase, 'playing')
    assert.equal(audio.rewinds, 1)
    assert.equal(audio.loads.length, 1)
  })

  it('seeks only while the narration is playing or paused', async () => {
    const { audio, source, player } = setup()
    source.narrations.set('a', ready('a'))
    await player.init()

    player.seek(3)
    assert.deepEqual(audio.seeks, [], 'nothing loaded yet')

    player.play()
    await flushMicrotasks()
    player.seek(3)
    player.pause()
    player.seek(-2)
    assert.deepEqual(audio.seeks, [3, 0], 'negative positions clamp to the start')

    player.play()
    await flushMicrotasks()
    audio.end()
    player.seek(1)
    assert.deepEqual(audio.seeks, [3, 0], 'ignored once ended, so the advance dwell is untouched')
  })

  it('keeps advancing while muted, because muted audio still ends', async () => {
    const { clock, audio, source, player, state } = setup()
    for (const step of STEPS) source.narrations.set(step.id, ready(step.id))
    await player.init()
    player.setMuted(true)
    player.play()
    await flushMicrotasks()

    assert.equal(audio.muted, true)
    assert.equal(state().phase, 'playing')
    audio.end()
    await clock.advance(500)
    assert.equal(state().index, 1)
  })

  it('changes speed on the audio element only, without any backend call', async () => {
    const { audio, source, player, state } = setup()
    source.narrations.set('a', ready('a'))
    await player.init()
    player.play()
    await flushMicrotasks()
    const listCalls = source.listCalls

    assert.equal(audio.rate, NARRATION_PACE, 'normal speed is a little livelier than recorded')
    player.setPlaybackRate(1.2)
    await flushMicrotasks()

    assert.equal(audio.rate, 1.2 * NARRATION_PACE)
    assert.equal(state().playbackRate, 1.2)
    assert.equal(state().phase, 'playing')
    assert.equal(source.listCalls, listCalls)
    assert.equal(audio.loads.length, 1, 'the same audio keeps playing; nothing is regenerated or reloaded')
  })

  it('never generates narration: a step without it is shown for a reading-time dwell', async () => {
    const { clock, audio, source, player, state } = setup()
    source.narrations.set('a', missing('a'))
    await player.init()
    const listCalls = source.listCalls

    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'unavailable')
    assert.equal(audio.src, null)
    await clock.advance(2000)
    assert.equal(state().index, 1, 'the slideshow moves on without audio')
    assert.equal(source.listCalls, listCalls, 'nothing was asked of the backend while playing')
  })

  it('waits for narration that is already being generated, then plays it', async () => {
    const { clock, audio, source, player, state } = setup()
    source.narrations.set('a', generating('a'))
    await player.init()

    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'generating')

    await clock.advance(1000)
    assert.equal(state().phase, 'generating', 'still generating after the first poll')

    source.narrations.set('a', ready('a'))
    await clock.advance(1000)
    assert.equal(state().phase, 'playing')
    assert.equal(audio.src, 'https://audio.example/a.wav')
  })

  it('treats narration that is out of date as missing, without regenerating it', async () => {
    const { clock, source, player, state } = setup()
    source.narrations.set('a', { stepId: 'a', status: 'STALE', narratable: true })
    await player.init()

    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'unavailable')
    await clock.advance(2000)
    assert.equal(state().index, 1)
  })

  it('falls back to a reading-time dwell when narration failed', async () => {
    const { clock, source, player, state } = setup()
    source.narrations.set('a', { stepId: 'a', status: 'FAILED', narratable: true, failureReason: 'quota exceeded' })
    await player.init()

    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'failed')
    assert.equal(state().failureReason, 'quota exceeded')

    await clock.advance(1999)
    assert.equal(state().index, 0)
    await clock.advance(1)
    assert.equal(state().index, 1, 'a failed step never stalls the slideshow')
  })

  it('gives up on generation that takes too long', async () => {
    const { clock, source, player, state } = setup()
    source.narrations.set('a', generating('a'))
    await player.init()
    player.play()
    await flushMicrotasks()

    await clock.advance(12_000)
    assert.equal(state().phase === 'failed' || state().index > 0, true)
  })

  it('stops the current audio on next/previous and narrates the new step in play mode', async () => {
    const { audio, source, player, state } = setup()
    for (const step of STEPS) source.narrations.set(step.id, ready(step.id))
    await player.init()
    player.play()
    await flushMicrotasks()

    player.next()
    await flushMicrotasks()
    assert.equal(state().index, 1)
    assert.equal(audio.src, 'https://audio.example/b.wav')
    assert.equal(state().phase, 'playing')

    player.previous()
    await flushMicrotasks()
    assert.equal(state().index, 0)
    assert.equal(audio.src, 'https://audio.example/a.wav')
  })

  it('only shows the step when browsing outside play mode, and asks the backend for nothing', async () => {
    const { audio, source, player, state } = setup()
    await player.init()
    const listCalls = source.listCalls

    player.next()
    await flushMicrotasks()

    assert.equal(state().index, 1)
    assert.equal(state().phase, 'idle')
    assert.equal(audio.src, null)
    assert.equal(source.listCalls, listCalls)
  })

  it('ignores a late narration answer for a step the user already left', async () => {
    const { clock, audio, source, player, state } = setup()
    source.narrations.set('a', generating('a'))
    source.narrations.set('b', ready('b'))
    await player.init()
    player.play()
    await flushMicrotasks()

    // A's next poll answers late, after the user has moved on to B.
    const slow = deferred<StepNarration[]>()
    source.list = async () => {
      source.listCalls += 1
      return slow.promise
    }
    await clock.advance(1000)
    player.next()
    await flushMicrotasks()
    slow.resolve([ready('a'), ready('b')])
    await flushMicrotasks()

    assert.equal(state().index, 1)
    assert.equal(audio.src, 'https://audio.example/b.wav')
  })

  it('reports a browser autoplay block and resumes on the next Play', async () => {
    const { audio, source, player, state } = setup()
    source.narrations.set('a', ready('a'))
    await player.init()
    const blocked = new Error('play() failed because the user did not interact')
    blocked.name = 'NotAllowedError'
    audio.rejectNextPlay = blocked

    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'blocked')

    player.toggle()
    await flushMicrotasks()
    assert.equal(state().phase, 'playing')
  })

  it('treats a step without text as unavailable and moves on after the dwell', async () => {
    const { clock, source, player, state } = setup()
    source.narrations.set('a', { stepId: 'a', status: 'NOT_GENERATED', narratable: false })
    await player.init()

    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'unavailable')
    await clock.advance(2000)
    assert.equal(state().index, 1)
  })

  it('runs silently with narration off, and never calls the backend for it', async () => {
    const { clock, audio, source, player, state } = setup({ initial: { narrationEnabled: false } })
    source.narrations.set('a', missing('a'))
    await player.init()

    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'unavailable')
    assert.equal(audio.src, null)
    await clock.advance(2000)
    assert.equal(state().index, 1)
  })

  it('works without a narration source (unsaved process) as a timed slideshow', async () => {
    const { clock, player, state } = setup({ source: null })
    await player.init()
    player.play()
    await flushMicrotasks()

    assert.equal(state().phase, 'unavailable')
    await clock.advance(2000)
    assert.equal(state().index, 1)
  })

  it('fails over to the dwell when the audio file cannot be loaded', async () => {
    const { clock, audio, source, player, state } = setup()
    source.narrations.set('a', ready('a'))
    await player.init()
    player.play()
    await flushMicrotasks()

    audio.fail()
    assert.equal(state().phase, 'failed')
    await clock.advance(2000)
    assert.equal(state().index, 1)
  })

  it('waits for the narrations when Play is pressed before they are listed', async () => {
    const { audio, source, player, state } = setup()
    const listed = deferred<StepNarration[]>()
    source.list = () => {
      source.listCalls += 1
      return listed.promise
    }
    void player.init()
    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'loading')

    listed.resolve([ready('a')])
    await flushMicrotasks()
    assert.equal(state().phase, 'playing')
    assert.equal(audio.src, 'https://audio.example/a.wav')
    assert.equal(source.listCalls, 1, 'one request serves both')
  })

  it('says so when the narrations cannot be listed, goes on silently, and tries again at the next step', async () => {
    const { clock, audio, source, player, state } = setup()
    for (const step of STEPS) source.narrations.set(step.id, ready(step.id))
    const list = source.list.bind(source)
    source.list = () => Promise.reject(new Error('offline'))
    await player.init()

    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'failed')
    assert.equal(state().failureReason, 'The narration could not be loaded')

    source.list = list
    await clock.advance(2000)
    assert.equal(state().index, 1)
    assert.equal(state().phase, 'playing')
    assert.equal(audio.src, 'https://audio.example/b.wav')
  })

  it('shows the step without its voice when the audio never arrives', async () => {
    const { clock, audio, source, player, state } = setup({ loadTimeoutMs: 5000 })
    source.narrations.set('a', ready('a'))
    await player.init()
    audio.play = () => new Promise(() => {})

    player.play()
    await clock.advance(4999)
    assert.equal(state().phase, 'loading')
    await clock.advance(1)
    assert.equal(state().phase, 'failed')
    assert.equal(audio.src, null, 'a late start must not talk over the next step')
    await clock.advance(2000)
    assert.equal(state().index, 1)
  })

  it('has the audio of the coming steps prepared before they are reached', async () => {
    const asked: string[] = []
    const { clock, audio, source, player, state } = setup()
    for (const step of STEPS) source.narrations.set(step.id, ready(step.id))
    const slow = deferred()
    const prepare = async (narration: StepNarration): Promise<StepNarration> => {
      asked.push(narration.stepId)
      if (narration.stepId === 'a') await slow.promise
      return { ...narration, audioUrl: `blob:${narration.stepId}`, text: `tidy ${narration.stepId}` }
    }
    Object.assign(source, { prepare })
    await player.init()
    assert.deepEqual(asked, ['a', 'b', 'c'])

    player.play()
    await flushMicrotasks()
    assert.equal(state().phase, 'loading', 'waits for the prepared audio')
    slow.resolve()
    await flushMicrotasks()
    assert.equal(state().phase, 'playing')
    assert.equal(audio.src, 'blob:a')
    assert.equal(state().narrations.a.text, 'tidy a')

    audio.end()
    await clock.advance(500)
    assert.equal(audio.src, 'blob:b')
    assert.equal(asked.filter((id) => id === 'b').length, 1, 'prepared once')
  })

  it('starts prepared audio within the click, as some browsers require', async () => {
    const { audio, source, player } = setup()
    source.narrations.set('a', ready('a'))
    Object.assign(source, { prepare: async (narration: StepNarration) => ({ ...narration, audioUrl: 'blob:a' }) })
    await player.init()
    await flushMicrotasks()

    player.play()
    assert.equal(audio.playing, true)
  })

  it('restarts from the first step when played again after finishing', async () => {
    const { clock, audio, source, player, state } = setup()
    for (const step of STEPS) source.narrations.set(step.id, ready(step.id))
    await player.init()
    player.goTo(2)
    player.play()
    await flushMicrotasks()
    audio.end()
    await clock.advance(500)
    assert.equal(state().finished, true)

    player.play()
    await flushMicrotasks()
    assert.equal(state().index, 0)
    assert.equal(state().phase, 'playing')
  })
})
