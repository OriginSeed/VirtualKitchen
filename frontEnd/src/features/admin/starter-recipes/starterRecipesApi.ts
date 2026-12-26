import { apiGet, apiPost, LONG_TIMEOUT_MS } from '../../../api'

export interface StarterSettings {
  /** Why no run can be started on this server, or null. */
  problem: string | null
  maxPerRun: number
  /** The most one recipe can cost. */
  creditsPerRecipe: number
  creditsPerSearch: number
  availableCredits: number
}

export interface FoundDish {
  /** Null when the run covers the country as a whole. */
  region: string | null
  name: string
  description: string | null
  alreadyPublic: boolean
}

export type DishStatus = 'WAITING' | 'WRITING' | 'STEPS' | 'MEDIA' | 'PUBLISHED' | 'NEEDS_LOOK' | 'FAILED' | 'MADE_PRIVATE'

export interface RunDish {
  id: string
  name: string
  region: string | null
  status: DishStatus
  recipeId: number | null
  /** Trying it again can help. */
  retryable: boolean
  problem: string | null
}

export interface StarterRun {
  id: string
  country: string
  regions: string[]
  wishes: string | null
  status: 'RUNNING' | 'PAUSED' | 'STOPPED' | 'FINISHED'
  pauseReason: string | null
  /** Something is still being done. */
  active: boolean
  total: number
  counts: Partial<Record<DishStatus, number>>
  /** Null in the list of runs. */
  dishes: RunDish[] | null
  createdAt: string
  finishedAt: string | null
}

/** Times in seconds; null when nothing was measured. */
export interface RunStage {
  name: string
  count: number
  typicalWait: number | null
  slowestWait: number | null
  typicalWork: number | null
  slowestWork: number | null
}

export interface RunNumbers {
  seconds: number
  recipesPerMinute: number
  stages: RunStage[]
  aiRequests: number
  failedRequests: number
  /** Calls a provider refused because there were too many. */
  slowedDown: number
  retries: number
  secondModel: number
  files: number
  storedBytes: number
  creditsSpent: number
  dollars: number
}

export interface DishSearch {
  country: string
  regions: string[]
  perRegion: number
  wishes: string
}

const BASE = '/api/v1/admin/starter-recipes'
const runUrl = (id: string) => `${BASE}/runs/${encodeURIComponent(id)}`

/** AI names the best-known dishes of a place, makes them all and publishes them. Paid with the admin's credits. */
export const StarterRecipesApi = {
  settings: () => apiGet<StarterSettings>(`${BASE}/settings`),
  findDishes: (search: DishSearch, requestId: string) =>
    apiPost<FoundDish[]>(`${BASE}/dishes`, { ...search, requestId }, { timeout: LONG_TIMEOUT_MS }),

  /** The same `requestId` again returns the run it started. */
  start: (search: DishSearch, dishes: FoundDish[], requestId: string) => apiPost<StarterRun>(`${BASE}/runs`, {
    requestId,
    country: search.country,
    regions: search.regions,
    wishes: search.wishes,
    dishes: dishes.map(({ region, name, description }) => ({ region, name, description })),
  }),
  runs: () => apiGet<StarterRun[]>(`${BASE}/runs`),
  run: (id: string) => apiGet<StarterRun>(runUrl(id)),
  numbers: (id: string) => apiGet<RunNumbers>(`${runUrl(id)}/numbers`),

  stop: (id: string) => apiPost<StarterRun>(`${runUrl(id)}/stop`, {}),
  resume: (id: string) => apiPost<StarterRun>(`${runUrl(id)}/continue`, {}),
  /** One dish, or every one that didn't work. */
  retry: (id: string, dishId?: string) => apiPost<StarterRun>(`${runUrl(id)}/retry`, { dishId: dishId ?? null }),
  makePrivate: (id: string) => apiPost<StarterRun>(`${runUrl(id)}/make-private`, {}),
}
