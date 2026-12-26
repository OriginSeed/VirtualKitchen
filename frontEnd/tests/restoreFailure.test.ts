import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { isTemporaryFailure } from '../src/app/session/restoreFailure.ts'

const failure = (name: string, status?: number) => Object.assign(new Error('x'), { name, status })

describe('isTemporaryFailure', () => {
  it('keeps the login when the server could not answer', () => {
    assert.equal(isTemporaryFailure(failure('NetworkError')), true)
    for (const status of [429, 500, 502, 503, 504]) assert.equal(isTemporaryFailure(failure('ApiError', status)), true, String(status))
  })

  it('gives the login up when the server refused it, or the account has no kitchen', () => {
    for (const status of [401, 403, 404]) assert.equal(isTemporaryFailure(failure('ApiError', status)), false, String(status))
    assert.equal(isTemporaryFailure(new Error('No kitchen found for this user')), false)
    assert.equal(isTemporaryFailure(undefined), false)
  })
})
