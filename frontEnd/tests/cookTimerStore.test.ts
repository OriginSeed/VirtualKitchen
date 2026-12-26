import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { CookTimerStore } from '../src/features/recipe-tool/walkthrough/cookTimerStore.ts'
import { parseAmount } from '../../packages/core/src/format/parseAmount.ts'

const memory = () => {
  const items = new Map<string, string>()
  return {
    getItem: (key: string) => items.get(key) ?? null,
    setItem: (key: string, value: string) => { items.set(key, value) },
    removeItem: (key: string) => { items.delete(key) },
  }
}

const setup = (storage = memory(), startAt = 1_000_000) => {
  const clock = { now: startAt, ticks: new Set<() => void>() }
  const store = new CookTimerStore({
    storage,
    now: () => clock.now,
    everySecond: (tick) => { clock.ticks.add(tick); return () => { clock.ticks.delete(tick) } },
  })
  const pass = (ms: number) => { clock.now += ms; [...clock.ticks].forEach((tick) => tick()) }
  return { clock, store, storage, pass }
}
const rice = { stepId: '1:rice', label: 'Step 4', durationMs: 60_000 }

describe('step timers', () => {
  it('ring once when they run out, and the clock then rests', () => {
    const { clock, store, pass } = setup()
    const rang: string[] = []
    store.onFinish((timer) => rang.push(timer.label))
    store.start(rice)
    pass(59_000)
    assert.deepEqual(rang, [])
    pass(1_000)
    pass(1_000)
    assert.deepEqual(rang, ['Step 4'])
    assert.equal(clock.ticks.size, 0)
  })

  it('carry on after the page reloads, and ring for what was missed meanwhile', () => {
    const { store, storage, clock } = setup()
    store.start(rice)
    store.start({ ...rice, stepId: '1:onions', durationMs: 600_000 })

    const again = setup(storage, clock.now + 120_000)
    const rang: string[] = []
    again.store.onFinish((timer) => rang.push(timer.stepId))
    assert.deepEqual(rang, ['1:rice'])
    assert.ok(again.store.hasRunning())

    const third = setup(storage, clock.now + 130_000)
    third.store.onFinish((timer) => rang.push(timer.stepId))
    assert.deepEqual(rang, ['1:rice'], 'rung already')
  })

  it('that rang long ago are gone', () => {
    const { store, storage, clock } = setup()
    store.start(rice)
    assert.deepEqual(setup(storage, clock.now + 5 * 60 * 60_000).store.getState().timers, {})
  })

  it('can be paused, resumed and cleared', () => {
    const { store, pass } = setup()
    store.start(rice)
    store.pause(rice.stepId)
    assert.equal(store.hasRunning(), false)
    pass(100_000)
    store.resume(rice.stepId)
    assert.ok(store.hasRunning())
    store.clear(rice.stepId)
    assert.deepEqual(store.getState().timers, {})
  })
})

describe('an amount as it is typed', () => {
  it('may use a comma, and is nothing until it is a number', () => {
    assert.equal(parseAmount('1,5'), 1.5)
    assert.equal(parseAmount(' 0.5 '), 0.5)
    assert.equal(parseAmount('0.'), 0)
    assert.equal(parseAmount(''), null)
    assert.equal(parseAmount('-'), null)
    assert.equal(parseAmount('-2'), null)
    assert.equal(parseAmount('a few'), null)
  })
})
