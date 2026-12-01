import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  clearTimer, finishedBetween, formatCountdown, isFinished, isRunning, pauseTimer, remainingMs, resumeTimer, startTimer,
} from '../src/features/recipe-tool/walkthrough/cookTimers.ts'
import { roundQuantity, scaledAmount, scaleLabel } from '../src/features/recipe-tool/view/model/servingsScale.ts'
import type { RecipeIngredientLine } from '../src/features/recipe-tool/view/model/recipeView.ts'

const step = { stepId: '1:a', label: 'Step 1', durationMs: 60_000 }

describe('cook timers', () => {
  it('counts down from the start', () => {
    const timers = startTimer({}, step, 1_000)
    assert.equal(remainingMs(timers['1:a'], 31_000), 30_000)
    assert.equal(isRunning(timers['1:a'], 31_000), true)
    assert.equal(isFinished(timers['1:a'], 61_000), true)
    assert.equal(remainingMs(timers['1:a'], 90_000), 0)
  })

  it('pauses and resumes keeping the time left', () => {
    let timers = startTimer({}, step, 0)
    timers = pauseTimer(timers, '1:a', 20_000)
    assert.equal(timers['1:a'].endsAt, null)
    assert.equal(remainingMs(timers['1:a'], 999_999), 40_000)
    timers = resumeTimer(timers, '1:a', 100_000)
    assert.equal(remainingMs(timers['1:a'], 110_000), 30_000)
  })

  it('ignores pause/resume when they do not apply', () => {
    const timers = startTimer({}, step, 0)
    assert.equal(pauseTimer(timers, '1:a', 70_000), timers, 'already finished')
    assert.equal(resumeTimer(timers, '1:a', 10_000), timers, 'already running')
    assert.equal(pauseTimer(timers, 'missing', 0), timers)
  })

  it('reports each timer once, in the tick it finishes', () => {
    const timers = startTimer(startTimer({}, step, 0), { stepId: '1:b', label: 'Step 2', durationMs: 5_000 }, 0)
    assert.deepEqual(finishedBetween(timers, 0, 4_000).map((timer) => timer.stepId), [])
    assert.deepEqual(finishedBetween(timers, 4_000, 5_000).map((timer) => timer.stepId), ['1:b'])
    assert.deepEqual(finishedBetween(timers, 5_000, 6_000).map((timer) => timer.stepId), [])
    assert.deepEqual(finishedBetween(timers, 59_000, 61_000).map((timer) => timer.stepId), ['1:a'])
  })

  it('clears a timer', () => {
    const timers = startTimer({}, step, 0)
    assert.deepEqual(clearTimer(timers, '1:a'), {})
    assert.equal(clearTimer(timers, 'missing'), timers)
  })

  it('formats countdowns, rounding up', () => {
    assert.equal(formatCountdown(65_000), '1:05')
    assert.equal(formatCountdown(100), '0:01')
    assert.equal(formatCountdown(0), '0:00')
    assert.equal(formatCountdown(3_750_000), '1:02:30')
  })
})

describe('servings scale', () => {
  const line = (overrides: Partial<RecipeIngredientLine>): RecipeIngredientLine =>
    ({ key: 'k', name: 'Rice', icon: '🍚', amount: '200 g', preparations: [], quantity: 200, unit: 'g' as RecipeIngredientLine['unit'], customUnit: '', ...overrides })
  const format = (quantity: number, unit: string) => `${quantity} ${unit}`

  it('scales numeric amounts', () => {
    assert.equal(scaledAmount(line({}), 2, format), '400 g')
    assert.equal(scaledAmount(line({ quantity: 1 }), 0.5, format), '0.5 g')
  })

  it('keeps amounts it cannot scale', () => {
    assert.equal(scaledAmount(line({}), 1, format), '200 g')
    assert.equal(scaledAmount(line({ quantity: null, amount: 'to taste' }), 2, format), 'to taste')
    assert.equal(scaledAmount(line({ unit: undefined }), 2, format), '200 g')
  })

  it('rounds to two decimals', () => {
    assert.equal(roundQuantity(1 / 3), 0.33)
    assert.equal(roundQuantity(1.5), 1.5)
  })

  it('labels the scale as servings when known', () => {
    assert.equal(scaleLabel(2, 4), '8 servings')
    assert.equal(scaleLabel(0.5, 2), '1 serving')
    assert.equal(scaleLabel(0.5, null), '½×')
    assert.equal(scaleLabel(3), '3×')
  })
})
