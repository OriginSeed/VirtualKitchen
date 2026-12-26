import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  clearAllDrafts,
  clearDraft,
  clearRecipeDrafts,
  DRAFT_TTL_MS,
  draftKeys,
  readDraft,
  writeDraft,
  type DraftStorage,
} from '../src/shared/drafts/draftStore.ts'

/** An in-memory Storage with the same surface localStorage has. */
class MemoryStorage implements DraftStorage {
  private items = new Map<string, string>()
  failWrites = false
  get length() { return this.items.size }
  key(index: number) { return Array.from(this.items.keys())[index] ?? null }
  getItem(key: string) { return this.items.get(key) ?? null }
  setItem(key: string, value: string) {
    if (this.failWrites) throw new Error('QuotaExceededError')
    this.items.set(key, value)
  }
  removeItem(key: string) { this.items.delete(key) }
  keys() { return Array.from(this.items.keys()) }
}

const NOW = Date.parse('2026-10-06T12:00:00Z')

describe('form drafts', () => {
  it('keeps a draft until it is cleared', () => {
    const storage = new MemoryStorage()
    writeDraft(draftKeys.newRecipe(), { name: 'Boiled eggs' }, storage, NOW)
    assert.deepEqual(readDraft(draftKeys.newRecipe(), storage, NOW + 1000), { name: 'Boiled eggs' })

    clearDraft(draftKeys.newRecipe(), storage)
    assert.equal(readDraft(draftKeys.newRecipe(), storage, NOW), undefined)
  })

  it('keeps drafts of different recipes and forms apart', () => {
    const storage = new MemoryStorage()
    writeDraft(draftKeys.nutrition(1), { servings: 2 }, storage, NOW)
    writeDraft(draftKeys.nutrition(2), { servings: 6 }, storage, NOW)
    writeDraft(draftKeys.newRecipe(), { name: 'Soup' }, storage, NOW)
    assert.deepEqual(readDraft(draftKeys.nutrition(1), storage, NOW), { servings: 2 })
    assert.deepEqual(readDraft(draftKeys.nutrition(2), storage, NOW), { servings: 6 })
    assert.deepEqual(readDraft(draftKeys.newRecipe(), storage, NOW), { name: 'Soup' })
  })

  it('drops drafts nobody came back to', () => {
    const storage = new MemoryStorage()
    writeDraft(draftKeys.newRecipe(), { title: 'Curry' }, storage, NOW)
    assert.equal(readDraft(draftKeys.newRecipe(), storage, NOW + DRAFT_TTL_MS + 1), undefined)
    assert.equal(storage.length, 0, 'the expired draft is removed, not just ignored')
  })

  it('tolerates corrupt entries, a full store and no store at all', () => {
    const storage = new MemoryStorage()
    storage.setItem('vk.draft.v1.newRecipe', '{not json')
    assert.equal(readDraft(draftKeys.newRecipe(), storage, NOW), undefined)

    storage.failWrites = true
    assert.doesNotThrow(() => writeDraft(draftKeys.newRecipe(), { title: 'x' }, storage, NOW))

    assert.equal(readDraft(draftKeys.newRecipe(), null, NOW), undefined)
    assert.doesNotThrow(() => writeDraft(draftKeys.newRecipe(), 'x', null))
    assert.doesNotThrow(() => clearAllDrafts(null))
  })

  it('removes a deleted recipe\'s drafts only', () => {
    const storage = new MemoryStorage()
    writeDraft(draftKeys.nutrition(3), { calories: '200' }, storage, NOW)
    writeDraft('recipe.3.assistant', 'x', storage, NOW)
    writeDraft('recipe.30.assistant', 'keep me', storage, NOW)
    clearRecipeDrafts(3, storage)
    assert.deepEqual(storage.keys(), ['vk.draft.v1.recipe.30.assistant'], 'recipe 30 is not caught by the recipe 3 prefix')
  })

  it('clears every draft on logout but leaves other app data alone', () => {
    const storage = new MemoryStorage()
    storage.setItem('virtual-kitchen.session.token', 'token')
    writeDraft(draftKeys.newRecipe(), { title: 'Curry' }, storage, NOW)
    writeDraft(draftKeys.stepIngredient('n1'), { notes: 'finely' }, storage, NOW)
    clearAllDrafts(storage)
    assert.deepEqual(storage.keys(), ['virtual-kitchen.session.token'])
  })

  it('can prune only the expired drafts', () => {
    const storage = new MemoryStorage()
    writeDraft(draftKeys.nutrition(1), 'old', storage, NOW - DRAFT_TTL_MS - 1)
    writeDraft(draftKeys.nutrition(2), 'fresh', storage, NOW)
    clearAllDrafts(storage, { onlyExpired: true, now: NOW })
    assert.deepEqual(storage.keys(), ['vk.draft.v1.recipe.2.nutrition'])
  })
})
