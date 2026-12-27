/**
 * Cook mode's step timers, as plain data: start, pause, resume, reset and read what's left. Several can run at
 * once (the rice simmers while the onions fry). Pure — every function takes `now` — so it is unit-tested; the
 * React side (useCookTimers) only ticks a clock and reacts when one finishes.
 */

export type CookTimer = {
  stepId: string
  /** What the timer is for, e.g. "Step 4" — shown in the running-timers strip and the "time's up" notice. */
  label: string
  /** The "time's up" notice in Cook mode's language; without one it is written in English. */
  doneText?: string
  durationMs: number
  /** When it ends; null while paused. */
  endsAt: number | null
  /** Time left while paused (equals durationMs before the first start). */
  pausedRemainingMs: number
}

export type CookTimers = Record<string, CookTimer>

export const remainingMs = (timer: CookTimer, now: number): number =>
  timer.endsAt == null ? timer.pausedRemainingMs : Math.max(0, timer.endsAt - now)

export const isRunning = (timer: CookTimer, now: number) => timer.endsAt != null && timer.endsAt > now

export const isFinished = (timer: CookTimer, now: number) => timer.endsAt != null && timer.endsAt <= now

/** Starts a step's timer from its full duration (restarting it if it was already there). */
export const startTimer = (
  timers: CookTimers,
  { stepId, label, doneText, durationMs }: Pick<CookTimer, 'stepId' | 'label' | 'doneText' | 'durationMs'>,
  now: number,
): CookTimers => ({
  ...timers,
  [stepId]: { stepId, label, ...(doneText && { doneText }), durationMs, endsAt: now + durationMs, pausedRemainingMs: durationMs },
})

export const pauseTimer = (timers: CookTimers, stepId: string, now: number): CookTimers => {
  const timer = timers[stepId]
  if (!timer || !isRunning(timer, now)) return timers
  return { ...timers, [stepId]: { ...timer, endsAt: null, pausedRemainingMs: remainingMs(timer, now) } }
}

export const resumeTimer = (timers: CookTimers, stepId: string, now: number): CookTimers => {
  const timer = timers[stepId]
  if (!timer || timer.endsAt != null || timer.pausedRemainingMs <= 0) return timers
  return { ...timers, [stepId]: { ...timer, endsAt: now + timer.pausedRemainingMs } }
}

/** Removes a step's timer (dismissed after it rang, or reset). */
export const clearTimer = (timers: CookTimers, stepId: string): CookTimers => {
  if (!(stepId in timers)) return timers
  const next = { ...timers }
  delete next[stepId]
  return next
}

/** Timers that ran out since `since` (exclusive) and by `now` (inclusive) — the ones to ring for this tick. */
export const finishedBetween = (timers: CookTimers, since: number, now: number): CookTimer[] =>
  Object.values(timers).filter((timer) => timer.endsAt != null && timer.endsAt > since && timer.endsAt <= now)

/** "4:05", "1:02:30" — a countdown, rounded up so it never shows 0:00 while time is left. */
export const formatCountdown = (ms: number): string => {
  const total = Math.max(0, Math.ceil(ms / 1000))
  const hours = Math.floor(total / 3600)
  const minutes = Math.floor((total % 3600) / 60)
  const seconds = total % 60
  const pad = (value: number) => String(value).padStart(2, '0')
  return hours > 0 ? `${hours}:${pad(minutes)}:${pad(seconds)}` : `${minutes}:${pad(seconds)}`
}
