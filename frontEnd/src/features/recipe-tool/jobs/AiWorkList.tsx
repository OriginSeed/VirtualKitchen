import { Link } from 'react-router-dom'
import { recipeToolPath } from '../recipeToolRoutes'
import { recipesWithAiWork } from './activeJobsSummary'
import { useActiveJobs } from './useActiveJobs'
import './AiWorkList.css'

/** The Kitchen home's "AI in progress": each recipe AI is making now, or whose steps wait for the user's check. */
export default function AiWorkList({ nameOf }: { nameOf: (recipeId: number) => string | undefined }) {
  const recipes = recipesWithAiWork(useActiveJobs())
  if (recipes.length === 0) return null
  return (
    <section className="ai-work" aria-label="AI in progress">
      {recipes.map(({ recipeId, waitingForApproval }) => (
        <Link key={recipeId} to={recipeToolPath(recipeId, 'process')} className={`ai-work-item${waitingForApproval ? ' needs-check' : ''}`}>
          <span className="ai-work-dot" aria-hidden="true" />
          <span className="ai-work-text">
            <strong>{nameOf(recipeId) ?? 'Your recipe'}</strong>
            <span>{waitingForApproval ? 'The steps are ready for you to check' : 'AI is working on it. You can leave this page'}</span>
          </span>
          <span className="ai-work-action">{waitingForApproval ? 'Check the steps' : 'See progress'} →</span>
        </Link>
      ))}
    </section>
  )
}
