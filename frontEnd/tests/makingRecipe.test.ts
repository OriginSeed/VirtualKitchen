import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { creditHint, isMakingCardOpen, makingRecipe } from '../src/features/recipe-tool/workflow/model/makingRecipe.ts'
import { mediaUpdate } from '../src/features/recipe-tool/workflow/model/mediaUpdate.ts'
import type { RecipeAiTaskType, RecipeAiWorkflowResponse, RecipeAiWorkflowTask } from '../src/types/recipeAiWorkflow.ts'

const task = (type: RecipeAiTaskType, patch: Partial<RecipeAiWorkflowTask> = {}): RecipeAiWorkflowTask => ({
  type, status: 'PENDING', weight: 1, progressPercent: 0, completed: 0, failed: 0, total: 0, retryable: false, ...patch,
})

const run = (patch: Partial<RecipeAiWorkflowResponse> = {}): RecipeAiWorkflowResponse => ({
  workflowId: 'wf', recipeId: 1, status: 'GENERATING_PROCESS', selectedTasks: ['PROCESS', 'VISUALS', 'NARRATION'],
  tasks: [task('PROCESS', { status: 'RUNNING' }), task('VISUALS'), task('NARRATION')],
  progressPercent: 0, cancellable: false, generationApplied: false, visualizationJobs: [], reused: false, ...patch,
})

const states = (workflow: RecipeAiWorkflowResponse) =>
  Object.fromEntries((makingRecipe(workflow)?.stages ?? []).map((stage) => [stage.id, stage.state]))

