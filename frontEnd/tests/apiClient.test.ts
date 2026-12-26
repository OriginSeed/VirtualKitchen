import { afterEach, beforeEach, describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { apiGet, apiGetBlob, ApiError, NetworkError } from '../../packages/core/src/api/client.ts'
import {
  configureTokenStorage, expireSession, getStoredToken, onSessionExpired, setStoredToken, tokenUserId,
} from '../../packages/core/src/api/authToken.ts'

const realFetch = globalThis.fetch
const answerWith = (answer: (init: RequestInit) => Response | Promise<Response>) => {
  globalThis.fetch = (async (_url: unknown, init: RequestInit) => answer(init)) as typeof fetch
}
const isNetworkError = (code: string) => (error: unknown) => error instanceof NetworkError && error.code === code

/** A body that sends its first part, then does what `then` says. */
const halfAnswer = (then: (controller: ReadableStreamDefaultController) => void) => new Response(new ReadableStream({
  start(controller) {
    controller.enqueue(new TextEncoder().encode('{"data": [1, '))
    then(controller)
  },
}))

beforeEach(() => configureTokenStorage({ load: () => null, save: () => {}, clear: () => {} }))
afterEach(() => { globalThis.fetch = realFetch })

describe('an answer from the server', () => {
  it('is its data, or null when it has none', async () => {
    answerWith(() => new Response('{"success": true, "data": [1, 2]}'))
    assert.deepEqual(await apiGet('/x'), [1, 2])
    answerWith(() => new Response(null, { status: 204 }))
    assert.equal(await apiGet('/x'), null)
  })

  it('that breaks off halfway is a failure, not "nothing"', async () => {
    answerWith(() => halfAnswer((controller) => controller.error(new TypeError('terminated'))))
    await assert.rejects(apiGet('/x'), isNetworkError('NETWORK'))
    answerWith(() => new Response('{"data": [1, '))
    await assert.rejects(apiGet('/x'), isNetworkError('NETWORK'))
  })

  it('that stops coming is given up after the time limit', async () => {
    const stalling = (init: RequestInit) => halfAnswer((controller) => {
      init.signal?.addEventListener('abort', () => controller.error(init.signal?.reason))
    })
    answerWith(stalling)
    await assert.rejects(apiGet('/x', { timeout: 20 }), isNetworkError('TIMEOUT'))
    await assert.rejects(apiGetBlob('/x', { timeout: 20 }), isNetworkError('TIMEOUT'))
  })

  it('no longer wanted by the caller is not reported as a network problem', async () => {
    const caller = new AbortController()
    answerWith((init) => new Promise((_, reject) => { init.signal?.addEventListener('abort', () => reject(init.signal?.reason)) }))
    const asked = apiGet('/x', { signal: caller.signal })
    caller.abort()
    await assert.rejects(asked, { name: 'AbortError' })
  })
})

describe('a rejected login', () => {
  const refuse = (code?: string) => () => new Response(JSON.stringify({ message: 'no', code }), { status: 401 })

  it('ends the session once', async () => {
    let ended = 0
    const stop = onSessionExpired(() => { ended += 1 })
    setStoredToken('old')
    answerWith(refuse())
    await Promise.all([1, 2, 3].map(() => assert.rejects(apiGet('/x'), ApiError)))
    stop()
    assert.equal(ended, 1)
    assert.equal(getStoredToken(), null)
  })

  it('does not end the session of whoever signed in meanwhile', async () => {
    setStoredToken('old')
    answerWith(() => {
      setStoredToken('new')
      return refuse()()
    })
    await assert.rejects(apiGet('/x'), ApiError)
    assert.equal(getStoredToken(), 'new')
    expireSession('old')
    assert.equal(getStoredToken(), 'new')
  })

  it('by another service is an ordinary error', async () => {
    setStoredToken('mine')
    answerWith(refuse('AI_UNAVAILABLE'))
    await assert.rejects(apiGet('/x'), ApiError)
    assert.equal(getStoredToken(), 'mine')
  })
})

describe('whose token it is', () => {
  it('is read from the token, or unknown', () => {
    const token = `h.${btoa(JSON.stringify({ sub: '42' })).replace(/=+$/, '')}.s`
    assert.equal(tokenUserId(token), 42)
    assert.equal(tokenUserId('nonsense'), null)
    assert.equal(tokenUserId(null), null)
  })
})
