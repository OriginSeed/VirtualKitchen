import { useCallback, useMemo } from 'react'
import { resolveStepActionId } from '../../../shared/catalog/actionCatalog'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import type { Process } from '../../../types/process'
import { evaluateRecipeReadiness, type RecipeReadiness } from '../model/recipeReadiness'
import { useRecipeSession, type RecipeSessionContextValue } from './sessionContext'

/** A catalog action id exactly as stored (an alias or unknown id resolves to something else, or nothing). */
const isKnownAction = (actionId: string) => resolveStepActionId(actionId) === actionId

/** Several parts of the page ask after every keystroke; the session makes a new list on each edit, so it is worked out once. */
const known = new WeakMap<readonly Process[], RecipeReadiness>()

const readinessOf = (processes: readonly Process[]): RecipeReadiness => {
  const readiness = known.get(processes) ?? evaluateRecipeReadiness(processes, { isKnownAction })
  known.set(processes, readiness)
  return readiness
}

/** Readiness of the session's current content (including unsaved edits), recomputed on every change; null while loading. */
export function useRecipeReadiness(): RecipeReadiness | null {
  const session = useRecipeSession()
  const version = session?.version
  const loading = session?.loading ?? true
  return useMemo(
    () => (session && !loading ? readinessOf(session.getProcesses()) : null),
    // `version` is what changes on every edit; the session object itself is read through its getters.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [version, loading],
  )
}

/** How long opening Cook mode or the clip waits for the latest edits to be saved. */
const SAVE_WAIT_MS = 8000

const savedInTime = (session: RecipeSessionContextValue): Promise<boolean> => Promise.race([
  session.saveNow().then(({ ok }) => ok, () => false),
  new Promise<boolean>((resolve) => { setTimeout(() => resolve(false), SAVE_WAIT_MS) }),
])

/** How to open the recipe: only as a preview when it isn't finished, and whether the voice can follow the latest edits. */
export type CookModeOpening = { preview: boolean; saved: boolean }

/**
 * Asked before Cook mode or the clip opens. The owner's edits are saved first, as the voice follows the saved steps;
 * when that doesn't work (no connection, say) the steps on screen can still be cooked. An unfinished recipe isn't a
 * dead end either: it can be previewed as it is. Resolves null when the user would rather not.
 */
export function useCookModeGate() {
  const session = useRecipeSession()
  const confirm = useConfirm()

  return useCallback(async (): Promise<CookModeOpening | null> => {
    if (!session) return null
    const saved = !session.canEdit || await savedInTime(session)
    const readiness = readinessOf(session.getProcesses())
    if (readiness.ready) return { preview: false, saved }

    const { blockers } = readiness
    const listed = blockers.slice(0, 4).map((issue) => `• ${issue.message}`).join('\n')
    const more = blockers.length > 4 ? `\n…and ${blockers.length - 4} more.` : ''
    const fixWhere = session.canEdit
      ? 'The readiness badge in the header lists everything to fix.'
      : 'Its author still has to finish it.'
    const preview = await confirm({
      eyebrow: 'Recipe not finished',
      title: 'This recipe isn’t ready to cook yet',
      message: `${listed}${more}\n\nYou can still preview what is there, step by step. ${fixWhere}`,
      confirmLabel: 'Preview anyway',
      cancelLabel: 'Close',
      tone: 'default',
    })
    return preview ? { preview: true, saved } : null
  }, [session, confirm])
}
