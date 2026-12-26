import { useCallback, useEffect, useRef } from 'react'
import { httpStatusOf, PantryApi, type InventoryItem, type NewPantryItem } from '../../../api'
import { errorMessage } from '../../../shared/errors'
import { useApiData } from '../../../shared/hooks/useApiData'
import { useOnReturn } from '../../../shared/hooks/useOnReturn'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import type { UnitType } from '../../../types/kitchen'

/** How long to wait for the next tap on − / + before saving the amount. */
const SAVE_DELAY_MS = 600

/**
 * The user's pantry. A changed amount or a removed item shows at once and is saved behind it, one request at a time
 * so the last change wins; if saving fails, the pantry goes back to what is stored, so the screen never shows what isn't.
 */
export function usePantry(kitchenId: number) {
  /** The pantry as the server last gave it. */
  const stored = useRef<InventoryItem[] | null>(null)
  const pantry = useApiData(`pantry-${kitchenId}`, async () => {
    const items = await PantryApi.list(kitchenId)
    stored.current = items
    return items
  })
  const { mutate, reload } = pantry
  const { notifyError } = useNotifications()

  /** Amounts changed on screen and not sent yet, by row. */
  const waiting = useRef(new Map<number, { timer: number; send: () => void; sendLeaving: () => void }>())
  const queue = useRef<Promise<void>>(Promise.resolve())
  const inFlight = useRef(0)

  const save = useCallback((request: () => Promise<InventoryItem[]>) => {
    inFlight.current += 1
    queue.current = queue.current.then(async () => {
      /** With another change on its way, this answer is already out of date. */
      const isLast = () => inFlight.current === 1 && waiting.current.size === 0
      try {
        const items = await request()
        stored.current = items
        if (isLast()) mutate(() => items)
      } catch (error) {
        notifyError(`Your pantry was not saved. ${errorMessage(error, 'Please try again.')}`)
        // What is stored as far as known, at once; then what really is, when the server answers again.
        if (isLast()) mutate((shown) => stored.current ?? shown)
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
    // Not after what is still being saved: a page that closes has no later.
    const sendLeaving = () => {
      waiting.current.delete(id)
      PantryApi.setAmount(kitchenId, id, quantity, unit, true).catch(() => { /* nobody is left to tell */ })
    }
    waiting.current.set(id, { timer: window.setTimeout(send, SAVE_DELAY_MS), send, sendLeaving })
  }, [kitchenId, mutate, save])

  const remove = useCallback((id: number) => {
    window.clearTimeout(waiting.current.get(id)?.timer)
    waiting.current.delete(id)
    mutate((items) => items.filter((item) => item.id !== id))
    save(() => PantryApi.remove(kitchenId, id).catch((error) => {
      // Removed on another device already.
      if (httpStatusOf(error) === 404) return PantryApi.list(kitchenId)
      throw error
    }))
  }, [kitchenId, mutate, save])

  /** Sends the amounts still waiting now. */
  const flush = useCallback((leaving = false) => {
    for (const change of [...waiting.current.values()]) {
      window.clearTimeout(change.timer)
      if (leaving) change.sendLeaving()
      else change.send()
    }
  }, [])

  /** Adds items and waits for them to be stored; throws when that fails. Trying again takes the same `requestId`. */
  const add = useCallback(async (items: NewPantryItem[], requestId: string) => {
    flush()
    await queue.current
    try {
      const next = await PantryApi.add(kitchenId, items, requestId)
      stored.current = next
      mutate(() => next)
    } catch (error) {
      // They may have been stored although no answer arrived.
      reload()
      throw error
    }
  }, [flush, kitchenId, mutate, reload])

  // Leaving the page saves what is still waiting.
  useEffect(() => {
    const onPageHide = () => flush(true)
    window.addEventListener('pagehide', onPageHide)
    return () => {
      window.removeEventListener('pagehide', onPageHide)
      flush()
    }
  }, [flush])

  // + and − count from the amount on screen, so it has to be the one that is stored.
  useOnReturn(() => {
    if (inFlight.current === 0 && waiting.current.size === 0) reload()
  })

  return { ...pantry, setAmount, remove, add }
}
