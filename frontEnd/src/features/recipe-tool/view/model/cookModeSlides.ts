import type { SlideshowStep } from '../../walkthrough/RecipeVisualizationSlideshow'
import { describeOutcome, type RecipeTimelineSection } from './recipeView'
import { groupImageByItemKey } from './storyboardGroups'

/**
 * Cook mode: the whole recipe as one walkthrough, in exactly the order the Recipe Process page
 * shows it (every stage, then the main process), built from the same presentation so both say the
 * same thing. Steps carry their one-sentence instruction (ingredients, amounts, heat and time
 * included), plus any extra explanation and what to look for; checks become a question with
 * an answer per outcome that jumps to where it leads (and are never narrated).
 *
 * Slide ids are the presentation keys, `${processId}:${nodeId}` — the recipe-wide step ids the
 * narration player expects (see recipeStepId in useNarrationPlayer).
 */
export const buildCookModeSlides = (sections: RecipeTimelineSection[]): SlideshowStep[] => {
  const totalSteps = sections.reduce((count, section) => count + section.stepCount, 0)
  const staged = sections.length > 1

  return sections.flatMap((section) => {
    // A step grouped under a storyboard panel image shows that image on its own slide.
    const groupImages = groupImageByItemKey([...(section.groups ?? []), ...(section.flows ?? []).flatMap((flow) => flow.groups ?? [])])
    return section.items.map<SlideshowStep>((item) => {
    // A preparation step says which flow it belongs to ("Prepare Marinated Chicken · Step 2 of 9").
    const flow = section.flows?.find((candidate) => candidate.items.includes(item))
    const where = flow ? `${flow.title} · ` : staged ? `${section.title} · ` : ''

    if (item.kind === 'check') {
      return {
        id: item.key,
        title: '',
        label: `${where}Check`,
        instruction: item.question,
        description: item.notes ? `How to check: ${item.notes}` : undefined,
        choices: item.outcomes.map((outcome) => ({
          key: outcome.key,
          label: outcome.answer,
          detail: describeOutcome(outcome),
          targetId: outcome.target.key,
        })),
        silent: true,
      }
    }

    const description = [
      item.explanation,
      item.lookFor ? `Look for: ${item.lookFor}` : '',
    ].filter(Boolean).join(' · ')

    return {
      id: item.key,
      title: item.name,
      label: `${where}Step ${item.number} of ${totalSteps}`,
      instruction: item.instructionText,
      instructionParts: item.nameSaysAll ? undefined : item.instruction,
      description: description || undefined,
      // A preparation step shows its own image; an older preparation has one image for the whole flow, on every slide.
      imageUrl: flow && !flow.stepImages ? flow.imageUrl : item.imageUrl ?? groupImages.get(item.key) ?? flow?.imageUrl,
      stepNumber: item.number,
      timerSeconds: item.durationSeconds,
    }
    })
  })
}
