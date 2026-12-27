import type { CookLanguageCode, CookWords } from '@vk/core/recipe/cooklanguage/cookWords'
import type { Process } from '../../../types/process'
import type { CookModeOpening } from '../session/useRecipeReadiness'
import type { RecipeIngredientLine, RecipeTimelineSection } from '../view/model/recipeView'
import { buildTranslatedCookSlides } from '../view/model/translatedCookSlides'
import type { SlideshowStep } from '../walkthrough/RecipeVisualizationSlideshow'
import CookLanguageRow from './CookLanguageRow'
import CookPrepSheet from './CookPrepSheet'
import type { AddToMyRecipes } from './useAddToMyRecipes'
import { useCookLanguage } from './useCookLanguage'

/** The walkthrough in another language than English. */
export type InLanguage = { language: CookLanguageCode; words: CookWords; voice: boolean; steps: SlideshowStep[] }

type CookPreparationProps = {
  recipeId: number
  ingredients: RecipeIngredientLine[]
  processes: Process[]
  sectionsFor: (factor: number) => RecipeTimelineSection[]
  opening: CookModeOpening
  servings?: number | null
  addToMyRecipes?: AddToMyRecipes | null
  onStart: (sections: RecipeTimelineSection[], opening: CookModeOpening, inLanguage?: InLanguage) => void
  onClose: () => void
}

/** The checklist with its language row. It starts in the chosen language once that is ready, else in English. */
export default function CookPreparation({
  recipeId, ingredients, processes, sectionsFor, opening, servings, addToMyRecipes, onStart, onClose,
}: CookPreparationProps) {
  const choice = useCookLanguage(recipeId)
  const { language, translation, words } = choice
  const ready = opening.saved && language !== 'en' && words && translation?.status === 'READY'
    && buildTranslatedCookSlides(sectionsFor(1), processes, 1, translation.texts, words)
    ? { language, words, texts: translation.texts, voice: translation.voice.status !== 'NONE' } : null

  const start = (factor: number) => {
    const sections = sectionsFor(factor)
    const steps = ready && buildTranslatedCookSlides(sections, processes, factor, ready.texts, ready.words)
    onStart(sections, opening, ready && steps ? { language: ready.language, words: ready.words, voice: ready.voice, steps } : undefined)
  }

  return (
    <CookPrepSheet
      ingredients={ingredients}
      servings={servings}
      preview={opening.preview}
      languageRow={<CookLanguageRow choice={choice} saved={opening.saved} addToMyRecipes={addToMyRecipes} onLeave={onClose} />}
      translated={ready}
      opensInEnglish={language !== 'en' && !ready}
      onStart={start}
      onClose={onClose}
    />
  )
}
