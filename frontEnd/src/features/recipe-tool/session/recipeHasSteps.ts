import { ProcessApi, RecipeJobsApi } from '../../../api'
import { RECIPE_NODE_TYPES } from '../model/recipeNodeTypes'

/** Whether a recipe already has steps, or AI is (or was just) making them. */
export async function recipeHasSteps(recipeId: number): Promise<boolean> {
  const [jobs, processes] = await Promise.all([RecipeJobsApi.getActive(recipeId), ProcessApi.listByRecipe(recipeId)])
  return Boolean(jobs.workflow ?? jobs.generation)
    || processes.some((process) => process.nodes.some((node) => node.type === RECIPE_NODE_TYPES.step))
}
