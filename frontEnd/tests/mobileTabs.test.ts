import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { MOBILE_TABS, isFullScreenFlow, mobileTabOf } from '../src/features/kitchen/layout/kitchenSections.ts'

describe('mobileTabOf', () => {
  it('maps kitchen pages to their tab', () => {
    assert.equal(mobileTabOf('/kitchen'), 'home')
    assert.equal(mobileTabOf('/kitchen/'), 'home')
    assert.equal(mobileTabOf('/kitchen/recipes'), 'recipes')
    assert.equal(mobileTabOf('/kitchen/discover'), 'recipes')
    assert.equal(mobileTabOf('/kitchen/recipes', '?create=1'), 'create')
    for (const path of ['/kitchen/hub', '/kitchen/ingredients', '/kitchen/equipment', '/kitchen/shop', '/kitchen/orders']) {
      assert.equal(mobileTabOf(path), 'kitchen', path)
    }
    for (const path of ['/kitchen/settings', '/kitchen/credits', '/kitchen/admin/feedback']) {
      assert.equal(mobileTabOf(path), 'me', path)
    }
  })

  it('does not match look-alike paths', () => {
    assert.equal(mobileTabOf('/kitchen/recipesx'), null)
    assert.equal(mobileTabOf('/kitchen/shopping'), null)
    assert.equal(mobileTabOf('/kitchen/unknown'), null)
  })

  it('every tab except Me links somewhere', () => {
    assert.deepEqual(MOBILE_TABS.filter((item) => !item.to).map((item) => item.tab), ['me'])
  })
})

describe('isFullScreenFlow', () => {
  it('covers the recipe tool and recipe orders only', () => {
    assert.equal(isFullScreenFlow('/kitchen/recipes/12/tool'), true)
    assert.equal(isFullScreenFlow('/kitchen/recipes/12/tool/process'), true)
    assert.equal(isFullScreenFlow('/kitchen/recipe-orders/5/track'), true)
    assert.equal(isFullScreenFlow('/kitchen/recipes'), false)
    assert.equal(isFullScreenFlow('/kitchen'), false)
    assert.equal(isFullScreenFlow('/kitchen/recipes/12/toolbox'), false)
  })
})
