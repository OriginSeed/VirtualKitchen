import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { storyboardStepChanges } from '../src/features/recipe-tool/model/storyboardView.ts'
import { activeJobsKey, parseActiveJobsKey, recipesWithAiWork, summarizeActiveJobs } from '../src/features/recipe-tool/jobs/activeJobsSummary.ts'
import type { RecipeStoryboardStep } from '../src/types/recipe.ts'

const step = (stepId: string, attached: boolean, imageUrl: string | null = `https://store/${stepId}.png`): RecipeStoryboardStep => ({
  processId: 1, stepId, panelId: 'P1', attached, imageUrl: attached ? imageUrl : null,
})

describe('pictures drawn for the steps', () => {
  it('the editor applies new pictures and removed ones, not steps that kept their own', () => {
    const steps = [step('a', true), step('b', false), { ...step('c', false), cleared: true }, step('d', true, null)]
    assert.deepEqual(storyboardStepChanges({ steps }).map((entry) => entry.stepId), ['a', 'c'])
  })
})

describe('a running storyboard in the navbar summary', () => {
  it('counts as AI work on its recipe and survives the key round trip', () => {
    const jobs = [{ kind: 'storyboard' as const, recipeId: 62, waitingForApproval: false }]
    assert.deepEqual(parseActiveJobsKey(activeJobsKey(jobs)), jobs)
    assert.deepEqual(summarizeActiveJobs(jobs), { count: 1, recipeId: 62, needsReview: false, label: 'AI working…' })
  })
})

describe('recipes AI is working on', () => {
  it('lists each recipe once, those waiting for a check first, then the newest started', () => {
    assert.deepEqual(recipesWithAiWork([
      { kind: 'workflow', recipeId: 1, waitingForApproval: false },
      { kind: 'generation', recipeId: 1, waitingForApproval: false },
      { kind: 'workflow', recipeId: 2, waitingForApproval: true },
      { kind: 'visuals', recipeId: 2, waitingForApproval: false },
      { kind: 'storyboard', recipeId: 3, waitingForApproval: false },
    ]), [
      { recipeId: 2, waitingForApproval: true },
      { recipeId: 3, waitingForApproval: false },
      { recipeId: 1, waitingForApproval: false },
    ])
  })
})

describe('active jobs: a step image fix', () => {
  it('round-trips through the indicator key like any other AI job', () => {
    const jobs = [{ kind: 'stepfix' as const, recipeId: 62, waitingForApproval: false }]
    assert.deepEqual(parseActiveJobsKey(activeJobsKey(jobs)), jobs)
    assert.equal(summarizeActiveJobs(jobs).label, 'AI working…')
  })
})
