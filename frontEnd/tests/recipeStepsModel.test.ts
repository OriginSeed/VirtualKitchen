import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { stepPictureOf, withoutStepPicture, withStepPictureOf } from '../../packages/core/src/recipe/model/stepPicture.ts'
import { buildStepOrder, comesBefore } from '../../packages/core/src/recipe/model/stepOrder.ts'
import { changedDetails } from '../../packages/core/src/recipe/model/changedDetails.ts'
import { ApiError } from '../../packages/core/src/api/client.ts'
import { deletingRecipe } from '../../packages/core/src/recipe/model/deletingRecipe.ts'

describe("a step's picture", () => {
  const nested = { step: {}, visualization: { assetId: 1, imageUrl: 'old.png' } }

  it('is read from either place, and the one the server wrote last wins', () => {
    assert.equal(stepPictureOf(nested)?.imageUrl, 'old.png')
    assert.equal(stepPictureOf({ ...nested, visualizationAssetId: 2, imageUrl: 'new.png' })?.imageUrl, 'new.png')
    assert.equal(stepPictureOf({ ...nested, visualizationAssetId: null, imageUrl: null }), undefined, 'taken away again')
    assert.equal(stepPictureOf(null), undefined)
  })

  it('is taken over from the server without touching the rest of the step', () => {
    const mine = { step: { title: 'My new words' }, imageUrl: 'old.png' }
    const updated = withStepPictureOf(mine, { step: { title: 'Old words' }, visualizationAssetId: 3, imageUrl: 'new.png' })
    assert.deepEqual(updated, { step: { title: 'My new words' }, visualizationAssetId: 3, imageUrl: 'new.png' })
    assert.equal(withStepPictureOf(mine, { imageUrl: 'old.png' }), mine, 'the same picture changes nothing')
    assert.deepEqual(withoutStepPicture(nested), { step: {} })
  })
})

describe('which step comes first', () => {
  const nodes = [{ id: 'c' }, { id: 'a' }, { id: 'b' }]

  it('follows the connections, whatever the order of the list', () => {
    const order = buildStepOrder(nodes, [{ source: 'a', target: 'b' }, { source: 'b', target: 'c' }])
    assert.ok(comesBefore(order, 'a', 'c'))
    assert.ok(!comesBefore(order, 'c', 'a'))
  })

  it('follows the list in a loop and for steps that are not connected', () => {
    const loop = buildStepOrder(nodes, [{ source: 'a', target: 'b' }, { source: 'b', target: 'a' }])
    assert.ok(comesBefore(loop, 'a', 'b'))
    assert.ok(!comesBefore(loop, 'b', 'a'))
    assert.ok(comesBefore(loop, 'c', 'a'))
  })
})

describe('changing or deleting a recipe that is open elsewhere', () => {
  it('sends only the details that were changed here', () => {
    assert.deepEqual(changedDetails({ name: 'Soup', description: null }, { name: 'Tomato soup', description: '' }), { name: 'Tomato soup' })
    assert.deepEqual(changedDetails({ name: 'Soup', description: 'Warm' }, { name: 'Soup', description: '' }), { description: '' })
  })

  it('counts a recipe that is already gone as deleted', async () => {
    const failing = (status: number) => Promise.reject(new ApiError('failed', status))
    await deletingRecipe(failing(404))
    await assert.rejects(deletingRecipe(failing(500)))
  })
})
