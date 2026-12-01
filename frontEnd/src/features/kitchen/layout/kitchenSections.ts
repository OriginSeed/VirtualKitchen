/** One entry in the My Kitchen side navigation. `path` is relative to /kitchen ('' is the Overview). */
export interface KitchenSection {
  path: string
  label: string
  icon: string
  /** Sections sharing a group are listed under its heading. */
  group?: string
}

export const KITCHEN_BASE = '/kitchen'

/** My Kitchen's sections, in side-nav order. */
export const KITCHEN_SECTIONS: KitchenSection[] = [
  { path: '', label: 'Overview', icon: '🏠' },
  { path: 'recipes', label: 'My Recipes', icon: '📖' },
  { path: 'ingredients', label: 'Ingredients', icon: '🥕', group: 'Pantry' },
  { path: 'equipment', label: 'Equipment', icon: '🍳', group: 'Pantry' },
  { path: 'shop', label: 'Shop', icon: '🛒' },
  { path: 'orders', label: 'Orders', icon: '🧾' },
]

export const kitchenSectionPath = (section: KitchenSection) =>
  section.path ? `${KITCHEN_BASE}/${section.path}` : KITCHEN_BASE

/** The sections in order, with a group heading wherever a new group starts. */
export const groupKitchenSections = (sections: KitchenSection[] = KITCHEN_SECTIONS) => {
  const rows: Array<{ heading: string } | { section: KitchenSection }> = []
  let currentGroup: string | undefined
  for (const section of sections) {
    if (section.group && section.group !== currentGroup) rows.push({ heading: section.group })
    currentGroup = section.group
    rows.push({ section })
  }
  return rows
}

/**
 * Which top-level navbar area a signed-in path belongs to: Discover, Admin, Account settings, or (everything
 * else under /kitchen — sections, the Recipe Tool, recipe orders) My Kitchen.
 */
export type KitchenArea = 'kitchen' | 'discover' | 'admin' | 'settings'

export const kitchenAreaOf = (pathname: string): KitchenArea => {
  if (pathname.startsWith(`${KITCHEN_BASE}/discover`)) return 'discover'
  if (pathname.startsWith(`${KITCHEN_BASE}/admin`)) return 'admin'
  if (pathname.startsWith(`${KITCHEN_BASE}/settings`)) return 'settings'
  return 'kitchen'
}

/*
 * Phone navigation: a bottom tab bar replaces the navbar's area links (see docs/mobile/MOBILE_UX_ARCHITECTURE.md).
 * "me" is not a page: it opens the account sheet.
 */
export type MobileTab = 'home' | 'recipes' | 'create' | 'kitchen' | 'me'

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
  { tab: 'create', label: 'Create', icon: '+', to: `${KITCHEN_BASE}/recipes?create=1` },
  { tab: 'kitchen', label: 'Kitchen', icon: '🥕', to: `${KITCHEN_BASE}/ingredients` },
  { tab: 'me', label: 'Me', icon: '👤' },
]

const isUnder = (pathname: string, path: string) => pathname === path || pathname.startsWith(`${path}/`)

/** Which tab a signed-in address belongs to, or null when none should be highlighted. */
export const mobileTabOf = (pathname: string, search = ''): MobileTab | null => {
  const path = pathname.length > 1 ? pathname.replace(/\/+$/, '') : pathname
  if (path === KITCHEN_BASE) return 'home'
  if (isUnder(path, `${KITCHEN_BASE}/recipes`)) {
    return new URLSearchParams(search).get('create') === '1' ? 'create' : 'recipes'
  }
  if (isUnder(path, `${KITCHEN_BASE}/discover`)) return 'recipes'
  if (['ingredients', 'equipment', 'shop', 'orders'].some((section) => isUnder(path, `${KITCHEN_BASE}/${section}`))) {
    return 'kitchen'
  }
  if (['settings', 'credits', 'admin'].some((section) => isUnder(path, `${KITCHEN_BASE}/${section}`))) return 'me'
  return null
}

/**
 * Full-screen flows with their own header and back button (the recipe tool, recipe orders): the phone tab bar
 * is hidden there so the flow gets the whole screen.
 */
export const isFullScreenFlow = (pathname: string) =>
  /^\/kitchen\/recipes\/[^/]+\/tool(\/|$)/.test(pathname) || isUnder(pathname, `${KITCHEN_BASE}/recipe-orders`)
