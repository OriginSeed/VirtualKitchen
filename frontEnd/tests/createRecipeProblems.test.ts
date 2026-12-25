import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { createRecipeProblems } from '../src/features/recipes/components/createRecipeDraft.ts'

const fields = (...args: Parameters<typeof createRecipeProblems>) => createRecipeProblems(...args).map((problem) => problem.field)

describe('what the create dialog is missing', () => {
  it('names everything at once, in the order of the form', () => {
    assert.deepEqual(fields({ title: ' ', mode: 'ai', recipeText: '' }, null), ['title', 'recipeText'])
    assert.deepEqual(fields({ title: '', mode: 'import', recipeText: '' }, null), ['title', 'file'])
  })

  it('only asks for what the chosen way to start needs', () => {
    assert.deepEqual(fields({ title: 'Potato fry', mode: 'ai', recipeText: 'Fry potatoes' }, null), [])
    assert.deepEqual(fields({ title: 'Potato fry', mode: 'import', recipeText: '' }, {}), [])
  })

  it('does not accept a file that could not be read', () => {
    const [problem] = createRecipeProblems({ title: 'Potato fry', mode: 'import', recipeText: '' }, { error: 'not JSON' })
    assert.equal(problem.field, 'file')
    assert.match(problem.message, /can be imported/)
  })
})