describe('the "Making your recipe" card', () => {
  it('shows nothing without a run, or once it was discarded', () => {
    assert.equal(makingRecipe(null), null)
    assert.equal(makingRecipe(run({ status: 'CANCELLED' })), null)
  })

  it('walks through steps, the check, then pictures and voice together', () => {
    assert.deepEqual(states(run()), { steps: 'now', check: 'next', pictures: 'next', voice: 'next' })
    assert.deepEqual(states(run({ status: 'WAITING_FOR_APPROVAL' })), { steps: 'done', check: 'now', pictures: 'next', voice: 'next' })
    const making = run({
      status: 'RUNNING_DOWNSTREAM_TASKS', progressPercent: 62,
      tasks: [task('PROCESS', { status: 'COMPLETED' }), task('VISUALS', { status: 'RUNNING' }), task('NARRATION', { status: 'COMPLETED' })],
    })
    assert.deepEqual(states(making), { steps: 'done', check: 'done', pictures: 'now', voice: 'done' })
    assert.equal(makingRecipe(making)?.percent, 62)
    assert.equal(makingRecipe(making)?.pill, '✨ Pictures & voice 62%')
  })

  it('can only be approved once the steps are in the recipe', () => {
    assert.equal(makingRecipe(run({ status: 'WAITING_FOR_APPROVAL' }))?.ready, false)
    assert.equal(makingRecipe(run({ status: 'WAITING_FOR_APPROVAL', generationApplied: true }))?.ready, true)
  })

  it('leaves out writing and checking when only pictures and voice are made again', () => {
    const update = run({
      status: 'RUNNING_DOWNSTREAM_TASKS', selectedTasks: ['VISUALS', 'NARRATION'],
      tasks: [task('PROCESS', { status: 'SKIPPED' }), task('VISUALS', { status: 'RUNNING' }), task('NARRATION', { status: 'QUEUED' })],
    })
    assert.deepEqual(states(update), { pictures: 'now', voice: 'now' })
    assert.equal(makingRecipe(update)?.title, 'Updating pictures & voice')
  })

  it('names what failed and offers only that again', () => {
    const one = makingRecipe(run({
      status: 'PARTIALLY_COMPLETED',
      tasks: [task('PROCESS', { status: 'COMPLETED' }), task('VISUALS', { status: 'COMPLETED' }),
        task('NARRATION', { status: 'FAILED', retryable: true, retryAfter: '2026-10-05T12:00:20Z' })],
    }))
    assert.equal(one?.title, 'The voice didn’t finish')
    assert.deepEqual(one?.failures, [{ task: 'NARRATION', label: 'Try again', availableAt: '2026-10-05T12:00:20Z' }])
    const both = makingRecipe(run({
      status: 'PARTIALLY_COMPLETED',
      tasks: [task('PROCESS', { status: 'COMPLETED' }), task('VISUALS', { status: 'FAILED', retryable: true }), task('NARRATION', { status: 'FAILED', retryable: true })],
    }))
    assert.equal(both?.title, 'The pictures and voice didn’t finish')
    assert.deepEqual(both?.failures.map((failure) => failure.label), ['Try the pictures again', 'Try the voice again'])
  })

  it('says when the steps themselves could not be written', () => {
    const failed = makingRecipe(run({ status: 'FAILED', tasks: [task('PROCESS', { status: 'FAILED', retryable: true }), task('VISUALS'), task('NARRATION')] }))
    assert.equal(failed?.title, 'The steps couldn’t be written')
    assert.equal(failed?.stages[0].state, 'failed')
  })

  it('stays closed once closed, until it needs the user', () => {
    const writing = makingRecipe(run())
    const check = makingRecipe(run({ status: 'WAITING_FOR_APPROVAL' }))
    const making = makingRecipe(run({ status: 'RUNNING_DOWNSTREAM_TASKS' }))
    assert.equal(isMakingCardOpen(null, null), false)
    assert.equal(isMakingCardOpen(writing, null), true)
    assert.equal(isMakingCardOpen(writing, { workflowId: 'wf', phase: 'writing' }), false)
    assert.equal(isMakingCardOpen(check, { workflowId: 'wf', phase: 'writing' }), true, 'the steps need checking')
    assert.equal(isMakingCardOpen(check, { workflowId: 'wf', phase: 'check' }), false)
    assert.equal(isMakingCardOpen(making, { workflowId: 'wf', phase: 'check' }), false)
    assert.equal(isMakingCardOpen(writing, { workflowId: 'older', phase: 'done' }), true, 'a new run opens its own card')
  })

  it('hints at the cost only when there is one', () => {
    assert.equal(creditHint(null), null)
    assert.equal(creditHint({ minCredits: 0, maxCredits: 0 }), null)
    assert.equal(creditHint({ minCredits: 5, maxCredits: 5 }), '⚡ 5')
    assert.equal(creditHint({ minCredits: 2, maxCredits: 5 }), '⚡ up to 5')
  })
})

describe('whether pictures and voice still match the steps', () => {
  const ready = { status: 'READY' as const, narratable: true }
  const recipe = { stepCount: 3, picturedSteps: 2, storyboard: { outdated: false }, narrations: [ready] }

  it('asks nothing while they match, or while the voice is not known yet', () => {
    assert.equal(mediaUpdate(recipe), null)
    assert.equal(mediaUpdate({ ...recipe, narrations: null }), null)
    assert.equal(mediaUpdate({ ...recipe, stepCount: 0 }), null)
  })

  it('offers an update once the steps changed', () => {
    assert.equal(mediaUpdate({ ...recipe, storyboard: { outdated: true } }), 'update')
    assert.equal(mediaUpdate({ ...recipe, narrations: [ready, { status: 'STALE', narratable: true }] }), 'update')
  })

  it('offers to add what was never made, ignoring steps with nothing to say', () => {
    assert.equal(mediaUpdate({ ...recipe, storyboard: null, picturedSteps: 0 }), 'add')
    assert.equal(mediaUpdate({ ...recipe, narrations: [{ status: 'NOT_GENERATED', narratable: true }] }), 'add')
    assert.equal(mediaUpdate({ ...recipe, narrations: [{ status: 'NOT_GENERATED', narratable: false }] }), null)
    assert.equal(mediaUpdate({ ...recipe, storyboard: null }), null, 'pictures the user added themselves count')
  })
})
