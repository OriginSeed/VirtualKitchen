import type { AddToMyRecipes } from './useAddToMyRecipes'

type AddToMyRecipesButtonProps = {
  action: AddToMyRecipes
  className?: string
}

/** A reader's way out of read mode: "Add to my recipes", or "Open your copy" once they already have one. */
export default function AddToMyRecipesButton({ action, className }: AddToMyRecipesButtonProps) {
  const hasCopy = action.existingCopyId != null
  const label = hasCopy ? 'Open your copy' : action.adding ? 'Adding…' : 'Add to my recipes'
  return (
    <button
      type="button"
      className={className}
      onClick={() => (hasCopy ? action.openCopy() : void action.add())}
      // Wait until we know whether a copy exists, so a quick click never makes a duplicate.
      disabled={action.adding || action.existingCopyId === undefined}
      aria-label={label}
      title={hasCopy
        ? 'You already added this recipe: open your copy'
        : 'Add your own private copy, which you can change'}
    >
      <span aria-hidden>{hasCopy ? '✓' : '+'}</span>
      <span className="hidden md:inline"> {label}{hasCopy ? ' →' : ''}</span>
    </button>
  )
}
