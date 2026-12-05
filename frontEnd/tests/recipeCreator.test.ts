import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  RECIPE_TEXT_LIMIT, draftMeta, draftToCreateRecipe, draftToRecipeText, ingredientLine,
} from '../../packages/core/src/recipe/creator/draftToCreateRecipe.ts'
import {
  EMPTY_CREATOR_OPTIONS, addHaveIngredients, optionsSummary, preferencesRequest, userHas,
} from '../src/features/assistant/model/creatorOptions.ts'
import { initialThreadState, threadReducer } from '../src/features/assistant/model/threadState.ts'
import type { AssistantMessage, RecipeDraft } from '../src/api/assistantApi.ts'

const draft = (patch: Partial<RecipeDraft> = {}): RecipeDraft => ({
  title: 'Hyderabadi chicken biryani',
  description: 'Mild, layered dum biryani.',
  servings: 4,
  totalMinutes: 75,
  ingredients: [
    { name: 'basmati rice', quantity: '2', unit: 'cup', note: 'soaked 30 min' },
    { name: 'chicken', quantity: '500', unit: 'g', note: null },
    { name: 'salt', quantity: null, unit: null, note: 'to taste' },
  ],
  steps: ['Marinate the chicken.', 'Parboil the rice.', 'Layer and cook on dum.'],
  tips: ['Rest 10 minutes before serving.'],
  ...patch,
})

describe('draftToCreateRecipe', () => {
  it('writes ingredients, numbered steps and tips as recipe text (same format as the backend)', () => {
    assert.equal(draftToRecipeText(draft()), [
      'Mild, layered dum biryani.',
      '',
      'Serves 4 · About 75 minutes',
      '',
      'Ingredients:',
      '- 2 cup basmati rice (soaked 30 min)',
      '- 500 g chicken',
      '- salt (to taste)',
      '',
      'Steps:',
      '1. Marinate the chicken.',
      '2. Parboil the rice.',
      '3. Layer and cook on dum.',
      '',
      'Tips:',
      '- Rest 10 minutes before serving.',
    ].join('\n'))
  })

  it('leaves out what is unknown', () => {
    assert.equal(draftMeta({ servings: null, totalMinutes: 20 }), 'About 20 minutes')
    assert.equal(draftMeta({ servings: null, totalMinutes: null }), '')
    assert.equal(ingredientLine({ name: 'eggs', quantity: '3', unit: '', note: '' }), '3 eggs')
    const text = draftToRecipeText(draft({ description: null, servings: null, totalMinutes: null, tips: [] }))
    assert.ok(text.startsWith('Ingredients:'))
    assert.doesNotMatch(text, /Tips:/)
  })

  it('fills the create dialog and keeps the text within the server limit', () => {
    const created = draftToCreateRecipe(draft({ steps: Array.from({ length: 40 }, (_, i) => `Step ${i} `.repeat(40)) }))
    assert.equal(created.title, 'Hyderabadi chicken biryani')
    assert.equal(created.description, 'Mild, layered dum biryani.')
    assert.ok(created.recipeText.length <= RECIPE_TEXT_LIMIT)
    assert.ok(created.recipeText.endsWith('…'))
  })
})

describe('recipe creator options', () => {
  it('sends only what is picked, trimmed and de-duplicated', () => {
    assert.equal(preferencesRequest(EMPTY_CREATOR_OPTIONS), undefined)
    assert.deepEqual(preferencesRequest({
      ...EMPTY_CREATOR_OPTIONS, mealType: 'Dinner', style: '  Hyderabadi ', maxMinutes: 30, servings: 2,
      diet: ['Vegetarian', 'Vegetarian'], haveIngredients: ['rice', ' Rice ', 'curd'],
    }), { mealType: 'Dinner', style: 'Hyderabadi', maxMinutes: 30, servings: 2, diet: ['Vegetarian'], haveIngredients: ['rice', 'curd'] })
  })

  it('summarises the picked options as chips', () => {
    assert.deepEqual(optionsSummary({ ...EMPTY_CREATOR_OPTIONS, mood: 'Rainy day', maxMinutes: 15, haveIngredients: ['a', 'b'] }),
      ['Rainy day', '≤ 15 min', 'Have 2'])
  })

  it('adds typed ingredients and matches them loosely against a draft', () => {
    assert.deepEqual(addHaveIngredients(['rice'], 'chicken, curd; rice'), ['rice', 'chicken', 'curd'])
    assert.equal(userHas({ name: 'Chicken thighs', quantity: null, unit: null, note: null }, ['chicken']), true)
    assert.equal(userHas({ name: 'saffron', quantity: null, unit: null, note: null }, ['chicken']), false)
  })
})

describe('creator thread', () => {
  it('keeps ideas and drafts on replies', () => {
    const base = { context: [], suggestions: [], recipeRefs: [], followUps: [], applied: null, createdAt: '' }
    const userMessage: AssistantMessage = { ...base, id: 'u1', role: 'USER', text: 'Biryani' }
    const reply: AssistantMessage = { ...base, id: 'a1', role: 'ASSISTANT', text: 'Here it is.', ideas: [], draft: draft(), offTopic: false }
    const state = threadReducer({ ...initialThreadState, status: 'ready' }, { type: 'replied', exchange: { userMessage, reply } })
    assert.equal(state.messages[1].draft?.title, 'Hyderabadi chicken biryani')
  })
})
