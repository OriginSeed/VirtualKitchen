import type { AssistantSuggestion, HealthProfile } from '../../../api/assistantApi'

/** Longest instruction the AI edit accepts (backend `InputLimits.RECIPE_TEXT`). */
const MAX_INSTRUCTION = 8000

/**
 * The instruction the existing "Edit with AI" job gets when the user applies some of the assistant's suggestions:
 * each picked change on its own line, the user's note, and the hard limits from their profile (allergies, diet),
 * so the edit never adds something the user must avoid.
 */
export function buildEditInstruction(
  picked: readonly AssistantSuggestion[],
  note: string,
  profile?: Pick<HealthProfile, 'allergies' | 'dietPattern' | 'useInAi'> | null,
): string {
  if (picked.length === 0) throw new Error('Pick at least one suggestion')
  const lines = [
    'Apply these improvements to the recipe, changing only what each one needs (ingredients, quantities, steps or method):',
    ...picked.map((s, index) => `${index + 1}. ${s.title}${s.rationale ? ` (why: ${s.rationale})` : ''}`),
  ]
  const trimmedNote = note.trim()
  if (trimmedNote) lines.push('', `Also: ${trimmedNote}`)
  if (profile?.useInAi) {
    const limits: string[] = []
    if (profile.allergies.length > 0) limits.push(`never add ${profile.allergies.join(', ')}`)
    if (profile.dietPattern) limits.push(`keep it ${profile.dietPattern}`)
    if (limits.length > 0) lines.push('', `Constraints: ${limits.join('; ')}.`)
  }
  lines.push('', 'Update step descriptions so they match the new quantities and ingredients.')
  const text = lines.join('\n')
  return text.length <= MAX_INSTRUCTION ? text : text.slice(0, MAX_INSTRUCTION)
}

/** A short label for the new version the improvements go into, e.g. "Healthier – less salt". */
export function improvedVersionLabel(picked: readonly AssistantSuggestion[]): string {
  const first = picked[0]?.title.replace(/\s*\(.*\)\s*$/, '').trim() ?? ''
  const base = first ? `Healthier – ${first.charAt(0).toLowerCase()}${first.slice(1)}` : 'Healthier'
  const label = picked.length > 1 ? `${base} +${picked.length - 1}` : base
  return label.length <= 60 ? label : `${label.slice(0, 59).trim()}…`
}
