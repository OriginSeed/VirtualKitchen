import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { formatNumber } from '../../packages/core/src/format/number.ts'
import { addAmount, amountsText, type IngredientAmount } from '../../packages/core/src/recipe/view/ingredientAmounts.ts'

const amount = (quantity: number | null, unit: string, customUnit = ''): IngredientAmount => ({ quantity, unit, customUnit })
const total = (...used: IngredientAmount[]) => used.reduce<IngredientAmount[]>(addAmount, [])
const format = (quantity: number | null, unit: string, customUnit: string) =>
  quantity == null ? 'to taste' : `${formatNumber(quantity)} ${customUnit || unit}`

describe('ingredient amounts', () => {
  it('adds up what the steps use, per unit', () => {
    assert.deepEqual(total(amount(1, 'cup'), amount(200, 'g'), amount(0.5, 'cup')), [amount(1.5, 'cup'), amount(200, 'g')])
  })

  it('keeps two custom units apart', () => {
    assert.equal(total(amount(1, 'custom', 'knob'), amount(1, 'custom', 'stick'), amount(2, 'custom', 'knob')).length, 2)
  })

  it('lists "to taste" once, next to a measured amount', () => {
    const salt = total(amount(0.25, 'tsp'), amount(null, 'to-taste'), amount(null, 'to-taste'))
    assert.equal(amountsText(salt, 1, format), '0.25 tsp + to taste')
  })

  it('scales the numbers and leaves the rest', () => {
    const salt = total(amount(0.25, 'tsp'), amount(null, 'to-taste'))
    assert.equal(amountsText(salt, 2, format), '0.5 tsp + to taste')
    assert.equal(amountsText([amount(200, 'g')], 0.5, format), '100 g')
  })

  it('says nothing when no step states an amount', () => {
    assert.equal(amountsText([], 2, format), '')
  })

  it('does not change the list it was given', () => {
    const before = [amount(1, 'cup')]
    addAmount(before, amount(1, 'cup'))
    assert.deepEqual(before, [amount(1, 'cup')])
  })
})

describe('numbers for display', () => {
  it('rounds to two decimals', () => {
    assert.equal(formatNumber(1 / 3), '0.33')
    assert.equal(formatNumber(1.5), '1.5')
    assert.equal(formatNumber(250), '250')
  })

  it('never rounds a tiny amount down to nothing', () => {
    assert.equal(formatNumber(0.004), '0.004')
    assert.equal(formatNumber(0), '0')
  })

  it('shows a dash when there is no number', () => {
    assert.equal(formatNumber(null), '—')
    assert.equal(formatNumber(Number.NaN, ''), '')
  })
})
