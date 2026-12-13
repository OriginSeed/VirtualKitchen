/** Browser-tab titles (WCAG 2.4.2): "<page> · Virtual Kitchen". */

export const APP_NAME = 'Virtual Kitchen'

export const pageTitle = (page?: string | null) => (page ? `${page} · ${APP_NAME}` : APP_NAME)

/** Exact paths first, then prefixes (longest first). */
const EXACT: Record<string, string> = {
  '/': '',
  '/auth': 'Sign in',
  '/kitchen': 'My Kitchen',
  '/kitchen/recipes': 'My Recipes',
  '/kitchen/discover': 'Discover recipes',
  '/kitchen/ingredients': 'Ingredients',
  '/kitchen/equipment': 'Equipment',
  '/kitchen/shop': 'Shop',
  '/kitchen/orders': 'Orders',
  '/kitchen/hub': 'Kitchen',
  '/kitchen/settings': 'Account settings',
  '/kitchen/credits': 'Buy credits',
}

const PREFIXES: [string, string][] = [
  ['/kitchen/admin/ai-analytics', 'AI analytics · Admin'],
  ['/kitchen/admin/ai-evaluation', 'AI evaluation · Admin'],
  ['/kitchen/admin/feedback', 'Feedback · Admin'],
  ['/kitchen/admin/config', 'Configuration · Admin'],
  ['/kitchen/admin', 'Admin'],
  ['/kitchen/recipe-orders/', 'Recipe order'],
]

/**
 * The tab title for a path, or `null` for the Recipe Tool (`/kitchen/recipes/:id/...`), which sets its own
 * from the recipe's name.
 */
export function pageTitleFor(pathname: string): string | null {
  const path = pathname.length > 1 ? pathname.replace(/\/+$/, '') : pathname
  if (/^\/kitchen\/recipes\/[^/]+/.test(path)) return null
  // The public page renames the tab once the recipe has loaded.
  if (path.startsWith('/r/')) return pageTitle('Shared recipe')
  if (path in EXACT) return pageTitle(EXACT[path])
  for (const [prefix, page] of PREFIXES) if (path.startsWith(prefix)) return pageTitle(page)
  return pageTitle('Page not found')
}
