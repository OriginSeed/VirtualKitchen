import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { buildEditInstruction, improvedVersionLabel } from '../src/features/assistant/model/editInstruction.ts'
import { formatReply, parseInline } from '../src/features/assistant/model/formatReply.ts'
import { initialThreadState, isAwaitingReply, latestReply, threadReducer, MAX_THREAD_MESSAGES } from '../src/features/assistant/model/threadState.ts'
import { leavePendingAiEdit, takePendingAiEdit } from '../src/features/assistant/model/pendingAiEdit.ts'
import { profileSummary } from '../src/features/assistant/model/prompts.ts'
import { draftGenerationText, draftUse, draftVersionLabel, showIdeaPrompt } from '../src/features/assistant/model/applyDraft.ts'
import type { AssistantMessage, AssistantSuggestion, HealthProfile, RecipeDraft } from '../src/api/assistantApi.ts'

const suggestion = (id: string, title: string, rationale: string | null = null): AssistantSuggestion =>
  ({ id, title, kind: 'REDUCE', rationale, impact: null })

const message = (id: string, role: 'USER' | 'ASSISTANT', text = id): AssistantMessage =>
  ({ id, role, text, context: [], suggestions: [], recipeRefs: [], followUps: [], applied: null, createdAt: '' })

const profile = (patch: Partial<HealthProfile> = {}): HealthProfile => ({
  dietPattern: null, allergies: [], conditions: [], goals: [], dailyCalorieTarget: null, notes: null, useInAi: true,
  updatedAt: null, dietPatterns: [], ...patch,
})

describe('buildEditInstruction', () => {
  it('lists each picked change, the note and the profile limits', () => {
    const text = buildEditInstruction(
      [suggestion('s1', 'Halve the salt (2 tsp -> 1 tsp)', 'Less sodium'), suggestion('s2', 'Bake instead of frying')],
      '  keep it spicy ',
      { allergies: ['peanuts'], dietPattern: 'vegetarian', useInAi: true },
    )
    assert.match(text, /1\. Halve the salt \(2 tsp -> 1 tsp\) \(why: Less sodium\)/)
    assert.match(text, /2\. Bake instead of frying\n/)
    assert.match(text, /Also: keep it spicy/)
    assert.match(text, /Constraints: never add peanuts; keep it vegetarian\./)
  })

  it('leaves the profile out when it is switched off, and refuses an empty pick', () => {
    const text = buildEditInstruction([suggestion('s1', 'Use less oil')], '', { allergies: ['peanuts'], dietPattern: null, useInAi: false })
    assert.doesNotMatch(text, /peanuts/)
    assert.throws(() => buildEditInstruction([], ''))
  })
})

describe('improvedVersionLabel', () => {
  it('names the first change and counts the rest', () => {
    assert.equal(improvedVersionLabel([suggestion('s1', 'Halve the salt (2 tsp -> 1 tsp)')]), 'Healthier – halve the salt')
    assert.equal(improvedVersionLabel([suggestion('s1', 'Use less oil'), suggestion('s2', 'x'), suggestion('s3', 'y')]),
      'Healthier – use less oil +2')
    assert.ok(improvedVersionLabel([suggestion('s1', 'x'.repeat(100))]).length <= 60)
  })
})

describe('formatReply', () => {
  it('builds paragraphs, bullet and numbered lists with bold parts', () => {
    const blocks = formatReply('Here are **two** ideas:\n- Less salt\n- More **beans**\n\n1. First\n2) Second\nThanks')
    assert.deepEqual(blocks.map((b) => b.kind), ['paragraph', 'list', 'list', 'paragraph'])
    assert.deepEqual(blocks[0], { kind: 'paragraph', parts: [
      { text: 'Here are ', bold: false }, { text: 'two', bold: true }, { text: ' ideas:', bold: false }] })
    assert.equal(blocks[1].kind === 'list' && blocks[1].ordered, false)
    assert.equal(blocks[2].kind === 'list' && blocks[2].ordered, true)
  })

  it('keeps markup-looking text as plain text', () => {
    const blocks = formatReply('<img src=x onerror=alert(1)> **<b>hi</b>**')
    assert.deepEqual(blocks, [{ kind: 'paragraph', parts: [
      { text: '<img src=x onerror=alert(1)> ', bold: false }, { text: '<b>hi</b>', bold: true }] }])
  })

  it('leaves an unmatched ** alone', () => {
    assert.deepEqual(parseInline('a ** b'), [{ text: 'a ** b', bold: false }])
  })
})

