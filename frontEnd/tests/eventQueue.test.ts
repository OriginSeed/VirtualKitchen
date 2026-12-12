import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  attributionFrom,
  EventQueue,
  FLUSH_AT,
  MAX_BATCH,
  MAX_QUEUED,
  normalizePath,
  type QueuedEvent,
} from '../src/shared/analytics/eventQueue.ts'

const event = (n: number): QueuedEvent => ({ name: 'page.viewed', props: { n }, sessionId: 'session-1', ts: 't' })

describe('event queue', () => {
  it('asks for a flush once enough events are queued', () => {
    const queue = new EventQueue(async () => {})
    for (let i = 1; i < FLUSH_AT; i++) assert.equal(queue.push(event(i)), false)
    assert.equal(queue.push(event(FLUSH_AT)), true)
  })

  it('sends in batches and empties the queue', async () => {
    const sent: number[] = []
    const queue = new EventQueue(async (batch) => { sent.push(batch.length) })
    for (let i = 0; i < MAX_BATCH + 7; i++) queue.push(event(i))
    await queue.flush()
    assert.deepEqual(sent, [MAX_BATCH, 7])
    assert.equal(queue.size, 0)
  })

  it('drops a failed batch instead of retrying forever', async () => {
    const queue = new EventQueue(async () => { throw new Error('offline') })
    queue.push(event(1))
    await queue.flush()
    assert.equal(queue.size, 0)
  })

  it('keeps only the newest events when it overflows', () => {
    const queue = new EventQueue(async () => {})
    for (let i = 0; i < MAX_QUEUED + 10; i++) queue.push(event(i))
    assert.equal(queue.size, MAX_QUEUED)
  })
})

describe('page paths', () => {
  it('replaces ids so pages group together', () => {
    assert.equal(normalizePath('/kitchen/recipes/42/tool/editor'), '/kitchen/recipes/:id/tool/editor')
    assert.equal(normalizePath('/kitchen/recipe-orders/7'), '/kitchen/recipe-orders/:id')
    assert.equal(normalizePath('/kitchen/discover'), '/kitchen/discover')
  })

  it('never keeps a shared recipe token', () => {
    assert.equal(normalizePath('/r/Xk9_aBcD-ef'), '/r/:token')
    assert.equal(normalizePath('/r/Xk9_aBcD-ef/print'), '/r/:token/print')
  })
})

describe('attribution', () => {
  it('keeps campaign params and the referrer host only', () => {
    assert.deepEqual(
      attributionFrom('?utm_source=newsletter&utm_medium=email&x=1', 'https://news.example.org/a/b?q=secret', 'app.example.com'),
      { utm_source: 'newsletter', utm_medium: 'email', referrer_host: 'news.example.org' },
    )
  })

  it('ignores internal navigation and visits without campaign info', () => {
    assert.equal(attributionFrom('', 'https://app.example.com/kitchen', 'app.example.com'), null)
    assert.equal(attributionFrom('', '', 'app.example.com'), null)
  })
})
