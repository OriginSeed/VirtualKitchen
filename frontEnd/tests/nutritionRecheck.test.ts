import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { nutritionRecheckDelays } from '../src/features/recipe-tool/model/nutritionRecheck.ts'

const now = Date.parse('2026-12-23T18:00:00Z')

describe('looking again for nutrition estimates', () => {
  it('looks a few times, further apart, right after an incomplete calculation', () => {
    const delays = nutritionRecheckDelays({ complete: false, computedAt: '2026-12-23T17:59:50Z' }, now)
    assert.deepEqual(delays, [5_000, 15_000, 30_000])
  })

  it('does not look when nothing is on its way', () => {
    assert.deepEqual(nutritionRecheckDelays({ complete: true, computedAt: '2026-12-23T17:59:50Z' }, now), [])
    assert.deepEqual(nutritionRecheckDelays({ complete: false, computedAt: '2026-12-22T10:00:00Z' }, now), [])
    assert.deepEqual(nutritionRecheckDelays({ complete: false }, now), [])
    assert.deepEqual(nutritionRecheckDelays(null, now), [])
  })
})
