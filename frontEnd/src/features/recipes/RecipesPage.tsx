import { useEffect, useMemo, useRef, useState } from 'react'
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import type { Recipe } from '../../api'
import { CREATE_RECIPE_PATH, type CreateRecipeLocationState } from '../create-recipe/createRecipePath'
import { EditRecipeDetailsModal } from '../recipe-tool'
import ListEnd from '../../shared/components/ListEnd'
import { EmptyState, ErrorState, PageHeader, SkeletonGrid } from '../../shared/components/page'
import { useIncrementalReveal } from '../../shared/hooks/useIncrementalReveal'
import { accountPath } from '../../shared/navigation/accountPaths'
import '../../styles/flow-ui.css'
import ConfirmVisibilityModal from './components/ConfirmVisibilityModal'
import RecipeCard from './components/RecipeCard'
import RecipeSearchBox from './components/RecipeSearchBox'
import {
  findRecipes, isRecipeSort, RECIPE_SORT_OPTIONS, recipesOf, recipesShownOf, type RecipeSort, type RecipesShown,
} from './recipeListing'
import { recallRecipes, recipesPath, rememberRecipes, type RecipesLocationState } from './recipesMemory'
import { useAiRecipeSearch } from './useAiRecipeSearch'
import { useRecipeLibrary } from './useRecipeLibrary'
import './RecipesPage.css'

type RecipesPageProps = {
  userId: number
  onOpenRecipe: (recipeId: number) => void
  /** Opens one of the user's recipes at its steps. */
  onEditRecipe: (recipeId: number) => void
}

const TABS: { shown: RecipesShown; label: string; hint: string }[] = [
  { shown: 'all', label: 'All', hint: 'Your recipes and public ones' },
  { shown: 'mine', label: 'Mine', hint: 'Recipes you created or added' },
  { shown: 'discover', label: 'Discover', hint: 'Recipes other cooks published' },
]

/**
 * Every recipe the user can open, in one list: All, Mine or Discover. Typing filters it by words; ✨ asks the AI for
 * the recipes that fit what was typed.
 */
