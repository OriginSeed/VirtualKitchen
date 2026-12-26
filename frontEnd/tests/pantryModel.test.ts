import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  amountText, convertAmount, isInKitchen, pantryCounts, pantryItems, parseAmount, searchCatalog, startUnit, stepAmount, toPantryUnit,
} from '../src/features/kitchen/pantry/pantryModel.ts'

const items = [
  { id: 1, itemName: 'Rice', itemType: 'INGREDIENT', quantity: 2, unit: 'KG' },
  { id: 2, itemName: 'Curd', itemType: 'INGREDIENT', quantity: 200, unit: 'GRAM' },
  { id: 3, itemName: 'Salt', itemType: 'INGREDIENT', quantity: 0, unit: 'GRAM' },
  { id: 4, itemName: 'Pan', itemType: 'EQUIPMENT', quantity: 1, unit: 'COUNT' },
]

describe('what the pantry lists', () => {
  it('hides what is used up, float dust included', () => {
    assert.equal(isInKitchen({ quantity: 0 }), false)
    assert.equal(isInKitchen({ quantity: 1e-12 }), false)
    assert.equal(isInKitchen({}), false)
    assert.equal(isInKitchen({ quantity: 0.25 }), true)
  })

  it('shows one half at a time, by name, narrowed to the search', () => {
    assert.deepEqual(pantryItems(items, 'ingredients').map((item) => item.itemName), ['Curd', 'Rice'])
    assert.deepEqual(pantryItems(items, 'ingredients', ' RI ').map((item) => item.itemName), ['Rice'])
    assert.deepEqual(pantryItems(items, 'equipment').map((item) => item.itemName), ['Pan'])
    assert.deepEqual(pantryCounts(items), { ingredients: 2, equipment: 1 })
  })
})

describe('amounts', () => {
  it('step by what makes sense for the unit and stop at nothing', () => {
    assert.equal(stepAmount(3, 'COUNT', 1), 4)
    assert.equal(stepAmount(100, 'GRAM', -1), 50)
    assert.equal(stepAmount(0.75, 'KG', 1), 1)
    assert.equal(stepAmount(30, 'GRAM', -1), 0)
    assert.equal(stepAmount(1, 'COUNT', -1), 0)
  })

  it('read what people type', () => {
    assert.equal(parseAmount(' 1,5 '), 1.5)
    assert.equal(parseAmount('250'), 250)
    for (const text of ['', ' ', '0', '-2', 'two', '1e9']) assert.equal(parseAmount(text), null, text)
  })

  it('convert only between units of the same kind', () => {
    assert.equal(convertAmount(1.5, 'KG', 'GRAM'), 1500)
    assert.equal(convertAmount(250, 'ML', 'LITER'), 0.25)
    assert.equal(convertAmount(2, 'COUNT', 'GRAM'), null)
    assert.equal(convertAmount(2, 'KG', 'LITER'), null)
    assert.equal(convertAmount(2, 'COUNT', 'COUNT'), 2)
  })

  it('start in grams for what is measured by the spoon but bought by weight', () => {
    const unitOf = (category: string, recipeUnit: string, defaultUnit = 'ML') =>
      startUnit({ id: 1, name: 'Item', category, defaultUnit, recipeUnits: [recipeUnit, 'g'] })
    assert.equal(unitOf('salt-seasonings', 'tsp'), 'GRAM')
    assert.equal(unitOf('flours-starches', 'cup'), 'GRAM')
    assert.equal(unitOf('dairy', 'tbsp'), 'GRAM')
    assert.equal(unitOf('dairy', 'ml'), 'ML')
    assert.equal(unitOf('oils-fats', 'tbsp'), 'ML')
    assert.equal(unitOf('eggs', 'piece', 'COUNT'), 'COUNT')
    assert.equal(startUnit({ id: 1, name: 'Item', defaultUnit: 'ML' }), 'ML')
  })

  it('start in the unit the kitchen already uses for it', () => {
    const salt = { id: 1, name: 'Salt', category: 'salt-seasonings', defaultUnit: 'ML', recipeUnits: ['tsp'] }
    assert.equal(startUnit(salt, { id: 9, itemId: 1, unit: 'KG' }), 'KG')
  })

  it('read as short text, whatever the server calls the unit', () => {
    assert.equal(amountText(400, 'GRAM'), '400 g')
    assert.equal(amountText(1.234, 'kg'), '1.23 kg')
    assert.equal(amountText(2, undefined), '2 pcs')
    assert.equal(toPantryUnit('cup'), 'COUNT')
  })
})

describe('searchCatalog', () => {
  const catalog = [
    { id: 1, name: 'Brown rice' }, { id: 2, name: 'Rice' }, { id: 3, name: 'Curd', aliases: ['Yogurt', 'Dahi'] }, { id: 4, name: 'Rice flour' },
  ]

  it('puts names that start with the words first, and finds other names', () => {
    assert.deepEqual(searchCatalog(catalog, 'rice').map((item) => item.id), [2, 4, 1])
    assert.deepEqual(searchCatalog(catalog, 'dahi').map((item) => item.id), [3])
    assert.deepEqual(searchCatalog(catalog, 'xyz'), [])
  })

  it('shows the start of the catalog without words', () => {
    assert.deepEqual(searchCatalog(catalog, '  ', 2).map((item) => item.id), [1, 2])
  })
})
