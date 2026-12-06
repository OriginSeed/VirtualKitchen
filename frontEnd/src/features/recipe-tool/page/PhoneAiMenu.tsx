import { useState } from 'react'
import { Link } from 'react-router-dom'
import BottomSheet from '../../../shared/components/BottomSheet'
import type { RecipeAiTaskType } from '../../../types/recipeAiWorkflow'
import { isTrackedJobActive, isWorkflowOpen, storyboardJobKey, workflowJobKey } from '../jobs/jobTracker'
import { useJobsFinishedSignal, useTrackedJob } from '../jobs/useJobTracker'
import { storyboardProgressBadge } from '../model/storyboardView'
import { useAiCredit } from '../workflow/components/AiCreditBadge'
import { IDLE_WORKFLOW_BADGE, workflowBadge, workflowHeadline } from '../workflow/model/workflowView'

type PhoneAiMenuProps = {
  recipeId: number
  /** Opens AI Recipe Creation with `tasks` pre-ticked (or showing the running workflow's progress). */
  onOpenAi: (tasks?: RecipeAiTaskType[]) => void
  /** Opens the recipe's visuals. */
  onOpenVisuals: () => void
  /** Opens "Create or edit flow with AI" (Override with new flow / Edit current flow), as on a computer. */
  onOpenFlow: () => void
  /** The button's look: a page button (Recipe Process) or a compact header button (Edit steps). */
  variant?: 'page' | 'header'
}

type MenuEntry = { icon: string; label: string; description: string; trailing?: string | null; onSelect: () => void }

/**
 * Phones: the editor's "✨ AI Generate" menu as a bottom sheet — the running AI Recipe Creation first, then Create or
 * Edit Flow, Visualize, Narration, Do Everything and View Visuals, with the AI credit balance. The button shows what AI
 * is doing right now.
 */
export default function PhoneAiMenu({ recipeId, onOpenAi, onOpenVisuals, onOpenFlow, variant = 'page' }: PhoneAiMenuProps) {
  const [open, setOpen] = useState(false)
  const credits = useAiCredit(useJobsFinishedSignal())
  const workflow = useTrackedJob(workflowJobKey(recipeId))?.job ?? null
  const storyboard = useTrackedJob(storyboardJobKey(recipeId))
  const visualsProgress = isTrackedJobActive(storyboard) && storyboard ? storyboardProgressBadge(storyboard.job) : null

  const workflowShown = workflow != null
    && (isWorkflowOpen(workflow) || workflow.status === 'PARTIALLY_COMPLETED' || workflow.status === 'FAILED')
  const badge = workflowShown ? workflowBadge(workflow) : visualsProgress ? '✨ Visualizing…' : null
  const busy = badge != null && badge !== IDLE_WORKFLOW_BADGE

  const run = (action: () => void) => () => {
    setOpen(false)
    action()
  }

  const entries: MenuEntry[] = [
    {
      icon: '🧭', label: 'Create or Edit Flow',
      description: 'Replace the flow with a new one from text, or describe a change to the current one',
      onSelect: run(onOpenFlow),
    },
    {
      icon: '🎞️', label: 'Visualize',
      description: 'Draw the recipe as one image of panels and put them on its steps',
      trailing: visualsProgress,
      onSelect: run(() => onOpenAi(['VISUALS'])),
    },
    {
      icon: '🔊', label: 'Narration',
      description: 'Read each step’s summary aloud',
      onSelect: run(() => onOpenAi(['NARRATION'])),
    },
    {
      icon: '✨', label: 'Do Everything',
      description: 'Flow from text, then visuals and narration',
      onSelect: run(() => onOpenAi(['PROCESS', 'VISUALS', 'NARRATION'])),
    },
  ]

  return (
    <>
      <button
        type="button"
        className={variant === 'header'
          ? `step-list-header-btn phone-ai-menu-header-btn${busy ? ' is-busy' : ''}`
          : `rp-button phone-ai-menu-btn${busy ? ' is-busy' : ''}`}
        aria-label={busy ? `AI Generate: ${badge}` : 'AI Generate: flow, visuals, narration and progress'}
        aria-haspopup="dialog"
        onClick={() => setOpen(true)}
      >
        {busy ? badge : variant === 'header' ? '✨ Generate' : <><span aria-hidden>✨</span> AI Generate</>}
      </button>

      {open && (
        <BottomSheet title="✨ AI Generate" onClose={() => setOpen(false)}>
          <div className="phone-ai-menu">
            {workflowShown && (
              <>
                <MenuRow
                  icon="⏳"
                  label="AI Recipe Creation"
                  description={workflowHeadline(workflow).title}
                  trailing={isWorkflowOpen(workflow) && workflow.status !== 'WAITING_FOR_APPROVAL' ? `${workflow.progressPercent}%` : null}
                  onSelect={run(() => onOpenAi())}
                  highlight
                />
                <hr className="phone-ai-menu-divider" />
              </>
            )}
            <p className="phone-ai-menu-heading">Generate with AI</p>
            {entries.map((entry) => <MenuRow key={entry.label} {...entry} />)}
            <hr className="phone-ai-menu-divider" />
            <MenuRow
              icon="🖼️"
              label="View Visuals"
              description="See the recipe’s visuals, update them or redo them"
              trailing={visualsProgress}
              onSelect={run(onOpenVisuals)}
            />
            {credits && (
              <>
                <hr className="phone-ai-menu-divider" />
                <div className={`phone-ai-menu-credits${credits.isLow ? ' is-low' : ''}`}>
                  <span>AI credits</span>
                  <strong>⚡ {credits.credit.availableBalance}</strong>
                </div>
                {credits.isLow && (
                  <p className="phone-ai-menu-note">Running low: AI drops to a lower quality level.</p>
                )}
                <Link className="vk-btn vk-btn-secondary" to="/kitchen/credits"
                  style={{ width: '100%', minHeight: 44, justifyContent: 'center', marginTop: 8 }}>
                  ⚡ Buy credits
                </Link>
              </>
            )}
          </div>
        </BottomSheet>
      )}
    </>
  )
}

function MenuRow({ icon, label, description, trailing, onSelect, highlight = false }: MenuEntry & { highlight?: boolean }) {
  return (
    <button type="button" className={`phone-ai-menu-row${highlight ? ' is-highlight' : ''}`} onClick={onSelect}>
      <span className="phone-ai-menu-icon" aria-hidden>{icon}</span>
      <span className="phone-ai-menu-text">
        <strong>{label}</strong>
        <small>{description}</small>
      </span>
      {trailing && <span className="phone-ai-menu-trailing">{trailing}</span>}
    </button>
  )
}
