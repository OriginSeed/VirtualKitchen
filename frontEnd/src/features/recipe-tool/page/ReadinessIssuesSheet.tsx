import BottomSheet from '../../../shared/components/BottomSheet'
import { useRecipeReadiness } from '../session/useRecipeReadiness'
import './ReadinessIssuesSheet.css'

/**
 * Phones: the recipe's readiness issues as a list. The editor (where each issue's "Show me" leads on larger
 * screens) isn't available on phones, so this lists what to fix instead of navigating to a notice.
 */
export default function ReadinessIssuesSheet({ onClose }: { onClose: () => void }) {
  const readiness = useRecipeReadiness()
  const blockers = readiness?.blockers ?? []
  const warnings = readiness?.warnings ?? []

  return (
    <BottomSheet title="Recipe readiness" onClose={onClose}>
      {blockers.length === 0 && warnings.length === 0 ? (
        <p className="rt-issues-ready">✓ Ready to cook. Nothing needs fixing.</p>
      ) : (
        <>
          <p className="rt-issues-summary">
            {blockers.length > 0
              ? `${blockers.length} ${blockers.length === 1 ? 'issue blocks' : 'issues block'} cooking and ordering.`
              : 'Only warnings: cooking and ordering are available.'}
          </p>
          <ul className="rt-issues-list">
            {[...blockers, ...warnings].map((issue, index) => (
              <li
                key={`${issue.code}-${issue.processId}-${issue.nodeId}-${index}`}
                className={`rt-issue ${issue.severity === 'BLOCKER' ? 'is-blocker' : 'is-warning'}`}
              >
                <span aria-hidden="true">{issue.severity === 'BLOCKER' ? '✖' : '⚠'}</span>
                <span>
                  {issue.message}
                  <span className="vk-sr-only">{issue.severity === 'BLOCKER' ? ' (must be fixed)' : ' (warning)'}</span>
                </span>
              </li>
            ))}
          </ul>
          <p className="rt-issues-hint">Fixing steps needs a tablet or computer for now: open this recipe there.</p>
        </>
      )}
    </BottomSheet>
  )
}
