import { sceneIndexAt, type ClipScene, type ClipTimeline } from './clipTimeline'

/** Portrait, the shape phones and stories show full screen. */
export const CLIP_WIDTH = 720
export const CLIP_HEIGHT = 1280

const FADE_SECONDS = 0.35
const ZOOM = 0.09
const CARD = { x: 40, y: 190, size: 640, radius: 36 }
const TEXT_WIDTH = CLIP_WIDTH - 96

/** One step picture, ready to draw: itself, and a small blurred copy that fills the screen behind it. */
export type ClipPicture = { image: ImageBitmap; backdrop: HTMLCanvasElement }

type Rect = { x: number; y: number; width: number; height: number }

/** Draws `source` over `target` without distortion, cropping what doesn't fit; `zoom` moves in on its middle. */
const drawCover = (
  context: CanvasRenderingContext2D, source: ImageBitmap | HTMLCanvasElement, target: Rect, zoom = 1,
) => {
  const scale = Math.max(target.width / source.width, target.height / source.height) * zoom
  const width = target.width / scale
  const height = target.height / scale
  context.drawImage(source, (source.width - width) / 2, (source.height - height) / 2, width, height,
    target.x, target.y, target.width, target.height)
}

export function createClipPicture(image: ImageBitmap): ClipPicture {
  // Shrunk to a few pixels and smoothly enlarged twice: a blur every browser can do (canvas filters aren't everywhere).
  const small = document.createElement('canvas')
  small.width = 18
  small.height = 32
  const backdrop = document.createElement('canvas')
  backdrop.width = 180
  backdrop.height = 320
  for (const [canvas, source] of [[small, image], [backdrop, small]] as const) {
    const context = canvas.getContext('2d')
    if (!context) continue
    context.imageSmoothingQuality = 'high'
    drawCover(context, source, { x: 0, y: 0, width: canvas.width, height: canvas.height })
  }
  return { image, backdrop }
}

const wrap = (context: CanvasRenderingContext2D, text: string, maxLines: number): string[] => {
  const lines: string[] = []
  let line = ''
  for (const word of text.split(' ')) {
    const next = line ? `${line} ${word}` : word
    if (line && context.measureText(next).width > TEXT_WIDTH) {
      lines.push(line)
      line = word
    } else {
      line = next
    }
  }
  if (line) lines.push(line)
  if (lines.length <= maxLines) return lines
  return [...lines.slice(0, maxLines - 1), `${lines[maxLines - 1].replace(/[.,;:]$/, '')}…`]
}

type TextStyle = { size: number; weight: number; color: string; maxLines: number }

const drawText = (context: CanvasRenderingContext2D, font: string, text: string, y: number, style: TextStyle): number => {
  if (!text) return y
  context.font = `${style.weight} ${style.size}px ${font}`
  context.fillStyle = style.color
  const lineHeight = style.size * 1.25
  const lines = wrap(context, text, style.maxLines)
  lines.forEach((line, index) => context.fillText(line, CLIP_WIDTH / 2, y + index * lineHeight))
  return y + lines.length * lineHeight
}

const ease = (value: number) => {
  const t = Math.min(1, Math.max(0, value))
  return t * t * (3 - 2 * t)
}

export type ClipFrameOptions = {
  timeline: ClipTimeline
  recipeName: string
  pictures: ReadonlyMap<string, ClipPicture>
  fontFamily: string
  /** Reduced motion: pictures stay still and only fade. */
  still?: boolean
}

