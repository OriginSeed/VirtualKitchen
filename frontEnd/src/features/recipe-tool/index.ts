/**
 * The recipe tool's public API: everything the app shell and other features use. Code outside
 * recipe-tool imports from here, never from its folders directly.
 */
import './view/styles/recipe-view.css'

// The recipe page itself is not here: it is big, and app/routes/recipeToolPage.ts downloads it when a recipe is opened.
export { default as EditRecipeDetailsModal, type RecipeDetailsDraft } from './page/EditRecipeDetailsModal'
export { forgetRecipeLocalState } from './session/forgetRecipeLocalState'
export { JobTrackerProvider } from './jobs/JobTrackerContext'
export { default as CookTimerAlerts } from './walkthrough/CookTimerAlerts'
export { default as AiNavStatus } from './jobs/AiNavStatus'
export { default as AiWorkList } from './jobs/AiWorkList'
export { isRecipeToolView, recipeShareUrl, recipeToolPath, type RecipeToolView } from './recipeToolRoutes'
export { useJobsFinishedSignal, useJobTracker } from './jobs/useJobTracker'
export { useAiCredit } from './workflow/components/AiCreditBadge'
export { createWorkflowTaskSelection, toTaskSelectionRequest } from './workflow/model/workflowSelection'
export { formatCreditRange } from './workflow/model/workflowView'

// Recipe files: what the editor's Export writes, and creating a recipe from one (Create recipe → Import from a file).
export { parseFlowText as parseRecipeFile, summarizeFlow as summarizeRecipeFile, type FlowDoc as RecipeFile } from './model/recipeFlowFile.ts'
export { createRecipeFromFile, describeMissingAssets } from './session/recipeFile'
export { recipeHasSteps } from './session/recipeHasSteps'