export default function RecipesPage({ userId, onOpenRecipe, onEditRecipe }: RecipesPageProps) {
  const navigate = useNavigate()
  const location = useLocation()
  const [params] = useSearchParams()
  const shown = recipesShownOf(params.get('show'))
  const library = useRecipeLibrary(userId)

  // What another page handed over, or what was here before a recipe was opened. Read once.
  const [arrived] = useState(() => (location.state ?? {}) as RecipesLocationState)
  const [remembered] = useState(() => recallRecipes(userId, location.key, arrived.restore === true))
  const [search, setSearch] = useState(remembered?.search ?? arrived.ask ?? arrived.search ?? '')
  const [sort, setSort] = useState<RecipeSort>(remembered?.sort ?? 'newest')
  const ai = useAiRecipeSearch(remembered?.ai ?? null)

  const [editingRecipe, setEditingRecipe] = useState<Recipe | null>(null)
  const [visibilityRecipe, setVisibilityRecipe] = useState<Recipe | null>(null)
  const [visibilityLoading, setVisibilityLoading] = useState(false)
  /** Public recipes being added right now: several can be, and none may be added twice. */
  const [adding, setAdding] = useState<ReadonlySet<number>>(new Set())

  // A question asked on another page runs once: it leaves the history entry first, so a reload doesn't pay for it again.
  const { ask } = ai
  const askedOnArrival = useRef(false)
  useEffect(() => {
    if (askedOnArrival.current || !arrived.ask || remembered) return
    askedOnArrival.current = true
    navigate(recipesPath(shown), { replace: true, state: null })
    void ask(arrived.ask)
  }, [arrived, ask, navigate, remembered, shown])

  useEffect(() => {
    const picks = ai.state.status === 'done' ? { question: ai.state.question, result: ai.state.result, shown: ai.state.shown } : null
    rememberRecipes({ userId, historyKey: location.key, shown, search, sort, ai: picks })
  }, [ai.state, location.key, search, shown, sort, userId])

  const { mine, others } = library
  const listed = useMemo(() => findRecipes(recipesOf(shown, mine.recipes, others.recipes), search, sort),
    [mine.recipes, others.recipes, search, shown, sort])
  const loaded = (shown === 'discover' || mine.loaded) && (shown === 'mine' || others.loaded)
  // One half failing still leaves the other half to show.
  const failed = [...(shown === 'discover' ? [] : [mine]), ...(shown === 'mine' ? [] : [others])].filter((half) => half.error && !half.loaded)

  // Public recipes the user already added, mapped to their own copy, so a card offers "Open" instead of a duplicate.
  const ownCopyIdBySource = useMemo(() => {
    const map = new Map<number, number>()
    for (const recipe of mine.recipes) {
      if (recipe.copiedFromRecipeId != null && !map.has(recipe.copiedFromRecipeId)) map.set(recipe.copiedFromRecipeId, recipe.id)
    }
    return map
  }, [mine.recipes])
  const mineIds = useMemo(() => new Set(mine.recipes.map((recipe) => recipe.id)), [mine.recipes])

  const words = search.trim()
  const { visible, hasMore, sentinelRef, showMore } = useIncrementalReveal(listed, `${shown}|${sort}|${words.toLowerCase()}`)

  const changeSearch = (value: string) => {
    setSearch(value)
    if (ai.state.status !== 'idle') ai.close()
  }
  const createWithAi = (question: string) =>
    navigate(CREATE_RECIPE_PATH, { state: { ask: question } satisfies CreateRecipeLocationState })

  const confirmToggleVisibility = async () => {
    if (!visibilityRecipe) return
    setVisibilityLoading(true)
    const done = await library.toggleVisibility(visibilityRecipe)
    setVisibilityLoading(false)
    if (done) setVisibilityRecipe(null)
  }
  const add = async (recipe: Recipe) => {
    if (adding.has(recipe.id)) return
    setAdding((current) => new Set(current).add(recipe.id))
    await library.addToMyRecipes(recipe)
    setAdding((current) => new Set([...current].filter((id) => id !== recipe.id)))
  }

  const card = (recipe: Recipe, reason?: string | null) => {
    const own = mineIds.has(recipe.id)
    const copyId = own ? undefined : ownCopyIdBySource.get(recipe.id)
    return (
      <RecipeCard
        key={recipe.id}
        recipe={recipe}
        variant={own ? 'mine' : 'discover'}
        reason={reason}
        onOpen={() => onOpenRecipe(recipe.id)}
        onEditInEditor={() => onEditRecipe(recipe.id)}
        onEditDetails={() => setEditingRecipe(recipe)}
        onDelete={() => void library.deleteRecipe(recipe)}
        onToggleVisibility={() => setVisibilityRecipe(recipe)}
        onShare={() => void library.share(recipe)}
        onAddToMyRecipes={() => void add(recipe)}
        adding={adding.has(recipe.id)}
        ownCopyId={copyId}
        onOpenOwnCopy={() => { if (copyId != null) onOpenRecipe(copyId) }}
      />
    )
  }

  const aiResults = () => {
    if (ai.state.status === 'searching') {
      return (
        <section aria-label="AI search">
          <p className="recipes-ai-line" role="status">✨ Looking for recipes that fit “{ai.state.question}”…</p>
          <SkeletonGrid count={5} label="Asking the AI…" />
        </section>
      )
    }
    if (ai.state.status === 'failed') {
      const { question, error } = ai.state
      return <ErrorState title="Couldn’t ask the AI" message={error} onRetry={() => void ai.ask(question)} />
    }
    if (ai.state.status !== 'done') return null
    const { question, result, shown: count } = ai.state
    const byId = new Map([...others.recipes, ...mine.recipes].map((recipe) => [recipe.id, recipe]))
    const picks = result.matches.flatMap((match) => {
      const recipe = byId.get(match.recipeId)
      return recipe ? [{ recipe, reason: match.reason }] : []
    })
    const createButton = <button type="button" className="vk-btn vk-btn-secondary" onClick={() => createWithAi(question)}>✨ Create it with AI</button>
    if ([mine, others].some((half) => !half.loaded && !half.error)) return <SkeletonGrid count={5} label="Loading recipes…" />
    if (picks.length === 0) {
      return (
        <EmptyState
          icon="✨"
          title="No recipe fits yet"
          text={result.summary ?? 'None of the recipes here match that. AI can write one for you.'}
          actions={<>{createButton}<button type="button" className="vk-btn vk-btn-ghost" onClick={ai.close}>Back to all recipes</button></>}
        />
      )
    }
    const more = picks.length - count
    return (
      <section aria-label="AI picks">
        <div className="recipes-ai-line" role="status">
          <span>✨ {result.summary ?? `Picked for “${question}”`}</span>
          <button type="button" className="vk-btn vk-btn-ghost vk-btn-sm" onClick={ai.close}>✕ Close</button>
        </div>
        <div className="recipe-grid">{picks.slice(0, count).map(({ recipe, reason }) => card(recipe, reason))}</div>
        <div className="recipes-ai-end">
          {more > 0 && <button type="button" className="vk-btn vk-btn-primary" onClick={ai.showMore}>Show {more} more</button>}
          <span>Not what you want?</span>
          {createButton}
        </div>
        <p className="recipes-ai-note">
          AI search follows your diet and allergies. <Link to={accountPath('diet-health')}>Change them</Link>
        </p>
      </section>
    )
  }

  const emptyList = () => {
    if (words) {
      return (
        <EmptyState
          icon="🔍"
          title="No recipe has these words"
          text="Ask AI to look by meaning, or let it write a new recipe."
          actions={(
            <>
              <button type="button" className="vk-btn vk-btn-primary" onClick={() => void ai.ask(words)}>✨ Ask AI to find it</button>
              <button type="button" className="vk-btn vk-btn-secondary" onClick={() => createWithAi(words)}>Create it with AI</button>
            </>
          )}
        />
      )
    }
    return shown === 'discover' ? (
      <EmptyState
        icon="🌍"
        title="No public recipes yet"
        text="When cooks publish their recipes, they show up here. Make one of yours public to be the first."
        actions={<Link className="vk-btn vk-btn-primary" to={recipesPath('mine')}>Go to your recipes</Link>}
      />
    ) : (
      <EmptyState
        icon="🍳"
        title="No recipes yet"
        text="Tell AI a dish and it writes the steps, pictures and voice. Or add a recipe from Discover."
        actions={(
          <>
            <Link className="vk-btn vk-btn-primary" to={CREATE_RECIPE_PATH}>Create your first recipe</Link>
            {shown === 'mine' && <Link className="vk-btn vk-btn-secondary" to={recipesPath('discover')}>See public recipes</Link>}
          </>
        )}
      />
    )
  }

  const asking = ai.state.status !== 'idle'

  return (
    <div className="vk-page flow-editor-shell recipes-page">
      <PageHeader title="Recipes" />

      <RecipeSearchBox
        value={search}
        onChange={changeSearch}
        onAskAi={(question) => {
          // The picks for this question are already here; asking again would only cost credits.
          if (ai.state.status !== 'done' || ai.state.question !== question) void ai.ask(question)
        }}
        asking={ai.state.status === 'searching'}
        placeholder="Search or describe a dish"
      />

      {asking ? aiResults() : (
        <>
          <div className="recipes-bar">
            <nav className="recipes-tabs" aria-label="Which recipes">
              {TABS.map((tab) => (
                <Link key={tab.shown} to={recipesPath(tab.shown)} title={tab.hint} className={`recipes-tab${shown === tab.shown ? ' active' : ''}`}
                  aria-current={shown === tab.shown ? 'page' : undefined}>
                  {tab.label}
                </Link>
              ))}
            </nav>
            <select className="recipe-sort-select" value={sort} aria-label="Sort recipes"
              onChange={(event) => { if (isRecipeSort(event.target.value)) setSort(event.target.value) }}>
              {RECIPE_SORT_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
            </select>
          </div>
          <p className="vk-sr-only" role="status">{loaded && words ? `${listed.length} found` : ''}</p>

          {failed.map((half) => (
            <ErrorState key={half === mine ? 'mine' : 'others'} compact={listed.length > 0}
              title={half === mine ? 'Couldn’t load your recipes' : 'Couldn’t load public recipes'}
              message={half.error ?? undefined} onRetry={half.reload} />
          ))}
          {listed.length > 0 ? (
            <>
              <div className="recipe-grid">{visible.map((recipe) => card(recipe))}</div>
              <ListEnd hasMore={hasMore} shown={visible.length} total={listed.length} noun="recipe" sentinelRef={sentinelRef} onShowMore={showMore} />
            </>
          ) : failed.length > 0 ? null : loaded ? emptyList() : <SkeletonGrid count={6} label="Loading recipes…" />}
        </>
      )}

      <EditRecipeDetailsModal
        recipe={editingRecipe}
        onSave={async (details) => {
          if (!editingRecipe) return
          await library.saveDetails(editingRecipe, details)
          setEditingRecipe(null)
        }}
        onClose={() => setEditingRecipe(null)}
      />
      <ConfirmVisibilityModal
        recipe={visibilityRecipe}
        loading={visibilityLoading}
        onConfirm={() => void confirmToggleVisibility()}
        onClose={() => { if (!visibilityLoading) setVisibilityRecipe(null) }}
      />
    </div>
  )
}
