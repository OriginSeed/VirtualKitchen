import { beforeEach, describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  analyticsAllowed,
  applyGpcDefault,
  DEFAULT_POLICY_VERSION,
  getConsent,
  reconcileConsent,
  replayAllowed,
  setConsent,
  setConsentAccount,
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

describe('the choice on sign-in', () => {
  const local = (over: object = {}) => ({
    analytics: false, replay: false, policyVersion: DEFAULT_POLICY_VERSION, source: 'banner' as const,
    decidedAt: '2026-12-20T10:00:00Z', ...over,
  })
  const account = (updatedAt: string | null) => ({ decided: updatedAt !== null, updatedAt })

  it('is the later one of the account and this browser', () => {
    assert.equal(reconcileConsent(local(), account('2026-12-19T10:00:00Z'), 7), 'save-local')
    assert.equal(reconcileConsent(local(), account('2026-12-21T10:00:00Z'), 7), 'use-account')
    assert.equal(reconcileConsent(null, account('2026-12-21T10:00:00Z'), 7), 'use-account')
  })

  it('is asked for when only someone else chose here', () => {
    assert.equal(reconcileConsent(local({ accountId: 8 }), account(null), 7), 'ask')
    assert.equal(reconcileConsent(local({ accountId: 8 }), account('2026-12-01T10:00:00Z'), 7), 'use-account')
    assert.equal(reconcileConsent(local({ accountId: 7 }), account(null), 7), 'save-local')
    assert.equal(reconcileConsent(null, account(null), 7), 'ask')
  })

  it('is not undone by the browser signal alone', () => {
    assert.equal(reconcileConsent(local({ source: 'gpc' }), account('2026-12-01T10:00:00Z'), 7), 'use-account')
    assert.equal(reconcileConsent(local({ source: 'gpc' }), account(null), 7), 'save-local')
  })

  it('remembers which account it was made with', () => {
    setConsentStorage(memoryStorage())
    setConsentAccount(7)
    setConsent(true, false, 'settings')
    assert.equal(getConsent()?.accountId, 7)
    setConsentAccount(null)
    setConsent(true, false, 'banner')
    assert.equal(getConsent()?.accountId, undefined)
  })
})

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
