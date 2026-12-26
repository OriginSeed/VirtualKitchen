import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { formatCreditRange, secondsUntil } from '../src/features/recipe-tool/workflow/model/workflowView.ts'

describe('AI run credits and retries', () => {
  it('formats credit ranges without pretending to be exact', () => {
    assert.equal(formatCreditRange(20, 30), '~20–30 credits')
    assert.equal(formatCreditRange(5, 5), '~5 credits')
    assert.equal(formatCreditRange(1, 1), '~1 credit')
    assert.equal(formatCreditRange(0, 0), 'No credits')
  })

  it('counts down to when a retry is allowed', () => {
    const at = '2026-10-05T12:00:20Z'
    assert.equal(secondsUntil(at, Date.parse('2026-10-05T12:00:05Z')), 15)
    assert.equal(secondsUntil(at, Date.parse('2026-10-05T12:01:00Z')), 0)
    assert.equal(secondsUntil(null, Date.parse(at)), 0)
    assert.equal(secondsUntil('not a date', Date.parse(at)), 0)
  })
})
