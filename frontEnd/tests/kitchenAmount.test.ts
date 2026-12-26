import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { formatKitchenAmount } from '../../packages/core/src/format/kitchenAmount.ts'
import { formatFraction } from '../../packages/core/src/format/number.ts'
import { nameInSentence, pluralOf, singularOf } from '../../packages/core/src/format/words.ts'

const unit = (id: string, label = id, shortLabel = id) => ({ id, label, shortLabel })

describe('kitchen amounts', () => {
  it('writes fractions the way recipes do', () => {
    assert.deepEqual([0.125, 0.13, 0.25, 0.33, 0.5, 0.67, 0.75, 1.5, 2.25].map(formatFraction), ['⅛', '⅛', '¼', '⅓', '½', '⅔', '¾', '1½', '2¼'])
    assert.deepEqual([0, 1, 3, 0.4, 2.7].map(formatFraction), ['0', '1', '3', '0.4', '2.7'])
  })

  it('still finds the fraction when a rounded amount is doubled or tripled', () => {
    assert.deepEqual([0.33 * 2, 0.33 * 3, 0.13 * 2, 0.67 * 3, 0.01].map(formatFraction), ['⅔', '1', '¼', '2', '0.01'])
    assert.equal(formatKitchenAmount(0.335 * 3, unit('cup', 'Cup', 'cup')), '1 cup')
  })

  it('writes unit words in the plural and leaves abbreviations alone', () => {
    assert.equal(formatKitchenAmount(0.5, unit('cup', 'Cup', 'cup')), '½ cup')
    assert.equal(formatKitchenAmount(1.5, unit('cup', 'Cup', 'cup')), '1½ cups')
    assert.equal(formatKitchenAmount(8, unit('leaf', 'Leaf', 'leaf')), '8 leaves')
    assert.equal(formatKitchenAmount(3, unit('tbsp', 'Tablespoon (tbsp)', 'tbsp')), '3 tbsp')
    assert.equal(formatKitchenAmount(2, unit('custom', 'knob', 'knob')), '2 knobs')
    assert.equal(formatKitchenAmount(0.0625, unit('tsp', 'Teaspoon (tsp)', 'tsp')), '1 pinch')
    assert.equal(formatKitchenAmount(2, null), '2')
  })

  it('keeps weights and volumes as decimals', () => {
    assert.equal(formatKitchenAmount(1.5, unit('kg', 'Kilogram (kg)', 'kg')), '1.5 kg')
    assert.equal(formatKitchenAmount(250, unit('g', 'Gram (g)', 'g')), '250 g')
  })
})

describe('words in recipe text', () => {
  it('turns one into many and back', () => {
    const pairs = [['onion', 'onions'], ['bay leaf', 'bay leaves'], ['green chili', 'green chilies'], ['tomato', 'tomatoes'], ['berry', 'berries'], ['radish', 'radishes']]
    for (const [one, many] of pairs) {
      assert.equal(pluralOf(one), many)
      assert.equal(singularOf(many), one)
      assert.equal(pluralOf(many), many)
    }
    assert.equal(pluralOf('zucchini'), 'zucchini')
    assert.equal(singularOf('zucchini'), 'zucchini')
    assert.equal(singularOf('asparagus'), 'asparagus')
  })

  it('writes a heading inside a sentence, keeping proper names', () => {
    assert.equal(nameInSentence('Olive Oil'), 'olive oil')
    assert.equal(nameInSentence('Kashmiri Chili Powder'), 'Kashmiri chili powder')
    assert.equal(nameInSentence('japanese curry powder'), 'Japanese curry powder')
    assert.equal(nameInSentence('BBQ Sauce'), 'BBQ sauce')
  })
})
