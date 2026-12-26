import type { CreateRecipeDraft } from './createRecipeDraft'

/** Room left in one chat message for the user's own notes. */
const NOTES_LIMIT = 2500

const asSentence = (text: string) => (/[.!?…]$/.test(text) ? text : `${text}.`)

/**
 * The question the AI chat opens with, ready to send or change: "How do I make {name}? {description}. Give me the full
 * recipe." Empty while the recipe has no name, so the chat then shows its starter ideas instead.
 */
export function createChatPrompt({ title, description }: Pick<CreateRecipeDraft, 'title' | 'description'>): string {
  const name = title.trim().replace(/[?.!]+$/, '')
  if (!name) return ''
  const about = description.trim()
  return [`How do I make ${name}?`, about && asSentence(about), 'Give me the full recipe.'].filter(Boolean).join(' ')
}

/** The same question with what the user already typed about cooking it, so the AI builds on it. */
export function chatPromptWithNotes(draft: Pick<CreateRecipeDraft, 'title' | 'description' | 'recipeText'>): string {
  const prompt = createChatPrompt(draft)
  const notes = draft.recipeText.trim()
  if (!prompt || !notes) return prompt
  return `${prompt}\n\nMy notes so far:\n${notes.length > NOTES_LIMIT ? `${notes.slice(0, NOTES_LIMIT - 1).trimEnd()}…` : notes}`
}

/**
 * The question to put in the message box when the chat opens, or null to leave the box alone: only for a new chat, or
 * once the name or description changed since the last question. The user's notes go with a new chat's first question.
 */
export function promptToOffer(draft: CreateRecipeDraft): string | null {
  const prompt = createChatPrompt(draft)
  if (!draft.chat.started) return chatPromptWithNotes(draft)
  return prompt && prompt !== draft.chat.prompt ? prompt : null
}