/** The picture (or, without one, a plain card) with its blurred backdrop. */
const drawPicture = (context: CanvasRenderingContext2D, scene: ClipScene, time: number, options: ClipFrameOptions) => {
  const picture = scene.imageUrl ? options.pictures.get(scene.imageUrl) : undefined
  if (picture) {
    drawCover(context, picture.backdrop, { x: 0, y: 0, width: CLIP_WIDTH, height: CLIP_HEIGHT })
    context.fillStyle = 'rgba(12, 14, 24, 0.62)'
  } else {
    const gradient = context.createLinearGradient(0, 0, CLIP_WIDTH, CLIP_HEIGHT)
    gradient.addColorStop(0, '#312e81')
    gradient.addColorStop(1, '#111827')
    context.fillStyle = gradient
  }
  context.fillRect(0, 0, CLIP_WIDTH, CLIP_HEIGHT)

  context.save()
  context.beginPath()
  context.roundRect(CARD.x, CARD.y, CARD.size, CARD.size, CARD.radius)
  context.clip()
  if (picture) {
    const progress = (time - scene.imageStart) / (scene.imageEnd - scene.imageStart)
    const zoom = options.still ? 1 : 1 + ZOOM * Math.min(1, Math.max(0, progress))
    drawCover(context, picture.image, { x: CARD.x, y: CARD.y, width: CARD.size, height: CARD.size }, zoom)
  } else {
    context.fillStyle = 'rgba(255, 255, 255, 0.08)'
    context.fillRect(CARD.x, CARD.y, CARD.size, CARD.size)
    context.font = `160px ${options.fontFamily}`
    context.fillStyle = '#ffffff'
    context.fillText('🍳', CLIP_WIDTH / 2, CARD.y + CARD.size / 2 + 55)
  }
  context.restore()
}

const drawWords = (context: CanvasRenderingContext2D, scene: ClipScene, time: number, options: ClipFrameOptions) => {
  const font = options.fontFamily
  const below = CARD.y + CARD.size + 80
  if (scene.kind !== 'step') {
    const { stepCount } = options.timeline
    const y = drawText(context, font, scene.heading, below + 10, { size: 54, weight: 800, color: '#ffffff', maxLines: 3 })
    const note = scene.kind === 'end' ? 'Enjoy your meal! 😋' : `${stepCount} ${stepCount === 1 ? 'step' : 'steps'}`
    drawText(context, font, note, y + 16, { size: 34, weight: 600, color: '#c7d2fe', maxLines: 1 })
    return
  }
  let y = below
  if (scene.stepNumber != null) {
    y = drawText(context, font, `STEP ${scene.stepNumber}`, y, { size: 26, weight: 800, color: '#a5b4fc', maxLines: 1 }) + 10
  }
  y = drawText(context, font, scene.heading, y + 6, { size: 42, weight: 800, color: '#ffffff', maxLines: 2 })
  const caption = scene.captions.find((item) => time < item.end) ?? scene.captions[scene.captions.length - 1]
  if (caption) drawText(context, font, caption.text, y + 24, { size: 36, weight: 500, color: '#e5e7eb', maxLines: 4 })
}

const drawProgress = (context: CanvasRenderingContext2D, time: number, { timeline, recipeName, fontFamily }: ClipFrameOptions) => {
  const { scenes } = timeline
  const gap = 5
  const width = (CLIP_WIDTH - 80 - gap * (scenes.length - 1)) / scenes.length
  scenes.forEach((scene, index) => {
    const x = 40 + index * (width + gap)
    const done = Math.min(1, Math.max(0, (time - scene.start) / (scene.end - scene.start)))
    context.fillStyle = 'rgba(255, 255, 255, 0.3)'
    context.fillRect(x, 56, width, 6)
    context.fillStyle = '#ffffff'
    context.fillRect(x, 56, width * done, 6)
  })
  drawText(context, fontFamily, recipeName, 124, { size: 28, weight: 700, color: '#ffffff', maxLines: 1 })
}

/** Draws the clip exactly as it looks at `time`. The player and the saved video both use this, so they match. */
export function drawClipFrame(context: CanvasRenderingContext2D, time: number, options: ClipFrameOptions) {
  const { scenes } = options.timeline
  const index = sceneIndexAt(options.timeline, time)
  const scene = scenes[index]
  const previous = scenes[index - 1]
  const fade = previous ? ease((time - scene.start) / FADE_SECONDS) : 1

  context.save()
  context.textAlign = 'center'
  context.imageSmoothingQuality = 'high'
  // Fading from a picture to the same picture would only make it blink.
  const samePicture = previous != null && scene.imageUrl != null && previous.imageUrl === scene.imageUrl
  if (previous && fade < 1 && !samePicture) {
    drawPicture(context, previous, previous.imageEnd, options)
    context.globalAlpha = fade
  }
  drawPicture(context, scene, time, options)
  context.globalAlpha = fade
  drawWords(context, scene, time, options)
  context.globalAlpha = 1
  if (scene.kind === 'step') drawProgress(context, time, options)
  context.restore()
}
