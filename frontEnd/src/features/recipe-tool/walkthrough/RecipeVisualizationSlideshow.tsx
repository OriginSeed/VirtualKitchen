import {
  useEffect, useId, useMemo, useRef, useState,
  type KeyboardEvent as ReactKeyboardEvent, type PointerEvent as ReactPointerEvent,
} from 'react'
import { ImageZoomButton } from '../../../shared/components/image-viewer/ZoomableImage'
import { useImageLightbox } from '../../../shared/components/image-viewer/useImageLightbox'
import NarrationControls from './narration/NarrationControls'
import type { NarrationPhase } from './narration/narrationPlayer'
import { useNarrationPlayer } from './narration/useNarrationPlayer'
import AnimatedInstruction, { type InstructionRevealMode, type ProgressSource } from './AnimatedInstruction'
import CookTimerPanel from './CookTimerPanel'
import { useCookTimers } from './useCookTimers'
import { useWakeLock } from '../../../shared/hooks/useWakeLock'
import { englishCookWords, type CookLanguageCode, type CookWords } from '@vk/core/recipe/cooklanguage/cookWords'
import { nextStageView, stageKeyFor, type StageView } from './slideshowStage'
import './RecipeVisualizationSlideshow.css'
import '../styles/modals.css'

export type SlideshowStep = {
  id: string
  title: string
  /** The step's own instruction sentence (its action description), shown as the slide's main text. */
  instruction?: string
  /** The instruction with its amounts marked. While the main text is the voice's own words, which leave the amounts
   *  out, it is shown under the title. */
  instructionParts?: { text: string; kind?: 'amount' | 'product' }[]
  /** Shows `instructionParts` also while the main text is not the voice's (a translated step's list of amounts). */
  alwaysShowParts?: boolean
  /** Supporting details (targets, timing, expected result) shown under the title. */
  description?: string
  imageUrl?: string
  stepNumber?: number
  /** The caption's eyebrow, e.g. "Marinate chicken · Step 2 of 18" — defaults to "Step N of M". */
  label?: string
  /** A check's answers: each jumps to the step (or check) with `targetId`. */
  choices?: { key: string; label: string; detail: string; targetId: string }[]
  /** Never narrated (e.g. a check) — only used for a recipe-wide walkthrough. */
  silent?: boolean
  /** The step's stated duration, in seconds: cook mode offers a timer for it. */
  timerSeconds?: number
}

/** How the instruction follows the current step's narration phase (see AnimatedInstruction). */
const revealModeFor = (phase: NarrationPhase): InstructionRevealMode => {
  switch (phase) {
    case 'playing':
    case 'paused':
      return 'audio'
    case 'loading':
      // The narration is about to start; the text then follows it from the first word.
      return 'hidden'
    case 'ended':
    case 'generating':
    case 'blocked':
      // Nothing to follow (yet): keep the whole step readable.
      return 'full'
    default:
      // idle / unavailable / failed: no narration to follow, so a short reading reveal.
      return 'timed'
  }
}

type StepStageProps = {
  step: SlideshowStep
  /** The narration script from the backend: exactly what the audio says, so it wins over the step's own text. */
  narrationText?: string | null
  revealMode: InstructionRevealMode
  paused: boolean
  progress: ProgressSource
  narrationDurationSeconds?: number | null
  words: CookWords
}

/**
 * One step's visual area. The instruction is always shown; the image is an enhancement on top of
 * it: until the image has actually loaded, the text fills the stage, and once it has, the image
 * fades in and the text moves to a caption overlay. Image state never touches narration.
 */
