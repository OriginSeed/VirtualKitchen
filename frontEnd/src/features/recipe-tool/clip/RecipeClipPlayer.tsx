import { useCallback, useEffect, useId, useMemo, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { useWakeLock } from '../../../shared/hooks/useWakeLock'
import { SPEECH_SAMPLE_RATE } from '../walkthrough/narration/speechAudio'
import { CLIP_HEIGHT, CLIP_WIDTH, drawClipFrame, type ClipFrameOptions } from './clipRenderer'
import { clipFileName, clipVideoFormat, ClipRecordingInterrupted, recordClip } from './clipRecorder'
import { sceneIndexAt, type ClipSlide } from './clipTimeline'
import { loadClip, type LoadedClip } from './loadClip'
import { useClipPlayback } from './useClipPlayback'
import './RecipeClipPlayer.css'

type RecipeClipPlayerProps = {
  recipeId: number
  recipeName: string
  slides: ClipSlide[]
  onClose: () => void
}

type Saving =
  | { status: 'idle' }
  | { status: 'recording'; time: number }
  | { status: 'ready'; file: File; url: string }
  | { status: 'failed'; message: string }

const clock = (seconds: number) => `${Math.floor(seconds / 60)}:${String(Math.floor(seconds % 60)).padStart(2, '0')}`

const canShareFile = (file: File) => {
  try {
    return navigator.canShare?.({ files: [file] }) ?? false
  } catch {
    return false
  }
}

/**
 * The quick clip of a recipe: its step pictures and narration as one short, moving video, to watch here or save as a
 * file. Everything is loaded before it starts, so it plays without stopping.
 */
export default function RecipeClipPlayer({ recipeId, recipeName, slides, onClose }: RecipeClipPlayerProps) {
  const titleId = useId()
  const canvasRef = useRef<HTMLCanvasElement>(null)
  const [clip, setClip] = useState<LoadedClip | null>(null)
  const [loadProgress, setLoadProgress] = useState(0)
  const [loadFailed, setLoadFailed] = useState(false)
  const [saving, setSaving] = useState<Saving>({ status: 'idle' })
  const recording = useRef<AbortController | null>(null)
  const format = useMemo(() => clipVideoFormat(), [])

  useEffect(() => {
    const controller = new AbortController()
    loadClip(recipeId, recipeName, slides, controller.signal, (fraction) => {
      if (!controller.signal.aborted) setLoadProgress(fraction)
    }).then((loaded) => {
      if (!controller.signal.aborted) setClip(loaded)
    }).catch((error) => {
      if (controller.signal.aborted) return
      console.error('Unable to prepare the recipe clip:', error)
      setLoadFailed(true)
    })
    return () => controller.abort()
  }, [recipeId, recipeName, slides])

  const frame = useMemo<ClipFrameOptions | null>(() => (clip ? {
    timeline: clip.timeline,
    recipeName,
    pictures: clip.pictures,
    fontFamily: getComputedStyle(document.body).fontFamily || 'sans-serif',
    still: window.matchMedia('(prefers-reduced-motion: reduce)').matches,
  } : null), [clip, recipeName])

  const draw = useCallback((time: number) => {
    const context = canvasRef.current?.getContext('2d')
    if (context && frame) drawClipFrame(context, time, frame)
  }, [frame])
  const playback = useClipPlayback(clip, draw)
  const { playing, time, muted, toggle, pause, seek, setMuted } = playback
  const isRecording = saving.status === 'recording'
  useWakeLock(playing || isRecording)

  useEffect(() => () => recording.current?.abort(), [])
  const readyUrl = saving.status === 'ready' ? saving.url : null
  useEffect(() => () => {
    if (readyUrl) URL.revokeObjectURL(readyUrl)
  }, [readyUrl])

  const save = async () => {
    if (!clip || !frame || !format || isRecording) return
    pause()
    const controller = new AbortController()
    recording.current = controller
    setSaving({ status: 'recording', time: 0 })
    try {
      const track = new AudioBuffer({ length: clip.track.length, numberOfChannels: 1, sampleRate: SPEECH_SAMPLE_RATE })
      track.copyToChannel(clip.track, 0)
      let shown = 0
      const blob = await recordClip({
        format,
        duration: clip.timeline.duration,
        track,
        signal: controller.signal,
        draw: (context, at) => drawClipFrame(context, at, frame),
        onProgress: (at) => {
          draw(at) // what is being saved shows here too
          if (at - shown < 0.25) return
          shown = at
          setSaving({ status: 'recording', time: at })
        },
      })
      const file = new File([blob], clipFileName(recipeName, blob.type), { type: blob.type })
      setSaving({ status: 'ready', file, url: URL.createObjectURL(blob) })
    } catch (error) {
      if (controller.signal.aborted) return
      const interrupted = error instanceof ClipRecordingInterrupted
      if (!interrupted) console.error('Unable to save the recipe clip:', error)
      setSaving({
        status: 'failed',
        message: interrupted
          ? 'Saving stopped because you left this tab. Keep it open and try again.'
          : 'The video couldn’t be saved in this browser. Please try again.',
      })
    }
    seek(0)
  }

  const cancelSaving = () => {
    recording.current?.abort()
    setSaving({ status: 'idle' })
    seek(0)
  }

  const share = async (file: File) => {
    try {
      await navigator.share({ files: [file], title: recipeName })
    } catch (error) {
      if (error instanceof DOMException && error.name === 'AbortError') return // closed without sharing
      setSaving({ status: 'failed', message: 'The video couldn’t be shared from here. Save it and share the file instead.' })
    }
  }

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        onClose()
        return
      }
      if (isRecording || (event.target instanceof HTMLElement && ['BUTTON', 'INPUT', 'A'].includes(event.target.tagName))) return
      if (event.key === ' ') {
        event.preventDefault()
        toggle()
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [isRecording, onClose, toggle])

  const duration = clip?.timeline.duration ?? 0
  const scene = clip ? clip.timeline.scenes[sceneIndexAt(clip.timeline, time)] : null
  const described = scene?.kind === 'step'
    ? `Step ${scene.stepNumber ?? ''}: ${[scene.heading, ...scene.captions.map((caption) => caption.text)].filter(Boolean).join('. ')}`
    : recipeName

  return createPortal(
    <div className="recipe-clip-overlay" role="dialog" aria-modal="true" aria-labelledby={titleId}>
      <header className="recipe-clip-header">
        <h2 id={titleId}>🎬 Quick clip</h2>
        <button type="button" className="recipe-clip-button" onClick={onClose} aria-label="Close">✕</button>
      </header>

      <div className="recipe-clip-stage">
        <canvas
          ref={canvasRef}
          width={CLIP_WIDTH}
          height={CLIP_HEIGHT}
          role="img"
          aria-label={described}
          hidden={!clip}
          onClick={isRecording ? undefined : toggle}
        />
        {!clip && (
          <div className="recipe-clip-status" role="status">
            {loadFailed ? 'This clip couldn’t be prepared. Close it and try again.' : (
              <>
                Preparing your clip…
                <progress value={loadProgress} max={1} aria-label="Preparing the clip" />
              </>
            )}
          </div>
        )}
      </div>

      {clip && (
        <footer className="recipe-clip-controls">
          {isRecording ? (
            <div className="recipe-clip-row">
              <span className="recipe-clip-note" role="status">
                Saving… keep this tab open for about {clock(Math.max(0, duration - saving.time))}
              </span>
              <progress value={saving.time} max={duration} aria-label="Saving the video" />
              <button type="button" className="recipe-clip-button" onClick={cancelSaving}>Cancel</button>
            </div>
          ) : (
            <>
              <div className="recipe-clip-row">
                <button type="button" className="recipe-clip-button is-primary" onClick={toggle}>
                  {playing ? '⏸ Pause' : time >= duration ? '↺ Play again' : '▶ Play'}
                </button>
                <input
                  type="range"
                  min={0}
                  max={duration}
                  step={0.1}
                  value={time}
                  aria-label="Position in the clip"
                  aria-valuetext={`${clock(time)} of ${clock(duration)}`}
                  onChange={(event) => seek(Number(event.target.value))}
                />
                <span className="recipe-clip-time">{clock(time)} / {clock(duration)}</span>
              </div>
              <div className="recipe-clip-row">
                {clip.hasNarration ? (
                  <button type="button" className="recipe-clip-button" aria-pressed={muted} onClick={() => setMuted(!muted)}>
                    {muted ? '🔇 Sound off' : '🔊 Sound on'}
                  </button>
                ) : <span className="recipe-clip-note">No narration yet: this clip has captions only.</span>}
                {saving.status === 'ready' ? (
                  <>
                    <a className="recipe-clip-button is-primary" href={saving.url} download={saving.file.name}>⬇ Download video</a>
                    {canShareFile(saving.file) && (
                      <button type="button" className="recipe-clip-button" onClick={() => void share(saving.file)}>📤 Share</button>
                    )}
                  </>
                ) : format && (
                  <button type="button" className="recipe-clip-button" onClick={() => void save()}>💾 Save video</button>
                )}
              </div>
              {saving.status === 'ready' && <span className="recipe-clip-note" role="status">Your video is ready.</span>}
              {saving.status === 'failed' && <span className="recipe-clip-note is-error" role="alert">{saving.message}</span>}
            </>
          )}
        </footer>
      )}
    </div>,
    document.body,
  )
}
