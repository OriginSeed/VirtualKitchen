/** What the Create page keeps as a draft until the recipe is created. */
export type CreateRecipeDraft = {
  title: string
  description: string
  /** How the dish is cooked, in the user's words or filled in from the AI chat. AI writes the steps from it. */
  recipeText: string
  /** Set before the recipe is saved: asked again with the same id, the server returns the recipe it already made. */
  requestId?: string
  /** Set once the recipe was saved but the AI could not start: trying again uses this recipe instead of making a copy. */
  recipeId?: number
  /** What the AI was asked to write when that recipe was saved: with another text the form may be about another dish. */
  savedText?: string
  /** The AI chat for this recipe: its conversation (none until it was opened) and the question last offered in it. */
  chat: { id?: string; prompt: string }
}

export const EMPTY_CREATE_RECIPE_DRAFT: CreateRecipeDraft = {
  title: '', description: '', recipeText: '', chat: { prompt: '' },
}

/** Longest cooking text the form takes: the server's 8,000 characters, less room for the recipe's name in front of it. */
export const COOKING_TEXT_LIMIT = 7700

/** A field the Create page can't do without, in the order the form shows them. */
export type CreateRecipeField = 'title' | 'recipeText' | 'file'

/** What is missing from the form: `label` names it in the summary, `message` says what to do beside the field. */
export type CreateRecipeProblem = { field: CreateRecipeField; label: string; message: string }

/**
 * Everything still missing before the recipe can be created, all at once rather than one per attempt. With a chosen
 * recipe file the steps come from the file, so only a name is needed besides it.
 */
export function createRecipeProblems(
  draft: Pick<CreateRecipeDraft, 'title' | 'recipeText'>,
  chosenFile: { error?: string } | null,
): CreateRecipeProblem[] {
  const problems: CreateRecipeProblem[] = []
  if (!draft.title.trim()) {
    problems.push({ field: 'title', label: 'Recipe name', message: 'Give your recipe a name.' })
  }
  if (!chosenFile && !draft.recipeText.trim()) {
    problems.push({
      field: 'recipeText',
      label: 'How you cook it',
      message: 'Ask AI to write it, or type how you cook it.',
    })
  }
  if (chosenFile?.error) {
    problems.push({ field: 'file', label: 'Recipe file', message: 'Choose a recipe file that can be imported.' })
  }
  return problems
}

/** Whether the user has typed (or AI has filled in) anything worth keeping. */
export const hasRecipeContent = (draft: Partial<Pick<CreateRecipeDraft, 'title' | 'description' | 'recipeText'>> | null | undefined): boolean =>
  Boolean(draft && (draft.title?.trim() || draft.description?.trim() || draft.recipeText?.trim()))

/** A saved (possibly older) draft made whole: fields it no longer has are dropped, missing ones filled in. */
export function normalizeCreateRecipeDraft(saved: unknown): CreateRecipeDraft {
  const draft = (saved && typeof saved === 'object' ? saved : {}) as Partial<CreateRecipeDraft>
  const text = (value: unknown) => (typeof value === 'string' ? value : '')
  return {
    title: text(draft.title),
    description: text(draft.description),
    recipeText: text(draft.recipeText),
    ...(typeof draft.requestId === 'string' ? { requestId: draft.requestId } : {}),
    ...(typeof draft.recipeId === 'number' ? { recipeId: draft.recipeId } : {}),
    ...(typeof draft.savedText === 'string' ? { savedText: draft.savedText } : {}),
    chat: {
      ...(typeof draft.chat?.id === 'string' ? { id: draft.chat.id } : {}),
      prompt: text(draft.chat?.prompt),
    },
  }
}
