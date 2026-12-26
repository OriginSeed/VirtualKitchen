import BottomSheet from '../../../shared/components/BottomSheet'
import { useRecipeReadiness } from '../session/useRecipeReadiness'
import type { ReadinessIssue } from '../model/recipeReadiness'
import { itemAnchorId } from '../view/model/recipeView'
import './ReadinessIssuesSheet.css'

/**
 * Phones: what is left to finish in the recipe, as a list. Larger screens show each one on the canvas instead.
 */
export default function ReadinessIssuesSheet({ onClose, onEditSteps }: { onClose: () => void; onEditSteps: () => void }) {
  const readiness = useRecipeReadiness()
  const blockers = readiness?.blockers ?? []
  const warnings = readiness?.warnings ?? []

  // An issue about a step shown on the Recipe Process page: close the sheet and scroll to that step.
  const anchorOf = (issue: ReadinessIssue) => {
    if (issue.processId == null || !issue.nodeId) return null
    const element = document.getElementById(itemAnchorId(issue.processId, issue.nodeId))
    return element && element.offsetParent !== null ? element : null
  }
  const showStep = (element: HTMLElement) => {
    onClose()
    requestAnimationFrame(() => {
      element.scrollIntoView({ behavior: 'smooth', block: 'center' })
      element.classList.add('rt-issue-target')
      window.setTimeout(() => element.classList.remove('rt-issue-target'), 2400)
    })
  }

  return (
    <BottomSheet title="To finish" onClose={onClose}>
      {blockers.length === 0 && warnings.length === 0 ? (
        <p className="rt-issues-ready">✓ Ready to cook. Nothing needs fixing.</p>
      ) : (
        <>
          <p className="rt-issues-summary">
            {blockers.length > 0
              ? `${blockers.length} ${blockers.length === 1 ? 'thing' : 'things'} to finish before you can cook this.`
              : 'Ready to cook. These are only worth a look.'}
          </p>
          <ul className="rt-issues-list">
            {[...blockers, ...warnings].map((issue, index) => {
              const target = anchorOf(issue)
              const content = (
                <>
                  <span aria-hidden="true">{issue.severity === 'BLOCKER' ? '✖' : '⚠'}</span>
                  <span className="rt-issue-text">
                    {issue.message}
                    <span className="vk-sr-only">{issue.severity === 'BLOCKER' ? ' (must be fixed)' : ' (warning)'}</span>
                  </span>
                  {target && <span className="rt-issue-go" aria-hidden="true">Show ›</span>}
                </>
              )
              const className = `rt-issue ${issue.severity === 'BLOCKER' ? 'is-blocker' : 'is-warning'}`
              return (
                <li key={`${issue.code}-${issue.processId}-${issue.nodeId}-${index}`}>
                  {target
                    ? <button type="button" className={`${className} is-link`} onClick={() => showStep(target)}>{content}</button>
                    : <div className={className}>{content}</div>}
                </li>
              )
            })}
          </ul>
          <button type="button" className="vk-btn vk-btn-primary rt-issues-edit" onClick={onEditSteps}>✏️ Fix in Edit steps</button>
        </>
      )}
    </BottomSheet>
  )
}
