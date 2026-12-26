import type { CreatorPreferences, DraftIngredient } from '../../../api/assistantApi'
import { FOCUS_OPTIONS } from './prompts.ts'

/** Choices offered in the recipe creator's options panel. */
export const MEAL_OPTIONS = ['Breakfast', 'Brunch', 'Lunch', 'Dinner', 'Snack', 'Dessert', 'Drink'] as const

export const MOOD_OPTIONS = [
  'Comfort food', 'Light & fresh', 'Quick weeknight', 'Festive', 'Party', 'Kids-friendly', 'Rainy day',
  'Post-workout', 'Date night',
] as const

export const STYLE_OPTIONS = [
  'Indian', 'South Indian', 'North Indian', 'Italian', 'Chinese', 'Mexican', 'Thai', 'Mediterranean', 'Continental',
  'Fusion',
] as const

export const TIME_OPTIONS: { label: string; minutes: number | null }[] = [
  { label: '≤ 15 min', minutes: 15 },
  { label: '≤ 30 min', minutes: 30 },
  { label: '≤ 60 min', minutes: 60 },
  { label: 'No limit', minutes: null },
]

export const SKILL_OPTIONS = ['Beginner', 'Intermediate', 'Advanced'] as const

export const DIET_OPTIONS = ['Vegetarian', 'Vegan', 'Eggless', 'Jain', ...FOCUS_OPTIONS] as const

/** Server limits (CreatorPreferences.java): 60 characters per value, 20 diet options, 30 ingredients. */
export const PREFERENCE_TEXT_LIMIT = 60
export const MAX_HAVE_INGREDIENTS = 30

/** The options panel's saved state: every field present, so the saved draft round-trips. */
export interface CreatorOptionsState {
  mealType: string | null
  mood: string | null
  style: string | null
  maxMinutes: number | null
  servings: number | null
  skill: string | null
  diet: string[]
  haveIngredients: string[]
}

export const EMPTY_CREATOR_OPTIONS: CreatorOptionsState = {
  mealType: null, mood: null, style: null, maxMinutes: null, servings: null, skill: null, diet: [], haveIngredients: [],
}

const clean = (value: string | null | undefined) => {
  const trimmed = value?.trim() ?? ''
  return trimmed ? trimmed.slice(0, PREFERENCE_TEXT_LIMIT) : null
}

/** The options as the send request carries them, or undefined when nothing is picked. */
export function preferencesRequest(options: CreatorOptionsState): CreatorPreferences | undefined {
  const out: CreatorPreferences = {}
  const mealType = clean(options.mealType)
  const mood = clean(options.mood)
  const style = clean(options.style)
  const skill = clean(options.skill)
  if (mealType) out.mealType = mealType
  if (mood) out.mood = mood
  if (style) out.style = style
  if (skill) out.skill = skill
  if (options.maxMinutes && options.maxMinutes > 0) out.maxMinutes = options.maxMinutes
  if (options.servings && options.servings > 0) out.servings = Math.min(100, Math.round(options.servings))
  const diet = uniqueClean(options.diet).slice(0, 20)
  const have = uniqueClean(options.haveIngredients).slice(0, MAX_HAVE_INGREDIENTS)
  if (diet.length > 0) out.diet = diet
  if (have.length > 0) out.haveIngredients = have
  return Object.keys(out).length > 0 ? out : undefined
}

/** Short chips for the collapsed panel, e.g. ["Dinner", "Rainy day", "≤ 30 min", "Serves 2", "Have 3"]. */
export function optionsSummary(options: CreatorOptionsState): string[] {
  const out: string[] = []
  if (options.mealType) out.push(options.mealType)
  if (options.mood) out.push(options.mood)
  if (options.style) out.push(options.style)
  if (options.maxMinutes) out.push(`≤ ${options.maxMinutes} min`)
  if (options.servings) out.push(`Serves ${options.servings}`)
  if (options.skill) out.push(options.skill)
  out.push(...options.diet)
  if (options.haveIngredients.length > 0) out.push(`Have ${options.haveIngredients.length}`)
  return out
}

/** Splits typed text ("rice, chicken; curd") into ingredients and adds the new ones. */
export function addHaveIngredients(current: string[], typed: string): string[] {
  return mergeHaveIngredients(current, typed.split(/[,;\n]/))
}

/** Adds whole names (e.g. from the pantry) to the ingredients the user has, as far as there is room. */
export function mergeHaveIngredients(current: string[], names: string[]): string[] {
  return uniqueClean([...current, ...names]).slice(0, MAX_HAVE_INGREDIENTS)
}

/** True when the user listed this ingredient as one they have (loose match: "chicken" covers "chicken thighs"). */
export function userHas(ingredient: DraftIngredient, have: string[]): boolean {
  const name = ingredient.name.toLowerCase()
  return have.some((h) => {
    const item = h.toLowerCase().trim()
    return item.length > 1 && (name.includes(item) || item.includes(name))
  })
}

function uniqueClean(values: string[]): string[] {
  const out: string[] = []
  const seen = new Set<string>()
  for (const value of values) {
    const item = clean(value)
    if (!item || seen.has(item.toLowerCase())) continue
    seen.add(item.toLowerCase())
    out.push(item)
  }
  return out
}
