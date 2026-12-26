import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  COOKING_TEXT_LIMIT, createRecipeProblems, EMPTY_CREATE_RECIPE_DRAFT, hasRecipeContent, normalizeCreateRecipeDraft,
} from '../src/features/create-recipe/model/createRecipeDraft.ts'
import { chatPromptWithNotes, createChatPrompt, promptToOffer } from '../src/features/create-recipe/model/createChat.ts'
import { aiRecipeText, servingsIn } from '../src/features/create-recipe/model/recipeText.ts'
import {
  createRecipeWithAi, type CreateRecipeProgress, type CreateRecipeRunApi,
} from '../src/features/create-recipe/model/createRecipeRun.ts'
import { draftFromAi } from '../src/features/create-recipe/model/draftFromAi.ts'

const fields = (...args: Parameters<typeof createRecipeProblems>) => createRecipeProblems(...args).map((problem) => problem.field)

describe('what the Create page is missing', () => {
  it('names everything at once, in the order of the form', () => {
    assert.deepEqual(fields({ title: ' ', recipeText: '' }, null), ['title', 'recipeText'])
    assert.deepEqual(fields({ title: '', recipeText: '' }, { error: 'not JSON' }), ['title', 'file'])
  })

  it('asks for the cooking text only when the steps do not come from a file', () => {
    assert.deepEqual(fields({ title: 'Potato fry', recipeText: 'Fry potatoes' }, null), [])
    assert.deepEqual(fields({ title: 'Potato fry', recipeText: '' }, {}), [])
  })

  it('does not accept a file that could not be read', () => {
    const [problem] = createRecipeProblems({ title: 'Potato fry', recipeText: '' }, { error: 'not JSON' })
    assert.equal(problem.field, 'file')
    assert.match(problem.message, /can be imported/)
  })
})

describe('the saved draft', () => {
  it('makes an older draft whole and drops what it no longer has', () => {
    const old = { title: 'Dal', description: '', mode: 'scratch', recipeText: 'Boil', extras: { VISUALS: false }, quality: {} }
    assert.deepEqual(normalizeCreateRecipeDraft(old), { ...EMPTY_CREATE_RECIPE_DRAFT, title: 'Dal', recipeText: 'Boil' })
    assert.deepEqual(normalizeCreateRecipeDraft(undefined), EMPTY_CREATE_RECIPE_DRAFT)
    assert.deepEqual(normalizeCreateRecipeDraft('broken'), EMPTY_CREATE_RECIPE_DRAFT)
  })

  it('knows whether there is anything to keep', () => {
    assert.equal(hasRecipeContent(EMPTY_CREATE_RECIPE_DRAFT), false)
    assert.equal(hasRecipeContent({ title: ' ', recipeText: 'x' }), true)
  })
})

describe('the question the AI chat opens with', () => {
  it('uses the name and description', () => {
    assert.equal(createChatPrompt({ title: 'Paneer butter masala', description: 'Mild, for 4' }),
      'How do I make Paneer butter masala? Mild, for 4. Give me the full recipe.')
    assert.equal(createChatPrompt({ title: 'Dal?', description: ' ' }), 'How do I make Dal? Give me the full recipe.')
    assert.equal(createChatPrompt({ title: ' ', description: 'Mild' }), '')
  })

  it('takes along what was already typed about cooking it, within one message', () => {
    const base = { title: 'Dal', description: '' }
    assert.match(chatPromptWithNotes({ ...base, recipeText: 'Boil the lentils' }), /My notes so far:\nBoil the lentils$/)
    assert.ok(chatPromptWithNotes({ ...base, recipeText: 'x'.repeat(7000) }).length < 4000)
  })

  it('is offered for a new chat, and again only when the dish changed', () => {
    const draft = { ...EMPTY_CREATE_RECIPE_DRAFT, title: 'Dal' }
    const asked = createChatPrompt(draft)
    assert.equal(promptToOffer(draft), asked)
    assert.equal(promptToOffer({ ...draft, chat: { id: 'c1', prompt: asked } }), null)
    assert.equal(promptToOffer({ ...draft, title: 'Dal fry', chat: { id: 'c1', prompt: asked } }),
      'How do I make Dal fry? Give me the full recipe.')
    assert.equal(promptToOffer({ ...EMPTY_CREATE_RECIPE_DRAFT, chat: { id: 'c1', prompt: asked } }), null)
  })
})

