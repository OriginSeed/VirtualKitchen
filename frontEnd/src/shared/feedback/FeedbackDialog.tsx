import { useEffect, useMemo, useRef, useState, type ClipboardEvent } from 'react'
import { FeedbackApi, type FeedbackType } from '../../api'
import CharCounter from '../components/CharCounter'
import { useNotifications } from '../components/notifications/notificationContext'
import '../components/confirm/ConfirmDialog.css'
import { errorMessage } from '../errors'
import { INPUT_LIMITS } from '../inputLimits'
import { useTheme } from '../theme/themeContext'
import type { OpenFeedbackOptions } from './feedbackContext'
import { buildFeedbackContext, CONTEXT_LABELS, screenshotProblem } from './feedbackInfo'
import './FeedbackDialog.css'

const TYPES: { type: FeedbackType; icon: string; label: string; hint: string; placeholder: string }[] = [
  { type: 'BUG', icon: '🐞', label: 'Bug', hint: 'Something is broken or wrong', placeholder: 'What did you do, what happened, and what did you expect?' },
  { type: 'IMPROVEMENT', icon: '💡', label: 'Idea', hint: 'A feature or an improvement', placeholder: 'What would you like, and how would it help you?' },
  { type: 'COMPLAINT', icon: '😞', label: 'Complaint', hint: 'Something you’re unhappy with', placeholder: 'Tell us what went wrong for you. We read every report.' },
  { type: 'OTHER', icon: '💬', label: 'Other', hint: 'Anything else', placeholder: 'What’s on your mind?' },
]

