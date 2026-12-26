import { useMemo, useState, type ReactNode } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { RecipeApi, type Recipe } from '../../../api'
import { CREATE_RECIPE_PATH } from '../../create-recipe/createRecipePath'
import { AiWorkList, useJobsFinishedSignal } from '../../recipe-tool'
import RecipeSearchBox from '../../recipes/components/RecipeSearchBox'
import { recipesOf } from '../../recipes/recipeListing'
import { RECIPES_PATH, recipesPath, type RecipesLocationState } from '../../recipes/recipesMemory'
import { ErrorState } from '../../../shared/components/page'
import { useApiData } from '../../../shared/hooks/useApiData'
import CatalogItemImage from '../components/CatalogItemImage'
import { firstName, greetingFor, recentRecipes } from './homeSummary'
import './KitchenHomePage.css'

interface KitchenHomePageProps {
  userId: number
  userName: string
  onOpenRecipe: (recipeId: number) => void
}

const ROW_LENGTH = 4

/** A titled row of a few recipes with a link to the rest. */
function RecipeRow({ title, link, recipes, error, onRetry, onOpenRecipe }: {
  title: string
  link: ReactNode
  /** Null while loading. */
  recipes: Recipe[] | null
  error: string | null
  onRetry: () => void
  onOpenRecipe: (recipeId: number) => void
}) {
  return (
    <section className="kitchen-home-row" aria-label={title}>
      <header className="kitchen-home-row-header">
        <h2>{title}</h2>
        {link}
      </header>
      {recipes ? (
        <ul className="kitchen-home-tiles">
          {recipes.map((recipe) => (
            <li key={recipe.id}>
              <button type="button" className="kitchen-home-tile" onClick={() => onOpenRecipe(recipe.id)}>
                <span className="kitchen-home-tile-image">
                  <CatalogItemImage src={recipe.thumbnailUrl} alt="" fallbackIcon="🍳" zoomable={false} />
                </span>
                <span className="kitchen-home-tile-name">{recipe.name}</span>
              </button>
            </li>
          ))}
        </ul>
      ) : error ? (
        <ErrorState compact title="Couldn’t load these recipes" message={error} onRetry={onRetry} />
      ) : (
        <div className="kitchen-home-tiles" role="status">
          <span className="vk-sr-only">Loading…</span>
          {Array.from({ length: ROW_LENGTH }, (_, index) => <div key={index} className="kitchen-home-tile-loading" aria-hidden="true" />)}
        </div>
      )}
    </section>
  )
}

/**
 * The Kitchen home: one search box, the recipes AI is making, the user's latest recipes and a few from the community.
 * A new user sees one card instead of their (empty) list: create the first recipe.
 */
export default function KitchenHomePage({ userId, userName, onOpenRecipe }: KitchenHomePageProps) {
  const navigate = useNavigate()
  const [search, setSearch] = useState('')
  // A finished AI run may have given a recipe its picture.
  const finished = useJobsFinishedSignal()
  const mine = useApiData(`home-mine-${userId}-${finished}`, async () => (await RecipeApi.getRecipesByUserId(userId)) ?? [])
  const community = useApiData(`home-public-${userId}`, async () => (await RecipeApi.getGlobalRecipes(userId)) ?? [])

  const latest = useMemo(() => (mine.data ? recentRecipes(mine.data, ROW_LENGTH) : null), [mine.data])
  // Without the recipes the user already added: those are among their own.
  const fromOthers = useMemo(() => {
    if (!community.data) return null
    const own = new Set(mine.data?.map((recipe) => recipe.id))
    return recentRecipes(recipesOf('all', mine.data ?? [], community.data).filter((recipe) => !own.has(recipe.id)), ROW_LENGTH)
  }, [community.data, mine.data])
  const isNew = mine.data?.length === 0

  const openRecipes = (state: RecipesLocationState) => navigate(RECIPES_PATH, { state })
  const name = firstName(userName)

  return (
    <div className="vk-page kitchen-home">
      <section className="kitchen-home-ask">
        <p>{greetingFor(new Date().getHours())}{name ? `, ${name}` : ''}</p>
        <h1>What do you want to cook?</h1>
        <RecipeSearchBox
          value={search}
          onChange={setSearch}
          onSearch={(words) => openRecipes({ search: words })}
          onAskAi={(question) => openRecipes({ ask: question })}
          placeholder="A dish, or “light dinner, no nuts”"
        />
      </section>

      <AiWorkList nameOf={(recipeId) => mine.data?.find((recipe) => recipe.id === recipeId)?.name} />

      {isNew ? (
        <section className="kitchen-home-first" aria-label="Get started">
          <div>
            <h2>Create your first recipe</h2>
            <p>Tell AI a dish. It writes the steps, and once you agree with them, it adds pictures and a voice.</p>
          </div>
          <Link className="vk-btn vk-btn-primary" to={CREATE_RECIPE_PATH}>+ Create a recipe</Link>
        </section>
      ) : (
        <RecipeRow
          title="Continue"
          link={<Link to={recipesPath('mine')}>All my recipes →</Link>}
          recipes={latest}
          error={mine.error}
          onRetry={mine.reload}
          onOpenRecipe={onOpenRecipe}
        />
      )}

      {fromOthers?.length !== 0 && (
        <RecipeRow
          title="From the community"
          link={<Link to={recipesPath('discover')}>Discover more →</Link>}
          recipes={fromOthers}
          error={community.error}
          onRetry={community.reload}
          onOpenRecipe={onOpenRecipe}
        />
      )}
    </div>
  )
}
