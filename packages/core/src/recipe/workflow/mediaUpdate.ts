import type { StepNarration } from '../../types/narration'

/**
 * Whether a recipe's pictures and voice still match its steps. They are always made together, so this answers one
 * question: should the recipe page offer to add them, to update them, or nothing?
 */
export type MediaUpdate = 'add' | 'update' | null

type Media = {
  stepCount: number
  /** Steps that show a picture. */
  picturedSteps: number
  /**
   * The recipe's latest step pictures; `outdated` once the recipe changed after they were drawn. A panel without an
   * image was drawn but couldn't be stored: adding pictures again puts it in place without drawing anew.
   */
  storyboard: { outdated?: boolean; panels?: { imageUrl?: string | null }[] | null } | null
  /** The voice of every step, or null while it isn't known. */
  narrations: Pick<StepNarration, 'status' | 'narratable'>[] | null
}

export const mediaUpdate = ({ stepCount, picturedSteps, storyboard, narrations }: Media): MediaUpdate => {
  if (stepCount === 0 || narrations === null) return null
  const spoken = narrations.filter((narration) => narration.narratable)
  // Something was made from steps that have changed since.
  if (storyboard?.outdated || spoken.some((narration) => narration.status === 'STALE')) return 'update'
  const noPictures = picturedSteps === 0 || (storyboard?.panels ?? []).some((panel) => !panel.imageUrl)
  const silent = spoken.some((narration) => narration.status === 'NOT_GENERATED' || narration.status === 'FAILED')
  return noPictures || silent ? 'add' : null
}
