import { RecipeApi, type Recipe } from '../../api'
import { changedDetails } from '@vk/core/recipe/model/changedDetails'
import { deletingRecipe } from '@vk/core/recipe/model/deletingRecipe'
import { forgetRecipeLocalState, useJobTracker, type RecipeDetailsDraft } from '../recipe-tool'
import { useConfirm } from '../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../shared/components/notifications/notificationContext'
import { useShare } from '../../shared/components/share/shareContext'
import { errorMessage } from '../../shared/errors'
import { useApiData } from '../../shared/hooks/useApiData'

const NO_RECIPES: Recipe[] = []

/**
 * The recipe library's data and actions: the user's own recipes and other people's public ones. Load failures are
 * returned for the page to show with a retry; action failures are toasts, and each action resolves to whether it
 * succeeded.
 */
export function useRecipeLibrary(userId: number) {
  const { notifySuccess, notifyError } = useNotifications()
  const confirm = useConfirm()
  const { shareRecipe } = useShare()
  const jobTracker = useJobTracker()

  const mine = useApiData(`mine-${userId}`, async () => (await RecipeApi.getRecipesByUserId(userId)) ?? [])
  const others = useApiData(`public-${userId}`, async () => (await RecipeApi.getGlobalRecipes(userId)) ?? [])

  // The update endpoints don't resolve thumbnails, so an updated recipe keeps the one already shown.
  const replaceRecipe = (updated: Recipe) =>
    mine.mutate((recipes) => recipes.map((item) => (item.id === updated.id ? { ...item, ...updated, thumbnailUrl: item.thumbnailUrl } : item)))

  const deleteRecipe = async (recipe: Recipe) => {
    const confirmed = await confirm({
      eyebrow: 'Delete recipe',
      title: `Delete "${recipe.name}"?`,
      message:
        'The recipe, its processes and step images will be permanently removed from your kitchen. This cannot be undone.',
      confirmLabel: 'Delete recipe',
    })
    if (!confirmed) return
    try {
      await deletingRecipe(RecipeApi.deleteRecipe(recipe.id))
      // Unsaved Recipe Tool changes left on this device for a deleted recipe can never be recovered.
      forgetRecipeLocalState(recipe.id)
      jobTracker.forgetRecipe(recipe.id)
      mine.mutate((recipes) => recipes.filter((item) => item.id !== recipe.id))
      notifySuccess('Recipe deleted.')
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to delete recipe'))
    }
  }

  /** Saves a recipe's name and description; throws on failure so the edit dialog can show the error. */
  const saveDetails = async (recipe: Recipe, details: RecipeDetailsDraft) => {
    const changes = changedDetails(recipe, details)
    if (Object.keys(changes).length > 0) replaceRecipe(await RecipeApi.updateRecipe(recipe.id, changes))
    notifySuccess('Recipe details saved.')
  }

  const toggleVisibility = async (recipe: Recipe): Promise<boolean> => {
    const nextVisibility = recipe.visibility === 'PUBLIC' ? 'PRIVATE' : 'PUBLIC'
    try {
      replaceRecipe(await RecipeApi.updateVisibility(recipe.id, nextVisibility))
      if (nextVisibility === 'PUBLIC') {
        // Just published: the natural moment to tell people about it.
        void shareRecipe({
          id: recipe.id,
          name: recipe.name,
          imageUrl: recipe.thumbnailUrl,
          source: 'published',
          intro: 'Your recipe is public: others can find it in Discover. Share it with friends too?',
        })
      } else {
        notifySuccess('Recipe is now private. Its share link no longer works.')
      }
      return true
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to update recipe visibility'))
      return false
    }
  }

  /** Copies a public recipe into the user's kitchen; returns the copy's id, or null when it failed. */
  const addToMyRecipes = async (recipe: Recipe): Promise<number | null> => {
    try {
      const copy = await RecipeApi.copyRecipe(recipe.id)
      // Listed at once, so its card says "Open" before the list is read again.
      mine.mutate((recipes) => (recipes.some((item) => item.id === copy.id)
        ? recipes : [...recipes, { ...copy, copiedFromRecipeId: recipe.id, thumbnailUrl: copy.thumbnailUrl ?? recipe.thumbnailUrl }]))
      mine.reload()
      notifySuccess('Added to your recipes.')
      return copy.id
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to add this recipe'))
      return null
    }
  }

  /** Opens the share options for a public recipe (social networks, copy link). */
  const share = (recipe: Recipe) =>
    shareRecipe({ id: recipe.id, name: recipe.name, imageUrl: recipe.thumbnailUrl, source: 'recipe_card' })

  return {
    mine: { recipes: mine.data ?? NO_RECIPES, loaded: mine.data !== null, error: mine.error, reload: mine.reload },
    others: { recipes: others.data ?? NO_RECIPES, loaded: others.data !== null, error: others.error, reload: others.reload },
    deleteRecipe,
    saveDetails,
    toggleVisibility,
    addToMyRecipes,
    share,
  }
}
