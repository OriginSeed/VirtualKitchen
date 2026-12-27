import {
  clearTimer, finishedBetween, isFinished, isRunning, pauseTimer, resumeTimer, startTimer, type CookTimer, type CookTimers,
} from '../../../../../packages/core/src/recipe/walkthrough/cookTimers.ts'

/**
 * The step timers of this tab. They live outside Cook mode, so one that was started keeps running, and rings, after
 * Cook mode is closed or the page reloads (a phone does that by itself when it runs short of memory).
 */

const STORAGE_KEY = 'recipeTool.cookTimers.v1'
/** A timer that rang this long ago is not shown again. */
const FORGET_AFTER_MS = 60 * 60 * 1000

export type CookTimerState = { timers: CookTimers; now: number }
type StorageLike = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

type Options = {
  storage: StorageLike | null
  now?: () => number
  /** Runs `tick` once a second until the returned function is called. */
  everySecond?: (tick: () => void) => () => void
}

export class CookTimerStore {
  private state: CookTimerState
  /** Up to when timers that ran out were rung. */
  private rungUntil: number
  private stopTicking: (() => void) | null = null
  private readonly listeners = new Set<() => void>()
  private readonly finishListeners = new Set<(timer: CookTimer) => void>()
  private readonly storage: StorageLike | null
  private readonly now: () => number
  private readonly everySecond: (tick: () => void) => () => void

  constructor({ storage, now = Date.now, everySecond }: Options) {
    this.storage = storage
    this.now = now
    this.everySecond = everySecond ?? ((tick) => {
      const id = setInterval(tick, 1000)
      return () => clearInterval(id)
    })
    const saved = this.read()
    this.rungUntil = saved?.rungUntil ?? now()
    this.state = { timers: this.recent(saved?.timers ?? {}), now: now() }
  }

  getState = () => this.state

  subscribe = (listener: () => void) => {
    this.listeners.add(listener)
    return () => { this.listeners.delete(listener) }
  }

  /** Calls `listener` for each timer that runs out, and at once for those that did while nobody was listening. */
  onFinish(listener: (timer: CookTimer) => void): () => void {
    this.finishListeners.add(listener)
    this.tick()
    return () => { this.finishListeners.delete(listener) }
  }

  start = (timer: Pick<CookTimer, 'stepId' | 'label' | 'doneText' | 'durationMs'>) =>
    this.change((timers, now) => startTimer(this.recent(timers), timer, now))
  pause = (stepId: string) => this.change((timers, now) => pauseTimer(timers, stepId, now))
  resume = (stepId: string) => this.change((timers, now) => resumeTimer(timers, stepId, now))
  clear = (stepId: string) => this.change((timers) => clearTimer(timers, stepId))

  hasRunning = () => Object.values(this.state.timers).some((timer) => isRunning(timer, this.now()))

  private change(update: (timers: CookTimers, now: number) => CookTimers) {
    const now = this.now()
    this.state = { timers: update(this.state.timers, now), now }
    this.save()
    this.tick()
  }

  private tick = () => {
    const now = this.now()
    this.state = { ...this.state, now }
    if (this.finishListeners.size > 0) {
      const finished = finishedBetween(this.state.timers, this.rungUntil, now)
      this.rungUntil = now
      if (finished.length > 0) {
        this.save()
        finished.forEach((timer) => this.finishListeners.forEach((listener) => listener(timer)))
      }
    }
    if (this.hasRunning()) this.stopTicking ??= this.everySecond(this.tick)
    else {
      this.stopTicking?.()
      this.stopTicking = null
    }
    this.listeners.forEach((listener) => listener())
  }

  private recent(timers: CookTimers): CookTimers {
    const now = this.now()
    return Object.fromEntries(Object.entries(timers)
      .filter(([, timer]) => !isFinished(timer, now) || now - (timer.endsAt ?? now) < FORGET_AFTER_MS))
  }

  private read(): { timers: CookTimers; rungUntil: number } | null {
    try {
      const saved = JSON.parse(this.storage?.getItem(STORAGE_KEY) ?? 'null') as { timers?: CookTimers; rungUntil?: number } | null
      return saved?.timers && typeof saved.timers === 'object' && typeof saved.rungUntil === 'number'
        ? { timers: saved.timers, rungUntil: saved.rungUntil }
        : null
    } catch {
      return null
    }
  }

  private save() {
    try {
      if (Object.keys(this.state.timers).length === 0) this.storage?.removeItem(STORAGE_KEY)
      else this.storage?.setItem(STORAGE_KEY, JSON.stringify({ timers: this.state.timers, rungUntil: this.rungUntil }))
    } catch {
      // Storage is blocked or full: the timers still run while the page is open.
    }
  }
}
