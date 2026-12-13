/**
 * The shop cart, persisted per user in localStorage (`virtual-kitchen.cart.<userId>`). Shared by the
 * shop (ShopView) and the recipe-order ingredient check, which adds missing ingredients to
 * the same cart before sending the user to the shop.
 *
 * Pure apart from the injectable storage, and free of runtime imports, so node:test can import it.
 */

import type { ItemType, UnitType } from '../../types/kitchen'


export interface CartItem {
  itemId: number
  itemType: ItemType
  itemName: string
  quantity: number
  unit: UnitType
  /** Price per unit (shop prices are frontend defaults — see defaultShopPrice). */
  price: number
}

/**
 * Router state sent with `/kitchen/shop?resumeRecipeOrder=<id>` (the recipe-order ingredient check's
 * "Buy missing ingredients"), so the shop's banner can name the order without fetching it.
 */
export type ShopResumeState = {
  recipeOrderCode?: string
}

/** The subset of the Web Storage API the cart needs (localStorage, or a fake in tests). */
export type CartStorage = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

/** Demo prices in INR (the catalog has no prices yet). */
const DEFAULT_INGREDIENT_PRICE = 60
const DEFAULT_EQUIPMENT_PRICE = 999

/** The shop's price rule: the item's base price when it has one, else the default for its type. */
export const defaultShopPrice = (itemType: ItemType, basePrice?: number | null): number =>
  basePrice ?? (itemType === 'EQUIPMENT' ? DEFAULT_EQUIPMENT_PRICE : DEFAULT_INGREDIENT_PRICE)

export const getCartStorageKey = (userId: number) => `virtual-kitchen.cart.${userId}`

export const getCartItemKey = (itemType: ItemType, itemId: number) => `${itemType}-${itemId}`

export const toCartUnit = (value: unknown): UnitType => {
  const normalized = String(value ?? '').trim().toUpperCase()

  if (normalized === 'KG') return 'KG'
  if (normalized === 'GRAM') return 'GRAM'
  if (normalized === 'LITER') return 'LITER'
  if (normalized === 'ML') return 'ML'

  return 'COUNT'
}

/**
 * Units of the same kind convert into each other (1 KG = 1000 GRAM, 1 LITER = 1000 ML); different kinds (weight,
 * volume, count) don't. A line's `price` is always per one of its own `unit`, so changing the unit converts the
 * quantity and the price together and the line costs the same (the server totals price × quantity as sent).
 */
const UNIT_KIND: Record<UnitType, { kind: 'weight' | 'volume' | 'count'; factor: number }> = {
  GRAM: { kind: 'weight', factor: 1 },
  KG: { kind: 'weight', factor: 1000 },
  ML: { kind: 'volume', factor: 1 },
  LITER: { kind: 'volume', factor: 1000 },
  COUNT: { kind: 'count', factor: 1 },
}

/** The units a line in `unit` can be switched to: the same kind only. */
export const compatibleCartUnits = (unit: UnitType): UnitType[] =>
  (Object.keys(UNIT_KIND) as UnitType[]).filter((other) => UNIT_KIND[other].kind === UNIT_KIND[unit].kind)

/** The most of one item a cart line may hold, per unit — big enough for any kitchen, small enough to catch typos. */
export const MAX_CART_QUANTITY: Record<UnitType, number> = { KG: 50, GRAM: 50_000, LITER: 50, ML: 50_000, COUNT: 99 }

const round = (value: number, places: number) => Math.round(value * 10 ** places) / 10 ** places

/**
 * A quantity the cart accepts for `unit`: whole numbers for counted items, at most 3 decimals otherwise, capped at
 * MAX_CART_QUANTITY. Zero or less (or not a number) stays 0, which the cart treats as "remove this line".
 */
export const clampCartQuantity = (unit: UnitType, quantity: number): number => {
  if (!Number.isFinite(quantity) || quantity <= 0) return 0
  const rounded = unit === 'COUNT' ? Math.round(quantity) : round(quantity, 3)
  return Math.min(MAX_CART_QUANTITY[unit], Math.max(unit === 'COUNT' ? 1 : 0.001, rounded))
}

/** The line in another unit of the same kind, costing the same; a unit of another kind leaves it unchanged. */
export const convertCartLineUnit = (item: CartItem, unit: UnitType): CartItem => {
  const from = UNIT_KIND[item.unit]
  const to = UNIT_KIND[unit]
  if (item.unit === unit || from.kind !== to.kind) return item
  const ratio = from.factor / to.factor // 1 KG → 1000 GRAM: ratio 1000
  return {
    ...item,
    unit,
    quantity: clampCartQuantity(unit, item.quantity * ratio),
    price: round(item.price / ratio, 6),
  }
}

/** What one line costs. */
export const cartLineTotal = (item: CartItem): number => item.price * item.quantity

