/** The server's limit for the text AI writes a recipe's steps from (InputLimits.RECIPE_TEXT). */
const AI_TEXT_LIMIT = 8000

const MAX_SERVINGS = 100
const SERVINGS = [
  // "Serves 4", "Servings: 4"
  /\b(?:serves|servings|serving\s*[:=])\s*[:=]?\s*(?:about\s+|around\s+|up to\s+)?(\d{1,3})\b/i,
  // "for 4 people", "4-6 portions"; not "2 servings of rice" or "per 1 serving"
  /(?<![\d.,/])(\d{1,3})(?:\s*(?:-|–|to)\s*\d{1,3})?\s+(?:servings|portions|people|persons?)\b(?!\s+of\b)/i,
]

/** How many people the recipe serves, when its cooking text or description says so. Of a range, the first number. */
export function servingsIn({ description, recipeText }: { description: string; recipeText: string }): number | undefined {
  for (const pattern of SERVINGS) {
    for (const text of [recipeText, description]) {
      const servings = Number(pattern.exec(text)?.[1])
      if (servings >= 1 && servings <= MAX_SERVINGS) return servings
    }
  }
  return undefined
}

/**
 * The text AI writes the steps from: the name and description first (so they steer it), then how the dish is cooked.
 * The description is left out when the cooking text already starts with it, or when there is no room for both.
 */
export function aiRecipeText({ title, description, recipeText }: { title: string; description: string; recipeText: string }) {
  const text = recipeText.trim()
  if (!text) return ''
  const name = title.trim() && `Recipe: ${title.trim()}`
  const about = text.startsWith(description.trim()) ? '' : description.trim()
  const build = (head: string[]) => [head.filter(Boolean).join('\n'), text].filter(Boolean).join('\n\n')
  const full = build([name, about])
  return full.length <= AI_TEXT_LIMIT ? full : build([name])
}
