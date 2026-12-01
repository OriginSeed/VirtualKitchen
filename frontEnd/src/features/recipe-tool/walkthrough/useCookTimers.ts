import { useCallback, useEffect, useRef, useState } from 'react'
import {
  clearTimer, finishedBetween, isRunning, pauseTimer, resumeTimer, startTimer, type CookTimer, type CookTimers,
} from './cookTimers'

/** A short two-tone beep through Web Audio (no sound file to load). Silently skipped where audio isn't allowed. */
const beep = () => {
  try {
    const AudioContextClass = window.AudioContext
      ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext
    if (!AudioContextClass) return
    const context = new AudioContextClass()
    const tones = [880, 660, 880]
    tones.forEach((frequency, index) => {
      const oscillator = context.createOscillator()
      const gain = context.createGain()
      oscillator.frequency.value = frequency
      oscillator.connect(gain)
      gain.connect(context.destination)
      const start = context.currentTime + index * 0.3
      gain.gain.setValueAtTime(0.25, start)
      gain.gain.exponentialRampToValueAtTime(0.001, start + 0.25)
      oscillator.start(start)
      oscillator.stop(start + 0.26)
    })
    window.setTimeout(() => void context.close().catch(() => undefined), 1200)
  } catch {
    // No audio: the on-screen notice and vibration still tell the cook.
  }
}

/**
 * Cook mode's running step timers: ticks once a second while any runs, and calls `onFinish` (after a beep and a
 * vibration) for each one as it runs out. Timers live as long as cook mode is open.
 */
export function useCookTimers(onFinish: (timer: CookTimer) => void) {
  const [timers, setTimers] = useState<CookTimers>({})
  const [now, setNow] = useState(() => Date.now())
  const lastTick = useRef(now)
  const onFinishRef = useRef(onFinish)
  useEffect(() => {
    onFinishRef.current = onFinish
  })

  const anyRunning = Object.values(timers).some((timer) => isRunning(timer, now))
  useEffect(() => {
    if (!anyRunning) return
    const id = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(id)
  }, [anyRunning])

  useEffect(() => {
    const finished = finishedBetween(timers, lastTick.current, now)
    lastTick.current = now
    if (finished.length === 0) return
    beep()
    navigator.vibrate?.([300, 150, 300])
    finished.forEach((timer) => onFinishRef.current(timer))
  }, [timers, now])

  const start = useCallback((timer: { stepId: string; label: string; durationMs: number }) => {
    const at = Date.now()
    setNow(at)
    setTimers((current) => startTimer(current, timer, at))
  }, [])
  const pause = useCallback((stepId: string) => {
    const at = Date.now()
    setNow(at)
    setTimers((current) => pauseTimer(current, stepId, at))
  }, [])
  const resume = useCallback((stepId: string) => {
    const at = Date.now()
    setNow(at)
    setTimers((current) => resumeTimer(current, stepId, at))
  }, [])
  const clear = useCallback((stepId: string) => setTimers((current) => clearTimer(current, stepId)), [])

  return { timers, now, start, pause, resume, clear }
}
