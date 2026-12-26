import { useEffect, useRef, useState } from 'react'
import { RecipeDetailApi } from '../../../api'
import type { DerivedNutrition } from '../../../types/recipe'
import { nutritionRecheckDelays } from '../model/nutritionRecheck'
import { useRecipeSession } from './sessionContext'

/** Edits are autosaved in bursts; the nutrition is read once they settle. */
const SETTLE_MS = 800

type NutritionRefresherProps = {
  recipeId: number
  derived: DerivedNutrition | null | undefined
  onRefreshed: (derived: DerivedNutrition | null) => void
}

/**
 * Keeps the recipe's calculated nutrition current while its page is open. The server recalculates it on every save of
 * the steps, but the page read the recipe before that, so it is read again after each save, and a few more times while
 * ingredients are still being estimated. Renders nothing.
 */
export default function NutritionRefresher({ recipeId, derived, onRefreshed }: NutritionRefresherProps) {
  const session = useRecipeSession()
  const revision = session && !session.loading && session.saveState.status === 'saved' ? session.getPersistedRevision() : null
  // The revision the page's own copy goes with: the first one seen, then each one read since.
  const readRevision = useRef<number | null>(null)
  const [nonce, setNonce] = useState(0)

  useEffect(() => {
    if (revision == null) return undefined
    if (readRevision.current == null) readRevision.current = revision
    if (readRevision.current === revision) return undefined
    const timer = window.setTimeout(() => {
      readRevision.current = revision
      setNonce((value) => value + 1)
    }, SETTLE_MS)
    return () => window.clearTimeout(timer)
  }, [revision])

  // Read through refs: a result arriving must not restart the schedule it belongs to.
  const latest = useRef({ derived, onRefreshed })
  useEffect(() => {
    latest.current = { derived, onRefreshed }
  }, [derived, onRefreshed])

  useEffect(() => {
    let cancelled = false
    let timer: number | undefined
    const read = async () => {
      const detail = await RecipeDetailApi.getRecipeDetail(recipeId).catch(() => null)
      if (cancelled || !detail) return latest.current.derived
      latest.current.onRefreshed(detail.derivedNutrition ?? null)
      return detail.derivedNutrition
    }
    const recheck = (delays: number[]) => {
      if (cancelled || delays.length === 0) return
      timer = window.setTimeout(() => {
        void read().then((next) => {
          if (next && !next.complete) recheck(delays.slice(1))
        })
      }, delays[0])
    }
    void (nonce > 0 ? read() : Promise.resolve(latest.current.derived))
      .then((current) => recheck(nutritionRecheckDelays(current, Date.now())))
    return () => {
      cancelled = true
      window.clearTimeout(timer)
    }
  }, [recipeId, nonce])

  return null
}
