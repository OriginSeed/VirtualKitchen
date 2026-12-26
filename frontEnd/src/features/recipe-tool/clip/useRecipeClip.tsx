import { useCallback, useState } from 'react'
import { RecipeStoryboardApi } from '../../../api'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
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
  const gate = useCookModeGate()
  const { notifyInfo } = useNotifications()
  const [slides, setSlides] = useState<ClipSlide[] | null>(null)
  const close = useCallback(() => setSlides(null), [])

  const available = Boolean(session && !session.loading && !session.loadError
    && session.getProcesses().some((process) => process.nodes?.some((node) => node.kind === 'STEP')))

  const open = async () => {
    if (!session || !available) return
    const opening = await gate()
    if (!opening) return
    if (!opening.saved) notifyInfo("Your latest changes aren't saved yet, so the voice may not match them.")
    const storyboard = await RecipeStoryboardApi.getLatest(recipeId).catch(() => null)
    setSlides(buildCookModeSlides(buildRecipePresentation(session.getProcesses(), storyboard?.panels ?? []).sections))
  }

  const element = slides && (
    <RecipeClipPlayer recipeId={recipeId} recipeName={recipeName} slides={slides} onClose={close} />
  )
  return { open, element, available }
}
