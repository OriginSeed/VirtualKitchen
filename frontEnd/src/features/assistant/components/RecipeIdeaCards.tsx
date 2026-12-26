import type { RecipeIdea, RecipeIdeaSource } from '../../../api/assistantApi'

const SOURCE_LABELS: Record<RecipeIdeaSource, string> = {
  EXISTING: 'In recipes',
  CLASSIC: 'Classic',
  NEW: 'New idea',
}

type Props = {
  ideas: RecipeIdea[]
  /** Asks the creator for the full process of this idea. */
  onDevelop?: (idea: RecipeIdea) => void
  /** Opens an existing recipe. */
  onOpenRecipe?: (recipeId: number) => void
  /** The button that asks for the idea's full process. */
  developLabel?: string
  disabled?: boolean
}

/** Recipe ideas from the recipe creator: what each dish is and why it fits, with "Develop this" to get its process. */
export default function RecipeIdeaCards({ ideas, onDevelop, onOpenRecipe, developLabel = 'Develop this', disabled = false }: Props) {
  return (
    <div className="creator-ideas">
      {ideas.map((idea) => (
        <div key={idea.id} className="creator-idea">
          <div className="creator-idea-head">
            <span className="creator-idea-title">{idea.title}</span>
            <span className={`creator-idea-source is-${idea.source.toLowerCase()}`}>{SOURCE_LABELS[idea.source]}</span>
          </div>
          {idea.summary && <div className="creator-idea-summary">{idea.summary}</div>}
          {idea.whyItFits && <div className="creator-idea-why"><span aria-hidden>✓ </span>{idea.whyItFits}</div>}
          <div className="creator-idea-actions">
            {onDevelop && (
              <button type="button" className="assistant-chip is-on" disabled={disabled} onClick={() => onDevelop(idea)}>
                {developLabel} →
              </button>
            )}
            {idea.recipeId != null && onOpenRecipe && (
              <button type="button" className="assistant-chip" onClick={() => onOpenRecipe(idea.recipeId as number)}>
                Open recipe
              </button>
            )}
          </div>
        </div>
      ))}
    </div>
  )
}
