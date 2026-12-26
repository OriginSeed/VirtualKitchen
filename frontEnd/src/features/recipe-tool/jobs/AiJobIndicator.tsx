import { Link } from 'react-router-dom'
import { recipeToolPath } from '../recipeToolRoutes'
import { summarizeActiveJobs } from './activeJobsSummary'
import { useActiveJobs } from './useActiveJobs'
import './AiJobIndicator.css'

/**
 * A small navbar pill while AI work runs in the background, so the user knows it is still going, and when a recipe
 * waits for their check, wherever they are in the app.
 */
export default function AiJobIndicator() {
  const summary = summarizeActiveJobs(useActiveJobs())
  if (summary.count === 0 || summary.recipeId == null) return null
  return (
    <Link
      to={recipeToolPath(summary.recipeId, 'process')}
      className={`ai-job-indicator${summary.needsReview ? ' needs-review' : ''}`}
      title={summary.needsReview ? 'Open the recipe to check its steps' : 'Open the recipe the AI is working on'}
      aria-live="polite"
    >
      <span className="ai-job-indicator-dot" aria-hidden="true" />
      <span className="ai-job-indicator-label">{summary.label}</span>
    </Link>
  )
}
