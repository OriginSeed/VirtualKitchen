/** The pantry (what a user has in their kitchen) and the catalog its items come from. */

import type { ItemType, UnitType } from '../types/kitchen'
import { apiDelete, apiGet, apiPost, apiPut } from './client'
import { API } from './endpoints'

export interface InventoryItem {
  id: number
  kitchenId?: number
  userId?: number
  itemId?: number
  itemName?: string
  itemType?: string
  quantity?: number
  unit?: string
  lastUpdated?: string
  /** Catalog image of the ingredient/equipment; null until one is generated. */
  imageUrl?: string | null
  /** Emoji shown while there is no image. */
  icon?: string | null
}

/** An ingredient or a piece of equipment everyone can pick from. */
export interface CatalogItem {
  id: number
  name: string
  itemType?: string
  description?: string
  defaultUnit?: string | null
  /** Generated catalog image; null until an admin generates one. */
  imageUrl?: string | null
  /** Other names it is found by. */
  aliases?: string[] | null
  /** Emoji shown while there is no image. */
  icon?: string | null
  /** Ingredient category id (shared/catalog/stepCatalogs.data.json). */
  category?: string | null
  /** Units recipes measure it in, the usual one first (ingredients only). */
  recipeUnits?: string[] | null
}

export interface NewPantryItem {
  itemType: ItemType
  itemId: number
  quantity: number
  unit: UnitType
}

/** Every change answers with the whole pantry as it is now. */
export const PantryApi = {
  list(kitchenId: number): Promise<InventoryItem[]> {
    return apiGet<InventoryItem[]>(API.inventory.byKitchenId(kitchenId))
  },

  /**
   * Adds items in one go; one that is already there gets the new amount on top. Tried again with the same `requestId`,
   * because the answer never arrived, they aren't added twice.
   */
  add(kitchenId: number, items: NewPantryItem[], requestId: string): Promise<InventoryItem[]> {
    return apiPost<InventoryItem[]>(API.pantry.items(kitchenId), { items, requestId })
  },

  /** `keepalive` lets the change go out while the page closes. */
  setAmount(kitchenId: number, inventoryId: number, quantity: number, unit: UnitType, keepalive = false): Promise<InventoryItem[]> {
    return apiPut<InventoryItem[]>(API.pantry.item(kitchenId, inventoryId), { quantity, unit }, { keepalive })
  },

  remove(kitchenId: number, inventoryId: number): Promise<InventoryItem[]> {
    return apiDelete<InventoryItem[]>(API.pantry.item(kitchenId, inventoryId))
  },
}

export const CatalogApi = {
  getIngredients(): Promise<CatalogItem[]> {
    return apiGet<CatalogItem[]>(API.catalog.ingredients)
  },

  getEquipment(): Promise<CatalogItem[]> {
    return apiGet<CatalogItem[]>(API.catalog.equipment)
  },
}
