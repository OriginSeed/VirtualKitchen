import { formatCountdown, isFinished, remainingMs, type CookTimers } from './cookTimers'
import type { SlideshowStep } from './RecipeVisualizationSlideshow'
import { englishCookWords, type CookWords } from '@vk/core/recipe/cooklanguage/cookWords'
import './CookTimerPanel.css'

type CookTimerPanelProps = {
  step: SlideshowStep | undefined
  steps: SlideshowStep[]
  timers: CookTimers
  now: number
  onStart: (timer: { stepId: string; label: string; doneText?: string; durationMs: number }) => void
  onPause: (stepId: string) => void
  onResume: (stepId: string) => void
  onClear: (stepId: string) => void
  onGoTo: (index: number) => void
  words?: CookWords
}

/** "Step 4" for a slide's timer label (its number, else its own label). */
const timerLabel = (step: SlideshowStep, words: CookWords) => (step.stepNumber != null ? words.step(step.stepNumber) : step.label ?? words.step('').trim())

/**
 * Cook mode: the current step's timer (when the step states a duration) and, under it, every other timer that is
 * still running or has rung — tap one to jump back to its step.
 */
export default function CookTimerPanel({ step, steps, timers, now, onStart, onPause, onResume, onClear, onGoTo, words = englishCookWords }: CookTimerPanelProps) {
  const current = step ? timers[step.id] : undefined
  const others = Object.values(timers).filter((timer) => timer.stepId !== step?.id)
  if (!step?.timerSeconds && !current && others.length === 0) return null

  return (
    <div className="cook-timers">
      {step?.timerSeconds && !current && (
        <button
          type="button"
          className="cook-timer-start"
          onClick={() => {
            const label = timerLabel(step, words)
            onStart({
              stepId: step.id,
              label,
              doneText: words === englishCookWords ? undefined : words.timer.timeUpFor(label),
              durationMs: step.timerSeconds! * 1000,
            })
          }}
        >
          <span aria-hidden="true">⏱</span> {words.timer.start(formatCountdown(step.timerSeconds * 1000))}
        </button>
      )}

      {current && (
        <div className={`cook-timer-current${isFinished(current, now) ? ' is-done' : ''}`} role="timer" aria-live="off">
          <span className="cook-timer-clock">
            {isFinished(current, now) ? `⏰ ${words.timer.timeUp}` : formatCountdown(remainingMs(current, now))}
          </span>
          <span className="cook-timer-actions">
            {isFinished(current, now) ? null : current.endsAt == null ? (
              <button type="button" className="cook-timer-btn" onClick={() => onResume(current.stepId)}>▶ {words.timer.resume}</button>
            ) : (
              <button type="button" className="cook-timer-btn" onClick={() => onPause(current.stepId)}>⏸ {words.pause}</button>
            )}
            <button type="button" className="cook-timer-btn" onClick={() => onClear(current.stepId)}>
              {isFinished(current, now) ? words.timer.dismiss : `↺ ${words.timer.reset}`}
            </button>
          </span>
        </div>
      )}

      {others.length > 0 && (
        <div className="cook-timer-others" aria-label={words.timer.others}>
          {others.map((timer) => {
            const done = isFinished(timer, now)
            const index = steps.findIndex((candidate) => candidate.id === timer.stepId)
            return (
              <button
                key={timer.stepId}
                type="button"
                className={`cook-timer-chip${done ? ' is-done' : ''}`}
                onClick={() => { if (index >= 0) onGoTo(index); else if (done) onClear(timer.stepId) }}
              >
                {done ? '⏰' : timer.endsAt == null ? '⏸' : '⏱'} {timer.label} · {done ? words.timer.done : formatCountdown(remainingMs(timer, now))}
              </button>
            )
          })}
        </div>
      )}
    </div>
  )
}
