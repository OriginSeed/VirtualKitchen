import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  writtenInstruction, type SentenceIngredient, type WrittenInstructionInput,
} from '../../packages/core/src/recipe/view/writtenInstruction.ts'

const TBSP = ['tbsp', 'tablespoon', 'tablespoons']

/** An ingredient the step uses: `amount` as shown, `unitWords` empty for a plain count. */
const uses = (id: string, name: string, quantity: number | null = null, amount = '', more: Partial<SentenceIngredient> = {}): SentenceIngredient =>
  ({ id, name, quantity, amount, unitWords: [], suffix: '', before: '', after: '', ...more })

const write = (description: string, ingredients: SentenceIngredient[] = [], more: Partial<WrittenInstructionInput> = {}) =>
  writtenInstruction({ description, ingredients, products: [], ...more })

/** The sentence with its *amounts* and [earlier results] marked. */
const sentence = (...input: Parameters<typeof write>) =>
  write(...input)?.runs.map(({ text, kind }) => (kind === 'amount' ? `*${text}*` : kind === 'product' ? `[${text}]` : text)).join('') ?? null

const medium = { level: 'medium', text: 'medium heat' }
const minutes = (count: number) => ({ seconds: count * 60, text: `${count} min` })

describe('written instruction: where amounts go', () => {
  it('puts the amount in place of the article and lists what the text leaves out', () => {
    assert.equal(
      sentence('Stir in the @[Baby spinach](ingredient:1), if using, and cook until wilted.', [uses('1', 'spinach', 1, '1 cup', { unitWords: ['cup'] })], { duration: minutes(1) }),
      'Stir in *1 cup* baby spinach, if using, and cook until wilted (1 min).',
    )
    assert.equal(sentence('Heat the neutral @[oil](ingredient:1) in a pan', [uses('1', 'oil', 1, '1 tbsp', { unitWords: TBSP })], { heat: medium }), 'Heat *1 tbsp* neutral oil in a pan (medium heat).')
  })

  it('makes a plain count agree with its number', () => {
    const chili = '@[green chilies](ingredient:1)'
    assert.equal(sentence(`Add the ${chili}`, [uses('1', 'green chili', 1, '1')]), 'Add *1* green chili.')
    assert.equal(sentence('Chop the @[onion](ingredient:1)', [uses('1', 'onion', 2, '2')]), 'Chop *2* onions.')
    assert.equal(sentence('Chop the @[onion](ingredient:1)', [uses('1', 'onion', 0.5, '½')]), 'Chop *½* onion.')
  })

  it('finds an ingredient that is only named in plain words', () => {
    assert.equal(sentence('Rinse rice until the water is clear', [uses('1', 'rice', 0.5, '½ cup', { unitWords: ['cup'] })]), 'Rinse *½ cup* rice until the water is clear.')
    // "chili" could be either of them, so neither is guessed.
    const chilies = [uses('1', 'red chili', 1, '1'), uses('2', 'green chili', 2, '2')]
    assert.equal(sentence('Add the chili', chilies), 'Add the chili (*1* red chili, *2* green chilies).')
  })

  it('keeps the amount the writer gives when it fits, else shows the step\'s own', () => {
    const cream = [uses('1', 'cream', 2, '2 tbsp', { unitWords: TBSP })]
    assert.equal(sentence('Stir 2–3 tablespoons of @[fresh cream](ingredient:1) into the gravy', cream), 'Stir *2–3 tablespoons* of fresh cream into the gravy.')
    assert.equal(sentence('Stir 5 tablespoons of @[fresh cream](ingredient:1) into the gravy', cream), 'Stir *2 tbsp* fresh cream into the gravy.')
    assert.equal(sentence('Add a pinch of @[salt](ingredient:1)', [uses('1', 'salt')]), 'Add a pinch of salt.')
  })

  it('does not take the place of words that say which part is meant', () => {
    const butter = [uses('1', 'butter', 1, '1 tbsp', { unitWords: TBSP })]
    assert.equal(sentence('Melt the remaining @[butter](ingredient:1)', butter), 'Melt the remaining butter (*1 tbsp*).')
    assert.equal(sentence('Add half of the @[butter](ingredient:1)', butter), 'Add half of the butter (*1 tbsp*).')
  })

  it('lists an amount at the end when the text only mentions the ingredient in passing', () => {
    const water = [uses('1', 'water', 2, '2 tbsp', { unitWords: TBSP })]
    assert.equal(sentence('Simmer until the rice is done; if it is firm, add the hot @[water](ingredient:1)', water), 'Simmer until the rice is done; if it is firm, add *2 tbsp* hot water.')
    assert.equal(sentence('Simmer until the @[water](ingredient:1) is absorbed', water), 'Simmer until the water is absorbed (*2 tbsp* water).')
    assert.equal(sentence('Fold in the @[butter](ingredient:1) mixture', [uses('1', 'butter', 1, '1 tbsp', { unitWords: TBSP })]), 'Fold in the butter mixture (*1 tbsp* butter).')
  })

  it('writes "to taste" once', () => {
    const seasoning = [uses('1', 'salt', null, '', { suffix: 'to taste' }), uses('2', 'pepper', null, '', { suffix: 'to taste' })]
    assert.equal(sentence('Season with @[salt](ingredient:1) and @[pepper](ingredient:2)', seasoning), 'Season with salt and pepper to taste.')
    assert.equal(sentence('Taste and add @[salt](ingredient:1)', seasoning.slice(0, 1)), 'Taste and add salt.')
  })
})

