import { clearDraft, draftKeys, listDrafts, readDraft, writeDraft, type DraftStorage } from '../../../shared/drafts/draftStore.ts'

/**
 * Where the Create form is kept. Each open tab keeps its own, so two recipes can be written side by side; what a closed
 * (or reloaded) tab left behind is taken over by the next one that opens the form.
 */

const ANY_FORM = draftKeys.newRecipe()
const pageOf = (key: string) => key.slice(ANY_FORM.length + 1)

export const createDraftKey = (pageId: string) => `${ANY_FORM}.${pageId}`

/** Gives `pageId` the newest form no other open tab (`openPages`) works on, unless it has one already. */
export function adoptCreateDraft(pageId: string, openPages: ReadonlySet<string>, storage?: DraftStorage | null, now?: number): void {
  const own = createDraftKey(pageId)
  if (readDraft(own, storage, now) !== undefined) return
  const left = listDrafts(ANY_FORM, storage)
    // Without a page: from before each tab kept its own.
    .filter(({ key }) => key === ANY_FORM || (key.startsWith(`${ANY_FORM}.`) && !openPages.has(pageOf(key))))
    .sort((a, b) => b.savedAt - a.savedAt)[0]
  if (!left) return
  const value = readDraft(left.key, storage, now)
  if (value !== undefined) writeDraft(own, value, storage, left.savedAt)
  clearDraft(left.key, storage)
}
