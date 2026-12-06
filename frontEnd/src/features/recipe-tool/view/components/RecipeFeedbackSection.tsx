import { useId, useState, type KeyboardEvent } from 'react'
import { RecipeDetailApi, RecipeReviewApi, REVIEW_COMMENT_MAX } from '../../../../api'
import type { RecipeReview, RecipeReviewSummary } from '../../../../api'
import { errorMessage } from '../../../../shared/errors'
import { useNotifications } from '../../../../shared/components/notifications/notificationContext'
import '../styles/recipe-feedback.css'

/** Longest "Chef's notes" (mirrors the backend's RecipeOwnerNotesUpdateDTO). */
export const OWNER_NOTES_MAX = 2000

type RecipeFeedbackSectionProps = {
  recipeId: number
  isOwner: boolean
  ownerNotes: string | null | undefined
  onOwnerNotesSaved: (notes: string | null) => void
  /** The recipe's ratings; null while loading (or when they couldn't be loaded, with `reviewsError`). */
  reviews: RecipeReviewSummary | null
  reviewsError?: string | null
  onReviewsChanged: (summary: RecipeReviewSummary) => void
  anchorId: string
}

/**
 * Feedback at the end of the Recipe Process: the owner's own tips ("Chef's notes", edited in place) and readers'
 * 1-5 star ratings with optional comments (one per reader, which they can change or remove; the owner can remove
 * any).
 */
export default function RecipeFeedbackSection({
  recipeId, isOwner, ownerNotes, onOwnerNotesSaved, reviews, reviewsError, onReviewsChanged, anchorId,
}: RecipeFeedbackSectionProps) {
  const showNotes = isOwner || Boolean(ownerNotes)
  return (
    <section id={anchorId} className="rp-section rf-section" aria-labelledby={`${anchorId}-title`}>
      <div className="rp-section-header">
        <h2 id={`${anchorId}-title`} className="rp-section-title">
          <span className="rp-section-title-icon" aria-hidden>💬</span>
          Feedback
        </h2>
        {reviews && reviews.count > 0 && (
          <span className="rf-summary-chip" aria-label={`Rated ${reviews.average} out of 5 from ${reviews.count} review${reviews.count === 1 ? '' : 's'}`}>
            <Stars value={reviews.average} size="sm" />
            <strong>{reviews.average.toFixed(1)}</strong>
            <span className="rf-muted">({reviews.count})</span>
          </span>
        )}
      </div>

      {showNotes && (
        <ChefNotesCard recipeId={recipeId} notes={ownerNotes ?? null} isOwner={isOwner} onSaved={onOwnerNotesSaved} />
      )}

      <ReviewsCard
        recipeId={recipeId}
        isOwner={isOwner}
        summary={reviews}
        error={reviewsError ?? null}
        onChanged={onReviewsChanged}
      />
    </section>
  )
}

// ---------- Chef's notes ----------

