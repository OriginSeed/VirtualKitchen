import { useState } from 'react'
import type { AssistantMessage, AssistantSuggestion } from '../../../api/assistantApi'
import { SUGGESTION_KIND_LABELS } from '../model/prompts'
import '../../recipe-tool/styles/modals.css'

export type ApplyTarget = 'NEW_VERSION' | 'THIS_VERSION' | 'COPY'

type SuggestionPickerProps = {
  message: AssistantMessage
  /** Owners get "new version" / "this version"; readers of a public recipe get "copy & apply". Absent: view only. */
  canApply: 'owner' | 'reader' | null
  /** Another apply (or AI edit) is running. */
  busy: boolean
  /** Phones review the changes on the recipe page: they have no editor. */
  editorUnsupported?: boolean
  onApply: (picked: AssistantSuggestion[], note: string, target: ApplyTarget) => void
}

/**
 * The improvements of one reply as checkbox cards. The user ticks the ones they want, may add a note, and applies
 * them: by default into a new version of the recipe, so the original stays as it was.
 */
export default function SuggestionPicker({ message, canApply, busy, editorUnsupported = false, onApply }: SuggestionPickerProps) {
  const [checked, setChecked] = useState<ReadonlySet<string>>(() => new Set(message.suggestions.map((s) => s.id)))
  const [note, setNote] = useState('')
  const applied = message.applied
  const picked = message.suggestions.filter((s) => checked.has(s.id))
  const disabled = busy || applied != null

  const toggle = (id: string) => setChecked((current) => {
    const next = new Set(current)
    if (next.has(id)) next.delete(id)
    else next.add(id)
    return next
  })

  return (
    <div className="assistant-suggestions">
      <div className="assistant-suggestions-heading">Suggested improvements</div>
      {message.suggestions.map((suggestion) => {
        const kind = SUGGESTION_KIND_LABELS[suggestion.kind] ?? SUGGESTION_KIND_LABELS.OTHER
        const isChecked = checked.has(suggestion.id)
        const wasApplied = applied?.suggestionIds.includes(suggestion.id)
        return (
          <label key={suggestion.id} className={`recipe-ai-task-option${isChecked && !applied ? ' is-checked' : ''}`}>
            <input
              type="checkbox"
              checked={applied ? Boolean(wasApplied) : isChecked}
              disabled={disabled || canApply == null}
              onChange={() => toggle(suggestion.id)}
            />
            <span>
              <span className="recipe-ai-task-option-label">
                <span className="assistant-suggestion-kind" title={kind.label}>{kind.icon} {kind.label}</span>
                {suggestion.title}
              </span>
              {suggestion.rationale && <span className="recipe-ai-task-option-description" style={{ display: 'block' }}>{suggestion.rationale}</span>}
              {suggestion.impact && <span className="assistant-suggestion-impact" style={{ display: 'block' }}>{suggestion.impact}</span>}
            </span>
          </label>
        )
      })}

      {applied ? (
        <div className="assistant-applied" role="status">
          ✓ Applied {applied.suggestionIds.length} {applied.suggestionIds.length === 1 ? 'improvement' : 'improvements'}
          {applied.versionNumber != null ? ` as version ${applied.versionNumber}` : ''}
        </div>
      ) : canApply == null ? null : (
        <>
          <input
            className="assistant-note"
            value={note}
            maxLength={500}
            onChange={(event) => setNote(event.target.value)}
            placeholder="Anything else for this change? (optional)"
            disabled={disabled}
            aria-label="Extra instructions for applying the improvements"
          />
          <div className="assistant-apply-row">
            {canApply === 'owner' ? (
              <>
                <button type="button" className="vk-btn vk-btn-primary" disabled={disabled || picked.length === 0}
                  onClick={() => onApply(picked, note, 'NEW_VERSION')}
                  title="Copy this version and apply the changes there; the original stays as it is">
                  Apply as new version
                </button>
                <button type="button" className="vk-btn vk-btn-secondary" disabled={disabled || picked.length === 0}
                  onClick={() => onApply(picked, note, 'THIS_VERSION')}
                  title="Apply the changes to this version; you can undo them afterwards">
                  Apply here
                </button>
              </>
            ) : (
              <button type="button" className="vk-btn vk-btn-primary" disabled={disabled || picked.length === 0}
                onClick={() => onApply(picked, note, 'COPY')}
                title="Add this recipe to your kitchen and apply the changes to your copy">
                Copy to my recipes &amp; apply
              </button>
            )}
          </div>
          <div className="assistant-hint">
            {editorUnsupported
              ? 'You’ll see the exact changes on the recipe page and can review them before they’re applied.'
              : 'The editor opens with the exact changes for you to review before they’re applied.'}
          </div>
        </>
      )}
    </div>
  )
}
