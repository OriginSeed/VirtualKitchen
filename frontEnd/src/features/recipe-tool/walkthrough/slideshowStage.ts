/**
 * Which slideshow steps share one stage. Consecutive steps that show the same image (one storyboard panel covering
 * several steps, or a preparation flow's single image) share a stage: the picture stays put and only the step's
 * text, subtitle and narration change. Steps without an image each get their own stage, as before.
 */
export const stageKeyFor = (step: { id: string; imageUrl?: string }): string =>
  step.imageUrl ? `image:${step.imageUrl}` : `step:${step.id}`

export type StageView = {
  index: number
  stageKey: string
  /** Direction of the last stage change; only that change slides the stage in. */
  direction: 'next' | 'prev'
  /** Whether the current step kept the previous step's image (its text changes, the image doesn't). */
  heldImage: boolean
}

/** The view after moving to `index`: the slide direction only changes when the stage (its image) does. */
export const nextStageView = (view: StageView, index: number, stageKey: string): StageView => {
  if (view.index === index && view.stageKey === stageKey) return view
  if (view.stageKey === stageKey) return { index, stageKey, direction: view.direction, heldImage: index !== view.index }
  return { index, stageKey, direction: index >= view.index ? 'next' : 'prev', heldImage: false }
}
