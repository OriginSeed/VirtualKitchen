import { useCallback, useRef, useState } from 'react'
import { RecipeSearchApi } from '../../api'
import { creditsChanged } from '../../shared/credits/creditSignal'
import { errorMessage } from '../../shared/errors'
import type { AiPicks } from './recipesMemory'

/** How many AI picks show at first, and how many more "Show more" adds. */
export const FIRST_PICKS = 5
const MORE_PICKS = 10

export type AiSearchState =
  | { status: 'idle' }
  | { status: 'searching'; question: string }
  | { status: 'failed'; question: string; error: string }
  | ({ status: 'done' } & AiPicks)

/** The AI search of the Recipes page. One call finds up to 15 recipes, so showing more of them costs nothing. */
export function useAiRecipeSearch(remembered: AiPicks | null) {
  const [state, setState] = useState<AiSearchState>(() => (remembered ? { status: 'done', ...remembered } : { status: 'idle' }))
  /** The search whose answer is still wanted: a newer one, or leaving the results, drops an older answer. */
  const wanted = useRef('')

  const ask = useCallback(async (question: string) => {
    const requestId = crypto.randomUUID?.() ?? `search-${Date.now()}-${Math.random().toString(36).slice(2)}`
    wanted.current = requestId
    setState({ status: 'searching', question })
    try {
      const result = await RecipeSearchApi.ask(question, requestId)
      creditsChanged()
      if (wanted.current === requestId) setState({ status: 'done', question, result, shown: FIRST_PICKS })
    } catch (error) {
      if (wanted.current === requestId) {
        setState({ status: 'failed', question, error: errorMessage(error, 'The AI search did not work this time.') })
      }
    }
  }, [])

  const showMore = useCallback(() => {
    setState((current) => (current.status === 'done' ? { ...current, shown: current.shown + MORE_PICKS } : current))
  }, [])

  const close = useCallback(() => {
    wanted.current = ''
    setState({ status: 'idle' })
  }, [])

  return { state, ask, showMore, close }
}
