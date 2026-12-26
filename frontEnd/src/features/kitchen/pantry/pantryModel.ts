/**
 * What the Pantry shows and how its amounts change. Pure (no React, no fetching) so it is unit-tested.
 */
import type { CatalogItem, InventoryItem } from '../../../api'
import type { ItemType, UnitType } from '../../../types/kitchen'
import { formatNumber } from '../../../shared/format/number.ts'

/** The Pantry's two halves, each with its own address. */
export type PantryKind = 'ingredients' | 'equipment'

export const ITEM_TYPE_OF: Record<PantryKind, ItemType> = { ingredients: 'INGREDIENT', equipment: 'EQUIPMENT' }

/** Amounts at or below this are nothing left: unit conversions can leave dust such as 1e-12. */
const NOTHING = 1e-9
/** The server's own limit. */
export const MAX_AMOUNT = 1_000_000

/** Whether something of it is left. The server keeps a row that was used up, at 0. */
export const isInKitchen = (item: { quantity?: number | null }): boolean =>
  item.quantity != null && Number.isFinite(item.quantity) && item.quantity > NOTHING

const UNIT_LABELS: Record<UnitType, string> = { GRAM: 'g', KG: 'kg', ML: 'ml', LITER: 'l', COUNT: 'pcs' }

export const PANTRY_UNITS = Object.keys(UNIT_LABELS) as UnitType[]

export const unitLabel = (unit: UnitType): string => UNIT_LABELS[unit]

/** The server's unit, or pieces for anything unknown. */
export const toPantryUnit = (unit: string | null | undefined): UnitType => {
  const upper = unit?.trim().toUpperCase()
  return PANTRY_UNITS.find((known) => known === upper) ?? 'COUNT'
}

/** Categories that are poured, however a recipe measures them (lemon juice by the spoon, oil by the cup). */
const POURED = new Set(['liquids', 'oils-fats', 'condiments'])

/**
 * The unit a newly picked item starts in: the one it already has in this kitchen, else the catalog's. The catalog
 * stores a recipe's spoons and cups as a volume, but at home salt, flour and butter are weighed.
 */
export const startUnit = (item: CatalogItem, owned?: InventoryItem): UnitType => {
  if (owned) return toPantryUnit(owned.unit)
  const unit = toPantryUnit(item.defaultUnit)
  if (unit !== 'ML' && unit !== 'LITER') return unit
  const recipeUnit = item.recipeUnits?.[0]
  const isPoured = !recipeUnit || recipeUnit === 'ml' || recipeUnit === 'l' || POURED.has(item.category ?? '')
  return isPoured ? unit : 'GRAM'
}

/** What − and + change an amount by. */
const STEP: Record<UnitType, number> = { GRAM: 50, KG: 0.25, ML: 50, LITER: 0.25, COUNT: 1 }
/** The amount a newly picked item starts at. */
const START: Record<UnitType, number> = { GRAM: 100, KG: 1, ML: 100, LITER: 1, COUNT: 1 }

export const startAmount = (unit: UnitType): number => START[unit]

const round = (amount: number) => Math.round(amount * 1000) / 1000

/** The amount one step up or down: 0 when nothing would be left. */
export const stepAmount = (amount: number, unit: UnitType, direction: 1 | -1): number =>
  Math.min(MAX_AMOUNT, Math.max(0, round(amount + direction * STEP[unit])))

/** The number typed into an amount field ("1.5" or "1,5"), or null when it isn't a usable amount. */
export const parseAmount = (text: string): number | null => {
  const amount = Number(text.trim().replace(',', '.'))
  return text.trim() && Number.isFinite(amount) && amount > NOTHING && amount <= MAX_AMOUNT ? round(amount) : null
}

const BASE: Partial<Record<UnitType, { base: 'weight' | 'volume'; size: number }>> = {
  GRAM: { base: 'weight', size: 1 },
  KG: { base: 'weight', size: 1000 },
  ML: { base: 'volume', size: 1 },
  LITER: { base: 'volume', size: 1000 },
}

/** The same amount in another unit (1 kg is 1000 g), or null when the units measure different things. */
export const convertAmount = (amount: number, from: UnitType, to: UnitType): number | null => {
  if (from === to) return amount
  const [a, b] = [BASE[from], BASE[to]]
  return a && b && a.base === b.base ? round((amount * a.size) / b.size) : null
}

/** "400 g", "2 pcs". */
export const amountText = (quantity: number | null | undefined, unit: string | null | undefined): string =>
  `${formatNumber(quantity ?? 0)} ${unitLabel(toPantryUnit(unit))}`

const matches = (query: string, ...names: Array<string | null | undefined>) =>
  names.some((name) => name?.toLowerCase().includes(query))

/** What is in one half of the Pantry, by name, narrowed to a search. */
export const pantryItems = (items: InventoryItem[], kind: PantryKind, search = ''): InventoryItem[] => {
  const query = search.trim().toLowerCase()
  return items
    .filter((item) => item.itemType === ITEM_TYPE_OF[kind] && isInKitchen(item) && (!query || matches(query, item.itemName)))
    .sort((a, b) => (a.itemName ?? '').localeCompare(b.itemName ?? ''))
}

/**
 * Catalog items for the words typed: names that start with them first, then names containing them, then other names
 * the item goes by. Without words, the catalog's own order.
 */
export const searchCatalog = (catalog: CatalogItem[], search: string, limit = 40): CatalogItem[] => {
  const query = search.trim().toLowerCase()
  if (!query) return catalog.slice(0, limit)
  const rank = (item: CatalogItem) => {
    const name = item.name.toLowerCase()
    if (name.startsWith(query)) return 0
    if (name.includes(query)) return 1
    return matches(query, ...(item.aliases ?? [])) ? 2 : 3
  }
  return catalog
    .map((item) => ({ item, rank: rank(item) }))
    .filter((entry) => entry.rank < 3)
    .sort((a, b) => a.rank - b.rank || a.item.name.localeCompare(b.item.name))
    .slice(0, limit)
    .map((entry) => entry.item)
}

export type PantryCounts = { ingredients: number; equipment: number }

export const pantryCounts = (items: InventoryItem[]): PantryCounts => ({
  ingredients: pantryItems(items, 'ingredients').length,
  equipment: pantryItems(items, 'equipment').length,
})
