import { useMemo } from 'react'
import { RecipeReviewApi, RecipeStoryboardApi } from '../../../../api'
import { ErrorState } from '../../../../shared/components/page'
import { useApiData } from '../../../../shared/hooks/useApiData'
import { storyboardJobKey } from '../../jobs/jobTracker'
import { useTrackedJob } from '../../jobs/useJobTracker'
import '../../../../styles/flow-ui.css'
import '../styles/recipe-view.css'
import type { DerivedNutrition, NutritionInfo, RecipeDetail } from '../../../../types/recipe'
import { useRecipeSession } from '../../session/sessionContext'
import { buildRecipePresentation } from '../model/recipeView'
import RecipeHero from './RecipeHero'
import RecipeIngredientsList from './RecipeIngredientsList'
import RecipeNutritionPanel from './RecipeNutritionPanel'
import RecipeStepsTimeline from './RecipeStepsTimeline'
import RecipeFeedbackSection from './RecipeFeedbackSection'
import MakingRecipeCard from '../../page/MakingRecipeCard'
import UpdateMediaCard from '../../page/UpdateMediaCard'
import { useMediaUpdate } from '../../page/useMediaUpdate'
import RecipeOutline, { OutlineLines } from '../../page/RecipeOutline'
import type { MakingRecipe } from '../../workflow/model/makingRecipe'
import type { ReadinessIssue } from '../../model/recipeReadiness'

type RecipeViewPageProps = {
  recipe: RecipeDetail
  isOwner: boolean
  /** Readers of someone else's public recipe: adding it to their kitchen (or opening the copy they have). */
  onNutritionSaved: (nutrition: NutritionInfo | null, derived?: DerivedNutrition | null) => void
  /** The owner saved (or removed) their Chef's notes. */
  onOwnerNotesSaved: (notes: string | null) => void
  /** Opens one step in the editor (owners only, where the editor is available). */
  onOpenStep?: (processId: number, nodeId: string) => void
  onEditSteps: () => void
  onAskAi: () => void
  /** The AI run for this recipe, if any, and whether its card is open (a closed card is a pill in the header). */
  making: MakingRecipe | null
  makingCardOpen: boolean
  onCloseMakingCard: () => void
  onShowIssue: (issue: ReadinessIssue) => void
}

const ANCHORS = {
  ingredients: 'recipe-ingredients',
  steps: 'recipe-steps',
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
  recipe, isOwner, onNutritionSaved, onOwnerNotesSaved, onOpenStep, onEditSteps, onAskAi,
  making, makingCardOpen, onCloseMakingCard, onShowIssue,
}: RecipeViewPageProps) {
  const session = useRecipeSession()

  // `session` changes identity on every process edit (its `version` bumps), which is exactly
  // when this needs re-deriving.
  // The recipe's storyboard, if it has one: read again when a generation this page is following finishes, and after
  // each save (it then says whether the pictures still match the steps).
  const storyboardJob = useTrackedJob(storyboardJobKey(recipe.id))
  const finishedStoryboardId = storyboardJob?.job.status === 'COMPLETED' ? storyboardJob.job.jobId : ''
  const savedRevision = session?.getPersistedRevision() ?? 0
  const storyboardRead = useApiData(
    `recipe-storyboard:${recipe.id}:${finishedStoryboardId}:${savedRevision}`, () => RecipeStoryboardApi.getLatest(recipe.id))
  const storyboard = storyboardRead.data
  // Offered once AI has nothing under way: then the steps can have changed since the pictures and voice were made.
  const mediaUpdate = useMediaUpdate(recipe.id, storyboardRead.loading || storyboardRead.error ? undefined : storyboard,
    isOwner && (!making || making.phase === 'done'))
  const reviews = useApiData(`recipe-reviews:${recipe.id}`, () => RecipeReviewApi.list(recipe.id))
  const reviewSummary = reviews.data

  const presentation = useMemo(
    () => (session && !session.loading ? buildRecipePresentation(session.getProcesses(), storyboard?.panels ?? []) : null),
    [session, storyboard],
  )

  if (session?.loadError) {
    return (
      <div className="rp-page">
        <ErrorState title="The steps couldn’t be loaded" message={session.loadError} onRetry={session.retryLoad} />
      </div>
    )
  }

  if (!presentation) {
    return <RecipeOutline name={recipe.name} description={recipe.description} />
  }

  const hasSteps = presentation.sections.length > 0
  const writing = !hasSteps && making?.phase === 'writing'

  return (
    <div className="rp-page">
      <div className="rp-container">
        {mediaUpdate ? (
          <UpdateMediaCard recipeId={recipe.id} kind={mediaUpdate} onShowIssue={onShowIssue} />
        ) : isOwner && making && makingCardOpen && (
          <MakingRecipeCard recipeId={recipe.id} making={making} onClose={onCloseMakingCard} onShowIssue={onShowIssue} />
        )}

        <RecipeHero
          recipe={recipe}
          presentation={presentation}
          sectionAnchors={[
            { id: ANCHORS.ingredients, label: 'Ingredients' },
            { id: ANCHORS.steps, label: 'Steps' },
            { id: ANCHORS.nutrition, label: 'Nutrition' },
            {
              id: ANCHORS.feedback,
              label: reviewSummary && reviewSummary.count > 0
                ? `Reviews ★ ${reviewSummary.average.toFixed(1)} (${reviewSummary.count})`
                : 'Feedback',
            },
          ]}
        />

        <div className="rp-cook">
          <section id={ANCHORS.ingredients} className="rp-section rp-ingredients-section" aria-labelledby={`${ANCHORS.ingredients}-title`}>
            <div className="rp-section-header">
              <h2 id={`${ANCHORS.ingredients}-title`} className="rp-section-title">
                <span className="rp-section-title-icon" aria-hidden>🥕</span>
                Ingredients
              </h2>
              {presentation.ingredients.length > 0 && (
                <p className="rp-section-subtitle">Everything you'll need, totalled across all steps.</p>
              )}
            </div>
            {writing ? <OutlineLines /> : <RecipeIngredientsList ingredients={presentation.ingredients} />}
          </section>

          <section id={ANCHORS.steps} className="rp-section rp-steps-section" aria-labelledby={`${ANCHORS.steps}-title`}>
            <div className="rp-section-header">
              <h2 id={`${ANCHORS.steps}-title`} className="rp-section-title">
                <span className="rp-section-title-icon" aria-hidden>👩‍🍳</span>
                Steps
              </h2>
            </div>
            {hasSteps ? (
              <RecipeStepsTimeline sections={presentation.sections} onOpenStep={isOwner ? onOpenStep : undefined} />
            ) : writing ? <OutlineLines count={6} /> : (
              <div className="rp-empty-card">
                <span className="rp-empty-card-icon" aria-hidden>📝</span>
                This recipe doesn't have any steps yet.
                {isOwner && (
                  <>
                    <button type="button" className="rp-button" onClick={onAskAi}>✨ Ask AI to write them</button>
                    <button type="button" className="rp-button rp-button-ghost" onClick={onEditSteps}>Add steps yourself</button>
                  </>
                )}
              </div>
            )}
          </section>
        </div>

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
          onReloadReviews={reviews.reload}
          onReviewsChanged={(summary) => reviews.mutate(() => summary)}
        />
      </div>
    </div>
  )
}
