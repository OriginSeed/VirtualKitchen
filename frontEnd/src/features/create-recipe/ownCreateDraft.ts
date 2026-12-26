import { useEffect, useState } from 'react'
import { readDraft } from '../../shared/drafts/draftStore'
import { otherOpenPages, PAGE_ID } from '../../shared/openPage'
import { adoptCreateDraft, createDraftKey } from './model/createDraftStore'

/** The key this tab keeps its Create form under. */
export const OWN_CREATE_DRAFT = createDraftKey(PAGE_ID)

const hasOwn = () => readDraft(OWN_CREATE_DRAFT) !== undefined

/** Takes over the form a closed tab left, so `OWN_CREATE_DRAFT` holds it. */
export async function loadOwnCreateDraft(): Promise<void> {
  if (!hasOwn()) adoptCreateDraft(PAGE_ID, await otherOpenPages())
}

/** True once this tab's form can be read; asking the browser which tabs are open takes a moment. */
export function useOwnCreateDraft(): boolean {
  const [ready, setReady] = useState(hasOwn)
  useEffect(() => {
    if (ready) return undefined
    let current = true
    void loadOwnCreateDraft().finally(() => { if (current) setReady(true) })
    return () => { current = false }
  }, [ready])
  return ready
}
