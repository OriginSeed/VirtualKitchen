import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  cartLineTotal,
  clampCartQuantity,
  clearCart,
  compatibleCartUnits,
  convertCartLineUnit,
  defaultShopPrice,
  MAX_CART_QUANTITY,
  getCartStorageKey,
  loadCart,
  mergeCartLine,
  normalizeCartItems,
  saveCart,
  type CartItem,
  type CartStorage,
} from '../src/shared/cart/cartStorage.ts'

const memoryStorage = (): CartStorage & { data: Map<string, string> } => {
  const data = new Map<string, string>()
  return {
    data,
    getItem: (key) => data.get(key) ?? null,
    setItem: (key, value) => void data.set(key, value),
    removeItem: (key) => void data.delete(key),
  }
}

const onion = (quantity: number, unit: CartItem['unit'] = 'KG'): CartItem => ({
  itemId: 42, itemType: 'INGREDIENT', itemName: 'Onion', quantity, unit, price: 5,
})

describe('cart storage', () => {
  it('round-trips a cart per user', () => {
    const storage = memoryStorage()
    saveCart(3, [onion(2)], storage)
    assert.deepEqual(loadCart(3, storage), [onion(2)])
    assert.deepEqual(loadCart(4, storage), [])
    assert.ok(storage.data.has(getCartStorageKey(3)))
    clearCart(3, storage)
    assert.deepEqual(loadCart(3, storage), [])
  })

  it('drops malformed entries and survives bad JSON', () => {
    assert.deepEqual(
      normalizeCartItems([
        { itemId: '42', itemType: 'INGREDIENT', itemName: 'Onion', quantity: '2', unit: 'kg', price: 5 },
        { itemId: 'x', itemName: 'Broken', quantity: 1, price: 1 },
        { itemId: 9, itemName: 'Zero', quantity: 0, price: 1 },
        null,
      ]),
      [onion(2)],
    )
    const storage = memoryStorage()
    storage.setItem(getCartStorageKey(1), '{not json')
    assert.deepEqual(loadCart(1, storage), [])
    assert.deepEqual(loadCart(1, null), [])
  })

  it('applies the shop price rule', () => {
    assert.equal(defaultShopPrice('INGREDIENT'), 60)
    assert.equal(defaultShopPrice('EQUIPMENT', null), 999)
    assert.equal(defaultShopPrice('INGREDIENT', 2.5), 2.5)
  })
})

describe('cart line merging', () => {
  it('appends a new item', () => {
    assert.deepEqual(mergeCartLine([], onion(1)), [onion(1)])
  })

  it('adds quantities in "add" mode, keeping the existing unit', () => {
    assert.deepEqual(mergeCartLine([onion(2, 'GRAM')], onion(1, 'KG'), 'add'), [onion(3, 'GRAM')])
  })

  it('tops up to at least the needed quantity in "atLeast" mode', () => {
    assert.deepEqual(mergeCartLine([onion(1)], onion(2), 'atLeast'), [onion(2)])
    assert.deepEqual(mergeCartLine([onion(3)], onion(2), 'atLeast'), [onion(3)])
    // Less than needed in another unit of the same kind: the needed line replaces it.
    assert.deepEqual(mergeCartLine([onion(500, 'GRAM')], onion(1), 'atLeast'), [onion(1)])
    // Already enough in another unit of the same kind: kept as it is.
    assert.deepEqual(mergeCartLine([onion(1500, 'GRAM')], onion(1), 'atLeast'), [onion(1500, 'GRAM')])
    // Units of another kind can't be compared: the needed line replaces it.
    assert.deepEqual(mergeCartLine([onion(3, 'COUNT')], onion(1), 'atLeast'), [onion(1)])
  })

  it('caps "add" at the most a line may hold', () => {
    assert.deepEqual(mergeCartLine([onion(98, 'COUNT')], onion(5, 'COUNT'), 'add'), [onion(MAX_CART_QUANTITY.COUNT, 'COUNT')])
  })
})

describe('cart units and quantities', () => {
  it('converts a line between units of one kind at the same cost', () => {
    const kg: CartItem = { ...onion(1.5), price: 60 }
    const grams = convertCartLineUnit(kg, 'GRAM')
    assert.equal(grams.quantity, 1500)
    assert.equal(grams.price, 0.06)
    assert.equal(cartLineTotal(grams), cartLineTotal(kg))
    assert.deepEqual(convertCartLineUnit(grams, 'KG'), kg)
    // Another kind: unchanged.
    assert.deepEqual(convertCartLineUnit(kg, 'ML'), kg)
  })

  it('offers only units of the same kind', () => {
    assert.deepEqual(compatibleCartUnits('GRAM'), ['GRAM', 'KG'])
    assert.deepEqual(compatibleCartUnits('LITER'), ['ML', 'LITER'])
    assert.deepEqual(compatibleCartUnits('COUNT'), ['COUNT'])
  })

  it('clamps quantities to sensible values', () => {
    assert.equal(clampCartQuantity('COUNT', 2.5), 3)
    assert.equal(clampCartQuantity('COUNT', 100000), 99)
    assert.equal(clampCartQuantity('KG', 100000), 50)
    assert.equal(clampCartQuantity('KG', 1.23456), 1.235)
    assert.equal(clampCartQuantity('GRAM', 0), 0)
    assert.equal(clampCartQuantity('GRAM', Number.NaN), 0)
    assert.equal(clampCartQuantity('GRAM', -3), 0)
  })

  it('leaves other items alone', () => {
    const pan: CartItem = { itemId: 42, itemType: 'EQUIPMENT', itemName: 'Pan', quantity: 1, unit: 'COUNT', price: 50 }
    assert.deepEqual(mergeCartLine([pan], onion(1), 'atLeast'), [pan, onion(1)])
  })
})