describe('threadReducer', () => {
  it('shows a sent message until its reply arrives', () => {
    let state = threadReducer(initialThreadState, { type: 'loaded', thread: { scope: 'RECIPE', recipeId: 1, messages: [], updatedAt: null } })
    state = threadReducer(state, { type: 'sending', message: { clientId: 'c1', text: 'hi', focus: [] } })
    assert.equal(isAwaitingReply(state), true)
    state = threadReducer(state, { type: 'replied', exchange: { userMessage: message('u1', 'USER'), reply: message('a1', 'ASSISTANT') } })
    assert.equal(state.outgoing, null)
    assert.equal(latestReply(state)?.id, 'a1')
  })

  it('keeps a failed message for retry and caps the thread', () => {
    let state = threadReducer(initialThreadState, { type: 'loaded', thread: { scope: 'CREATE', recipeId: null,
      messages: Array.from({ length: MAX_THREAD_MESSAGES }, (_, i) => message(`m${i}`, 'USER')), updatedAt: null } })
    state = threadReducer(state, { type: 'sending', message: { clientId: 'c1', text: 'hi', focus: ['Low fat'] } })
    state = threadReducer(state, { type: 'sendFailed', error: 'offline' })
    assert.equal(state.outgoing?.error, 'offline')
    assert.equal(isAwaitingReply(state), false)
    state = threadReducer(state, { type: 'replied', exchange: { userMessage: message('u', 'USER'), reply: message('a', 'ASSISTANT') } })
    assert.equal(state.messages.length, MAX_THREAD_MESSAGES)
    assert.equal(state.messages.at(-1)?.id, 'a')
  })
})

describe('a chat seen again after a while', () => {
  const thread = (...ids: string[]) =>
    ({ scope: 'CREATE' as const, recipeId: null, updatedAt: null, messages: ids.map((id) => message(id, 'USER')) })
  const ids = (state: ReturnType<typeof threadReducer>) => state.messages.map((m) => m.id)
  const open = threadReducer(initialThreadState, { type: 'loaded', thread: thread('u1', 'a1') })

  it('shows what another device added', () => {
    assert.deepEqual(ids(threadReducer(open, { type: 'refreshed', thread: thread('u1', 'a1', 'u2', 'a2') })), ['u1', 'a1', 'u2', 'a2'])
  })

  it('never takes away what the user just sent or got', () => {
    const sending = threadReducer(open, { type: 'sending', message: { clientId: 'c', text: 'hi', focus: [] } })
    assert.equal(threadReducer(sending, { type: 'refreshed', thread: thread('u1', 'a1', 'x') }), sending)
    assert.equal(threadReducer(open, { type: 'refreshed', thread: thread('u1') }), open)
  })
})

describe('pendingAiEdit', () => {
  it('is taken once', () => {
    leavePendingAiEdit(5, { instruction: 'x', source: { recipeId: 1, messageId: 'm', suggestionIds: ['s1'] } })
    assert.equal(takePendingAiEdit(5)?.instruction, 'x')
    assert.equal(takePendingAiEdit(5), null)
  })
})

describe('recipe cards in a recipe chat', () => {
  const draft = (patch: Partial<RecipeDraft> = {}): RecipeDraft => ({
    title: 'Air fryer samosa', description: null, servings: 4, totalMinutes: 40,
    ingredients: [{ name: 'potato', quantity: '3', unit: null, note: 'boiled' }], steps: ['Fill.', 'Air fry.'], tips: [], ...patch,
  })

  it('applies another way to make the dish, but never a different dish', () => {
    assert.equal(draftUse({ differentDish: false }, 'owner'), 'APPLY_OWNER')
    assert.equal(draftUse({}, 'reader'), 'APPLY_READER')
    assert.equal(draftUse({ differentDish: true }, 'owner'), 'NEW_RECIPE')
    assert.equal(draftUse({ differentDish: true }, 'reader'), 'NEW_RECIPE')
  })

  it('writes the steps from the whole card, within the server limit', () => {
    assert.match(draftGenerationText(draft()), /^Recipe: Air fryer samosa\n\nServes 4 · About 40 minutes\n\nIngredients:\n- 3 potato \(boiled\)\n\nSteps:\n1\. Fill\.\n2\. Air fry\.$/)
    assert.ok(draftGenerationText(draft({ steps: ['x'.repeat(9000)] })).length <= 8000)
  })

  it('names the version after the method, and asks for the idea in context', () => {
    assert.equal(draftVersionLabel(draft()), 'Air fryer samosa')
    assert.ok(draftVersionLabel({ title: 'x'.repeat(100) }).length <= 60)
    assert.match(showIdeaPrompt('Baked samosa', false), /this recipe this way.*Baked samosa/)
    assert.doesNotMatch(showIdeaPrompt('Chocolate cake', true), /this recipe/)
  })
})

describe('profileSummary', () => {
  it('summarises a shared profile and hides a switched-off one', () => {
    assert.equal(profileSummary(profile({ dietPattern: 'vegan', allergies: ['peanuts'], dailyCalorieTarget: 1800 })),
      'vegan · no peanuts · 1800 kcal/day')
    assert.equal(profileSummary(profile({ dietPattern: 'vegan', useInAi: false })), null)
    assert.equal(profileSummary(profile()), null)
  })
})
