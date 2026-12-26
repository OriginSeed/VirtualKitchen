import { API, apiGet, apiPost, apiPut, type CatalogItem } from '../../../api'
import type { UnitType } from '../../../types/kitchen'

export type CatalogKind = 'ingredients' | 'equipment'

export interface CatalogItemValues {
  name: string
  description: string
  /** Ingredients only. */
  defaultUnit?: UnitType
  category?: string
}

/** Where one item's picture stands. */
export interface PictureState {
  resourceId: number
  /** Null when no picture was ever asked for. */
  status: 'QUEUED' | 'GENERATING' | 'READY' | 'FAILED' | null
  /** What asking did; null when only looking. */
  outcome: 'QUEUED' | 'IN_PROGRESS' | 'ALREADY_EXISTS' | 'NOT_FOUND' | 'NOT_ELIGIBLE' | null
  imageUrl: string | null
  failureReason: string | null
}

const itemsUrl = (kind: CatalogKind) => (kind === 'ingredients' ? API.catalog.ingredients : API.catalog.equipment)
const picturesUrl = (kind: CatalogKind) => `/api/v1/admin/global-assets/${kind}`

/** The things every recipe and pantry picks from. Changing them is for admins; pictures are paid with the admin's credits. */
export const AdminCatalogApi = {
  list: (kind: CatalogKind) => apiGet<CatalogItem[]>(itemsUrl(kind)),
  add: (kind: CatalogKind, values: CatalogItemValues) => apiPost<CatalogItem>(itemsUrl(kind), values),
  update: (kind: CatalogKind, id: number, values: CatalogItemValues) => apiPut<CatalogItem>(`${itemsUrl(kind)}/${id}`, values),

  makePicture: (kind: CatalogKind, id: number) => apiPost<PictureState>(`${picturesUrl(kind)}/${id}/image`, {}),
  /** One for every item that has none. */
  makeMissingPictures: (kind: CatalogKind) => apiPost<{ items: PictureState[] }>(`${picturesUrl(kind)}/images/missing`, {}),
  picture: (kind: CatalogKind, id: number) => apiGet<PictureState>(`${picturesUrl(kind)}/${id}/image`),
}
