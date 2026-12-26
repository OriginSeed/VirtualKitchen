/** Browser-tab titles (WCAG 2.4.2): "<page> · Virtual Kitchen". */

export const APP_NAME = 'Virtual Kitchen'

export const pageTitle = (page?: string | null) => (page ? `${page} · ${APP_NAME}` : APP_NAME)

/** Exact paths first, then prefixes (longest first). */
const EXACT: Record<string, string> = {
  '/': '',
  '/auth': 'Sign in',
  '/kitchen': 'Kitchen',
  '/kitchen/recipes': 'Recipes',
  '/kitchen/create': 'Create a recipe',
  '/kitchen/discover': 'Recipes',
  '/kitchen/pantry': 'Pantry',
  '/kitchen/pantry/equipment': 'Equipment · Pantry',
  '/kitchen/settings': 'Account',
  '/kitchen/credits': 'Account',
}

const PREFIXES: [string, string][] = [
  ['/kitchen/admin/ai-analytics', 'AI analytics · Admin'],
  ['/kitchen/admin/ai-evaluation', 'AI evaluation · Admin'],
  ['/kitchen/admin/users', 'Users · Admin'],
  ['/kitchen/admin/catalog', 'Catalog · Admin'],
  ['/kitchen/admin/starter-recipes', 'Starter recipes · Admin'],
  ['/kitchen/admin/feedback', 'Feedback · Admin'],
  ['/kitchen/admin/config', 'Configuration · Admin'],
  ['/kitchen/admin', 'Admin'],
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
