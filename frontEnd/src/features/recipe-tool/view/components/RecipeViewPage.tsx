import { useMemo, type ReactNode } from 'react'
import { RecipeReviewApi, RecipeStoryboardApi } from '../../../../api'
import { useApiData } from '../../../../shared/hooks/useApiData'
import { storyboardJobKey } from '../../jobs/jobTracker'
import { useTrackedJob } from '../../jobs/useJobTracker'
import { Link } from 'react-router-dom'
import '../../../../styles/flow-ui.css'
import '../styles/recipe-view.css'
import type { DerivedNutrition, NutritionInfo, RecipeDetail } from '../../../../types/recipe'
import { useRecipeSession } from '../../session/sessionContext'
import { recipeToolPath } from '../../recipeToolRoutes'
import { buildRecipePresentation } from '../model/recipeView'
import { useCookMode } from '../../page/useCookMode'
import { useRecipeClip } from '../../clip/useRecipeClip'
import RecipeHero from './RecipeHero'
import RecipeIngredientsList from './RecipeIngredientsList'
import RecipeNutritionPanel from './RecipeNutritionPanel'
import RecipeStepsTimeline from './RecipeStepsTimeline'
import RecipeStoryboardSection from './RecipeStoryboardSection'
import RecipeFeedbackSection from './RecipeFeedbackSection'
import AddToMyRecipesButton from '../../page/AddToMyRecipesButton'
import type { AddToMyRecipes } from '../../page/useAddToMyRecipes'

type RecipeViewPageProps = {
  recipe: RecipeDetail
  isOwner: boolean
  /** Readers of someone else's public recipe: adding it to their kitchen (or opening the copy they have). */
  addToMyRecipes?: AddToMyRecipes | null
  onNutritionSaved: (nutrition: NutritionInfo | null, derived?: DerivedNutrition | null) => void
  /** The owner saved (or removed) their Chef's notes. */
  onOwnerNotesSaved: (notes: string | null) => void
  /** Opens one step in the editor (owners only). */
  onOpenStep?: (processId: number, nodeId: string) => void
  /** False on phones: the editor needs a tablet or computer, so links into it are left out. */
  editorAvailable?: boolean
  /** Phones: opens the step-list editor (offered where the editor links would be). */
  onEditSteps?: () => void
  /** Phones: the AI menu, shown with the page's actions (the editor has its own). */
  aiMenu?: ReactNode
  /** Phones: AI Recipe Creation for a recipe without steps yet. */
  onCreateWithAi?: () => void
}

const ANCHORS = {
  ingredients: 'recipe-ingredients',
  steps: 'recipe-steps',
  storyboard: 'recipe-storyboard',
  nutrition: 'recipe-nutrition',
  feedback: 'recipe-feedback',
}

/**
 * The Recipe Process: the recipe as someone would cook it — hero, ingredients, the steps in order
 * (with checks and their outcomes), then nutrition. Entirely derived from the same in-memory
 * recipe session the Recipe Editor edits (see buildRecipePresentation), so it always reflects the
 * editor's latest content, including edits that haven't been saved yet.
 */
