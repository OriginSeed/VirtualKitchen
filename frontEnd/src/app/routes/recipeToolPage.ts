import { lazy } from 'react'

export const loadRecipeToolPage = () => import('../../features/recipe-tool/page/RecipeToolPage')

/** The recipe page, downloaded when a recipe is opened: the drawing board of the PC editor makes it big. */
export const RecipeToolPage = lazy(loadRecipeToolPage)
