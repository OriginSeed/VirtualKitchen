import { lazy, Suspense, useEffect, type ReactNode } from 'react'
import { BrowserRouter, Navigate, Route, Routes, useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { ADMIN_SECTIONS } from '../features/admin/layout/adminSections'
import Auth from '../features/auth/Auth'
import KitchenLayout from '../features/kitchen/layout/KitchenLayout'
import PantryPage from '../features/kitchen/pantry/PantryPage'
import type { PantryKind } from '../features/kitchen/pantry/pantryModel'
import { PANTRY_EQUIPMENT_PATH, PANTRY_PATH } from '../features/kitchen/pantry/pantryPaths'
import { AiNavStatus } from '../features/recipe-tool'
import AccountPage from '../features/settings/AccountPage'
import DialogFocusManager from '../shared/a11y/DialogFocusManager'
import RouteTitle from '../shared/a11y/RouteTitle'
import { accountPath } from '../shared/navigation/accountPaths'
import PageViewTracker from '../shared/analytics/PageViewTracker'
import IngredientCatalogGate from '../shared/catalog/IngredientCatalogGate'
import ErrorBoundary from '../shared/components/ErrorBoundary'
import PageLoading from '../shared/components/page/PageLoading'
import type { Kitchen } from '../types/kitchen'
import type { User } from '../types/User'
import AppSplash from './AppSplash'
import NotFoundPage from './NotFoundPage'
import HomeRoute from './routes/HomeRoute'
import KitchenHomeRoute from './routes/KitchenHomeRoute'
import { DiscoverRedirect, LegacyProcessRedirect, RecipesRoute, RecipeToolRoute } from './routes/RecipeRoutes'
import { loadRecipeToolPage } from './routes/recipeToolPage'
import { authPathFor, RETURN_PARAM, returnPathOr } from './session/returnPath'
import { SignedInContext, useSignedIn, type SignedInSession } from './session/signedIn'
import { useAppSession } from './session/useAppSession'

// Downloaded when first opened, so the pages most people start with load quicker.
const CreateRecipePage = lazy(() => import('../features/create-recipe/CreateRecipePage'))
const PublicRecipePage = lazy(() => import('../features/public-recipe/PublicRecipePage'))
const AdminLayout = lazy(() => import('../features/admin/layout/AdminLayout'))
const AiAnalyticsPage = lazy(() => import('../features/admin/ai-analytics/AiAnalyticsPage'))
const AiEvaluationPage = lazy(() => import('../features/admin/ai-evaluation/AiEvaluationPage'))
const UsersPage = lazy(() => import('../features/admin/users/UsersPage'))
const CatalogPage = lazy(() => import('../features/admin/catalog/CatalogPage'))
const StarterRecipesPage = lazy(() => import('../features/admin/starter-recipes/StarterRecipesPage'))
const FeedbackInboxPage = lazy(() => import('../features/admin/feedback/FeedbackInboxPage'))
const ConfigLayout = lazy(() => import('../features/admin/config/ConfigLayout'))
const ConfigSectionPage = lazy(() => import('../features/admin/config/ConfigSectionPage'))
const AddModelPage = lazy(() => import('../features/admin/config/models/AddModelPage'))

/**
 * The kitchen area: only for a signed-in user, inside the kitchen layout. A signed-out visitor goes to sign-in and
 * comes back to the page they asked for afterwards.
 */
function SignedInArea({ session, onLogout }: { session: SignedInSession | null; onLogout: () => void }) {
  const location = useLocation()
  // Most visits open a recipe: its page is fetched once the first one has settled.
  const signedIn = session !== null
  useEffect(() => {
    if (!signedIn) return undefined
    const timer = setTimeout(() => { loadRecipeToolPage().catch(() => undefined) }, 3000)
    return () => clearTimeout(timer)
  }, [signedIn])
  if (!session) return <Navigate to={authPathFor(location.pathname + location.search + location.hash)} replace />
  return (
    <SignedInContext.Provider value={session}>
      <KitchenLayout user={session.user} onLogout={onLogout} navbarExtras={<AiNavStatus userId={session.user.id} />} />
    </SignedInContext.Provider>
  )
}

/** Admin-only pages; the backend enforces the ADMIN role on every call too. */
function AdminOnly({ children }: { children: ReactNode }) {
  const { user } = useSignedIn()
  return user.userType === 'ADMIN' ? children : <Navigate to="/kitchen" replace />
}

function PantryRoute({ kind }: { kind: PantryKind }) {
  const { kitchen } = useSignedIn()
  return <PantryPage kitchenId={kitchen.id} kind={kind} />
}

function CreateRecipeRoute() {
  const { kitchen } = useSignedIn()
  return <CreateRecipePage kitchenId={kitchen.id} />
}

/** Addresses the pantry had before, and the shop and orders it replaced. */
const OLD_PANTRY_PATHS = ['ingredients', 'inventory', 'hub', 'shop', 'orders', 'recipe-orders/*']

function AccountRoute() {
  const { user } = useSignedIn()
  return <AccountPage account={{ name: user.name, email: user.email }} />
}

/** The standalone sign-in page; once signed in, it forwards to the page the user was sent here from. */
function AuthRoute({ signedIn, notice, onLoginSuccess }: {
  signedIn: boolean
  notice: string | null
  onLoginSuccess: (user: User, kitchen: Kitchen | null) => void
}) {
  const [params] = useSearchParams()
  const navigate = useNavigate()
  const from = params.get(RETURN_PARAM)
  if (signedIn) return <Navigate to={returnPathOr(from)} replace />
  const mode = params.get('mode')
  // ✕ goes back where the visitor came from inside the app, or else to the home page. The page they were sent
  // here from needs sign-in, so going back to it would only land here again: home it is.
  const close = () => {
    const idx = (window.history.state as { idx?: number } | null)?.idx ?? 0
    if (idx > 0 && !from) navigate(-1)
    else navigate('/', { replace: true })
  }
  return (
    <Auth
      standalone
      onClose={close}
      onLoginSuccess={onLoginSuccess}
      // Someone sent here from a page (or an expired session) already has an account.
      initialMode={mode === 'signup' || mode === 'login' ? mode : from || notice ? 'login' : undefined}
      notice={notice ?? (from ? 'Log in to continue.' : undefined)}
    />
  )
}

/**
 * The route table.
 *
 *   /                  landing page (sign-in dialog)        /auth   sign-in page (returns to ?from=)
 *   /kitchen           home
 *   /kitchen/recipes   all recipes, or ?show=mine / ?show=discover
 *   /kitchen/pantry    ingredients, and /equipment
 *   /kitchen/create    create a recipe, with the AI chat (full screen)
 *   /kitchen/recipes/:id/tool/:view   Recipe Editor / Recipe Process (full screen)
 *   /kitchen/settings  the account: credits, diet and allergies, AI quality, privacy, help
 *   /kitchen/admin/*   admins only
 */
function App() {
  const { session, restoring, restoreProblem, retryRestore, notice, login, logout } = useAppSession()

  if (restoring || restoreProblem) {
    return <AppSplash problem={restoreProblem} onRetry={retryRestore} onLogout={logout} />
  }

  return (
    <BrowserRouter>
      <PageViewTracker />
      <RouteTitle />
      <DialogFocusManager />
      <Routes>
        <Route path="/" element={<HomeRoute signedIn={session != null} onLoginSuccess={login} />} />
        <Route path="/auth" element={<AuthRoute signedIn={session != null} notice={notice} onLoginSuccess={login} />} />
        {/* A shared public recipe: open to everyone, signed in or not. */}
        <Route path="/r/:token" element={(
          <ErrorBoundary>
            <Suspense fallback={<PageLoading />}><PublicRecipePage signedIn={session != null} /></Suspense>
          </ErrorBoundary>
        )} />

        <Route path="/kitchen" element={<SignedInArea session={session} onLogout={logout} />}>
          <Route index element={<KitchenHomeRoute />} />
          <Route path="recipes" element={<RecipesRoute />} />
          <Route path="pantry" element={<PantryRoute kind="ingredients" />} />
          <Route path="pantry/equipment" element={<PantryRoute kind="equipment" />} />
          {OLD_PANTRY_PATHS.map((path) => <Route key={path} path={path} element={<Navigate to={PANTRY_PATH} replace />} />)}
          <Route path="equipment" element={<Navigate to={PANTRY_EQUIPMENT_PATH} replace />} />

          <Route path="create" element={<CreateRecipeRoute />} />
          <Route path="discover" element={<DiscoverRedirect />} />
          <Route path="settings" element={<AccountRoute />} />
          <Route path="credits" element={<Navigate to={accountPath('credits')} replace />} />

          {/* Old links to a recipe (this path used to open a separate editor) land in the Recipe Tool. */}
          <Route path="recipes/:recipeId" element={<Navigate to="tool" replace />} />
          <Route path="recipes/:recipeId/tool/:view?" element={<IngredientCatalogGate><RecipeToolRoute /></IngredientCatalogGate>} />
          {/* The standalone process pages were folded into the Recipe Editor. */}
          <Route path="recipes/:recipeId/processes" element={<LegacyProcessRedirect />} />
          <Route path="recipes/:recipeId/process/:processId" element={<LegacyProcessRedirect />} />

          {/* Admin area: one guard and the admin sub-navbar around every admin feature. */}
          <Route path="admin" element={<AdminOnly><AdminLayout /></AdminOnly>}>
            <Route index element={<Navigate to={ADMIN_SECTIONS[0].path} replace />} />
            <Route path="ai-analytics/:tab?" element={<AiAnalyticsPage />} />
            <Route path="ai-evaluation/sets/:setKey" element={<AiEvaluationPage />} />
            <Route path="ai-evaluation/:tab?" element={<AiEvaluationPage />} />
            <Route path="users" element={<UsersPage />} />
            <Route path="catalog" element={<CatalogPage />} />
            <Route path="starter-recipes" element={<StarterRecipesPage />} />
            <Route path="feedback" element={<FeedbackInboxPage />} />
            {/* Runtime config: a side nav of every section around the selected one. */}
            <Route path="config" element={<ConfigLayout />}>
              <Route index element={<Navigate to="models" replace />} />
              <Route path="models/new" element={<AddModelPage />} />
              <Route path="models/:modelKey/edit" element={<AddModelPage />} />
              <Route path=":sectionId" element={<ConfigSectionPage />} />
            </Route>
          </Route>

          <Route path="*" element={<NotFoundPage signedIn />} />
        </Route>

        <Route path="*" element={<NotFoundPage signedIn={false} />} />
      </Routes>
    </BrowserRouter>
  )
}

export default App
