import { useState } from 'react'
import { RecipeStoryboardApi } from '../../../api'
import { track } from '../../../shared/analytics/tracker'
import { useShare } from '../../../shared/components/share/shareContext'
import { useRecipeSession } from '../session/sessionContext'
import { useCookModeGate } from '../session/useRecipeReadiness'
import { buildCookModeSlides } from '../view/model/cookModeSlides'
import { buildRecipePresentation } from '../view/model/recipeView'
import RecipeVisualizationSlideshow, { type SlideshowStep } from '../walkthrough/RecipeVisualizationSlideshow'

/**
 * Cook mode: the whole recipe, one step at a time, narrated — the one walkthrough of the whole recipe, opened from
 * the header or the Recipe Process. A recipe that isn't ready yet can still be previewed (see useCookModeGate).
 * Render `element` once and call `open` from a button. Closing it after the last step of a public recipe
 * (`shareAs`) offers to share the recipe.
 */
export function useCookMode(recipeId: number, shareAs?: { name: string; isPublic: boolean }) {
  const session = useRecipeSession()
  const gate = useCookModeGate()
  const { shareRecipe } = useShare()
  const [walkthrough, setWalkthrough] = useState<{ steps: SlideshowStep[]; preview: boolean; ready: Promise<boolean> } | null>(null)
  const [reachedEnd, setReachedEnd] = useState(false)

  const available = Boolean(session && !session.loading && !session.loadError)

  const open = async () => {
    if (!session || !available) return
    const decision = await gate()
    if (!decision) return
    // With a storyboard, steps that share a panel show its image; without one (or if it cannot be read) nothing changes.
    const storyboard = await RecipeStoryboardApi.getLatest(recipeId).catch(() => null)
    const presentation = buildRecipePresentation(session.getProcesses(), storyboard?.panels ?? [])
    // The gate has already saved the owner's edits, so narration can follow the saved steps right away.
    const steps = buildCookModeSlides(presentation.sections)
    setReachedEnd(false)
    setWalkthrough({ steps, preview: decision === 'preview', ready: Promise.resolve(true) })
    track('cook_mode.started', { recipeId, steps: steps.length, preview: decision === 'preview' })
  }

  const element = walkthrough && (
    <RecipeVisualizationSlideshow
      steps={walkthrough.steps}
      recipeId={recipeId}
      processId={null}
      narrationReady={walkthrough.ready}
      heading={walkthrough.preview ? '👁 Recipe preview (not finished yet)' : '👩‍🍳 Cook mode'}
      onReachEnd={() => setReachedEnd(true)}
      onClose={() => {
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
  )

  return { open, element, available }
}
