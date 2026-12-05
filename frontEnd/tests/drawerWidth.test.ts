import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  DRAWER_MAX_WIDTH, DRAWER_MIN_WIDTH, DRAWER_PAGE_GAP, clampDrawerWidth, widthForPointer,
} from '../src/features/assistant/model/drawerWidth.ts'

describe('assistant panel width', () => {
  it('never goes below the default width', () => {
    assert.equal(clampDrawerWidth(200, 1440), DRAWER_MIN_WIDTH)
    assert.equal(clampDrawerWidth(Number.NaN, 1440), DRAWER_MIN_WIDTH)
  })

  it('widens up to the cap, leaving room for the page', () => {
    assert.equal(clampDrawerWidth(700, 1440), 700)
    assert.equal(clampDrawerWidth(5000, 1920), DRAWER_MAX_WIDTH)
    assert.equal(clampDrawerWidth(5000, 900), 900 - DRAWER_PAGE_GAP)
    // A window too small to widen keeps the default.
    assert.equal(clampDrawerWidth(5000, 480), DRAWER_MIN_WIDTH)
  })

  it('follows the dragged left edge', () => {
    assert.equal(widthForPointer(840, 1440), 600)
    assert.equal(widthForPointer(1300, 1440), DRAWER_MIN_WIDTH)
  })
})
