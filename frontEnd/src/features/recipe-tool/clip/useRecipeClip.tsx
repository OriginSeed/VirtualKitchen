import { useCallback, useState } from 'react'
import { RecipeStoryboardApi } from '../../../api'
import { useRecipeSession } from '../session/sessionContext'
import { useCookModeGate } from '../session/useRecipeReadiness'
import { buildCookModeSlides } from '../view/model/cookModeSlides'
import { buildRecipePresentation } from '../view/model/recipeView'
import type { ClipSlide } from './clipTimeline'
import RecipeClipPlayer from './RecipeClipPlayer'

/**
 * The recipe's quick clip: the same steps, pictures and narration as Cook mode, to watch rather than cook along with.
 * Render `element` once and call `open` from a button.
 */
export function useRecipeClip(recipeId: number, recipeName: string) {
  const session = useRecipeSession()
  const gate = useCookModeGate('the clip')
  const [slides, setSlides] = useState<ClipSlide[] | null>(null)
  const close = useCallback(() => setSlides(null), [])

  const available = Boolean(session && !session.loading && !session.loadError
    && session.getProcesses().some((process) => process.nodes?.some((node) => node.kind === 'STEP')))

  const open = async () => {
    // Saves the owner's edits first (narration follows the saved steps), and lets an unfinished recipe be previewed.
    if (!session || !available || !(await gate())) return
    const storyboard = await RecipeStoryboardApi.getLatest(recipeId).catch(() => null)
    setSlides(buildCookModeSlides(buildRecipePresentation(session.getProcesses(), storyboard?.panels ?? []).sections))
  }

  const element = slides && (
    <RecipeClipPlayer recipeId={recipeId} recipeName={recipeName} slides={slides} onClose={close} />
  )
  return { open, element, available }
}
