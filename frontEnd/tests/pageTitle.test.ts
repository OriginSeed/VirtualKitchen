import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { pageTitle, pageTitleFor } from '../src/shared/a11y/pageTitle.ts'

describe('pageTitleFor', () => {
  it('names each kitchen page', () => {
    assert.equal(pageTitleFor('/kitchen'), 'Kitchen · Virtual Kitchen')
    assert.equal(pageTitleFor('/kitchen/pantry'), 'Pantry · Virtual Kitchen')
    assert.equal(pageTitleFor('/kitchen/pantry/equipment/'), 'Equipment · Pantry · Virtual Kitchen')
  })

  it('uses the app name alone on the landing page', () => {
    assert.equal(pageTitleFor('/'), 'Virtual Kitchen')
  })

  it('matches admin pages by prefix', () => {
    assert.equal(pageTitleFor('/kitchen/admin/ai-analytics/requests'), 'AI analytics · Admin · Virtual Kitchen')
    assert.equal(pageTitleFor('/kitchen/admin/users'), 'Users · Admin · Virtual Kitchen')
    assert.equal(pageTitleFor('/kitchen/admin/catalog'), 'Catalog · Admin · Virtual Kitchen')
    assert.equal(pageTitleFor('/kitchen/admin/starter-recipes'), 'Starter recipes · Admin · Virtual Kitchen')
  })

  it('leaves the Recipe Tool to set its own title from the recipe name', () => {
    assert.equal(pageTitleFor('/kitchen/recipes/22/tool/editor'), null)
    assert.equal(pageTitleFor('/kitchen/recipes'), 'Recipes · Virtual Kitchen')
  })

  it('gives shared recipes and unknown paths a title of their own', () => {
    assert.equal(pageTitleFor('/r/abc'), 'Shared recipe · Virtual Kitchen')
    assert.equal(pageTitleFor('/kitchen/nope'), 'Page not found · Virtual Kitchen')
    assert.equal(pageTitle(null), 'Virtual Kitchen')
  })
})