function ChefNotesCard({ recipeId, notes, isOwner, onSaved }: {
  recipeId: number
  notes: string | null
  isOwner: boolean
  onSaved: (notes: string | null) => void
}) {
  const { notifySuccess, notifyError } = useNotifications()
  const [editing, setEditing] = useState(false)
  const [text, setText] = useState(notes ?? '')
  const [saving, setSaving] = useState(false)
  const inputId = useId()

  const startEditing = () => {
    setText(notes ?? '')
    setEditing(true)
  }

  const save = async () => {
    setSaving(true)
    try {
      const trimmed = text.trim()
      const updated = await RecipeDetailApi.updateOwnerNotes(recipeId, trimmed || null)
      onSaved(updated.ownerNotes ?? null)
      setEditing(false)
      notifySuccess(updated.ownerNotes ? "Chef's notes saved." : "Chef's notes removed.")
    } catch (error) {
      notifyError(errorMessage(error, "Couldn't save your notes. Try again."))
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="rf-card rf-notes">
      <div className="rf-card-head">
        <h3 className="rf-card-title"><span aria-hidden>👩‍🍳</span> Chef's notes</h3>
        {isOwner && !editing && (
          <button type="button" className="rp-button rp-button-ghost rf-small-button" onClick={startEditing}>
            ✏️ {notes ? 'Edit' : 'Add'}
          </button>
        )}
      </div>

      {editing ? (
        <div className="rf-form">
          <label htmlFor={inputId} className="rf-sr-only">Chef's notes</label>
          <textarea
            id={inputId}
            className="rf-textarea"
            rows={4}
            maxLength={OWNER_NOTES_MAX}
            value={text}
            autoFocus
            placeholder="Tips, swaps, what to watch for… e.g. “Toast the spices until they just smell nutty.”"
            onChange={(event) => setText(event.target.value)}
          />
          <div className="rf-form-footer">
            <span className="rf-muted rf-count">{text.length}/{OWNER_NOTES_MAX}</span>
            <div className="rf-form-actions">
              <button type="button" className="rp-button rp-button-ghost" onClick={() => setEditing(false)} disabled={saving}>Cancel</button>
              <button type="button" className="rp-button" onClick={() => void save()} disabled={saving}>
                {saving ? 'Saving…' : 'Save'}
              </button>
            </div>
          </div>
        </div>
      ) : notes ? (
        <p className="rf-notes-text">{notes}</p>
      ) : (
        <p className="rf-muted">Add a tip for people cooking this — swaps, timing, what to watch for.</p>
      )}
    </div>
  )
}

// ---------- ratings & comments ----------

function ReviewsCard({ recipeId, isOwner, summary, error, onChanged }: {
  recipeId: number
  isOwner: boolean
  summary: RecipeReviewSummary | null
  error: string | null
  onChanged: (summary: RecipeReviewSummary) => void
}) {
  const { notifySuccess, notifyError } = useNotifications()
  const [editingMine, setEditingMine] = useState(false)
  const [busy, setBusy] = useState(false)

  if (!summary) {
    return (
      <div className="rf-card">
        <p className="rf-muted">{error ? `Couldn't load reviews: ${error}` : 'Loading reviews…'}</p>
      </div>
    )
  }

  const run = async (action: () => Promise<RecipeReviewSummary>, success: string, failure: string) => {
    setBusy(true)
    try {
      onChanged(await action())
      notifySuccess(success)
      return true
    } catch (caught) {
      notifyError(errorMessage(caught, failure))
      return false
    } finally {
      setBusy(false)
    }
  }

  const saveMine = async (rating: number, comment: string) => {
    const ok = await run(
      () => RecipeReviewApi.saveMine(recipeId, rating, comment.trim() || null),
      'Thanks for your review!',
      "Couldn't save your review. Try again.",
    )
    if (ok) setEditingMine(false)
  }

  const deleteMine = () => {
    if (!window.confirm('Remove your review?')) return
    void run(() => RecipeReviewApi.deleteMine(recipeId), 'Your review was removed.', "Couldn't remove your review.")
  }

  const deleteOther = (review: RecipeReview) => {
    if (!window.confirm(`Remove ${review.authorName}'s review? This can't be undone.`)) return
    void run(() => RecipeReviewApi.deleteReview(recipeId, review.id), 'Review removed.', "Couldn't remove the review.")
  }

  const mine = summary.mine
  const others = summary.reviews.filter((review) => !review.mine)

  return (
    <div className="rf-card">
      <div className="rf-card-head">
        <h3 className="rf-card-title"><span aria-hidden>⭐</span> Ratings &amp; comments</h3>
      </div>

      {summary.canReview && (mine == null || editingMine ? (
        <ReviewForm
          key={mine?.id ?? 'new'}
          initialRating={mine?.rating ?? 0}
          initialComment={mine?.comment ?? ''}
          saving={busy}
          isEdit={mine != null}
          onSave={saveMine}
          onCancel={mine ? () => setEditingMine(false) : undefined}
        />
      ) : (
        <div className="rf-mine">
          <span className="rf-mine-label">Your review</span>
          <ReviewItem review={mine} />
          <div className="rf-form-actions">
            <button type="button" className="rp-button rp-button-ghost rf-small-button" onClick={() => setEditingMine(true)} disabled={busy}>✏️ Edit</button>
            <button type="button" className="rp-button rp-button-ghost rf-small-button" onClick={deleteMine} disabled={busy}>🗑️ Remove</button>
          </div>
        </div>
      ))}

      {isOwner && summary.count === 0 && (
        <p className="rf-muted">No ratings yet. When other cooks rate or comment on this recipe, you'll see it here.</p>
      )}
      {!isOwner && others.length === 0 && mine == null && (
        <p className="rf-muted">No reviews yet — be the first to rate it.</p>
      )}

      {others.length > 0 && (
        <ul className="rf-list">
          {others.map((review) => (
            <li key={review.id} className="rf-list-item">
              <ReviewItem review={review} />
              {isOwner && (
                <button
                  type="button"
                  className="rf-icon-button"
                  onClick={() => deleteOther(review)}
                  disabled={busy}
                  aria-label={`Remove ${review.authorName}'s review`}
                  title="Remove review"
                >
                  🗑️
                </button>
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

function ReviewForm({ initialRating, initialComment, saving, isEdit, onSave, onCancel }: {
  initialRating: number
  initialComment: string
  saving: boolean
  isEdit: boolean
  onSave: (rating: number, comment: string) => void
  onCancel?: () => void
}) {
  const [rating, setRating] = useState(initialRating)
  const [comment, setComment] = useState(initialComment)
  const [touched, setTouched] = useState(false)
  const commentId = useId()

  const submit = () => {
    setTouched(true)
    if (rating < 1) return
    onSave(rating, comment)
  }

  return (
    <div className="rf-form rf-review-form">
      <span className="rf-mine-label">{isEdit ? 'Edit your review' : 'Rate this recipe'}</span>
      <StarInput value={rating} onChange={setRating} />
      {touched && rating < 1 && <p className="rf-error" role="alert">Tap a star to rate it.</p>}
      <label htmlFor={commentId} className="rf-sr-only">Comment (optional)</label>
      <textarea
        id={commentId}
        className="rf-textarea"
        rows={3}
        maxLength={REVIEW_COMMENT_MAX}
        value={comment}
        placeholder="How did it turn out? Any tips for others? (optional)"
        onChange={(event) => setComment(event.target.value)}
      />
      <div className="rf-form-footer">
        <span className="rf-muted rf-count">{comment.length}/{REVIEW_COMMENT_MAX}</span>
        <div className="rf-form-actions">
          {onCancel && <button type="button" className="rp-button rp-button-ghost" onClick={onCancel} disabled={saving}>Cancel</button>}
          <button type="button" className="rp-button" onClick={submit} disabled={saving}>
            {saving ? 'Saving…' : isEdit ? 'Save' : 'Post review'}
          </button>
        </div>
      </div>
    </div>
  )
}

function ReviewItem({ review }: { review: RecipeReview }) {
  return (
    <div className="rf-review">
      <div className="rf-review-head">
        <span className="rf-avatar" aria-hidden>{review.authorName.charAt(0).toUpperCase()}</span>
        <span className="rf-review-author">{review.mine ? 'You' : review.authorName}</span>
        <Stars value={review.rating} size="sm" label={`${review.rating} out of 5 stars`} />
        {review.updatedAt && <time className="rf-muted rf-date" dateTime={review.updatedAt}>{relativeDate(review.updatedAt)}</time>}
      </div>
      {review.comment && <p className="rf-review-comment">{review.comment}</p>}
    </div>
  )
}

/** Five tappable stars: a radio group, so arrow keys move the rating like any radio set. */
export function StarInput({ value, onChange }: { value: number; onChange: (value: number) => void }) {
  const [hover, setHover] = useState(0)
  const shown = hover || value
  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (event.key === 'ArrowRight' || event.key === 'ArrowUp') {
      event.preventDefault()
      onChange(Math.min(5, value + 1))
    } else if (event.key === 'ArrowLeft' || event.key === 'ArrowDown') {
      event.preventDefault()
      onChange(Math.max(1, value - 1))
    }
  }
  return (
    <div className="rf-star-input" role="radiogroup" aria-label="Your rating" onKeyDown={onKeyDown} onMouseLeave={() => setHover(0)}>
      {[1, 2, 3, 4, 5].map((star) => (
        <button
          key={star}
          type="button"
          role="radio"
          aria-checked={value === star}
          aria-label={`${star} star${star === 1 ? '' : 's'}`}
          tabIndex={value === star || (value === 0 && star === 1) ? 0 : -1}
          className={`rf-star-button${star <= shown ? ' is-on' : ''}`}
          onClick={() => onChange(star)}
          onMouseEnter={() => setHover(star)}
        >
          ★
        </button>
      ))}
    </div>
  )
}

/** Read-only stars, with partial fill for averages. */
function Stars({ value, size = 'md', label }: { value: number; size?: 'sm' | 'md'; label?: string }) {
  const percent = Math.max(0, Math.min(100, (value / 5) * 100))
  return (
    <span className={`rf-stars rf-stars-${size}`} role={label ? 'img' : undefined} aria-label={label} aria-hidden={label ? undefined : true}>
      <span className="rf-stars-base">★★★★★</span>
      <span className="rf-stars-fill" style={{ width: `${percent}%` }}>★★★★★</span>
    </span>
  )
}

function relativeDate(iso: string): string {
  const then = new Date(iso).getTime()
  if (Number.isNaN(then)) return ''
  const days = Math.floor((Date.now() - then) / 86_400_000)
  if (days <= 0) return 'today'
  if (days === 1) return 'yesterday'
  if (days < 30) return `${days} days ago`
  return new Date(iso).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })
}
