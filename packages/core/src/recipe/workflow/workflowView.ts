/** "~20–30 credits", "~5 credits", or "No credits" when every selected model is free. */
export const formatCreditRange = (min: number, max: number) => {
  if (max <= 0) return 'No credits'
  if (min === max) return `~${max} credit${max === 1 ? '' : 's'}`
  return `~${min}–${max} credits`
}

/** Seconds until a retry is allowed (0 when it already is). */
export const secondsUntil = (availableAt: string | null | undefined, now: number) => {
  if (!availableAt) return 0
  const at = Date.parse(availableAt)
  return Number.isNaN(at) ? 0 : Math.max(0, Math.ceil((at - now) / 1000))
}
