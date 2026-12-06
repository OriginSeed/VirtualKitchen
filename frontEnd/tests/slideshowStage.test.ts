import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { nextStageView, stageKeyFor, type StageView } from '../src/features/recipe-tool/walkthrough/slideshowStage.ts'

const steps = [
  { id: 'a', imageUrl: '/img/panel-1.png' },
  { id: 'b', imageUrl: '/img/panel-1.png' },
  { id: 'c', imageUrl: '/img/panel-2.png' },
  { id: 'd' },
  { id: 'e' },
]
const keys = steps.map(stageKeyFor)
const start: StageView = { index: 0, stageKey: keys[0], direction: 'next', heldImage: false }

describe('slideshow stage', () => {
  it('gives consecutive steps with the same image the same stage, and image-less steps their own', () => {
    assert.equal(keys[0], keys[1])
    assert.notEqual(keys[1], keys[2])
    assert.notEqual(keys[3], keys[4])
  })

  it('holds the image (no new slide) when the next step shares it', () => {
    const view = nextStageView(start, 1, keys[1])
    assert.equal(view.stageKey, start.stageKey)
    assert.equal(view.direction, 'next')
    assert.equal(view.heldImage, true)
  })

  it('keeps the slide direction while going back within the same image', () => {
    const atB = nextStageView(start, 1, keys[1])
    const backToA = nextStageView(atB, 0, keys[0])
    assert.equal(backToA.direction, 'next')
    assert.equal(backToA.heldImage, true)
  })

  it('slides when the image changes, in the direction of travel', () => {
    const atC = nextStageView(nextStageView(start, 1, keys[1]), 2, keys[2])
    assert.equal(atC.heldImage, false)
    assert.equal(atC.direction, 'next')
    const backToB = nextStageView(atC, 1, keys[1])
    assert.equal(backToB.direction, 'prev')
    assert.equal(backToB.heldImage, false)
  })

  it('returns the same view when nothing changed', () => {
    assert.equal(nextStageView(start, 0, keys[0]), start)
  })
})
