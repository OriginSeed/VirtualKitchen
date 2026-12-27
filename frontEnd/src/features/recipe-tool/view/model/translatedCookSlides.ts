import type { TranslatedCookWords } from '@vk/core/recipe/cooklanguage/cookWords'
import { stepAmountTexts } from '@vk/core/recipe/cooklanguage/translatedAmounts'
import type { CookTexts } from '@vk/core/types/cookTranslation'
import type { Process } from '../../../../types/process'
import {
  getActionOnIngredientDisplayName, getRecipeStepTemperatureLabel, ingredientUnit, normalizeRecipeStepNodeData, withScaledAmounts,
  type RecipeStepFields,
} from '../../model/recipeStepData'
import type { SlideshowStep } from '../../walkthrough/RecipeVisualizationSlideshow'
import { buildCookModeSlides } from './cookModeSlides'
import type { CheckOutcome, RecipeTimelineSection, RecipeTimelineStep } from './recipeView'

/**
 * Cook mode's slides in another language: the English ones (same order, pictures, timers and answers) with the stored
 * translation's words. A step says what to do in one sentence, with its amounts, heat and time as a list below, taken
 * from the recipe itself; English builds those into its sentence with rules that only work for English.
 *
 * Null when a step has no translation, so that two languages are never mixed.
 */
export const buildTranslatedCookSlides = (
  sections: RecipeTimelineSection[], processes: Process[], factor: number, texts: CookTexts, words: TranslatedCookWords,
): SlideshowStep[] | null => {
  const items = sections.flatMap((section) => section.items)
  if (items.some((item) => !(item.kind === 'check' ? texts[item.key]?.question : texts[item.key]?.spoken))) return null

  const english = new Map(buildCookModeSlides(sections).map((slide) => [slide.id, slide]))
  const nodes = new Map<string, Process['nodes'][number]>(processes.flatMap((process) => process.nodes.map((node) => [`${process.id}:${node.id}`, node] as const)))
  const numbers = new Map(items.flatMap((item) => (item.kind === 'step' ? [[item.key, item.number] as const] : [])))
  const totalSteps = sections.reduce((count, section) => count + section.stepCount, 0)

  const productName = (key: string) => texts[key]?.result ?? texts[key]?.title ?? ''
  const amountsOf = (item: RecipeTimelineStep, step: RecipeStepFields) => stepAmountTexts(words, texts, {
    products: [
      ...step.actionOn.steps.map((entry) => `${item.processId}:${entry.stepId}`),
      ...step.actionOn.processes.flatMap((entry) => (entry.stepId ? [`${entry.processId}:${entry.stepId}`] : [])),
    ].map((key) => ({ name: productName(key), stepNumber: numbers.get(key) === item.number ? undefined : numbers.get(key) })).filter((product) => product.name)
      .concat(step.actionOn.processes.flatMap((entry) => (entry.stepId || !texts[`process:${entry.processId}`] ? []
        : [{ name: texts[`process:${entry.processId}`].name, stepNumber: undefined }]))),
    ingredients: step.actionOn.ingredients.map((entry) => ({
      name: getActionOnIngredientDisplayName(entry),
      quantity: entry.quantity,
      unit: ingredientUnit(entry),
      customUnit: entry.customUnit,
      styleId: entry.preparationStyleId,
      customStyle: entry.customPreparationStyle,
      notes: entry.notes,
    })),
    heatId: step.flameLevelId,
    customHeat: step.customFlameLevel,
    temperature: getRecipeStepTemperatureLabel(step),
    duration: { value: step.durationValue, unit: step.durationUnit },
    interval: { value: step.repeatIntervalValue, unit: step.repeatIntervalUnit },
  })

  const detailOf = ({ direction, target }: CheckOutcome) => {
    const title = texts[target.key]?.[target.isCheck ? 'question' : 'title'] ?? ''
    const named = target.isCheck ? words.checkTarget(title) : [words.step(target.number ?? '?'), title].filter(Boolean).join(' · ')
    return direction === 'back' ? words.goBack(named) : direction === 'forward' ? words.skipAhead(named) : words.carryOn(named)
  }

  return sections.flatMap((section) => section.items.map<SlideshowStep>((item) => {
    const slide = english.get(item.key) as SlideshowStep
    const own = texts[item.key]
    const flowAt = section.flows?.findIndex((flow) => flow.items.includes(item)) ?? -1
    const flow = section.flows?.[flowAt]
    const flowOutput = flow?.outputName ? texts[`${flow.processId}:${flow.nodeId}`]?.result : undefined
    const place = flow ? (flowOutput ? words.prepare(flowOutput) : words.preparation(flowAt + 1))
      : sections.length > 1 ? texts[`process:${section.key}`]?.name ?? (section.isMain ? words.together : words.preparation(1)) : ''
    const where = place ? `${place} · ` : ''

    if (item.kind === 'check') {
      return {
        ...slide,
        label: `${where}${words.check}`,
        instruction: own.question,
        description: own.notes ? `${words.howToCheck} ${own.notes}` : undefined,
        choices: item.outcomes.map((outcome) => ({
          key: outcome.key,
          label: own[outcome.tone] ?? '',
          detail: detailOf(outcome),
          targetId: outcome.target.key,
        })),
        silent: true,
      }
    }

    const node = nodes.get(item.key)
    const step = withScaledAmounts(normalizeRecipeStepNodeData(node?.data).step, factor)
    const amounts = amountsOf(item, step)
    // Without a spoken text of its own, the step's sentence already holds its description and result.
    const lookFor = item.lookFor && step.summary.trim() ? own.result : ''
    const description = [item.nameSaysAll ? '' : own.details, lookFor && `${words.lookFor} ${lookFor}`].filter(Boolean).join(' · ')
    return {
      ...slide,
      title: own.title ?? '',
      label: `${where}${words.stepOf(item.number, totalSteps)}`,
      instruction: own.spoken,
      instructionParts: amounts.length > 0
        ? amounts.flatMap((text, at) => [...(at > 0 ? [{ text: ' · ' }] : []), { text, kind: 'amount' as const }]) : undefined,
      alwaysShowParts: true,
      description: description || undefined,
    }
  }))
}
