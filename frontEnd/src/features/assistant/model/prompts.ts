import type { AssistantScope, HealthProfile, SuggestionKind } from '../../../api/assistantApi'

/** Starter questions for an empty thread. */
export const STARTER_PROMPTS: Record<AssistantScope, string[]> = {
  GLOBAL: [
    'Suggest healthy dinners from my recipes',
    'Which recipes are highest in protein?',
    'Show me low-sodium options',
    'Plan a balanced day of meals',
  ],
  RECIPE: [
    'What are other ways to make this?',
    'Make this recipe healthier',
    'How can I lower the calories?',
    'Adapt this to my health profile',
    'What can I substitute in this recipe?',
  ],
  CREATE: [
    'Suggest 3 dinners I can make with what I have',
    'I want to make biryani in Hyderabadi style',
    'Something comforting for a rainy evening',
    'A high-protein breakfast in 15 minutes',
  ],
}

/** One-off focus chips the user can add to a message. */
export const FOCUS_OPTIONS = [
  'Low sodium', 'Low sugar', 'High protein', 'Low fat', 'Fewer calories', 'High fiber', 'Gluten-free', 'Dairy-free',
] as const

export const SUGGESTION_KIND_LABELS: Record<SuggestionKind, { icon: string; label: string }> = {
  REDUCE: { icon: '⬇', label: 'Reduce' },
  REPLACE: { icon: '⇄', label: 'Replace' },
  REMOVE: { icon: '✕', label: 'Remove' },
  ADD: { icon: '＋', label: 'Add' },
  METHOD: { icon: '🍳', label: 'Method' },
  PORTION: { icon: '◔', label: 'Portion' },
  OTHER: { icon: '•', label: 'Change' },
}

/** A one-line summary of what the assistant knows from the profile, or null when nothing is shared. */
export function profileSummary(profile: HealthProfile | null | undefined): string | null {
  if (!profile || !profile.useInAi) return null
  const parts = [
    profile.dietPattern,
    ...profile.allergies.map((a) => `no ${a}`),
    ...profile.conditions,
    ...profile.goals,
  ].filter((part): part is string => Boolean(part))
  if (profile.dailyCalorieTarget) parts.push(`${profile.dailyCalorieTarget} kcal/day`)
  return parts.length > 0 ? parts.join(' · ') : null
}
