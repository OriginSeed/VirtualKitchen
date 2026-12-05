import { Link } from 'react-router-dom'
import type { RecipeAiTaskType } from '../../../../types/recipeAiWorkflow'
import { useAiCredit } from '../../workflow/components/AiCreditBadge'
import { useJobsFinishedSignal } from '../../jobs/useJobTracker'
import { IDLE_WORKFLOW_BADGE } from '../../workflow/model/workflowView'
import ToolbarMenu, { MenuDivider, MenuHeading, MenuItem } from './ToolbarMenu'

/**
 * The recipe-level AI actions the Recipe Editor (RecipeEditorView) owns — AI Recipe Creation and
 * "Edit with AI" — handed down to the canvas's top bar so every AI action lives in one menu.
 */
export type RecipeAiActions = {
  /** Opens AI Recipe Creation; `tasks` pre-ticks what AI should create (it shows its progress instead while one runs). */
  onOpenAiCreation: (tasks?: RecipeAiTaskType[]) => void
  /** Opens "Edit with AI" for the open process — omitted while it has nothing to edit. */
  onOpenAiEdit?: () => void
  /** AI Recipe Creation's state while it needs showing (running, waiting for approval, needs attention). */
  status?: { badge: string; title: string } | null
  /** An AI generation/edit job running for this recipe. */
  generationProgress?: { percent: number; stageLabel: string } | null
  /** The recipe storyboard: opens its dialog; `progress` (e.g. "2/4") while one is being generated. */
  storyboard?: { onOpen: () => void; progress: string | null }
}

type AiActionsMenuProps = {
  recipeActions?: RecipeAiActions
}

/**
 * "✨ AI Generate": every AI operation of the Recipe Editor in one menu, with the user's AI credit balance —
 * credits sit here because only these actions spend them. The button itself reflects what AI is
 * doing right now (AI Recipe Creation's badge, or a running generation/visuals job).
 */
export default function AiActionsMenu({ recipeActions }: AiActionsMenuProps) {
  // Refetch the credit balance whenever a background AI job finishes (it charged or refunded credits).
  const jobsFinishedSignal = useJobsFinishedSignal()
  const credits = useAiCredit(jobsFinishedSignal)
  if (!recipeActions) return null

  const { status, generationProgress, storyboard } = recipeActions ?? {}
  const busyLabel = status?.badge
    ?? (generationProgress ? `✨ ${generationProgress.percent}%` : null)
    ?? (storyboard?.progress ? '✨ Visualizing…' : null)
  const busy = busyLabel != null && busyLabel !== IDLE_WORKFLOW_BADGE
  const buttonTitle = status?.title
    ? `AI Recipe Creation — ${status.title}`
    : generationProgress
      ? `Generating with AI — ${generationProgress.stageLabel}`
      : (storyboard?.progress ? 'Visualizing the recipe' : 'AI Generate: create the flow, visuals and narration, and track progress')

  return (
    <ToolbarMenu
      ariaLabel="AI Generate: flow, visuals, narration and progress"
      title={buttonTitle}
      placement="bottom-end"
      width={286}
      buttonClassName={`recipe-topbar-button is-ai${busy ? ' is-busy' : ''}`}
      label={
        <>
          {busy ? <span>{busyLabel}</span> : (
            <span>✨ <span className="recipe-topbar-label-long">AI Generate</span><span className="recipe-topbar-label-short">Generate</span></span>
          )}
          {credits && (
            <span className={`recipe-topbar-ai-credits${credits.isLow ? ' is-low' : ''}`} title={credits.description}>
              ⚡{credits.credit.availableBalance}
            </span>
          )}
          <span aria-hidden className="recipe-topbar-caret">▾</span>
        </>
      }
    >
      <>
        {status && recipeActions && (
          <>
            <MenuItem
              icon="⏳"
              label="AI Recipe Creation"
              description={status.title}
              onSelect={() => recipeActions.onOpenAiCreation()}
            />
            <MenuDivider />
          </>
        )}
        {recipeActions && (
          <>
            <MenuHeading>Generate with AI</MenuHeading>
            <MenuItem
              icon="🧭"
              label="Create Flow from Text"
              description="Turn your recipe text into steps, with a spoken summary per step"
              onSelect={() => recipeActions.onOpenAiCreation(['PROCESS'])}
            />
            {recipeActions.onOpenAiEdit && (
              <MenuItem
                icon="✏️"
                label="Edit Process with AI"
                description="Describe a change to this process"
                trailing={generationProgress ? `${generationProgress.percent}%` : undefined}
                onSelect={recipeActions.onOpenAiEdit}
              />
            )}
            <MenuItem
              icon="🎞️"
              label="Visualize"
              description="Draw the recipe as one image of panels and put them on its steps"
              trailing={storyboard?.progress ?? undefined}
              onSelect={() => recipeActions.onOpenAiCreation(['VISUALS'])}
            />
            <MenuItem
              icon="🔊"
              label="Narration"
              description="Read each step's summary aloud"
              onSelect={() => recipeActions.onOpenAiCreation(['NARRATION'])}
            />
            <MenuItem
              icon="✨"
              label="Do Everything"
              description="Flow from text, then visuals and narration"
              onSelect={() => recipeActions.onOpenAiCreation(['PROCESS', 'VISUALS', 'NARRATION'])}
            />
          </>
        )}
        {storyboard && (
          <>
            <MenuDivider />
            <MenuItem
              icon="🖼️"
              label="View Visuals"
              description="See the recipe's visuals, update them or redo them"
              trailing={storyboard.progress ?? undefined}
              onSelect={storyboard.onOpen}
            />
          </>
        )}
        {credits && (
          <>
            <MenuDivider />
            <div className={`recipe-toolbar-menu-footer${credits.isLow ? ' is-low' : ''}`} title={credits.description}>
              <span>AI credits</span>
              <strong>⚡ {credits.credit.availableBalance}</strong>
            </div>
            {/* Shown, not only in the tooltip: touch screens have no hover. */}
            {/* Shown, not only in the tooltip: touch screens have no hover. */}
            {credits.isLow && (
              <p className="recipe-toolbar-menu-note">Running low: AI drops to a lower quality level.</p>
            )}
            <div style={{ padding: '0 10px 8px' }}>
              <Link className="vk-btn vk-btn-secondary vk-btn-sm" to="/kitchen/credits" style={{ width: '100%', justifyContent: 'center' }}>
                ⚡ Buy credits
              </Link>
            </div>
          </>
        )}
      </>
    </ToolbarMenu>
  )
}
