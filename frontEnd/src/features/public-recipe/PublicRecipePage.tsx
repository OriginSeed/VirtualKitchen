import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { ShareApi, httpStatusOf, type PublicRecipe, type PublicRecipeStep } from '../../api'
import AppFooter from '../../shared/components/AppFooter'
import { EmptyState } from '../../shared/components/page'
import '../../shared/components/page/page.css'
import { useShare } from '../../shared/components/share/shareContext'
import { recipeShareText } from '../../shared/components/share/shareTargets'
import { errorMessage } from '../../shared/errors'
import { recipesPath } from '../recipes/recipesMemory'
import './PublicRecipePage.css'

type LoadState =
  | { status: 'loading' }
  | { status: 'ready'; recipe: PublicRecipe }
  | { status: 'missing' }
  | { status: 'error'; message: string }

/** A load result, kept with the token it is for, so a new token shows "loading" without resetting state in an effect. */
type Loaded = { token: string; state: LoadState }

const SIGN_UP_PATH = '/auth?mode=signup&from=%2Fkitchen%2Fdiscover'

/**
 * A shared public recipe, readable by anyone with the link, signed in or not (`/r/:token`). It shows the dish,
 * ingredients and steps read-only, and invites visitors to cook it in the app.
 */
export default function PublicRecipePage({ signedIn }: { signedIn: boolean }) {
  const { token = '' } = useParams()
  const { shareLink } = useShare()
  const [loaded, setLoaded] = useState<Loaded | null>(null)
  const state: LoadState = loaded?.token === token ? loaded.state : { status: 'loading' }

  useEffect(() => {
    const controller = new AbortController()
    ShareApi.getPublicRecipe(token, controller.signal)
      .then(recipe => setLoaded({ token, state: { status: 'ready', recipe } }))
      .catch(error => {
        if (controller.signal.aborted) return
        setLoaded({
          token,
          state: httpStatusOf(error) === 404
            ? { status: 'missing' }
            : { status: 'error', message: errorMessage(error, 'This recipe couldn’t be loaded. Please try again.') },
        })
      })
    return () => controller.abort()
  }, [token])

  const recipeName = state.status === 'ready' ? state.recipe.name : null
  useEffect(() => {
    if (!recipeName) return
    const previous = document.title
    document.title = `${recipeName} · Virtual Kitchen`
    return () => { document.title = previous }
  }, [recipeName])

  const cta = signedIn
    ? <Link className="vk-btn vk-btn-primary" to={recipesPath('discover')}>See more recipes</Link>
    : <Link className="vk-btn vk-btn-primary" to={SIGN_UP_PATH}>Cook it step by step: sign up free</Link>

  return (
    <div className="public-recipe-shell">
      <header className="public-recipe-nav">
        <Link to="/" className="public-recipe-brand">
          <img src="/logo-round.png" alt="" width={28} height={28} />
          <span>Virtual Kitchen</span>
        </Link>
        {!signedIn && <Link className="vk-btn vk-btn-ghost vk-btn-sm" to="/auth?mode=login">Log in</Link>}
      </header>

      <main className="public-recipe-main">
        {state.status === 'loading' && <p className="public-recipe-status" role="status">Loading recipe…</p>}

        {state.status === 'missing' && (
          <EmptyState
            icon="🔒"
            title="This recipe isn’t shared any more"
            text="Its author may have made it private or deleted it."
            actions={<Link className="vk-btn vk-btn-primary" to={signedIn ? recipesPath('discover') : '/'}>
              {signedIn ? 'See more recipes' : 'Explore Virtual Kitchen'}
            </Link>}
          />
        )}

        {state.status === 'error' && (
          <EmptyState icon="⚠️" title="Something went wrong" text={state.message} />
        )}

        {state.status === 'ready' && (
          <article className="public-recipe">
            <section className="public-recipe-hero">
              {state.recipe.imageUrl
                ? <img className="public-recipe-image" src={state.recipe.imageUrl} alt={state.recipe.name} />
                : <div className="public-recipe-image public-recipe-image-empty" aria-hidden>🍲</div>}
              <div className="public-recipe-heading">
                <span className="public-recipe-eyebrow">Shared recipe</span>
                <h1>{state.recipe.name}</h1>
                {state.recipe.authorName && <p className="public-recipe-author">by {state.recipe.authorName}</p>}
                {state.recipe.description && <p className="public-recipe-description">{state.recipe.description}</p>}
                <div className="public-recipe-actions">
                  {cta}
                  <button
                    type="button"
                    className="vk-btn vk-btn-secondary"
                    onClick={() => shareLink({
                      url: state.recipe.shareUrl,
                      title: state.recipe.name,
                      text: recipeShareText(state.recipe.name),
                      imageUrl: state.recipe.imageUrl,
                      source: 'public_page',
                    })}
                  >
                    📤 Share
                  </button>
                </div>
              </div>
            </section>

            {state.recipe.nutrition?.calories != null && (
              <section className="public-recipe-card">
                <h2>Nutrition{state.recipe.nutrition.servings ? ' per serving' : ''}</h2>
                <dl className="public-recipe-nutrition">
                  <Fact label="Calories" value={state.recipe.nutrition.calories} unit="kcal" />
                  <Fact label="Protein" value={state.recipe.nutrition.proteinGrams} unit="g" />
                  <Fact label="Carbs" value={state.recipe.nutrition.carbohydratesGrams} unit="g" />
                  <Fact label="Fat" value={state.recipe.nutrition.fatGrams} unit="g" />
                  <Fact label="Fiber" value={state.recipe.nutrition.fiberGrams} unit="g" />
                </dl>
              </section>
            )}

            {state.recipe.ingredients.length > 0 && (
              <section className="public-recipe-card is-ingredients">
                <h2>Ingredients</h2>
                <ul className="public-recipe-ingredients">
                  {state.recipe.ingredients.map((ingredient, index) => (
                    <li key={`${ingredient.name}-${index}`}>
                      {ingredient.amount && <strong>{ingredient.amount} </strong>}
                      {ingredient.name}
                      {ingredient.preparation && <span className="public-recipe-muted">, {ingredient.preparation}</span>}
                    </li>
                  ))}
                </ul>
              </section>
            )}

            {(state.recipe.preparation.length > 0 || state.recipe.steps.length > 0) && (
              <div className="public-recipe-method">
                {state.recipe.preparation.length > 0 && (
                  <Steps title="Preparation" steps={state.recipe.preparation} />
                )}
                {state.recipe.steps.length > 0 && (
                  <Steps title={state.recipe.preparation.length > 0 ? 'Cooking' : 'Steps'} steps={state.recipe.steps} />
                )}
              </div>
            )}

            <section className="public-recipe-card public-recipe-cta">
              <h2>Cook it in Virtual Kitchen</h2>
              <p className="public-recipe-muted">
                Follow each step hands-free with pictures and narration, and adjust it to your taste.
              </p>
              {cta}
            </section>
          </article>
        )}
      </main>

      <AppFooter />
    </div>
  )
}

function Fact({ label, value, unit }: { label: string; value?: number | null; unit: string }) {
  if (value == null) return null
  return (
    <div>
      <dt>{label}</dt>
      <dd>{Math.round(value)} {unit}</dd>
    </div>
  )
}

function Steps({ title, steps }: { title: string; steps: PublicRecipeStep[] }) {
  return (
    <section className="public-recipe-card">
      <h2>{title}</h2>
      <ol className="public-recipe-steps">
        {steps.map(step => (
          <li key={step.number} className="public-recipe-step">
            <div className="public-recipe-step-text">
              <h3>
                <span className="public-recipe-step-number">{step.number}</span>
                {step.action || `Step ${step.number}`}
                {step.duration && <span className="public-recipe-muted"> · {step.duration}</span>}
              </h3>
              {step.instruction && <p>{step.instruction}</p>}
              {step.ingredients.length > 0 && (
                <p className="public-recipe-muted">{step.ingredients.join(' · ')}</p>
              )}
            </div>
            {step.imageUrl && <img className="public-recipe-step-image" src={step.imageUrl} alt="" loading="lazy" />}
          </li>
        ))}
      </ol>
    </section>
  )
}
