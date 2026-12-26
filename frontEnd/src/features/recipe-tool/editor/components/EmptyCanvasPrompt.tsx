import '../styles/EmptyCanvasPrompt.css'

/**
 * Shown over an empty canvas, so a first-time user knows how to begin: add a step, add a check (condition),
 * or ask AI to write the steps.
 */
export default function EmptyCanvasPrompt({ isPreparation, onAddStep, onAddCondition, onAskAi }: {
  isPreparation: boolean
  onAddStep: () => void
  onAddCondition: () => void
  /** Omitted in the Preparation, which AI writes together with the main steps. */
  onAskAi?: () => void
}) {
  return (
    <div className="empty-canvas-prompt" role="region" aria-label="Start building this process">
      <div className="empty-canvas-card">
        <div className="empty-canvas-icon" aria-hidden="true">{isPreparation ? '🥣' : '🍳'}</div>
        <h3>{isPreparation ? 'No preparation steps yet' : 'Start your recipe’s cooking steps'}</h3>
        <p>
          {isPreparation
            ? 'Prepare components (a sauce, a dough, chopped vegetables) here; the main process uses what they produce.'
            : 'Each step is one action — chop, boil, mix. Add a condition when the cook has to check something, like “Is the pasta al dente?”.'}
        </p>
        <div className="empty-canvas-actions">
          {onAskAi && (
            <button type="button" className="empty-canvas-button is-primary" onClick={onAskAi}>
              ✨ Ask AI to write them
            </button>
          )}
          <button type="button" className={`empty-canvas-button${onAskAi ? '' : ' is-primary'}`} onClick={onAddStep}>
            ▭ Add first step
          </button>
          <button type="button" className="empty-canvas-button" onClick={onAddCondition}>
            ◇ Add a condition
          </button>
        </div>
        <p className="empty-canvas-hint">Connect steps by dragging from one node’s edge to the next. Press <kbd>?</kbd> for shortcuts.</p>
      </div>
    </div>
  )
}
