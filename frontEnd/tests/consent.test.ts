import { beforeEach, describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  analyticsAllowed,
  applyGpcDefault,
  DEFAULT_POLICY_VERSION,
  getConsent,
  replayAllowed,
  setConsent,
  setConsentStorage,
  setCurrentPolicyVersion,
  subscribeConsent,
} from '../src/shared/privacy/consent.ts'

function memoryStorage() {
  const data = new Map<string, string>()
  return {
    getItem: (key: string) => data.get(key) ?? null,
    setItem: (key: string, value: string) => { data.set(key, value) },
    removeItem: (key: string) => { data.delete(key) },
    data,
  }
}

describe('consent', () => {
  let storage: ReturnType<typeof memoryStorage>

  beforeEach(() => {
    storage = memoryStorage()
    setConsentStorage(storage)
    setCurrentPolicyVersion(DEFAULT_POLICY_VERSION)
  })

  it('tracks nothing until the visitor chooses', () => {
    assert.equal(getConsent(), null)
    assert.equal(analyticsAllowed(), false)
  })

  it('remembers the choice, and replay needs analytics', () => {
    setConsent(true, true, 'banner')
    assert.equal(analyticsAllowed(), true)
    assert.equal(replayAllowed(), true)

    setConsent(false, true, 'settings')
    assert.equal(analyticsAllowed(), false)
    assert.equal(replayAllowed(), false)
  })

  it('asks again when the privacy policy changes', () => {
    setConsent(true, false, 'banner')
    setCurrentPolicyVersion('2099-01-01')
    assert.equal(getConsent(), null)
    assert.equal(analyticsAllowed(), false)
  })

  it('ignores a corrupted stored value', () => {
    storage.data.set('virtual-kitchen.consent', '{not json')
    assert.equal(getConsent(), null)
    storage.data.set('virtual-kitchen.consent', JSON.stringify({ analytics: 'yes' }))
    assert.equal(getConsent(), null)
  })

  it('treats Global Privacy Control as essential only, once', () => {
    assert.equal(applyGpcDefault({ globalPrivacyControl: true }), true)
    assert.deepEqual([getConsent()?.analytics, getConsent()?.source], [false, 'gpc'])
    // An explicit opt-in afterwards wins, and GPC does not overwrite it.
    setConsent(true, false, 'settings')
    assert.equal(applyGpcDefault({ globalPrivacyControl: true }), false)
    assert.equal(analyticsAllowed(), true)
  })

  it('does nothing without the GPC signal', () => {
    assert.equal(applyGpcDefault({}), false)
    assert.equal(getConsent(), null)
  })

  it('tells listeners about changes', () => {
    const seen: (boolean | undefined)[] = []
    const stop = subscribeConsent((choice) => seen.push(choice?.analytics))
    setConsent(true, false, 'banner')
    setConsent(false, false, 'settings')
    stop()
    setConsent(true, false, 'settings')
    assert.deepEqual(seen, [true, false])
  })
})
