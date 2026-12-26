import { useState } from 'react'
import { RecipeStoryboardApi } from '../../../api'
import { track } from '../../../shared/analytics/tracker'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { useShare } from '../../../shared/components/share/shareContext'
import { useRecipeSession } from '../session/sessionContext'
import { useCookModeGate, type CookModeOpening } from '../session/useRecipeReadiness'
import { buildCookModeSlides } from '../view/model/cookModeSlides'
import { buildRecipePresentation, type RecipeIngredientLine, type RecipeTimelineSection } from '../view/model/recipeView'
import RecipeVisualizationSlideshow, { type SlideshowStep } from '../walkthrough/RecipeVisualizationSlideshow'
import { cookTimerStore } from '../walkthrough/useCookTimers'
import CookPrepSheet from './CookPrepSheet'

/**
 * Cook mode: the whole recipe, one step at a time, narrated — the one walkthrough of the whole recipe, opened from
 * the header or the Recipe Process. It starts with a "gather your ingredients" checklist (scalable for servings),
 * keeps the screen on, and offers a timer on every step with a duration. A recipe that isn't ready yet can still
 * be previewed (see useCookModeGate). Render `element` once and call `open` from a button. Closing it after the
 * last step of a public recipe (`shareAs`) offers to share the recipe.
 */
export function useCookMode(recipeId: number, shareAs?: { name: string; isPublic: boolean; servings?: number | null }) {
  const session = useRecipeSession()
  const gate = useCookModeGate()
  const { shareRecipe } = useShare()
  const { notifyInfo } = useNotifications()
  const [prep, setPrep] = useState<{
    ingredients: RecipeIngredientLine[]
    sectionsFor: (factor: number) => RecipeTimelineSection[]
    opening: CookModeOpening
  } | null>(null)
  const [walkthrough, setWalkthrough] = useState<{ steps: SlideshowStep[]; preview: boolean; ready: Promise<boolean> } | null>(null)
  const [reachedEnd, setReachedEnd] = useState(false)

  const available = Boolean(session && !session.loading && !session.loadError)

  const startWalkthrough = (sections: RecipeTimelineSection[], { preview, saved }: CookModeOpening) => {
    const steps = buildCookModeSlides(sections)
    setPrep(null)
    setReachedEnd(false)
    setWalkthrough({ steps, preview, ready: Promise.resolve(saved) })
    track('cook_mode.started', { recipeId, steps: steps.length, preview })
  }

  const open = async () => {
    if (!session || !available) return
    const opening = await gate()
    if (!opening) return
    // With a storyboard, steps that share a panel show its image; without one (or if it cannot be read) nothing changes.
    const storyboard = await RecipeStoryboardApi.getLatest(recipeId).catch(() => null)
    const present = (factor?: number) => buildRecipePresentation(session.getProcesses(), storyboard?.panels ?? [], factor)
    const { ingredients, sections } = present()
    if (ingredients.length > 0) setPrep({ ingredients, sectionsFor: (factor) => present(factor).sections, opening })
    else startWalkthrough(sections, opening)
  }

  const element = (
    <>
      {prep && (
        <CookPrepSheet
          ingredients={prep.ingredients}
          servings={shareAs?.servings}
          preview={prep.opening.preview}
          onStart={(factor) => startWalkthrough(prep.sectionsFor(factor), prep.opening)}
          onClose={() => setPrep(null)}
        />
      )}
      {walkthrough && (
        <RecipeVisualizationSlideshow
          steps={walkthrough.steps}
          recipeId={recipeId}
          processId={null}
          narrationReady={walkthrough.ready}
          heading={walkthrough.preview ? '👁 Recipe preview (not finished yet)' : '👩‍🍳 Cook mode'}
          cookMode
          onReachEnd={() => setReachedEnd(true)}
          onClose={() => {
            if (cookTimerStore.hasRunning()) notifyInfo('⏱ Your timer keeps going. It rings when the time is up.')
            if (reachedEnd) {
              track('cook_mode.completed', { recipeId })
              if (shareAs?.isPublic && !walkthrough.preview) {
                void shareRecipe({
                  id: recipeId,
                  name: shareAs.name,
                  source: 'cook_mode',
                  intro: 'Nice cooking! 🎉 Share this recipe with friends?',
                })
              }
            } else {
              track('cook_mode.exited', { recipeId })
            }
            setWalkthrough(null)
          }}
        />
      )}
    </>
  )

  return { open, element, available }
}
