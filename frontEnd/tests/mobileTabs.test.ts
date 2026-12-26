import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { MOBILE_TABS, areaLinks, isFullScreenFlow, kitchenAreaOf, mobileTabOf } from '../src/features/kitchen/layout/kitchenSections.ts'

describe('mobileTabOf', () => {
  it('maps kitchen pages to their tab', () => {
    assert.equal(mobileTabOf('/kitchen'), 'home')
    assert.equal(mobileTabOf('/kitchen/'), 'home')
    assert.equal(mobileTabOf('/kitchen/recipes'), 'recipes')
    assert.equal(mobileTabOf('/kitchen/discover'), 'recipes')
    assert.equal(mobileTabOf('/kitchen/create'), 'create')
    for (const path of ['/kitchen/pantry', '/kitchen/pantry/equipment']) {
      assert.equal(mobileTabOf(path), 'pantry', path)
    }
    for (const path of ['/kitchen/settings', '/kitchen/credits', '/kitchen/admin/feedback']) {
      assert.equal(mobileTabOf(path), 'me', path)
    }
  })

  it('does not match look-alike paths', () => {
    assert.equal(mobileTabOf('/kitchen/recipesx'), null)
    assert.equal(mobileTabOf('/kitchen/pantryx'), null)
    assert.equal(mobileTabOf('/kitchen/unknown'), null)
  })

  it('every tab except Me links somewhere', () => {
    assert.deepEqual(MOBILE_TABS.filter((item) => !item.to).map((item) => item.tab), ['me'])
  })
})

describe('the top bar', () => {
  it('has the same places as the phone tabs, and Admin for admins', () => {
    assert.deepEqual(areaLinks(false).map((link) => link.label), ['Kitchen', 'Recipes', 'Pantry'])
    assert.deepEqual(areaLinks(true).map((link) => link.label), ['Kitchen', 'Recipes', 'Pantry', 'Admin'])
  })

  it('highlights the place an address belongs to', () => {
    for (const link of areaLinks(true)) assert.equal(kitchenAreaOf(link.to), link.area)
    assert.equal(kitchenAreaOf('/kitchen/recipes/12/tool/process'), 'recipes')
    assert.equal(kitchenAreaOf('/kitchen/admin/config/models'), 'admin')
    assert.equal(kitchenAreaOf('/kitchen/settings'), 'account')
    assert.equal(kitchenAreaOf('/kitchen/administrator'), null)
  })
})

describe('isFullScreenFlow', () => {
  it('covers creating a recipe and the recipe tool only', () => {
    assert.equal(isFullScreenFlow('/kitchen/create'), true)
    assert.equal(isFullScreenFlow('/kitchen/recipes/12/tool'), true)
    assert.equal(isFullScreenFlow('/kitchen/recipes/12/tool/process'), true)
    assert.equal(isFullScreenFlow('/kitchen/recipes'), false)
    assert.equal(isFullScreenFlow('/kitchen'), false)
    assert.equal(isFullScreenFlow('/kitchen/recipes/12/toolbox'), false)
  })
})
