import type { RecipeStoryboardResponse, RecipeStoryboardStep } from '../../types/recipe'

/** What a recipe's drawn pictures (the whole recipe as panels in one image) change on its steps. Pure, so it is tested. */

/** The steps a storyboard gave a panel image to (a step that kept its own image is not one of them). */
const storyboardStepImages = (storyboard: Pick<RecipeStoryboardResponse, 'steps'>): RecipeStoryboardStep[] =>
  (storyboard.steps ?? []).filter((step) => step.attached && Boolean(step.imageUrl))

/** The steps whose image an earlier storyboard had put there and this one removed. */
const storyboardStepsCleared = (storyboard: Pick<RecipeStoryboardResponse, 'steps'>): RecipeStoryboardStep[] =>
  (storyboard.steps ?? []).filter((step) => Boolean(step.cleared))

/** Every step whose image a storyboard changed: given a panel image, or cleared. What the editor has to apply. */
export const storyboardStepChanges = (storyboard: Pick<RecipeStoryboardResponse, 'steps'>): RecipeStoryboardStep[] =>
  [...storyboardStepImages(storyboard), ...storyboardStepsCleared(storyboard)]
