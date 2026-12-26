import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import type { DishStatus, RunDish, StarterRun, StarterSettings } from '../src/features/admin/starter-recipes/starterRecipesApi.ts'
import {
  byRegion, costText, dishText, formatSeconds, parseRegions, runActions, runPercent, runSummary, runTitle, searchProblem,
} from '../src/features/admin/starter-recipes/starterRun.ts'

const dish = (status: DishStatus, more: Partial<RunDish> = {}): RunDish => ({
  id: `${status}-1`, name: 'Avial', region: null, status, recipeId: null, retryable: false, problem: null, ...more,
})

const run = (statuses: DishStatus[], more: Partial<StarterRun> = {}): StarterRun => {
  const counts: StarterRun['counts'] = {}
  for (const status of statuses) counts[status] = (counts[status] ?? 0) + 1
  return {
    id: 'r1', country: 'India', regions: [], wishes: null, status: 'RUNNING', pauseReason: null, active: true,
    total: statuses.length, counts, dishes: statuses.map((status) => dish(status)), createdAt: '2026-12-27T10:00:00Z', finishedAt: null, ...more,
  }
}

const settings = (availableCredits: number, creditsPerRecipe = 7): StarterSettings => ({
  problem: null, maxPerRun: 100, creditsPerRecipe, creditsPerSearch: 1, availableCredits,
})

describe('searching for dishes', () => {
  it('reads the regions, each once', () => {
    assert.deepEqual(parseRegions(' Punjab, kerala ;Kerala,, Tamil   Nadu'), ['Punjab', 'kerala', 'Tamil Nadu'])
    assert.deepEqual(parseRegions('  '), [])
  })

  it('stays within what one run can make', () => {
    assert.equal(searchProblem('India', [], 100, 100), null)
    assert.equal(searchProblem('India', ['Punjab', 'Kerala'], 50, 100), null)
    assert.match(searchProblem('India', ['Punjab', 'Kerala'], 51, 100) ?? '', /at most 100 recipes. This would be 102/)
  })

  it('asks for what is missing', () => {
    assert.match(searchProblem(' ', [], 10, 100) ?? '', /country/)
    for (const count of [0, -1, 2.5, Number.NaN]) assert.match(searchProblem('India', [], count, 100) ?? '', /how many/)
    assert.match(searchProblem('India', Array.from({ length: 11 }, (_, i) => `R${i}`), 1, 100) ?? '', /at most 10 regions/)
  })

  it('groups dishes by region in the order they came', () => {
    const groups = byRegion([dish('WAITING', { region: 'Punjab', name: 'a' }), dish('WAITING', { region: 'Kerala', name: 'b' }), dish('WAITING', { region: 'Punjab', name: 'c' })])
    assert.deepEqual(groups.map((group) => [group.region, group.dishes.map((d) => d.name)]), [['Punjab', ['a', 'c']], ['Kerala', ['b']]])
  })

  it('says what the run costs, and when the credits may not last', () => {
    assert.equal(costText(19, settings(400)), '19 recipes, up to ⚡ 133. You have ⚡ 400.')
    assert.equal(costText(1, settings(7)), '1 recipe, up to ⚡ 7. You have ⚡ 7.')
    assert.match(costText(19, settings(100)), /enough for 14; the run pauses/)
    assert.equal(costText(2, settings(0, 0)), '2 recipes, up to ⚡ 0. You have ⚡ 0.')
  })
})

describe('a run', () => {
  it('is named after its place', () => {
    assert.equal(runTitle(run([])), 'India')
    assert.equal(runTitle(run([], { regions: ['Punjab', 'Kerala'] })), 'India: Punjab, Kerala')
  })

  it('moves with every recipe, and is only full when all are done', () => {
    assert.equal(runPercent(run([])), 0)
    assert.equal(runPercent(run(['WAITING', 'WRITING'])), 0)
    assert.equal(runPercent(run(['PUBLISHED', 'MEDIA'])), 75)
    assert.equal(runPercent(run(['PUBLISHED', 'FAILED', 'NEEDS_LOOK'])), 100)
  })

  it('sums up where it stands', () => {
    assert.equal(runSummary(run(['WAITING', 'STEPS', 'MEDIA', 'PUBLISHED', 'FAILED'])), '2 being made, 1 waiting, 1 failed')
    assert.equal(runSummary(run(['WAITING'], { status: 'PAUSED', pauseReason: 'Not enough credits.' })), 'Paused. Not enough credits. 1 not started')
    assert.equal(runSummary(run(['WAITING', 'PUBLISHED'], { status: 'STOPPED', active: false })), 'Stopped. 1 not started')
    assert.equal(runSummary(run(['PUBLISHED'], { status: 'FINISHED', active: false })), '')
  })

  it('gives the reason with a dish that needs one', () => {
    const going = run(['WAITING'])
    assert.equal(dishText(dish('WAITING'), going), 'Waiting')
    assert.equal(dishText(dish('WAITING'), run(['WAITING'], { status: 'STOPPED' })), 'Not started')
    assert.equal(dishText(dish('FAILED', { problem: 'It took too long.' }), going), 'Failed: It took too long.')
    assert.equal(dishText(dish('NEEDS_LOOK'), going), 'Needs a look')
  })

  it('offers only what can be done now', () => {
    const going = runActions(run(['WAITING', 'MEDIA']))
    assert.deepEqual([going.stop, going.resume, going.makePrivate], [true, false, false])
    // Everything has started: there is nothing left to stop.
    assert.equal(runActions(run(['MEDIA'])).stop, false)

    const stopped = runActions(run(['WAITING', 'PUBLISHED'], { status: 'STOPPED', active: false }))
    assert.deepEqual([stopped.stop, stopped.resume, stopped.makePrivate], [false, true, true])

    const done = run(['PUBLISHED', 'FAILED'], { status: 'FINISHED', active: false })
    assert.equal(runActions({ ...done, dishes: [dish('PUBLISHED'), dish('FAILED', { retryable: true })] }).retry, 1)
    assert.equal(runActions({ ...done, dishes: null }).retry, 0)
    assert.equal(runActions(run(['MADE_PRIVATE'], { status: 'FINISHED', active: false })).makePrivate, false)
  })
})

describe('formatSeconds', () => {
  it('uses the units people read', () => {
    assert.deepEqual([null, 45, 60, 200, 3600, 3900].map(formatSeconds), ['–', '45 s', '1 min', '3 min 20 s', '1 h', '1 h 5 min'])
  })
})
