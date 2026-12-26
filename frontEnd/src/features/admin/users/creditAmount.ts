/** The most credits one change can give or take; also the server's limit. */
export const MAX_CREDIT_CHANGE = 100_000

/** What was typed as a whole number of credits, or null when it isn't one that can be used. */
export const parseCreditAmount = (text: string): number | null => {
  const amount = /^\d+$/.test(text.trim()) ? Number(text.trim()) : 0
  return amount >= 1 && amount <= MAX_CREDIT_CHANGE ? amount : null
}
