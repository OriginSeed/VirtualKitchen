import type { RecipeDetail } from '../../../types/recipe'
import { useRecipeSession } from '../session/sessionContext'
import type { AddToMyRecipes } from './useAddToMyRecipes'
import { useCookMode } from './useCookMode'

type RecipePhoneBarProps = {
  recipe: RecipeDetail
  onAskAi: () => void
  /** Owners only. */
  onEditSteps?: () => void
  /** Readers of someone else's recipe. */
  addToMyRecipes?: AddToMyRecipes | null
}

/** Phones: the recipe's main actions within thumb reach. Everything else is in the header's ⋯ menu. */
export default function RecipePhoneBar({ recipe, onAskAi, onEditSteps, addToMyRecipes }: RecipePhoneBarProps) {
  const session = useRecipeSession()
  const cookMode = useCookMode(recipe.id, { name: recipe.name, isPublic: recipe.visibility === 'PUBLIC', servings: recipe.nutrition?.servings }, addToMyRecipes)
  const hasSteps = session?.getProcesses().some((process) => process.nodes.some((node) => node.kind === 'STEP')) ?? false
  const hasCopy = addToMyRecipes?.existingCopyId != null

  return (
    <>
      <nav className="rt-phone-bar" aria-label="Recipe actions">
        <button type="button" className="is-primary" disabled={!cookMode.available || !hasSteps} onClick={() => void cookMode.open()}>
          <span aria-hidden="true">▶</span> Cook
        </button>
        <button type="button" onClick={onAskAi}><span aria-hidden="true">✨</span> Ask AI</button>
        {onEditSteps && <button type="button" onClick={onEditSteps}><span aria-hidden="true">✏️</span> Edit</button>}
        {addToMyRecipes && (
          <button type="button" disabled={addToMyRecipes.adding || addToMyRecipes.existingCopyId === undefined}
            onClick={() => (hasCopy ? addToMyRecipes.openCopy() : void addToMyRecipes.add())}>
            <span aria-hidden="true">{hasCopy ? '✓' : '+'}</span> {hasCopy ? 'Your copy' : addToMyRecipes.adding ? 'Adding…' : 'Add'}
          </button>
        )}
      </nav>
      {cookMode.element}
    </>
  )
}
