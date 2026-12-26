import type { DishStatus, FoundDish, RunDish, StarterRun, StarterSettings } from './starterRecipesApi'

export const MAX_REGIONS = 10

/** "Punjab, Kerala": each region once, whatever its spelling. */
export function parseRegions(text: string): string[] {
  const regions = new Map<string, string>()
  for (const part of text.split(/[,;\n]/)) {
    const region = part.trim().replace(/\s+/g, ' ')
    if (region && !regions.has(region.toLowerCase())) regions.set(region.toLowerCase(), region)
  }
  return [...regions.values()]
}

/** Why these dishes can't be searched for, or null. */
export function searchProblem(country: string, regions: string[], perRegion: number, maxPerRun: number): string | null {
  if (!country.trim()) return 'Name a country.'
  if (regions.length > MAX_REGIONS) return `Name at most ${MAX_REGIONS} regions.`
  if (!Number.isInteger(perRegion) || perRegion < 1) return 'Say how many recipes to make.'
  const total = Math.max(1, regions.length) * perRegion
  return total > maxPerRun ? `One run makes at most ${maxPerRun} recipes. This would be ${total}.` : null
}

/** The dishes under their regions, in the order they came. */
export function byRegion<T extends { region: string | null }>(dishes: T[]): { region: string | null; dishes: T[] }[] {
  const groups = new Map<string | null, T[]>()
  for (const dish of dishes) groups.set(dish.region, [...(groups.get(dish.region) ?? []), dish])
  return [...groups].map(([region, inRegion]) => ({ region, dishes: inRegion }))
}

/** What the chosen dishes cost, and what happens when the credits don't last. */
export function costText(count: number, settings: StarterSettings): string {
  const { creditsPerRecipe, availableCredits } = settings
  const cost = `${count === 1 ? '1 recipe' : `${count} recipes`}, up to ⚡ ${count * creditsPerRecipe}. You have ⚡ ${availableCredits}.`
  if (creditsPerRecipe === 0) return cost
  const enoughFor = Math.floor(availableCredits / creditsPerRecipe)
  return enoughFor >= count ? cost : `${cost} That is surely enough for ${enoughFor}; the run pauses when credits run out.`
}

export const newDishes = (dishes: FoundDish[]) => dishes.filter((dish) => !dish.alreadyPublic)

// --- a run -------------------------------------------------------------------------------------

const IN_PROGRESS: DishStatus[] = ['WRITING', 'STEPS', 'MEDIA']

export const countOf = (run: StarterRun, ...statuses: DishStatus[]) =>
  statuses.reduce((sum, status) => sum + (run.counts[status] ?? 0), 0)

export const runTitle = (run: StarterRun) => (run.regions.length > 0 ? `${run.country}: ${run.regions.join(', ')}` : run.country)

/** How much of the run is done, in percent: a recipe halfway counts a little, so a long run is seen to move. */
export function runPercent(run: StarterRun): number {
  if (run.total === 0) return 0
  const done = countOf(run, 'PUBLISHED', 'NEEDS_LOOK', 'FAILED', 'MADE_PRIVATE')
  const partly = countOf(run, 'STEPS') * 0.2 + countOf(run, 'MEDIA') * 0.5
  return Math.round(((done + partly) / run.total) * 100)
}

/** One line on where the run stands. */
export function runSummary(run: StarterRun): string {
  const inProgress = countOf(run, ...IN_PROGRESS)
  const waiting = countOf(run, 'WAITING')
  const parts = [
    inProgress > 0 && `${inProgress} being made`,
    waiting > 0 && (run.active && run.status === 'RUNNING' ? `${waiting} waiting` : `${waiting} not started`),
    countOf(run, 'NEEDS_LOOK') > 0 && `${countOf(run, 'NEEDS_LOOK')} to look at`,
    countOf(run, 'FAILED') > 0 && `${countOf(run, 'FAILED')} failed`,
    countOf(run, 'MADE_PRIVATE') > 0 && `${countOf(run, 'MADE_PRIVATE')} made private`,
  ].filter(Boolean)
  const state = run.status === 'PAUSED' ? `Paused. ${run.pauseReason ?? ''}`.trim() : run.status === 'STOPPED' ? 'Stopped.' : ''
  return [state, parts.join(', ')].filter(Boolean).join(' ')
}

/** Where one dish stands, in the words of the page. */
export function dishText(dish: RunDish, run: StarterRun): string {
  switch (dish.status) {
    case 'WAITING': return run.active && run.status === 'RUNNING' ? 'Waiting' : 'Not started'
    case 'WRITING': return 'Writing the recipe…'
    case 'STEPS': return 'Making the steps…'
    case 'MEDIA': return 'Pictures and voice…'
    case 'PUBLISHED': return 'Public'
    case 'MADE_PRIVATE': return 'Private again'
    case 'NEEDS_LOOK': return dish.problem ? `Needs a look: ${dish.problem}` : 'Needs a look'
    case 'FAILED': return dish.problem ? `Failed: ${dish.problem}` : 'Failed'
  }
}

/** What the admin can do with the run now. */
export function runActions(run: StarterRun) {
  const waiting = countOf(run, 'WAITING')
  return {
    stop: run.active && (run.status === 'RUNNING' || run.status === 'PAUSED') && waiting > 0,
    resume: (run.status === 'PAUSED' || run.status === 'STOPPED') && waiting > 0,
    /** How many can be tried again; known once the dishes are loaded. */
    retry: run.dishes?.filter((dish) => dish.retryable).length ?? 0,
    makePrivate: !run.active && countOf(run, 'PUBLISHED') > 0,
  }
}

/** "1 h 5 min", "3 min 20 s", "45 s"; a dash when nothing was measured. */
export function formatSeconds(seconds: number | null): string {
  if (seconds === null) return '–'
  if (seconds < 60) return `${seconds} s`
  const minutes = Math.floor(seconds / 60)
  if (minutes < 60) return seconds % 60 === 0 ? `${minutes} min` : `${minutes} min ${seconds % 60} s`
  return minutes % 60 === 0 ? `${minutes / 60} h` : `${Math.floor(minutes / 60)} h ${minutes % 60} min`
}