describe('written instruction: how ingredients are prepared', () => {
  const onion = (before: string) => [uses('1', 'onion', 1, '1', { before })]

  it('says it before the name, unless the text already does', () => {
    assert.equal(sentence('Add the @[onion](ingredient:1)', onion('finely chopped')), 'Add *1* finely chopped onion.')
    assert.equal(sentence('Add the @[sliced onion](ingredient:1)', onion('finely chopped')), 'Add *1* sliced onion.')
  })

  it('does not repeat what the step itself does', () => {
    assert.equal(sentence('Dice the @[onion](ingredient:1) small', onion('finely diced')), 'Dice *1* onion small.')
    assert.equal(sentence('Slice the @[onion](ingredient:1)', onion('thinly sliced')), 'Slice *1* onion thinly.')
    assert.equal(sentence('Thinly slice the @[onion](ingredient:1)', onion('thinly sliced')), 'Thinly slice *1* onion.')
  })
})

describe('written instruction: heat, temperature and time', () => {
  it('does not repeat what the text says', () => {
    assert.equal(sentence('Simmer on low heat for 18–20 minutes', [], { heat: { level: 'low', text: 'low heat' }, duration: minutes(18) }), 'Simmer on low heat for 18–20 minutes.')
    assert.equal(sentence('Turn off the heat', [], { heat: { level: 'off', text: 'heat off' } }), 'Turn off the heat.')
    assert.equal(sentence('Bake at 350°F', [], { temperature: { value: 177, unit: 'C', text: '177 °C' } }), 'Bake at 350°F.')
    assert.equal(sentence('Roast for 1 hour 10 minutes', [], { duration: { seconds: 4200, text: '70 min' } }), 'Roast for 1 hour 10 minutes.')
  })

  it('gives way when the text and the step disagree', () => {
    assert.equal(sentence('Cook for 5 minutes', [], { duration: minutes(20) }), null)
    assert.equal(sentence('Fry over high heat', [], { heat: medium }), null)
  })

  it('tells how long from how often', () => {
    assert.equal(sentence('Roast, turning every 5 minutes', [], { duration: minutes(20), interval: { seconds: 300, text: 'every 5 min' } }), 'Roast, turning every 5 minutes (20 min).')
  })
})

describe('written instruction: earlier results', () => {
  const chicken = { kind: 'step', id: 'a', name: 'marinated chicken' } as const

  it('marks them, and knows whether the text names all the step works on', () => {
    const annotated = write('Sear the @[marinated chicken](step:a)', [], { products: [chicken] })
    assert.deepEqual(annotated, { runs: [{ text: 'Sear the ' }, { text: 'marinated chicken', kind: 'product', productId: 'a' }, { text: '.' }], complete: true })
    assert.equal(write('Sear the chicken', [], { products: [chicken] })?.complete, true)
    assert.equal(write('Sear until golden', [], { products: [chicken] })?.complete, false)
    assert.equal(write('Sear until golden', [uses('1', 'oil', 1, '1 tbsp', { unitWords: TBSP })])?.complete, false)
  })
})

describe('written instruction: no usable text', () => {
  it('returns nothing', () => {
    assert.equal(write(''), null)
    assert.equal(write('  . '), null)
    assert.equal(write(`Stir ${'and stir '.repeat(40)}`), null)
  })
})
