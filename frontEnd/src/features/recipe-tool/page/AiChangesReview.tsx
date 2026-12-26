import { useId } from 'react'
import type { PendingProcessEdit } from '../workflow/useAiProcessEdit'
import '../styles/modals.css'
import './MakingRecipeCard.css'

type AiChangesReviewProps = {
  changes: PendingProcessEdit
  onUse: () => void
  onDrop: () => void
  /** Closes the dialog without deciding; the changes stay ready. */
  onLater: () => void
}

/** The exact changes Ask AI would make to the steps, before any of them is made. */
export default function AiChangesReview({ changes, onUse, onDrop, onLater }: AiChangesReviewProps) {
  const titleId = useId()
  const question = changes.clarification
  return (
    <div className="flow-canvas-export-modal-overlay">
      <div className="flow-canvas-export-modal" role="dialog" aria-modal="true" aria-labelledby={titleId}
        style={{ width: 'min(520px, calc(100vw - 32px))' }}
        onKeyDown={(event) => { if (event.key === 'Escape') onLater() }}>
        <div className="flow-modal-scroll-body" style={{ padding: '18px 20px', fontSize: 14, lineHeight: 1.5, color: 'var(--flow-text)' }}>
          <h2 id={titleId} style={{ margin: 0, fontSize: 17, fontWeight: 800 }}>
            {question ? 'AI needs a bit more detail' : 'Check the changes'}
          </h2>
          <p style={{ margin: '8px 0 0' }}>{question ?? changes.summary}</p>
          {!question && changes.changes.length > 0 && (
            <ul className="ai-changes-list">
              {changes.changes.map((change, index) => <li key={index}>{change}</li>)}
            </ul>
          )}
          {!question && (
            <p style={{ margin: '10px 0 0', color: 'var(--flow-text-muted)', fontSize: 13 }}>Everything else stays as it is. You can undo this.</p>
          )}
          <div className="making-card-actions" style={{ marginTop: 16 }}>
            {question ? (
              <button type="button" className="vk-btn vk-btn-primary" onClick={onDrop}>Ask again</button>
            ) : (
              <>
                <button type="button" className="vk-btn vk-btn-primary" onClick={onUse}>Use these changes</button>
                <button type="button" className="vk-btn vk-btn-secondary" onClick={onDrop}>Don’t use them</button>
                <button type="button" className="vk-btn vk-btn-ghost" onClick={onLater}>Later</button>
              </>
            )}
          </div>
        </div>
      </div>
    </div>
  )
}
