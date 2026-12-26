import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { claimLocalWork, clearLocalWork } from '../src/app/session/localWork.ts'
import { adoptCreateDraft, createDraftKey } from '../src/features/create-recipe/model/createDraftStore.ts'
import { draftKeys, readDraft, writeDraft, type DraftStorage } from '../src/shared/drafts/draftStore.ts'

class MemoryStorage implements DraftStorage {
  private items = new Map<string, string>()
  get length() { return this.items.size }
  key(index: number) { return [...this.items.keys()][index] ?? null }
  getItem(key: string) { return this.items.get(key) ?? null }
  setItem(key: string, value: string) { this.items.set(key, value) }
  removeItem(key: string) { this.items.delete(key) }
  keys() { return [...this.items.keys()] }
}

const RECOVERY = 'recipeTool.recovery.v1.3.page'

describe('work a user leaves in the browser', () => {
  const storageOf = (userId: number) => {
    const storage = new MemoryStorage()
    claimLocalWork(userId, storage)
    writeDraft('newRecipe', { title: 'Dal' }, storage)
    storage.setItem(RECOVERY, '{}')
    return storage
  }

  it('is there when the same user signs back in', () => {
    const storage = storageOf(7)
    claimLocalWork(7, storage)
    assert.deepEqual(readDraft('newRecipe', storage), { title: 'Dal' })
    assert.ok(storage.getItem(RECOVERY))
  })

  it('is gone when someone else does, or after logging out', () => {
    const storage = storageOf(7)
    claimLocalWork(8, storage)
    assert.equal(readDraft('newRecipe', storage), undefined)
    assert.equal(storage.getItem(RECOVERY), null)

    const left = storageOf(7)
    clearLocalWork(left)
    assert.deepEqual(left.keys(), [])
  })

  it('from before anyone was remembered stays', () => {
    const storage = new MemoryStorage()
    writeDraft('newRecipe', { title: 'Dal' }, storage)
    claimLocalWork(7, storage)
    assert.deepEqual(readDraft('newRecipe', storage), { title: 'Dal' })
  })
})

describe('the Create form in several tabs', () => {
  const NOW = Date.parse('2026-12-26T10:00:00Z')

  it('starts empty while another tab works on its own', () => {
    const storage = new MemoryStorage()
    writeDraft(createDraftKey('a'), { title: 'Dal' }, storage, NOW)
    adoptCreateDraft('b', new Set(['a']), storage, NOW)
    assert.equal(readDraft(createDraftKey('b'), storage, NOW), undefined)
    assert.deepEqual(readDraft(createDraftKey('a'), storage, NOW), { title: 'Dal' })
  })

  it('goes on with the newest form a closed tab left', () => {
    const storage = new MemoryStorage()
    writeDraft(draftKeys.newRecipe(), { title: 'Oldest' }, storage, NOW - 3000)
    writeDraft(createDraftKey('a'), { title: 'Dal' }, storage, NOW - 2000)
    writeDraft(createDraftKey('c'), { title: 'Rice' }, storage, NOW - 1000)
    adoptCreateDraft('b', new Set(['c']), storage, NOW)
    assert.deepEqual(readDraft(createDraftKey('b'), storage, NOW), { title: 'Dal' })
    assert.equal(readDraft(createDraftKey('a'), storage, NOW), undefined, 'moved, not copied')
  })

  it('keeps its own', () => {
    const storage = new MemoryStorage()
    writeDraft(createDraftKey('a'), { title: 'Dal' }, storage, NOW)
    writeDraft(createDraftKey('b'), { title: 'Rice' }, storage, NOW - 1000)
    adoptCreateDraft('b', new Set(), storage, NOW)
    assert.deepEqual(readDraft(createDraftKey('b'), storage, NOW), { title: 'Rice' })
  })
})