function StepStage({ step, narrationText, revealMode, paused, progress, narrationDurationSeconds, words }: StepStageProps) {
  const imageUrl = step.imageUrl
  const [image, setImage] = useState<{ url: string; status: 'loaded' | 'error' } | null>(null)
  const imageStatus = !imageUrl ? 'none' : image?.url === imageUrl ? image.status : 'loading'
  const showImage = imageStatus === 'loaded'
  // Until the narration state has loaded (or when a step has none), fall back to the step's own text.
  const text = narrationText?.trim() || step.instruction?.trim() || step.title.trim() || words.untitledStep
  // Full-size view: click the image (mouse/touch) or its corner button (keyboard). Opens over the walkthrough.
  const lightbox = useImageLightbox()
  const fullImage = imageUrl ? { src: imageUrl, alt: step.title, caption: step.instruction?.trim() || step.title } : null

  return (
    <div className={`recipe-slideshow-body ${showImage ? 'recipe-slideshow-body-image' : 'recipe-slideshow-body-text'}`}>
      {imageUrl && imageStatus !== 'error' && (
        <img
          key={imageUrl}
          className={`recipe-slideshow-image${showImage ? ' is-loaded' : ''}`}
          src={imageUrl}
          alt={step.title}
          style={showImage ? { cursor: 'zoom-in' } : undefined}
          onClick={() => fullImage && lightbox.open(fullImage)}
          onLoad={() => setImage({ url: imageUrl, status: 'loaded' })}
          onError={() => setImage({ url: imageUrl, status: 'error' })}
        />
      )}
      {showImage && fullImage && <ImageZoomButton {...fullImage} onOpen={lightbox.open} />}
      {lightbox.element}
      <AnimatedInstruction
        // A different text (e.g. the narration script arriving) restarts the reveal cleanly.
        key={text}
        text={text}
        mode={revealMode}
        paused={paused}
        progress={progress}
        fallbackDurationSeconds={narrationDurationSeconds}
        variant={showImage ? 'overlay' : 'full'}
      />
      {/* A check (it has answers) is never drawn — the storyboard leaves checks out on purpose — so "not generated
          yet" would wrongly suggest something is missing. */}
      {!showImage && !(imageStatus === 'none' && step.choices?.length) && (
        <span className="recipe-slideshow-media-status">
          {imageStatus === 'loading' ? words.imageLoading : imageStatus === 'error' ? words.imageUnavailable : `🖼️ ${words.imageMissing}`}
        </span>
      )}
    </div>
  )
}

/** The walkthrough opens once the pictures of its first steps are here; the others arrive while it plays. */
const STEPS_WITH_PICTURE_TO_START = 3
const PICTURES_AT_ONCE = 4
/** How long a step waits for its picture before it starts without it. */
const PICTURE_WAIT_MS = 8000

/**
 * Loads the steps' pictures in the order of the steps, so a step's text and narration never start before its picture.
 * `of` settles once that step's picture has loaded or failed (it is then a text-only step), or takes too long.
 */
const loadPictures = (steps: SlideshowStep[]) => {
  const arrivals = new Map<string, { arrived: Promise<void>; arrive: () => void }>()
  for (const { imageUrl } of steps) {
    if (!imageUrl || arrivals.has(imageUrl)) continue
    let arrive = () => {}
    const arrived = new Promise<void>((resolve) => { arrive = resolve })
    arrivals.set(imageUrl, { arrived, arrive })
  }
  const waiting = [...arrivals]
  const loadNext = () => {
    const next = waiting.shift()
    if (!next) return
    const [url, { arrive }] = next
    const image = new Image()
    image.onload = image.onerror = () => {
      arrive()
      loadNext()
    }
    image.src = url
  }
  for (let i = 0; i < PICTURES_AT_ONCE; i += 1) loadNext()

  const of = (step: SlideshowStep | undefined): Promise<void> => {
    const arrival = step?.imageUrl ? arrivals.get(step.imageUrl) : undefined
    if (!arrival) return Promise.resolve()
    return Promise.race([arrival.arrived, new Promise<void>((resolve) => window.setTimeout(resolve, PICTURE_WAIT_MS))])
  }
  return { of, first: Promise.all(steps.slice(0, STEPS_WITH_PICTURE_TO_START).map(of)) }
}

type RecipeVisualizationSlideshowProps = {
  steps: SlideshowStep[]
  recipeId: number
  /**
   * The process being previewed, or null for a recipe-wide walkthrough (Cook mode), whose step ids
   * are recipe-wide ids (see recipeStepId) spanning several processes.
   */
  processId: number | null
  /** Settles once the editor's pending edits are saved; narration waits for it (see useNarrationPlayer). */
  narrationReady?: Promise<boolean> | null
  /** Header title — defaults to "🎬 Recipe Visualization". */
  heading?: string
  onClose: () => void
  /** Called once, when the last step is first shown. */
  onReachEnd?: () => void
  /** Cook mode: keeps the screen on and offers step timers. */
  cookMode?: boolean
  /**
   * Cook mode in another language: `steps` are translated already, and these are the words around them. Without a
   * `voice` in that language its controls are hidden, and nothing is spoken.
   */
  translated?: { language: CookLanguageCode; words: CookWords; voice: boolean }
}

/**
 * Step-by-step walkthrough of a process — or, as Cook mode, of a whole recipe. In play mode each step is narrated aloud and the next
 * step follows when its narration ends (steps without narration stay up for a reading-time dwell).
 * All playback rules live in NarrationPlayer; this component only renders its state.
 */
