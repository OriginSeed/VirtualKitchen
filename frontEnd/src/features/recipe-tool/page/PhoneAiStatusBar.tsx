import type { ReactNode } from 'react'
import { generationJobKey, isTrackedJobActive, storyboardJobKey, workflowJobKey } from '../jobs/jobTracker'
import { useTrackedJob } from '../jobs/useJobTracker'
import { storyboardProgressBadge } from '../model/storyboardView'
import { workflowHeadline } from '../workflow/model/workflowView'

type PhoneAiStatusBarProps = {
  recipeId: number
  /** Opens AI Recipe Creation, which shows the running workflow's progress or its approval card. */
  onOpenAi: () => void
  /** Opens the recipe's visuals (shown while only a visuals job runs). */
  onOpenVisuals: () => void
}

/**
 * Phones: what AI is doing for this recipe right now, as a bar with one button — writing the recipe, waiting for
 * approval, adding pictures and narration, needing attention, or drawing the visuals. Nothing while AI is idle.
 * Shown on the Recipe Process and inside Edit steps, so the status is never hidden behind the step list.
 */
export default function PhoneAiStatusBar({ recipeId, onOpenAi, onOpenVisuals }: PhoneAiStatusBarProps) {
  const workflow = useTrackedJob(workflowJobKey(recipeId))?.job ?? null
  const storyboard = useTrackedJob(storyboardJobKey(recipeId))
  // A whole flow being written outside AI Recipe Creation (a recipe card applied from the assistant); an AI edit
  // shows its own progress.
  const generation = useTrackedJob(generationJobKey(recipeId))
  const writing = generation && isTrackedJobActive(generation) && generation.requestedMode !== 'EDIT' && generation.job.mode !== 'EDIT'
    ? generation.job : null
  const visualsProgress = isTrackedJobActive(storyboard) && storyboard ? storyboardProgressBadge(storyboard.job) : null

  let tone: '' | ' is-ready' | ' is-attention' = ''
  let text: ReactNode = null
  let action: { label: string; onClick: () => void } | null = null

  switch (workflow?.status) {
    case 'CREATED':
    case 'GENERATING_PROCESS':
      text = <><strong>✨ Writing your recipe… {workflow.progressPercent}%</strong> You can leave this page; it carries on.</>
      action = { label: 'Progress', onClick: onOpenAi }
      break
    case 'WAITING_FOR_APPROVAL':
      tone = ' is-ready'
      text = workflow.selectedTasks.includes('PROCESS')
        ? <><strong>✨ AI draft ready.</strong> Check the steps, then approve to add pictures and narration.</>
        : <><strong>✨ Waiting for your approval.</strong> AI creates what you picked from the steps as they are when you approve.</>
      action = { label: 'Approve…', onClick: onOpenAi }
      break
    case 'RUNNING_DOWNSTREAM_TASKS':
      text = <><strong>✨ Adding pictures and narration… {workflow.progressPercent}%</strong> You can keep editing.</>
      action = { label: 'Progress', onClick: onOpenAi }
      break
    case 'PARTIALLY_COMPLETED':
    case 'FAILED':
      tone = ' is-attention'
      text = <><strong>⚠ {workflowHeadline(workflow).title}.</strong> Some parts didn’t finish; you can retry them.</>
      action = { label: 'Details', onClick: onOpenAi }
      break
    default:
      if (writing) {
        text = <><strong>✨ Writing your recipe… {writing.progressPercent}%</strong> You can leave this page; it carries on.</>
      } else if (visualsProgress) {
        text = <><strong>🎞️ Drawing the step pictures… {visualsProgress}</strong></>
        action = { label: 'View', onClick: onOpenVisuals }
      }
  }

  if (!text) return null
  return (
    <div className={`phone-ai-bar${tone}`} role="status">
      <span className="phone-ai-bar-text">{text}</span>
      {action && <button type="button" className="vk-btn vk-btn-primary vk-btn-sm" onClick={action.onClick}>{action.label}</button>}
    </div>
  )
}
