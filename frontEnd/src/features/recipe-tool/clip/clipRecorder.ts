import { CLIP_HEIGHT, CLIP_WIDTH } from './clipRenderer'

const FRAMES_PER_SECOND = 30
/** Slowly moving pictures need little: a clip of a minute and a half stays under the 16 MB many chat apps allow. */
const VIDEO_BITS_PER_SECOND = 1_200_000
const AUDIO_BITS_PER_SECOND = 96_000
/** MP4 first: it is what phones and chat apps play. WebM where the browser can't write MP4. */
const FORMATS = [
  'video/mp4;codecs=avc1.42E01F,mp4a.40.2',
  'video/mp4',
  'video/webm;codecs=vp9,opus',
  'video/webm;codecs=vp8,opus',
  'video/webm',
]

/** The video format this browser can record, or null when it can't record one at all. */
export function clipVideoFormat(): string | null {
  if (typeof MediaRecorder === 'undefined' || !('captureStream' in HTMLCanvasElement.prototype)) return null
  return FORMATS.find((format) => MediaRecorder.isTypeSupported(format)) ?? null
}

/** "Potato Fry!" → "potato-fry.mp4"; names without Latin letters fall back to "recipe-clip". */
export const clipFileName = (recipeName: string, mimeType: string) => {
  const slug = recipeName.toLowerCase().normalize('NFKD').replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 60)
  return `${slug || 'recipe-clip'}.${mimeType.includes('mp4') ? 'mp4' : 'webm'}`
}

export class ClipRecordingInterrupted extends Error {}

type RecordClipOptions = {
  format: string
  duration: number
  track: AudioBuffer
  draw: (context: CanvasRenderingContext2D, time: number) => void
  onProgress: (time: number) => void
  signal: AbortSignal
}

/**
 * Plays the clip once, unheard, into a video file, so it takes as long as the clip itself. Browsers stop drawing a
 * hidden tab, which would freeze the picture under running sound: the recording is given up instead
 * ({@link ClipRecordingInterrupted}).
 */
export async function recordClip({ format, duration, track, draw, onProgress, signal }: RecordClipOptions): Promise<Blob> {
  const canvas = document.createElement('canvas')
  canvas.width = CLIP_WIDTH
  canvas.height = CLIP_HEIGHT
  const context = canvas.getContext('2d')
  if (!context) throw new Error('This browser cannot draw the video')
  draw(context, 0)

  const audio = new AudioContext()
  let frame = 0
  let stopWatching = () => {}
  let recorder: MediaRecorder | null = null
  const stream = canvas.captureStream(FRAMES_PER_SECOND)
  try {
    await audio.resume()
    const sound = audio.createMediaStreamDestination()
    const source = audio.createBufferSource()
    source.buffer = track
    source.connect(sound)
    for (const audioTrack of sound.stream.getAudioTracks()) stream.addTrack(audioTrack)

    const active = new MediaRecorder(stream, { mimeType: format, videoBitsPerSecond: VIDEO_BITS_PER_SECOND, audioBitsPerSecond: AUDIO_BITS_PER_SECOND })
    recorder = active
    const chunks: Blob[] = []
    active.ondataavailable = (event) => {
      if (event.data.size > 0) chunks.push(event.data)
    }

    await new Promise<void>((resolve, reject) => {
      const onHidden = () => {
        if (document.hidden) reject(new ClipRecordingInterrupted())
      }
      const onAbort = () => reject(signal.reason)
      document.addEventListener('visibilitychange', onHidden)
      signal.addEventListener('abort', onAbort)
      stopWatching = () => {
        document.removeEventListener('visibilitychange', onHidden)
        signal.removeEventListener('abort', onAbort)
      }
      if (signal.aborted) return onAbort()
      onHidden()
      active.onerror = () => reject(new Error('The browser stopped recording'))
      active.onstop = () => resolve()
      active.start(1000)
      const startedAt = audio.currentTime
      source.start()
      const tick = () => {
        const time = audio.currentTime - startedAt
        draw(context, Math.min(time, duration))
        onProgress(Math.min(time, duration))
        if (time >= duration) active.stop()
        else frame = requestAnimationFrame(tick)
      }
      frame = requestAnimationFrame(tick)
    })
    return new Blob(chunks, { type: format.split(';')[0] })
  } finally {
    stopWatching()
    cancelAnimationFrame(frame)
    if (recorder && recorder.state !== 'inactive') recorder.stop()
    for (const mediaTrack of stream.getTracks()) mediaTrack.stop()
    void audio.close()
  }
}
