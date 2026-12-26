/**
 * Kitchen, store catalog and inventory types shared across features. Field names mirror the backend
 * (KitchenResponseDTO, store.model.ItemType, store.units.UnitType).
 */

/** A user's kitchen; every user gets one on signup. */
export interface Kitchen {
  id: number
  name: string
  ownerId: number
}

/** What a catalog or pantry entry is. */
export type ItemType = 'INGREDIENT' | 'EQUIPMENT'

/** The units the pantry measures amounts in. */
export type UnitType = 'KG' | 'GRAM' | 'LITER' | 'ML' | 'COUNT'
