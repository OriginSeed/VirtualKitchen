/** When to look again for ingredient estimates that were still missing: soon, then less often, then not at all. */
const RECHECK_DELAYS_MS = [5_000, 15_000, 30_000]

/** Estimates start as soon as a recipe is calculated; after this long, one still missing isn't about to arrive. */
const RECENT_MS = 2 * 60_000

type Estimate = { complete: boolean; computedAt?: string | null }

/**
 * How long to wait before each new look at a recipe's calculated nutrition. Empty when there is nothing to wait for:
 * it is complete, was never calculated, or was calculated too long ago for its missing ingredients to be on their way.
 */
export function nutritionRecheckDelays(estimate: Estimate | null | undefined, now: number): number[] {
  if (!estimate || estimate.complete || !estimate.computedAt) return []
  const age = now - Date.parse(estimate.computedAt)
  return age < RECENT_MS ? RECHECK_DELAYS_MS : []
}
