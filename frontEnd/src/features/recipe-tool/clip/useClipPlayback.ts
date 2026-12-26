import { useCallback, useEffect, useRef, useState } from 'react'
import { SPEECH_SAMPLE_RATE } from '../walkthrough/narration/speechAudio'
import type { LoadedClip } from './loadClip'

export type ClipPlayback = {
  playing: boolean
  /** Seconds into the clip, updated a few times a second (the picture itself is drawn on every frame). */
  time: number
  muted: boolean
  toggle: () => void
  pause: () => void
  seek: (time: number) => void
  setMuted: (muted: boolean) => void
}

/** How long to wait for the browser to allow sound before leaving the clip paused on its first frame. */
const AUTOPLAY_WAIT_MS = 400

/**
 * Plays a loaded clip. The narration track is one piece of audio, and its clock decides which frame is drawn, so sound
 * and picture can't drift apart. `draw` is called with the time to show.
 */
export function useClipPlayback(clip: LoadedClip | null, draw: (time: number) => void): ClipPlayback {
  const [playing, setPlaying] = useState(false)
  const [time, setTime] = useState(0)
  const [muted, setMutedState] = useState(false)
  const engine = useRef<{
    context: AudioContext; gain: GainNode; buffer: AudioBuffer; source: AudioBufferSourceNode | null
    offset: number; startedAt: number; frame: number
  } | null>(null)
  const drawRef = useRef(draw)
  useEffect(() => {
    drawRef.current = draw
  }, [draw])
  const duration = clip?.timeline.duration ?? 0

  const position = useCallback(() => {
    const current = engine.current
    if (!current) return 0
    return Math.min(duration, current.source ? current.context.currentTime - current.startedAt : current.offset)
  }, [duration])

  /** Stops the sound and the frames, remembering where it was. */
  const halt = useCallback(() => {
    const current = engine.current
    if (!current) return
    current.offset = position()
    current.source?.stop()
    current.source?.disconnect()
    current.source = null
    cancelAnimationFrame(current.frame)
  }, [position])

  const pause = useCallback(() => {
    halt()
    setTime(engine.current?.offset ?? 0)
    setPlaying(false)
  }, [halt])

  const start = useCallback((from: number) => {
    const current = engine.current
    if (!current) return
    halt()
    void current.context.resume()
    const source = current.context.createBufferSource()
    source.buffer = current.buffer
    source.connect(current.gain)
    source.start(0, from)
    current.source = source
    current.startedAt = current.context.currentTime - from
    setPlaying(true)
    let shown = -1
    const tick = () => {
      const now = position()
      drawRef.current(now)
      if (Math.abs(now - shown) >= 0.2) {
        shown = now
        setTime(now)
      }
      if (now >= duration) pause()
      else current.frame = requestAnimationFrame(tick)
    }
    tick()
  }, [duration, halt, pause, position])

  useEffect(() => {
    if (!clip) return undefined
    const context = new AudioContext()
    const gain = context.createGain()
    gain.connect(context.destination)
    const buffer = context.createBuffer(1, clip.track.length, SPEECH_SAMPLE_RATE)
    buffer.copyToChannel(clip.track, 0)
    const current = { context, gain, buffer, source: null, offset: 0, startedAt: 0, frame: 0 }
    engine.current = current
    drawRef.current(0)
    let cancelled = false
    // Opened with a tap, so sound is normally allowed; where it isn't, the clip waits for Play.
    void Promise.race([context.resume(), new Promise((resolve) => window.setTimeout(resolve, AUTOPLAY_WAIT_MS))])
      .catch(() => undefined)
      .then(() => {
        if (!cancelled && context.state === 'running') start(0)
      })
    return () => {
      cancelled = true
      halt()
      engine.current = null
      void context.close()
    }
  }, [clip, start, halt])

  // Frames stop in a hidden tab while sound would carry on.
  useEffect(() => {
    const onVisibility = () => {
      if (document.hidden && engine.current?.source) pause()
    }
    document.addEventListener('visibilitychange', onVisibility)
    return () => document.removeEventListener('visibilitychange', onVisibility)
  }, [pause])

  const seek = useCallback((next: number) => {
    const current = engine.current
    if (!current) return
    const target = Math.min(duration, Math.max(0, next))
    if (current.source && target < duration) {
      start(target)
      return
    }
    halt()
    current.offset = target
    drawRef.current(target)
    setTime(target)
    setPlaying(false)
  }, [duration, halt, start])

  const toggle = useCallback(() => {
    if (engine.current?.source) pause()
    else start(position() >= duration ? 0 : position())
  }, [duration, pause, position, start])

  const setMuted = useCallback((next: boolean) => {
    if (engine.current) engine.current.gain.gain.value = next ? 0 : 1
    setMutedState(next)
  }, [])

  return { playing, time, muted, toggle, pause, seek, setMuted }
}
