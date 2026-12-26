import { useEffect, useState } from 'react'
import { RecipeAiWorkflowApi } from '../../../api/recipeAiWorkflowApi'
import type { RecipeAiWorkflowEstimate } from '../../../types/recipeAiWorkflow'
import type { ReadinessIssue } from '../model/recipeReadiness'
import { useRecipeReadiness } from '../session/useRecipeReadiness'
import { useRecipeSession } from '../session/sessionContext'
import { useRecipeAiWorkflow } from '../workflow/useRecipeAiWorkflow'
import { creditHint, type MakingRecipe, type MakingStageState } from '../workflow/model/makingRecipe'
import { secondsUntil } from '../workflow/model/workflowView'
import './MakingRecipeCard.css'

type MakingRecipeCardProps = {
  recipeId: number
  making: MakingRecipe
  /** Closes the card; AI keeps working and the header shows a small pill instead. */
  onClose: () => void
  /** Shows something in the steps that has to be finished before pictures and voice can be made. */
  onShowIssue: (issue: ReadinessIssue) => void
}

const STAGE_ICON: Record<MakingStageState, string> = { done: '✓', now: '●', next: '○', failed: '!' }
const STAGE_WORD: Record<MakingStageState, string> = { done: 'done', now: 'now', next: 'to come', failed: 'didn’t finish' }

/** What the pictures and voice would cost, asked once the steps on screen are saved and again after each later save. */
function useApprovalEstimate(recipeId: number, workflowId: string, enabled: boolean) {
  const session = useRecipeSession()
  const [estimate, setEstimate] = useState<RecipeAiWorkflowEstimate | null>(null)
  const saved = !session?.anyDirty
  const revision = session?.getPersistedRevision() ?? 0
  useEffect(() => {
    if (!enabled || !saved) return undefined
    const controller = new AbortController()
    RecipeAiWorkflowApi.estimateApproval(recipeId, workflowId, controller.signal)
      .then(setEstimate)
      .catch(() => {}) // the button simply shows no cost
    return () => controller.abort()
  }, [recipeId, workflowId, enabled, saved, revision])
  return estimate
}

/**
 * "Making your recipe": where AI is with this recipe, at the top of its page. It asks for one thing only, to look over
 * the steps before pictures and voice are made from them.
 */
export default function MakingRecipeCard({ recipeId, making, onClose, onShowIssue }: MakingRecipeCardProps) {
  const ai = useRecipeAiWorkflow(recipeId)
  const readiness = useRecipeReadiness()
  const checking = making.phase === 'check'
  const estimate = useApprovalEstimate(recipeId, making.workflowId, checking && making.ready && making.addsMedia)
  const cost = creditHint(estimate)
  const blockers = checking && making.ready && making.addsMedia ? readiness?.blockers ?? [] : []

  // A clock only while a retry is held back for a few seconds.
  const [now, setNow] = useState(() => Date.now())
  const heldBack = making.failures.some((failure) => secondsUntil(failure.availableAt, now) > 0)
  useEffect(() => {
    if (!heldBack) return undefined
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [heldBack])

  const close = () => {
    if (making.phase === 'done') void ai.dismiss()
    onClose()
  }

  return (
    <section className={`making-card is-${making.phase}`} aria-label={making.title}>
      <div className="making-card-head">
        <h2>{making.title}</h2>
        <button type="button" className="making-card-close" onClick={close}
          aria-label={making.percent === null ? 'Close' : 'Close: AI keeps working'} title="Close">✕</button>
      </div>

      <ol className="making-stages">
        {making.stages.map((stage) => (
          <li key={stage.id} className={`is-${stage.state}`} aria-current={stage.state === 'now' ? 'step' : undefined}>
            <span className="making-stage-icon" aria-hidden="true">{STAGE_ICON[stage.state]}</span>
            {stage.label}<span className="vk-sr-only">: {STAGE_WORD[stage.state]}</span>
          </li>
        ))}
      </ol>

      {making.percent !== null && (
        <div className="making-progress" role="progressbar" aria-label="Progress" aria-valuemin={0} aria-valuemax={100} aria-valuenow={making.percent}>
          <span style={{ width: `${making.percent}%` }} />
        </div>
      )}

      <p className="making-card-message" role="status">
        {blockers.length > 0
          ? `First finish ${blockers.length === 1 ? 'one thing' : `${blockers.length} things`} in the steps: ${blockers[0].message}`
          : checking && !making.ready ? 'Putting the steps into your recipe…' : making.message}
      </p>
      {ai.connectionLost && <p className="making-card-message">Connection lost. Trying again…</p>}
      {(ai.error ?? ai.pollError) && <p className="making-card-error" role="alert">{ai.error ?? ai.pollError}</p>}

      {(checking || making.failures.length > 0 || making.phase === 'failed') && (
        <div className="making-card-actions">
          {checking && (blockers.length > 0 ? (
            <button type="button" className="vk-btn vk-btn-primary" onClick={() => onShowIssue(blockers[0])}>Show me</button>
          ) : (
            <button type="button" className="vk-btn vk-btn-primary" disabled={!making.ready || ai.busy !== null} onClick={() => void ai.approve()}>
              {ai.busy === 'approve' ? 'Starting…' : making.isUpdate ? 'Add pictures & voice' : making.addsMedia ? 'Looks good, add pictures & voice' : 'Looks good'}
              {cost && ai.busy !== 'approve' && <span className="making-cost" title="Your AI credits">{cost}</span>}
            </button>
          ))}
          {checking && making.addsMedia && (
            <button type="button" className="vk-btn vk-btn-ghost" disabled={ai.busy !== null} onClick={() => void ai.discard()}
              title="You can add pictures and voice later">
              Just keep the steps
            </button>
          )}
          {making.failures.map((failure) => {
            const wait = secondsUntil(failure.availableAt, now)
            return (
              <button key={failure.task} type="button" className="vk-btn vk-btn-primary" disabled={wait > 0 || ai.busy !== null} onClick={() => void ai.retry(failure.task)}>
                {ai.busy === 'retry' ? 'Starting…' : wait > 0 ? `${failure.label} in ${wait}s` : failure.label}
              </button>
            )
          })}
          {making.phase === 'failed' && (
            <button type="button" className="vk-btn vk-btn-ghost" disabled={ai.busy !== null} onClick={() => void ai.dismiss()}>Not now</button>
          )}
        </div>
      )}
    </section>
  )
}
