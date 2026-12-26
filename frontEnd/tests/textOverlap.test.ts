import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { addedSentences, descriptionTail, restatesText, shareOfNews } from '../src/features/recipe-tool/view/model/textOverlap.ts'

describe('Recipe Process: saying each thing once', () => {
  it('treats an expected result that repeats the instruction as a restatement', () => {
    assert.equal(restatesText('finely chopped onion', ['Chop the onion finely.']), true)
    assert.equal(restatesText('Chopped onions', ['Chop the onion.', 'Chop the onion']), true)
    assert.equal(restatesText('boiled eggs', ['Boil the eggs for 10 minutes.']), true)
  })

  it('keeps an expected result that adds a doneness cue', () => {
    assert.equal(restatesText('edges turn deep golden', ['Fry the onions in oil.']), false)
    assert.equal(restatesText('oil separates from the masala', ['Stir in the paste and cook.']), false)
  })

  it('hides a step name that the description already says, keeps one that adds to it', () => {
    assert.equal(restatesText('Chop the onion', ['Chop the onion finely.']), true)
    assert.equal(restatesText('Fry the browned onions with cooking oil', ['Fry until golden.']), false)
  })

  it('counts empty or filler-only text as saying nothing new', () => {
    assert.equal(restatesText('', ['Anything']), true)
    assert.equal(restatesText('the and with', ['Anything']), true)
  })

  it('is conservative: a mostly new sentence is kept even if a word repeats', () => {
    assert.equal(restatesText('onion is soft, translucent and sweet smelling', ['Chop the onion.']), false)
  })

  it('compares any language', () => {
    assert.equal(restatesText('प्याज काटें', ['टमाटर काटें']), false)
    assert.equal(restatesText('प्याज काटें', ['प्याज काटें']), true)
  })

  it('knows how much of an expected result is news', () => {
    assert.equal(shareOfNews('Hot oil', ['Heat 1 tbsp oil in a pan.']), 0)
    assert.equal(shareOfNews('golden onions', ['Fry the onions.']), 0.5)
    assert.equal(shareOfNews('', ['Fry the onions.']), 0)
  })

  it('keeps only the sentences of an explanation that add something', () => {
    const added = (explanation: string, instruction: string) => addedSentences(explanation, [instruction])
    assert.equal(added('Once the onions are golden, stir in the garlic paste you prepared earlier. Cook for 1 minute.', 'Stir in the garlic paste and cook (1 min).'), '')
    assert.equal(added('Roughly chop the onions. The chopped onions are ready for the masala base.', 'Roughly chop 2 onions.'), '')
    assert.equal(added('Slice the chili. Your sliced chili is ready; remove its seeds if you want less heat.', 'Slice 1 chili.'), 'Remove its seeds if you want less heat.')
    assert.equal(
      added('Heat the butter in a pan. Once it has melted and foams, you are ready to add the spices.', 'Heat 1.5 tbsp butter in a pan.'),
      'Once it has melted and foams, you are ready to add the spices.',
    )
    assert.equal(added('', 'Chop 2 onions.'), '')
  })
})

describe('Recipe Process: merging a description into the built sentence', () => {
  it('keeps only what the description adds', () => {
    assert.deepEqual(descriptionTail('Cut the chicken into medium pieces', 'Cut the cleaned chicken.'), { tail: ' into medium pieces', rest: '' })
  })

  it('drops phrases the sentence already says, keeps the rest', () => {
    assert.deepEqual(
      descriptionTail('Fry the chicken on medium heat for 10 minutes until golden.', 'Fry the marinated chicken with 2 tbsp cooking oil over medium heat for 10 min.'),
      { tail: ' until golden', rest: '' },
    )
  })

  it('keeps the commas between the phrases it adds', () => {
    assert.deepEqual(
      descriptionTail('Simmer the curry, partly covered, for 10 minutes, until thick.', 'Simmer the curry for 10 min.'),
      { tail: ', partly covered, until thick', rest: '' },
    )
  })

  it('returns later sentences separately', () => {
    assert.deepEqual(descriptionTail('Cut the chicken into cubes. Discard the skin.', 'Cut the cleaned chicken.'), { tail: ' into cubes', rest: 'Discard the skin.' })
  })

  it('leaves a description that says something else from the start alone', () => {
    assert.equal(descriptionTail('Mix well so every piece is coated, then rest.', 'Marinate the chicken pieces with 200 g yogurt.'), null)
  })

  it('has nothing to add when the description only restates the sentence', () => {
    assert.deepEqual(descriptionTail('Fry the chicken in oil.', 'Fry the marinated chicken with 2 tbsp cooking oil.'), { tail: '', rest: '' })
  })
})