export default function RecipeVisualizationSlideshow({
  steps,
  recipeId,
  processId,
  narrationReady,
  heading = '🎬 Recipe Visualization',
  onClose,
  onReachEnd,
  cookMode = false,
  translated,
}: RecipeVisualizationSlideshowProps) {
  // Cooking: the screen stays on, and steps with a duration get a timer that rings even on another step.
  useWakeLock(cookMode)
  const words = translated?.words ?? englishCookWords
  const cookTimers = useCookTimers()
  const playerSteps = useMemo(
    () => steps.map((step) => ({
      id: step.id,
      text: [step.title, step.instruction, step.description].filter(Boolean).join('. '),
    })),
    [steps],
  )
  const speaks = !translated || translated.voice
  const silentStepIds = useMemo(() => steps.filter((step) => step.silent || !speaks).map((step) => step.id), [steps, speaks])
  // Fixed for this opening, like the narration player itself.
  const [pictures] = useState(() => loadPictures(steps))
  const [imagesReady, setImagesReady] = useState(() => !steps.slice(0, STEPS_WITH_PICTURE_TO_START).some((step) => step.imageUrl))
  useEffect(() => {
    let active = true
    void pictures.first.then(() => {
      if (active) setImagesReady(true)
    })
    return () => {
      active = false
    }
  }, [pictures])
  const [pictureOf] = useState(() => (stepId: string) => pictures.of(steps.find((step) => step.id === stepId)))
  const { player, state, unavailable, syncWarning } = useNarrationPlayer({
    recipeId,
    processId,
    steps: playerSteps,
    silentStepIds,
    language: translated?.voice ? translated.language : undefined,
    ready: narrationReady,
    pictureOf,
  })

  const hasSteps = steps.length > 0
  const index = Math.min(state.index, Math.max(0, steps.length - 1))
  const currentStep = hasSteps ? steps[index] : undefined
  const narration = currentStep ? state.narrations[currentStep.id] : undefined

  const reachedEnd = useRef(false)
  useEffect(() => {
    if (!hasSteps || index !== steps.length - 1 || reachedEnd.current) return
    reachedEnd.current = true
    onReachEnd?.()
  }, [hasSteps, index, steps.length, onReachEnd])

  // Steps showing the same image share one stage (see stageKeyFor): the image holds and only the text moves on.
  // The stage slides in only when its image changes, in the direction of the index change (buttons or auto-advance).
  const stageKey = currentStep ? stageKeyFor(currentStep) : `index:${index}`
  const [view, setView] = useState<StageView>({ index, stageKey, direction: 'next', heldImage: false })
  const nextView = nextStageView(view, index, stageKey)
  if (nextView !== view) {
    setView(nextView)
  }

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      const target = event.target as HTMLElement | null
      if (target && ['INPUT', 'SELECT', 'TEXTAREA'].includes(target.tagName)) return
      // A focused button already activates on Space; handling it here too would toggle twice.
      if (event.key === ' ' && target?.tagName === 'BUTTON') return
      if (event.key === 'ArrowRight') player.next()
      else if (event.key === 'ArrowLeft') player.previous()
      else if (event.key === ' ') {
        event.preventDefault()
        player.toggle()
      } else if (event.key === 'Escape') onClose()
      else return
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [player, onClose])

  // A real dialog: focus moves in on open (and back to whatever opened it on close), and Tab stays inside.
  const titleId = useId()
  const dialogRef = useRef<HTMLDivElement>(null)
  const closeRef = useRef<HTMLButtonElement>(null)
  useEffect(() => {
    const opener = document.activeElement as HTMLElement | null
    closeRef.current?.focus()
    return () => opener?.focus?.()
  }, [])
  const trapFocus = (event: ReactKeyboardEvent) => {
    if (event.key !== 'Tab' || !dialogRef.current) return
    const focusable = Array.from(dialogRef.current.querySelectorAll<HTMLElement>(
      'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])',
    )).filter((element) => element.offsetParent !== null)
    if (focusable.length === 0) return
    const first = focusable[0]
    const last = focusable[focusable.length - 1]
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault()
      last.focus()
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault()
      first.focus()
    }
  }

  // Touch: a sideways swipe over the step changes step, like the arrow keys.
  const swipeStart = useRef<{ x: number; y: number } | null>(null)
  const onSwipeStart = (event: ReactPointerEvent) => {
    swipeStart.current = event.pointerType === 'mouse' ? null : { x: event.clientX, y: event.clientY }
  }
  const onSwipeEnd = (event: ReactPointerEvent) => {
    const start = swipeStart.current
    swipeStart.current = null
    if (!start) return
    const dx = event.clientX - start.x
    const dy = event.clientY - start.y
    if (Math.abs(dx) < 50 || Math.abs(dx) < Math.abs(dy) * 1.5) return
    if (dx < 0) player.next()
    else player.previous()
  }

  const isPlaying = state.autoplay && state.phase !== 'blocked'
  const playLabel = isPlaying ? `⏸ ${words.pause}` : state.finished ? `↺ ${words.playAgain}` : `▶ ${words.play}`

  return (
    <div className="flow-canvas-export-modal-overlay" onClick={onClose}>
      <div
        ref={dialogRef}
        className="recipe-slideshow-modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        lang={translated?.language}
        onClick={(event) => event.stopPropagation()}
        onKeyDown={trapFocus}
      >
        <div className="recipe-slideshow-header">
          <div id={titleId} className="recipe-slideshow-title">{heading}</div>
          <button ref={closeRef} type="button" className="recipe-slideshow-close-btn" onClick={onClose} aria-label={words.close}>✕</button>
        </div>

        {!hasSteps ? (
          <div className="recipe-slideshow-empty">
            {words.noSteps}
          </div>
        ) : !imagesReady ? (
          <div className="recipe-slideshow-empty" role="status" aria-live="polite">
            {words.loadingPictures}
          </div>
        ) : (
          <>
            <div
              key={stageKey}
              className={`recipe-slideshow-stage recipe-slideshow-stage-${nextView.direction}`}
              onPointerDown={onSwipeStart}
              onPointerUp={onSwipeEnd}
              onPointerCancel={() => { swipeStart.current = null }}
            >
              {currentStep && (
                <StepStage
                  step={currentStep}
                  narrationText={narration?.text}
                  revealMode={revealModeFor(state.phase)}
                  paused={state.phase === 'paused'}
                  progress={player}
                  narrationDurationSeconds={narration?.durationSeconds}
                  words={words}
                />
              )}

              <div
                // Per step: while the image holds, the step's details still fade in fresh.
                key={currentStep?.id ?? index}
                className={`recipe-slideshow-caption${nextView.heldImage ? ' recipe-slideshow-text-enter' : ''}`}
              >
                <div className="recipe-slideshow-step-label">
                  {currentStep?.label ?? words.stepOf(currentStep?.stepNumber ?? index + 1, steps.length)}
                </div>
                {/* With a custom label the title is optional (a check has none: its question is the main text). */}
                {(currentStep?.title || currentStep?.label == null) && (
                  <div className="recipe-slideshow-step-title">{currentStep?.title || words.untitledStep}</div>
                )}
                {(narration?.text?.trim() || currentStep?.alwaysShowParts) && currentStep?.instructionParts && (
                  <p className="recipe-slideshow-step-instruction">
                    {currentStep.instructionParts.map((part, at) => (
                      part.kind === 'amount' ? <strong key={at}>{part.text}</strong> : <span key={at}>{part.text}</span>
                    ))}
                  </p>
                )}
                {currentStep?.description && (
                  <div className="recipe-slideshow-step-description">{currentStep.description}</div>
                )}
                {currentStep?.choices && currentStep.choices.length > 0 && (
                  <div className="recipe-slideshow-choices">
                    {currentStep.choices.map((choice) => (
                      <button
                        key={choice.key}
                        type="button"
                        className="recipe-slideshow-choice"
                        onClick={() => {
                          const target = steps.findIndex((step) => step.id === choice.targetId)
                          if (target >= 0) player.goTo(target)
                        }}
                      >
                        <strong>{choice.label}</strong>
                        <span>{choice.detail}</span>
                      </button>
                    ))}
                  </div>
                )}
              </div>
            </div>

            {cookMode && (
              <CookTimerPanel
                step={currentStep}
                steps={steps}
                timers={cookTimers.timers}
                now={cookTimers.now}
                onStart={cookTimers.start}
                onPause={cookTimers.pause}
                onResume={cookTimers.resume}
                onClear={cookTimers.clear}
                onGoTo={(target) => player.goTo(target)}
                words={words}
              />
            )}

            <div className="recipe-slideshow-controls">
              <button
                type="button"
                className="recipe-slideshow-control-btn"
                onClick={() => player.previous()}
                disabled={index === 0}
              >
                ⏮ {words.previous}
              </button>
              <button
                type="button"
                className="recipe-slideshow-control-btn recipe-slideshow-play-btn"
                onClick={() => player.toggle()}
              >
                {playLabel}
              </button>
              <button
                type="button"
                className="recipe-slideshow-control-btn"
                onClick={() => player.next()}
                disabled={index === steps.length - 1}
              >
                {words.next} ⏭
              </button>
            </div>

            {speaks && (
              <NarrationControls
                player={player}
                state={state}
                stepId={currentStep?.id}
                unavailable={unavailable}
                syncWarning={syncWarning}
                words={words.voice}
              />
            )}
          </>
        )}
      </div>
    </div>
  )
}
