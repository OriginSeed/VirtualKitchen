import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { createWorkflowTaskSelection, toTaskSelectionRequest } from '../src/features/recipe-tool/workflow/model/workflowSelection.ts'

describe('what an AI run is asked to make', () => {
  it('makes steps, pictures and voice together by default', () => {
    assert.deepEqual(toTaskSelectionRequest(createWorkflowTaskSelection()),
      { tasks: ['PROCESS', 'VISUALS', 'NARRATION'], completeExperience: true })
  })

  it('asks for only pictures and voice when the steps are the user’s own', () => {
    assert.deepEqual(toTaskSelectionRequest({ NARRATION: true, VISUALS: true, PROCESS: false }),
      { tasks: ['VISUALS', 'NARRATION'], completeExperience: false })
  })
})
