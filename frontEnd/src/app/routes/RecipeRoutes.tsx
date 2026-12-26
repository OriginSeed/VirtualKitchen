import { Navigate, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { isRecipeToolView, recipeToolPath } from '../../features/recipe-tool'
import RecipesPage from '../../features/recipes/RecipesPage'
import { RECIPES_PATH, recipesPath, recipesReturn } from '../../features/recipes/recipesMemory'
import { CREATE_RECIPE_PATH } from '../../features/create-recipe/createRecipePath'
import { useSignedIn } from '../session/signedIn'
import { RecipeToolPage } from './recipeToolPage'

const toRecipes = <Navigate to={RECIPES_PATH} replace />

/** Recipes: all, the user's own or public ones. Old `?create=1` links go to the Create page and `?tab=global` to Discover. */
export function RecipesRoute() {
  const { user } = useSignedIn()
  const navigate = useNavigate()
  const [searchParams] = useSearchParams()

  if (searchParams.get('create') === '1') return <Navigate to={CREATE_RECIPE_PATH} replace />
  if (searchParams.get('tab') === 'global') return <Navigate to={recipesPath('discover')} replace />

  return (
    <RecipesPage
      userId={user.id}
      onOpenRecipe={(recipeId) => navigate(recipeToolPath(recipeId, 'process'))}
      onEditRecipe={(recipeId) => navigate(recipeToolPath(recipeId, 'editor'))}
    />
  )
}

/** Discover used to be a page of its own; it is a tab of Recipes now. */
export function DiscoverRedirect() {
  const { state } = useLocation()
  return <Navigate to={recipesPath('discover')} replace state={state} />
}

/** The recipe page: the recipe (`tool/process`) and Edit steps (`tool/editor`). */
export function RecipeToolRoute() {
  const { user } = useSignedIn()
  const navigate = useNavigate()
  const { recipeId: recipeIdParam, view } = useParams()
  const recipeId = Number(recipeIdParam)

  if (!Number.isFinite(recipeId)) return toRecipes

  // An unknown view segment falls back to the bare tool URL, which picks the default view.
  if (view !== undefined && !isRecipeToolView(view)) {
    return <Navigate to={recipeToolPath(recipeId)} replace />
  }

  return (
    <RecipeToolPage
      // Fresh mount per recipe (fresh initial state) rather than resetting in place.
      key={recipeId}
      recipeId={recipeId}
      currentUserId={user.id}
      view={view}
      onBack={() => {
        const { to, state } = recipesReturn()
        navigate(to, { state })
      }}
    />
  )
}

/** The old standalone process pages (`/processes`, `/process/:id`) were folded into the Recipe Editor. */
export function LegacyProcessRedirect() {
  const { recipeId: recipeIdParam } = useParams()
  const recipeId = Number(recipeIdParam)
  if (!Number.isFinite(recipeId)) return toRecipes
  return <Navigate to={recipeToolPath(recipeId, 'editor')} replace />
}