export default function RecipeViewPage({
  recipe, isOwner, addToMyRecipes, onNutritionSaved, onOwnerNotesSaved, onOpenStep, editorAvailable = true, onEditSteps, aiMenu, onCreateWithAi,
}: RecipeViewPageProps) {
  const session = useRecipeSession()
  const cookMode = useCookMode(recipe.id, { name: recipe.name, isPublic: recipe.visibility === 'PUBLIC', servings: recipe.nutrition?.servings })
  const clip = useRecipeClip(recipe.id, recipe.name)

  // `session` changes identity on every process edit (its `version` bumps), which is exactly
  // when this needs re-deriving.
  // The recipe's storyboard, if it has one: read again when a generation this page is following finishes.
  const storyboardJob = useTrackedJob(storyboardJobKey(recipe.id))
  const finishedStoryboardId = storyboardJob?.job.status === 'COMPLETED' ? storyboardJob.job.jobId : ''
  const storyboard = useApiData(`recipe-storyboard:${recipe.id}:${finishedStoryboardId}`, () => RecipeStoryboardApi.getLatest(recipe.id)).data
  const reviews = useApiData(`recipe-reviews:${recipe.id}`, () => RecipeReviewApi.list(recipe.id))
  const reviewSummary = reviews.data

  const presentation = useMemo(
    () => (session && !session.loading ? buildRecipePresentation(session.getProcesses(), storyboard?.panels ?? []) : null),
    [session, storyboard],
  )

  if (session?.loadError) {
    return <div className="rp-page"><div className="rp-state">{session.loadError}</div></div>
  }

  if (!presentation) {
    return <div className="rp-page"><div className="rp-state">Loading recipe…</div></div>
  }

  const hasSteps = presentation.sections.length > 0

  return (
    <div className="rp-page">
      <div className="rp-container">
        {session?.anyDirty && (
          <div className="rp-draft-banner" role="status">
            <span aria-hidden>✏️</span>
            Showing unsaved changes from the Recipe Editor.
          </div>
        )}

        {!isOwner && (
          <div className="rp-readonly-banner" role="note">
            <span className="rp-readonly-banner-icon" aria-hidden>👀</span>
            <span className="rp-readonly-banner-text">
              {addToMyRecipes?.existingCopyId != null
                ? <><strong>You already have this recipe.</strong> This is the public original — open your copy to edit or order it.</>
                : <><strong>You're viewing a public recipe from another cook.</strong> Add it to your kitchen to edit, customise or order it.</>}
            </span>
            {addToMyRecipes && <AddToMyRecipesButton action={addToMyRecipes} className="rp-button" />}
          </div>
        )}

        <div className="rp-page-actions">
          {isOwner && editorAvailable && (
            <Link className="rp-button" to={recipeToolPath(recipe.id, 'editor')} title="Open the step editor">
              <span aria-hidden>✏️</span> Edit steps
            </Link>
          )}
          {isOwner && !editorAvailable && onEditSteps && (
            <button type="button" className="rp-button" onClick={onEditSteps}>
              <span aria-hidden>✏️</span> Edit steps
            </button>
          )}
          {isOwner && aiMenu}
          <button type="button" className="rp-button rp-button-ghost" onClick={() => window.print()} title="Print this recipe">
            <span aria-hidden>🖨️</span> Print
          </button>
        </div>

        <RecipeHero
          recipe={recipe}
          presentation={presentation}
          sectionAnchors={[
            { id: ANCHORS.ingredients, label: 'Ingredients' },
            { id: ANCHORS.steps, label: 'Steps' },
            // The step pictures, when there are any: otherwise they are only findable from the AI menu.
            ...(hasSteps && storyboard?.imageUrl ? [{ id: ANCHORS.storyboard, label: 'Pictures' }] : []),
            { id: ANCHORS.nutrition, label: 'Nutrition' },
            {
              id: ANCHORS.feedback,
              label: reviewSummary && reviewSummary.count > 0
                ? `Reviews ★ ${reviewSummary.average.toFixed(1)} (${reviewSummary.count})`
                : 'Feedback',
            },
          ]}
        />

        <section id={ANCHORS.ingredients} className="rp-section" aria-labelledby={`${ANCHORS.ingredients}-title`}>
          <div className="rp-section-header">
            <h2 id={`${ANCHORS.ingredients}-title`} className="rp-section-title">
              <span className="rp-section-title-icon" aria-hidden>🥕</span>
              Ingredients
            </h2>
            {presentation.ingredients.length > 0 && (
              <p className="rp-section-subtitle">Everything you'll need, totalled across all steps.</p>
            )}
          </div>
          <RecipeIngredientsList ingredients={presentation.ingredients} />
        </section>

        <section id={ANCHORS.steps} className="rp-section" aria-labelledby={`${ANCHORS.steps}-title`}>
          <div className="rp-section-header">
            <h2 id={`${ANCHORS.steps}-title`} className="rp-section-title">
              <span className="rp-section-title-icon" aria-hidden>👩‍🍳</span>
              Steps
            </h2>
            {hasSteps && (
              <div className="rp-section-actions">
                <button type="button" className="rp-button" onClick={() => void clip.open()} title="Watch the whole recipe as a quick video, and save it to share">
                  <span aria-hidden>🎬</span> Watch clip
                </button>
                <button type="button" className="rp-button" onClick={() => void cookMode.open()} title="Follow the recipe one step at a time, with narration">
                  <span aria-hidden>▶</span> Cook mode
                </button>
              </div>
            )}
          </div>
          {hasSteps ? (
            <RecipeStepsTimeline sections={presentation.sections} onOpenStep={isOwner ? onOpenStep : undefined} />
          ) : (
            <div className="rp-empty-card">
              <span className="rp-empty-card-icon" aria-hidden>📝</span>
              This recipe doesn't have any steps yet.
              {isOwner && (editorAvailable
                ? <Link className="rp-button" to={recipeToolPath(recipe.id, 'editor')}>Edit steps</Link>
                : onEditSteps
                  ? <button type="button" className="rp-button" onClick={onEditSteps}>✏️ Add steps</button>
                  : <span className="rp-editor-hint">Add steps from a tablet or computer.</span>)}
              {isOwner && onCreateWithAi && (
                <button type="button" className="rp-button rp-button-ghost" onClick={onCreateWithAi}>✨ Describe it for AI</button>
              )}
            </div>
          )}
        </section>

        {hasSteps && storyboard && <RecipeStoryboardSection storyboard={storyboard} anchorId={ANCHORS.storyboard} />}

        <section id={ANCHORS.nutrition} className="rp-section" aria-labelledby={`${ANCHORS.nutrition}-title`}>
          <div className="rp-section-header">
            <h2 id={`${ANCHORS.nutrition}-title`} className="rp-section-title">
              <span className="rp-section-title-icon" aria-hidden>📊</span>
              Nutrition
            </h2>
          </div>
          <RecipeNutritionPanel
            recipeId={recipe.id}
            nutrition={recipe.nutrition}
            derived={recipe.derivedNutrition}
            isOwner={isOwner}
            onSaved={onNutritionSaved}
          />
        </section>

        <RecipeFeedbackSection
          anchorId={ANCHORS.feedback}
          recipeId={recipe.id}
          isOwner={isOwner}
          ownerNotes={recipe.ownerNotes}
          onOwnerNotesSaved={onOwnerNotesSaved}
          reviews={reviewSummary}
          reviewsError={reviews.error}
          onReviewsChanged={(summary) => reviews.mutate(() => summary)}
        />
      </div>

      {cookMode.element}
      {clip.element}
    </div>
  )
}