describe('the text AI writes the steps from', () => {
  it('puts the name and description first, once', () => {
    assert.equal(aiRecipeText({ title: 'Dal', description: 'Quick', recipeText: 'Boil' }), 'Recipe: Dal\nQuick\n\nBoil')
    assert.equal(aiRecipeText({ title: 'Dal', description: 'Quick', recipeText: 'Quick\n\nBoil' }), 'Recipe: Dal\n\nQuick\n\nBoil')
    assert.equal(aiRecipeText({ title: 'Dal', description: 'Quick', recipeText: ' ' }), '')
  })

  it('always fits what the server accepts', () => {
    const longest = { title: 't'.repeat(200), description: 'd'.repeat(2000), recipeText: 'r'.repeat(COOKING_TEXT_LIMIT) }
    assert.ok(aiRecipeText(longest).length <= 8000)
    assert.ok(aiRecipeText(longest).endsWith('r'))
  })
})

describe('how many people the recipe serves', () => {
  const read = (recipeText: string, description = '') => servingsIn({ description, recipeText })

  it('is read from the cooking text or the description', () => {
    assert.equal(read('Serves 4 · About 45 minutes\n\nIngredients:'), 4)
    assert.equal(read('Servings: 6'), 6)
    assert.equal(read('This serves about 2.'), 2)
    assert.equal(read('Boil it', 'Mild and creamy, for 4 people'), 4)
    assert.equal(read('Cook 10-12 minutes, enough for 3 persons'), 3)
    assert.equal(read('Makes 4-6 portions'), 4)
  })

  it('prefers what the recipe says outright', () => {
    assert.equal(read('Serves 4\n\nAsk 2 people to help', 'For 8 people'), 4)
  })

  it('is left open when the text does not say', () => {
    assert.equal(read('Boil 2 cups rice. Rest before serving 5 minutes.'), undefined)
    assert.equal(read('Add 2 servings of cooked rice'), undefined)
    assert.equal(read('Add 1/2 portion and 1.5 servings'), undefined)
    assert.equal(read('Nutrition per 1 serving: 320 kcal'), undefined)
    assert.equal(read('Enough for 2 adults and 2 children'), undefined)
    assert.equal(read('Serves 0'), undefined)
    assert.equal(read('Serves 2500'), undefined)
  })
})

describe('filling the form from the AI chat', () => {
  const recipe = {
    title: 'Paneer butter masala', description: 'Mild and creamy', servings: 4, totalMinutes: 40,
    ingredients: [{ name: 'Paneer', quantity: '250', unit: 'g', note: null }], steps: ['Cook it'], tips: [],
  }

  it('keeps the saved recipe and does not offer the same question again', () => {
    const current = { ...EMPTY_CREATE_RECIPE_DRAFT, title: 'paneer', recipeId: 9, chat: { id: 'c1', prompt: 'x' } }
    const filled = draftFromAi(current, recipe)
    assert.equal(filled.title, 'Paneer butter masala')
    assert.match(filled.recipeText, /250 g Paneer/)
    assert.equal(servingsIn(filled), 4)
    assert.equal(filled.recipeId, 9)
    assert.equal(promptToOffer(filled), null)
  })
})

