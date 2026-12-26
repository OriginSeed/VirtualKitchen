/**
 * The signed-in app's places. The same few on PC (top bar) and phones (bottom tabs): Kitchen, Recipes, Pantry, plus
 * Create, the account and (for admins) Admin.
 */
export const KITCHEN_BASE = '/kitchen'

/** Where every "Create" button goes. */
export const NEW_RECIPE_PATH = `${KITCHEN_BASE}/create`

export type KitchenArea = 'home' | 'recipes' | 'create' | 'pantry' | 'account' | 'admin'

export interface AreaLink {
  area: KitchenArea
  label: string
  to: string
}

const MAIN_AREAS: AreaLink[] = [
  { area: 'home', label: 'Kitchen', to: KITCHEN_BASE },
  { area: 'recipes', label: 'Recipes', to: `${KITCHEN_BASE}/recipes` },
  { area: 'pantry', label: 'Pantry', to: `${KITCHEN_BASE}/pantry` },
]

/** The top bar's links. */
export const areaLinks = (isAdmin: boolean): AreaLink[] =>
  isAdmin ? [...MAIN_AREAS, { area: 'admin', label: 'Admin', to: `${KITCHEN_BASE}/admin` }] : MAIN_AREAS

const isUnder = (pathname: string, path: string) => pathname === path || pathname.startsWith(`${path}/`)

/** Address prefixes (under /kitchen) of each place besides home. */
const AREA_PATHS: [string, KitchenArea][] = [
  ['recipes', 'recipes'],
  ['discover', 'recipes'],
  ['create', 'create'],
  ['pantry', 'pantry'],
  ['settings', 'account'],
  ['credits', 'account'],
  ['admin', 'admin'],
]

/** Which place a signed-in address belongs to, or null when none should be highlighted. */
export const kitchenAreaOf = (pathname: string): KitchenArea | null => {
  const path = pathname.length > 1 ? pathname.replace(/\/+$/, '') : pathname
  if (path === KITCHEN_BASE) return 'home'
  return AREA_PATHS.find(([prefix]) => isUnder(path, `${KITCHEN_BASE}/${prefix}`))?.[1] ?? null
}

/** Phone tabs. "me" is not a page: it opens the account sheet. */
export type MobileTab = 'home' | 'recipes' | 'create' | 'pantry' | 'me'

export interface MobileTabItem {
  tab: MobileTab
  label: string
  icon: string
  /** Where the tab goes; absent for "me", which opens a sheet instead. */
  to?: string
}

export const MOBILE_TABS: MobileTabItem[] = [
  { tab: 'home', label: 'Home', icon: '🏠', to: KITCHEN_BASE },
  { tab: 'recipes', label: 'Recipes', icon: '📖', to: `${KITCHEN_BASE}/recipes` },
  { tab: 'create', label: 'Create', icon: '+', to: NEW_RECIPE_PATH },
  { tab: 'pantry', label: 'Pantry', icon: '🥕', to: `${KITCHEN_BASE}/pantry` },
  { tab: 'me', label: 'Me', icon: '👤' },
]

/** Which tab a signed-in address belongs to. */
export const mobileTabOf = (pathname: string): MobileTab | null => {
  const area = kitchenAreaOf(pathname)
  return area === 'account' || area === 'admin' ? 'me' : area
}

/**
 * Full-screen flows with their own header and back button (creating a recipe, the recipe tool): the phone tab bar is
 * hidden there so the flow gets the whole screen.
 */
export const isFullScreenFlow = (pathname: string) =>
  /^\/kitchen\/recipes\/[^/]+\/tool(\/|$)/.test(pathname) || isUnder(pathname, NEW_RECIPE_PATH)
