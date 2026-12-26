/**
 * A step's title, derived — never typed: the action's verb and what it works on, e.g. "Chop onions",
 * "Heat marinated chicken", "Season with salt". What it works on comes from the description: its plain words
 * when they say so ("Cook the rinsed rice with @water"), else its @ annotations in their order, else from the step's
 * Action On targets. No AI involved: the title follows every change of action, description or targets.
 *
 * Pure (catalog-free; names are passed in) so it runs under node --test.
 */

import { capitalized, nameInSentence } from '../../format/words.ts'
import {
  CUSTOM_INGREDIENT_PREFIX, parseDescription, toPlainText, type Annotation, type AnnotationLabelResolver,
} from './stepAnnotations.ts'

export type StepTitleInput = {
  /** The action's display name ("Mix / Combine", or a custom action's name); '' when no action is chosen. */
  actionName: string
  /** The raw description (may contain annotations). */
  description: string
  /** What the step works on when the description names nothing: earlier results and prepared outputs … */
  subjects?: readonly string[]
  /** … and its ingredients. */
  ingredients?: readonly string[]
  /** Live names of annotated entities (else their snapshot labels are used). */
  resolveLabel?: AnnotationLabelResolver
}

export const UNTITLED_STEP = 'New step'

/** "Mix" for "Mix / Combine", "Temper" for "Temper (Tadka)" — the catalog's first name reads as a verb. */
export const actionVerbOf = (actionName: string) => actionName.split(/ \/ | \(/)[0].trim()

/** Actions done *with* an ingredient to something else: "Season with salt", not "Season salt". */
const WITH_VERBS = /^(?:season|garnish)$/i
/** Actions done *in* a liquid: "Boil eggs", not "Boil eggs and water"; and "Simmer", not "Simmer water". */
const IN_LIQUID_VERBS = /^(?:blanch|boil|braise|cook|poach|rinse|simmer|soak|steam|stew|wash)$/i
const LIQUID = /\b(?:water|stock|broth)$/i

/** Names read in lower case after a verb ("Chop onion", "Heat marinated chicken"); an ingredient typed by hand stays as typed. */
const subjectOf = (annotation: Annotation, resolve?: AnnotationLabelResolver) => {
  const label = ((resolve?.(annotation) || '').trim() || annotation.label).trim()
  return annotation.kind === 'ingredient' && annotation.id.startsWith(CUSTOM_INGREDIENT_PREFIX) ? label : nameInSentence(label)
}

/** Something a step names, and whether it goes with what the step works on rather than being that itself. */
type Subject = { name: string; goesWith: boolean }

/** What the description's annotations name, in their order. */
const namedIn = (description: string, resolve?: AnnotationLabelResolver): Subject[] =>
  parseDescription(description).flatMap((segment, index, segments) => {
    if (segment.type === 'text') return []
    const lead = segments[index - 1]
    const goesWith = segment.kind === 'ingredient' || (lead?.type === 'text' && /\bwith(?:\s+the)?\s+$/i.test(lead.text))
    return [{ name: subjectOf(segment, resolve), goesWith }]
  })

/** The names once each, joined for a heading. */
const joinNames = (subjects: readonly Subject[]) => {
  const names = subjects.map(({ name }) => name.trim()).filter(Boolean)
  const lower = names.map((name) => name.toLowerCase())
  return joinSubjects(names.filter((_, index) => lower.indexOf(lower[index]) === index))
}

/** Up to here three names still read as a heading; more are counted instead. */
const MAX_NAMES_LENGTH = 48

/** "onions", "sauce and spices", "onions, tomatoes and garlic", "onions, tomatoes and 2 more". */
export const joinSubjects = (subjects: readonly string[]) => {
  if (subjects.length <= 1) return subjects[0] ?? ''
  if (subjects.length === 2) return `${subjects[0]} and ${subjects[1]}`
  const [first, second, third] = subjects
  const all = `${first}, ${second} and ${third}`
  return subjects.length === 3 && all.length <= MAX_NAMES_LENGTH ? all : `${first}, ${second} and ${subjects.length - 2} more`
}

/** "the rinsed rice with the …", up to where the first annotation starts. */
const PLAIN_OBJECT = /\b(?:the|an?)\s+((?:(?!(?:and|or|then)\b)[\p{L}’'-]+\s+){1,4}?)(?:with|in|into|to|on|onto|over)\s+(?:(?:the|an?)\s+)?$/iu
const VESSEL = /\b(?:pot|pan|saucepan|skillet|wok|kettle|cooker|bowl|dish|tray|tin)s?\b/i

/**
 * What the step works on, when the words before the first annotation say it: "rinsed rice" in "Cook the rinsed rice
 * with the @water". Not what the food is in: "Fill a pot with @water".
 */
const plainObjectOf = (description: string) => {
  const start = parseDescription(description)[0]
  const object = start?.type === 'text' ? PLAIN_OBJECT.exec(start.text)?.[1].trim() ?? '' : ''
  return VESSEL.test(object) ? '' : object
}

/** The first clause of the instruction, short enough for a heading. */
const firstClause = (text: string, max = 48) => {
  const clause = text.trim().split(/(?<=[.!?;])\s|,\s/)[0]?.replace(/[.!?;]$/, '').trim() ?? ''
  return clause.length > max ? `${clause.slice(0, max - 1).trimEnd()}…` : clause
}

export const deriveStepTitle = ({ actionName, description, subjects = [], ingredients = [], resolveLabel }: StepTitleInput): string => {
  const verb = capitalized(actionVerbOf(actionName))
  const plain = toPlainText(description, resolveLabel)
  if (!verb) return firstClause(plain) || UNTITLED_STEP
  const plainObject = plainObjectOf(description)
  if (plainObject) return `${verb} ${plainObject}`

  const annotated = namedIn(description, resolveLabel)
  const all = annotated.length > 0 ? annotated : [
    ...subjects.map((name) => ({ name, goesWith: false })),
    ...ingredients.map((name) => ({ name, goesWith: true })),
  ]
  const food = IN_LIQUID_VERBS.test(verb) ? all.filter(({ name }) => !LIQUID.test(name)) : all
  const named = food.length === 0 && /^boil$/i.test(verb) ? all : food
  const objects = WITH_VERBS.test(verb) ? named.filter((subject) => !subject.goesWith) : named
  const names = joinNames(objects.length > 0 ? objects : named)
  if (names) return objects.length > 0 ? `${verb} ${names}` : `${verb} with ${names}`
  return /^turn off the heat\b/i.test(plain) ? 'Turn off the heat' : verb
}
