import type { CreatePhase } from './useCreateRecipe'

const AI_STAGES: { phase: CreatePhase; label: string }[] = [
  { phase: 'saving', label: 'Saving your recipe' },
  { phase: 'starting', label: 'Starting AI on the steps' },
]

/** What the Create page shows while the recipe is being created: it takes a few seconds, then the recipe opens. */
export default function CreatingCard({ phase, title }: { phase: CreatePhase; title: string }) {
  const stages = phase === 'importing' ? [{ phase, label: 'Adding the steps from your file' }] : AI_STAGES
  const current = stages.findIndex((stage) => stage.phase === phase)
  return (
    <div className="creating-card" role="status">
      <span className="creating-spinner" aria-hidden="true" />
      <h2>Creating {title ? `“${title}”` : 'your recipe'}…</h2>
      <ul>
        {stages.map((stage, index) => (
          <li key={stage.phase} className={index < current ? 'is-done' : index === current ? 'is-current' : undefined}>
            <span aria-hidden="true">{index < current ? '✓' : '•'}</span> {stage.label}
          </li>
        ))}
      </ul>
      <p>Your recipe opens by itself in a moment.</p>
    </div>
  )
}
