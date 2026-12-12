import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { normalizePath } from '../src/shared/analytics/eventQueue.ts'
import { replayBlockedOn, scrubEvent } from '../src/shared/analytics/replayPolicy.ts'

describe('replay blocked pages', () => {
  it('never records sign-in, settings, payments, orders, admin or shared links', () => {
    for (const path of [
      '/auth',
      '/r/abc123',
      '/kitchen/settings',
      '/kitchen/credits',
      '/kitchen/recipe-orders/7/payment',
      '/kitchen/admin/config/models',
    ]) {
      assert.equal(replayBlockedOn(path), true, path)
    }
  })

  it('records the rest of the kitchen', () => {
    for (const path of ['/', '/kitchen', '/kitchen/recipes', '/kitchen/recipes/42/tool/editor', '/kitchen/discover',
      '/kitchen/settingsx', '/kitchen/authors']) {
      assert.equal(replayBlockedOn(path), false, path)
    }
  })
})

describe('scrubEvent', () => {
  it('reduces URLs to route patterns and drops referrers', () => {
    const scrubbed = scrubEvent({
      event: '$snapshot',
      properties: {
        $current_url: 'https://kitchen.test/kitchen/recipes/42/tool?q=chicken#step',
        $pathname: '/r/secretToken?x=1',
        $referrer: 'https://mail.example.test/inbox/123',
        $referring_domain: 'mail.example.test',
        $session_id: 'abc',
      },
      $set_once: { $initial_current_url: 'https://kitchen.test/r/secretToken', $initial_referrer: 'x' },
    }, normalizePath)

    assert.deepEqual(scrubbed.properties, {
      $current_url: 'https://kitchen.test/kitchen/recipes/:id/tool',
      $pathname: '/r/:token',
      $session_id: 'abc',
    })
    assert.deepEqual(scrubbed.$set_once, {})
    assert.equal(scrubbed.$set, undefined)
  })
})