/** Parsed cart contents with anything malformed dropped. */
export const normalizeCartItems = (value: unknown): CartItem[] => {
  if (!Array.isArray(value)) return []

  return value
    .map((entry) => {
      const raw = (entry && typeof entry === 'object' ? entry : {}) as Record<string, unknown>
      return {
        itemId: Number(raw.itemId),
        itemType: (raw.itemType === 'EQUIPMENT' ? 'EQUIPMENT' : 'INGREDIENT') as ItemType,
        itemName: String(raw.itemName ?? ''),
        quantity: Number(raw.quantity),
        unit: toCartUnit(raw.unit),
        price: Number(raw.price),
      }
    })
    .filter((entry) => Number.isFinite(entry.itemId) && entry.itemName && entry.quantity > 0 && entry.price >= 0)
}

const defaultStorage = (): CartStorage | null => {
  try {
    return typeof localStorage === 'undefined' ? null : localStorage
  } catch {
    // Storage can be blocked entirely (privacy settings) — the cart then just doesn't persist.
    return null
  }
}

export const loadCart = (userId: number, storage: CartStorage | null = defaultStorage()): CartItem[] => {
  try {
    const raw = storage?.getItem(getCartStorageKey(userId))
    return raw ? normalizeCartItems(JSON.parse(raw)) : []
  } catch {
    return []
  }
}

/**
 * Fired on `window` (detail: the user id) whenever this tab saves or clears a cart, so other parts of the page —
 * the navbar's cart badge — follow along. Other tabs hear about it through the `storage` event instead.
 */
export const CART_CHANGED_EVENT = 'virtual-kitchen:cart-changed'

const announceCartChange = (userId: number) => {
  if (typeof window === 'undefined' || typeof CustomEvent === 'undefined') return
  window.dispatchEvent(new CustomEvent(CART_CHANGED_EVENT, { detail: userId }))
}

export const saveCart = (userId: number, items: CartItem[], storage: CartStorage | null = defaultStorage()): void => {
  try {
    storage?.setItem(getCartStorageKey(userId), JSON.stringify(items))
  } catch {
    // Quota/blocked storage: the in-memory cart still works for this visit.
  }
  announceCartChange(userId)
}

export const clearCart = (userId: number, storage: CartStorage | null = defaultStorage()): void => {
  try {
    storage?.removeItem(getCartStorageKey(userId))
  } catch {
    // Nothing to clear.
  }
  announceCartChange(userId)
}

/** Removes every user's saved cart from this browser (on sign-out, so the next person doesn't see it). */
export const clearAllCarts = (storage: (CartStorage & Pick<Storage, 'key' | 'length'>) | null = defaultStorage() as Storage | null): void => {
  if (!storage) return
  try {
    const prefix = 'virtual-kitchen.cart.'
    const keys: string[] = []
    for (let i = 0; i < storage.length; i++) {
      const key = storage.key(i)
      if (key?.startsWith(prefix)) keys.push(key)
    }
    keys.forEach((key) => storage.removeItem(key))
  } catch {
    // Nothing to clear.
  }
}

/** How many different things are in the cart (the badge counts lines, not 500 grams of flour). */
export const cartLineCount = (items: CartItem[]): number => items.length

/**
 * How a line is merged into a cart that already holds the same item:
 * - 'add': its quantity is added (the shop's "+ Add one more"), keeping the existing unit;
 * - 'atLeast': the cart ends up holding at least this quantity in this unit — re-adding the same
 *   shortage twice doesn't double it. A different unit can't be compared without a conversion, so
 *   the line replaces the existing quantity and unit.
 */
export type CartMergeMode = 'add' | 'atLeast'

export const mergeCartLine = (items: CartItem[], line: CartItem, mode: CartMergeMode = 'add'): CartItem[] => {
  const key = getCartItemKey(line.itemType, line.itemId)
  const existing = items.find((item) => getCartItemKey(item.itemType, item.itemId) === key)

  if (!existing) return [...items, line]

  return items.map((item) => {
    if (item !== existing) return item
    if (mode === 'add') return { ...item, quantity: clampCartQuantity(item.unit, item.quantity + line.quantity) || item.quantity }
    // The same kind of unit: compare in the new line's unit, so 1 KG already in the cart covers a 500 GRAM shortage.
    const comparable = convertCartLineUnit(item, line.unit)
    if (comparable.unit === line.unit && comparable.quantity >= line.quantity) return item
    // Not enough (or units that can't be compared): the needed line replaces it, with its own price per unit.
    return { ...item, quantity: line.quantity, unit: line.unit, price: line.price }
  })
}

/** The unit a price is for: "/ kg", "/ g", "each" (shop cards and cart lines say the same). */
const PRICE_UNIT: Record<UnitType, string> = { GRAM: '/ g', KG: '/ kg', ML: '/ ml', LITER: '/ L', COUNT: 'each' }
export const priceUnitLabel = (unit: UnitType) => PRICE_UNIT[unit]