/** The feedback form: a type, a title, a description, an optional screenshot (pick or paste), and the context. */
export default function FeedbackDialog({ options, onClose, onSent }: {
  options: OpenFeedbackOptions
  onClose: () => void
  onSent?: () => void
}) {
  const { notifySuccess, notifyError } = useNotifications()
  const { theme } = useTheme()
  const [type, setType] = useState<FeedbackType>(options.type ?? 'BUG')
  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [screenshot, setScreenshot] = useState<File | null>(null)
  const [screenshotError, setScreenshotError] = useState<string | null>(null)
  const [sending, setSending] = useState(false)
  const titleRef = useRef<HTMLInputElement>(null)
  const fileRef = useRef<HTMLInputElement>(null)

  // Captured once, when the dialog opens: the page behind it is the one being reported.
  const [context] = useState(() => buildFeedbackContext({
    path: window.location.pathname,
    userAgent: navigator.userAgent,
    viewportWidth: window.innerWidth,
    viewportHeight: window.innerHeight,
    theme,
    language: navigator.language,
    recipeId: options.recipeId,
    error: options.error,
  }))

  const preview = useMemo(() => (screenshot ? URL.createObjectURL(screenshot) : null), [screenshot])
  useEffect(() => () => { if (preview) URL.revokeObjectURL(preview) }, [preview])

  useEffect(() => {
    titleRef.current?.focus()
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !sending) {
        event.stopPropagation()
        onClose()
      }
    }
    window.addEventListener('keydown', onKeyDown, true)
    return () => window.removeEventListener('keydown', onKeyDown, true)
  }, [onClose, sending])

  const attach = (file: File | null | undefined) => {
    if (!file) return
    const problem = screenshotProblem(file)
    setScreenshotError(problem)
    if (!problem) setScreenshot(file)
  }

  const onPaste = (event: ClipboardEvent) => {
    const image = Array.from(event.clipboardData.files).find(file => file.type.startsWith('image/'))
    if (image) {
      event.preventDefault()
      attach(image)
    }
  }

  const canSend = title.trim().length > 0 && description.trim().length > 0 && !sending
  const selected = TYPES.find(option => option.type === type) ?? TYPES[0]

  const send = async () => {
    if (!canSend) return
    setSending(true)
    try {
      await FeedbackApi.submit({
        type,
        title: title.trim(),
        description: description.trim(),
        context,
        ...(options.recipeId != null ? { recipeId: options.recipeId } : {}),
      }, screenshot)
      notifySuccess('Thanks! We’ve got your report. You can follow it under Settings → Help & feedback.')
      onSent?.()
      onClose()
    } catch (error) {
      notifyError(errorMessage(error, 'Couldn’t send your feedback. Please try again.'))
      setSending(false)
    }
  }

  return (
    <div
      className="confirm-dialog-backdrop"
      onMouseDown={event => {
        if (event.target === event.currentTarget && !sending) onClose()
      }}
    >
      <form
        className="confirm-dialog feedback-dialog"
        role="dialog"
        aria-modal="true"
        aria-labelledby="feedback-dialog-title"
        onPaste={onPaste}
        onSubmit={event => {
          event.preventDefault()
          void send()
        }}
      >
        <div className="confirm-dialog-header">
          <div>
            <div className="confirm-dialog-eyebrow">Help us improve</div>
            <h2 id="feedback-dialog-title" className="confirm-dialog-title">Send feedback</h2>
          </div>
          <button type="button" className="confirm-dialog-close" aria-label="Close" onClick={onClose} disabled={sending}>
            ✕
          </button>
        </div>

        <div className="feedback-dialog-body">
          <fieldset className="feedback-types">
            <legend>What kind of feedback?</legend>
            {TYPES.map(option => (
              <label key={option.type} className={`feedback-type${type === option.type ? ' is-selected' : ''}`}>
                <input
                  type="radio"
                  name="feedback-type"
                  value={option.type}
                  checked={type === option.type}
                  onChange={() => setType(option.type)}
                />
                <span className="feedback-type-icon" aria-hidden>{option.icon}</span>
                <span className="feedback-type-label">{option.label}</span>
                <span className="feedback-type-hint">{option.hint}</span>
              </label>
            ))}
          </fieldset>

          <label className="feedback-field">
            <span>Title</span>
            <input
              ref={titleRef}
              className="flow-editor-input"
              value={title}
              maxLength={INPUT_LIMITS.feedbackTitle}
              onChange={event => setTitle(event.target.value)}
              placeholder={type === 'IMPROVEMENT' ? 'e.g. Let me scale a recipe to more servings' : 'A short summary'}
              required
            />
          </label>

          <label className="feedback-field">
            <span>Details</span>
            <textarea
              className="flow-editor-input"
              rows={5}
              value={description}
              maxLength={INPUT_LIMITS.feedbackDescription}
              onChange={event => setDescription(event.target.value)}
              placeholder={selected.placeholder}
              required
            />
            <CharCounter length={description.length} max={INPUT_LIMITS.feedbackDescription} />
          </label>

          <div className="feedback-field">
            <span>Screenshot <small>(optional)</small></span>
            {screenshot && preview ? (
              <div className="feedback-screenshot">
                <img src={preview} alt="Screenshot to send" />
                <button type="button" className="vk-btn vk-btn-ghost vk-btn-sm" onClick={() => setScreenshot(null)}>
                  Remove
                </button>
              </div>
            ) : (
              <button type="button" className="feedback-drop" onClick={() => fileRef.current?.click()}>
                📎 Choose an image, or paste one (Ctrl/⌘ + V)
              </button>
            )}
            <input
              ref={fileRef}
              type="file"
              accept="image/png,image/jpeg,image/webp"
              hidden
              onChange={event => {
                attach(event.target.files?.[0])
                event.target.value = ''
              }}
            />
            {screenshotError && <p className="feedback-error" role="alert">{screenshotError}</p>}
            <p className="feedback-note">PNG, JPEG or WebP up to 2 MB. Screenshots can show personal info, so crop anything private first.</p>
          </div>

          <details className="feedback-context">
            <summary>Info we’ll attach</summary>
            <dl>
              {Object.entries(context).map(([key, value]) => (
                <div key={key}>
                  <dt>{CONTEXT_LABELS[key] ?? key}</dt>
                  <dd>{value}</dd>
                </div>
              ))}
            </dl>
            <p className="feedback-note">Only these details and your account id go with the report, never your email.</p>
          </details>
        </div>

        <div className="confirm-dialog-footer">
          <button type="button" className="confirm-dialog-button secondary" onClick={onClose} disabled={sending}>
            Cancel
          </button>
          <button type="submit" className="confirm-dialog-button primary" disabled={!canSend}>
            {sending ? 'Sending…' : 'Send feedback'}
          </button>
        </div>
      </form>
    </div>
  )
}
