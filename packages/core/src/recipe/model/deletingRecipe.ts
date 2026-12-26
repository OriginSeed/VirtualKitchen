import { httpStatusOf } from '../../api/client.ts'

/** Awaits deleting a recipe. One that is already gone (deleted in another tab, or a repeated click) is deleted too. */
export const deletingRecipe = async (request: Promise<void>): Promise<void> => {
  try {
    await request
  } catch (error) {
    if (httpStatusOf(error) !== 404) throw error
  }
}
