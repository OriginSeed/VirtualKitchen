/** The amount typed into a field ("1.5", "1,5", "0."), or null when it is empty or not an amount. */
export const parseAmount = (text: string): number | null => {
  const plain = text.trim().replace(',', '.')
  if (!plain) return null
  const amount = Number(plain)
  return Number.isFinite(amount) && amount >= 0 ? amount : null
}
