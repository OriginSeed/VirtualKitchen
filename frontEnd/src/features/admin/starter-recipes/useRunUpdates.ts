import { useEffect, useRef, useState } from 'react'
import { creditsChanged } from '../../../shared/credits/creditSignal'
import { StarterRecipesApi, type StarterRun } from './starterRecipesApi'

const LOOK_EVERY_MS = 4000

/** Follows a run that is going on. Leaving the page doesn't stop the run: the server goes on with it. */
export function useRunUpdates(run: StarterRun, onRun: (run: StarterRun) => void) {
  const [looks, setLooks] = useState(0)
  const latestRef = useRef({ run, onRun })
  useEffect(() => { latestRef.current = { run, onRun } })

  useEffect(() => {
    if (!run.active) return undefined
    let current = true
    const timer = setTimeout(async () => {
      // Nobody is looking at a tab in the background; the next look is planned all the same.
      if (document.visibilityState !== 'hidden') {
        try {
          const latest = await StarterRecipesApi.run(run.id)
          if (current) {
            const { run: known, onRun: take } = latestRef.current
            // A recipe that moved on has cost credits, which the top bar shows.
            if (JSON.stringify(known.counts) !== JSON.stringify(latest.counts)) creditsChanged()
            take(latest)
          }
        } catch {
          // The server didn't answer this time.
        }
      }
      if (current) setLooks((count) => count + 1)
    }, LOOK_EVERY_MS)
    return () => {
      current = false
      clearTimeout(timer)
    }
  }, [run.id, run.active, looks])
}
