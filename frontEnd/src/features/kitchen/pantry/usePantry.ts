import { useCallback, useEffect, useRef } from 'react'
import { PantryApi, type InventoryItem, type NewPantryItem } from '../../../api'
import { errorMessage } from '../../../shared/errors'
import { useApiData } from '../../../shared/hooks/useApiData'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import type { UnitType } from '../../../types/kitchen'

/** How long to wait for the next tap on − / + before saving the amount. */
const SAVE_DELAY_MS = 600

/**
 * The user's pantry. A changed amount or a removed item shows at once and is saved behind it, one request at a time
 * so the last change wins; if saving fails, the pantry is loaded again so the screen never shows what isn't stored.
 */
export function usePantry(kitchenId: number) {
  const pantry = useApiData(`pantry-${kitchenId}`, () => PantryApi.list(kitchenId))
  const { mutate, reload } = pantry
  const { notifyError } = useNotifications()

  /** Amounts changed on screen and not sent yet, by row. */
  const waiting = useRef(new Map<number, { timer: number; send: () => void }>())
  const queue = useRef<Promise<void>>(Promise.resolve())
  const inFlight = useRef(0)

  const save = useCallback((request: () => Promise<InventoryItem[]>) => {
    inFlight.current += 1
    queue.current = queue.current.then(async () => {
      try {
        const stored = await request()
        // With another change on its way, this answer is already out of date.
        if (inFlight.current === 1 && waiting.current.size === 0) mutate(() => stored)
      } catch (error) {
        notifyError(`Your pantry was not saved. ${errorMessage(error, 'Please try again.')}`)
        reload()
      } finally {
        inFlight.current -= 1
      }
    })
  }, [mutate, notifyError, reload])

  const setAmount = useCallback((id: number, quantity: number, unit: UnitType) => {
    mutate((items) => items.map((item) => (item.id === id ? { ...item, quantity, unit } : item)))
    window.clearTimeout(waiting.current.get(id)?.timer)
    const send = () => {
      waiting.current.delete(id)
      save(() => PantryApi.setAmount(kitchenId, id, quantity, unit))
    }
    waiting.current.set(id, { timer: window.setTimeout(send, SAVE_DELAY_MS), send })
  }, [kitchenId, mutate, save])

  const remove = useCallback((id: number) => {
    window.clearTimeout(waiting.current.get(id)?.timer)
    waiting.current.delete(id)
    mutate((items) => items.filter((item) => item.id !== id))
    save(() => PantryApi.remove(kitchenId, id))
  }, [kitchenId, mutate, save])

  /** Sends the amounts still waiting now. */
  const flush = useCallback(() => {
    for (const change of [...waiting.current.values()]) {
      window.clearTimeout(change.timer)
      change.send()
    }
  }, [])

  /** Adds items and waits for them to be stored; throws when that fails. */
  const add = useCallback(async (items: NewPantryItem[]) => {
    flush()
    await queue.current
    const stored = await PantryApi.add(kitchenId, items)
    mutate(() => stored)
  }, [flush, kitchenId, mutate])

  // Leaving the page saves what is still waiting.
  useEffect(() => {
    window.addEventListener('pagehide', flush)
    return () => {
      window.removeEventListener('pagehide', flush)
      flush()
    }
  }, [flush])

  return { ...pantry, setAmount, remove, add }
}