describe('creating the recipe before leaving the page', () => {
  const setup = (overrides: Partial<CreateRecipeRunApi> = {}) => {
    const calls: string[] = []
    const api: CreateRecipeRunApi = {
      createRecipe: async ({ clientRequestId, ...details }) => { calls.push(`create ${details.name} ${clientRequestId}`); return { id: 5, ...details } },
      updateRecipe: async (id) => { calls.push(`update ${id}`) },
      hasSteps: async () => false,
      newRequestId: () => 'new',
      createMainProcess: async (id) => { calls.push(`main ${id}`) },
      setServings: async (id, servings) => { calls.push(`serves ${id} ${servings}`) },
      startAi: async (id) => { calls.push(`ai ${id}`) },
      statusOf: (error) => (error as { status?: number }).status,
      ...overrides,
    }
    return { api, calls }
  }
  const draft = { ...EMPTY_CREATE_RECIPE_DRAFT, title: ' Dal ', recipeText: 'Boil' }

  it('saves the recipe, adds its steps record, then starts the AI', async () => {
    const { api, calls } = setup()
    const phases: string[] = []
    assert.equal(await createRecipeWithAi(draft, api, { onPhase: (phase) => phases.push(phase) }), 5)
    assert.deepEqual(calls, ['create Dal new', 'main 5', 'ai 5'])
    assert.deepEqual(phases, ['saving', 'starting'])
  })

  it('keeps how many it serves, once the steps record is there', async () => {
    const { api, calls } = setup()
    await createRecipeWithAi({ ...draft, recipeText: 'Serves 2\n\nBoil' }, api)
    assert.deepEqual(calls, ['create Dal new', 'main 5', 'serves 5 2', 'ai 5'])
  })

  it('tries again with the recipe the first attempt saved', async () => {
    const { api, calls } = setup({ startAi: async () => { throw new Error('busy') } })
    let progress: CreateRecipeProgress = {}
    await assert.rejects(createRecipeWithAi(draft, api, { onProgress: (next) => { progress = next } }), /busy/)
    assert.deepEqual(progress, { requestId: 'new', recipeId: 5, savedText: 'Recipe: Dal\n\nBoil' })

    const retry = setup()
    assert.equal(await createRecipeWithAi({ ...draft, ...progress }, retry.api), 5)
    assert.deepEqual(retry.calls, ['update 5', 'main 5', 'ai 5'])
    assert.equal(calls.filter((call) => call.startsWith('create')).length, 1)
  })

  it('makes a new recipe when the saved one was deleted, but not on any other failure', async () => {
    const gone = setup({ updateRecipe: async () => { throw Object.assign(new Error('gone'), { status: 404 }) } })
    assert.equal(await createRecipeWithAi({ ...draft, recipeId: 3 }, gone.api), 5)
    assert.deepEqual(gone.calls, ['create Dal new', 'main 5', 'ai 5'])

    const down = setup({ updateRecipe: async () => { throw Object.assign(new Error('down'), { status: 503 }) } })
    await assert.rejects(createRecipeWithAi({ ...draft, recipeId: 3 }, down.api), /down/)
    assert.deepEqual(down.calls, [])
  })

  it('asks for the same recipe again when the answer never arrived', async () => {
    let progress: CreateRecipeProgress = {}
    const lost = setup({ createRecipe: async () => { throw new Error('offline') } })
    await assert.rejects(createRecipeWithAi(draft, lost.api, { onProgress: (next) => { progress = next } }), /offline/)
    assert.deepEqual(progress, { requestId: 'new', recipeId: undefined, savedText: undefined })

    // The server made it after all, under the name the form had then.
    const calls: string[] = []
    const retry = setup({
      createRecipe: async ({ clientRequestId }) => { calls.push(clientRequestId); return { id: 5, name: 'Dal', description: '' } },
      newRequestId: () => 'another',
    })
    await createRecipeWithAi({ ...draft, ...progress, title: 'Dal fry' }, retry.api)
    assert.deepEqual(calls, ['new'])
    assert.deepEqual(retry.calls, ['update 5', 'main 5', 'ai 5'])
  })

  it('does not write another dish over a recipe that has its steps', async () => {
    const saved = { requestId: 'r1', recipeId: 3, savedText: 'Recipe: Dal\n\nBoil' }
    const same = setup({ hasSteps: async () => true })
    assert.equal(await createRecipeWithAi({ ...draft, ...saved }, same.api), 3, 'the AI did start: open that recipe')
    assert.deepEqual(same.calls, [])

    const other = setup({ hasSteps: async () => true })
    assert.equal(await createRecipeWithAi({ ...draft, ...saved, title: 'Rice' }, other.api), 5)
    assert.deepEqual(other.calls, ['create Rice new', 'main 5', 'ai 5'])
  })
})
