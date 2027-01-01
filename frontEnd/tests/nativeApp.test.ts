import { afterEach, describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { isNativeApp } from '../src/platform/nativeApp.ts'

const page = globalThis as typeof globalThis & { Capacitor?: unknown }

describe('isNativeApp', () => {
  afterEach(() => { delete page.Capacitor })

  it('is false in a browser', () => {
    assert.equal(isNativeApp(), false)
  })

  it('is true inside the phone app', () => {
    page.Capacitor = { isNativePlatform: () => true }
    assert.equal(isNativeApp(), true)
  })

  it('is false when Capacitor is on a web page', () => {
    page.Capacitor = { isNativePlatform: () => false }
    assert.equal(isNativeApp(), false)
  })
})
