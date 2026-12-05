import { useState } from 'react'
import type { RecipeDraft } from '../../../api/assistantApi'
import { draftMeta, draftToRecipeText, ingredientLine } from '@vk/core/recipe/creator/draftToCreateRecipe'
import { userHas } from '../model/creatorOptions'

type Props = {
  draft: RecipeDraft
  /** Only the newest draft offers Create; earlier ones start collapsed. */
  latest: boolean
  /** Ingredients the user said they have, highlighted in the list. */
  have: string[]
  onRefine?: () => void
  onCreate?: (draft: RecipeDraft) => void
  disabled?: boolean
}

/** A recipe as the creator chat has worked it out: ingredients, steps and tips, ready to refine or create. */
export default function RecipeDraftCard({ draft, latest, have, onRefine, onCreate, disabled = false }: Props) {
  const [expanded, setExpanded] = useState(latest)
  // A newer draft arrived: this one folds away (and the newest one opens).
  const [wasLatest, setWasLatest] = useState(latest)
  if (wasLatest !== latest) {
    setWasLatest(latest)
    setExpanded(latest)
  }
  const [copied, setCopied] = useState(false)
  const meta = draftMeta(draft)
  const haveCount = have.length > 0 ? draft.ingredients.filter((i) => userHas(i, have)).length : 0

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(`${draft.title}\n\n${draftToRecipeText(draft)}`)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1500)
    } catch {
      // Clipboard unavailable (permissions or insecure context): nothing to do.
    }
  }

  if (!expanded) {
    return (
      <button type="button" className="creator-draft is-collapsed" onClick={() => setExpanded(true)}>
        <span aria-hidden>📝</span>
        <span className="creator-draft-title">{draft.title}</span>
        <span className="creator-draft-badge">{latest ? 'Show recipe' : 'Earlier version'}</span>
      </button>
    )
  }

  return (
    <div className={`creator-draft${latest ? ' is-latest' : ''}`}>
      <div className="creator-draft-head">
        <div style={{ minWidth: 0 }}>
          <div className="creator-draft-title">{draft.title}</div>
          {meta && <div className="creator-draft-meta">{meta}</div>}
        </div>
        {!latest && (
          <button type="button" className="creator-draft-collapse" onClick={() => setExpanded(false)} aria-label="Collapse">▴</button>
        )}
      </div>
      {draft.description && <p className="creator-draft-description">{draft.description}</p>}

      <div className="assistant-suggestions-heading">
        Ingredients{haveCount > 0 ? ` · you have ${haveCount} of ${draft.ingredients.length}` : ''}
      </div>
      <ul className="creator-draft-ingredients">
        {draft.ingredients.map((ingredient, index) => {
          const owned = have.length > 0 && userHas(ingredient, have)
          return (
            <li key={`${ingredient.name}-${index}`} className={owned ? 'is-have' : undefined}>
              {ingredientLine(ingredient)}
              {owned && <span className="creator-have-tag">you have</span>}
            </li>
          )
        })}
      </ul>

      <div className="assistant-suggestions-heading">Steps</div>
      <ol className="creator-draft-steps">
        {draft.steps.map((step, index) => <li key={index}>{step}</li>)}
      </ol>

      {draft.tips.length > 0 && (
        <>
          <div className="assistant-suggestions-heading">Tips</div>
          <ul className="creator-draft-tips">
            {draft.tips.map((tip, index) => <li key={index}>{tip}</li>)}
          </ul>
        </>
      )}

      <div className="creator-draft-actions">
        {latest && onCreate && (
          <button type="button" className="vk-btn vk-btn-primary" disabled={disabled} onClick={() => onCreate(draft)}>
            ✨ Create this recipe
          </button>
        )}
        {latest && onRefine && (
          <button type="button" className="vk-btn vk-btn-secondary" disabled={disabled} onClick={onRefine}>Refine</button>
        )}
        {!latest && onCreate && (
          <button type="button" className="vk-btn vk-btn-secondary" disabled={disabled} onClick={() => onCreate(draft)}>
            Create this version
          </button>
        )}
        <button type="button" className="assistant-chip" onClick={() => void copy()}>{copied ? 'Copied ✓' : 'Copy'}</button>
      </div>
    </div>
  )
}
