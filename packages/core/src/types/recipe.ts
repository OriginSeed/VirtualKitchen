/**
 * Recipe-specific types: a recipe's detail view (ingredients, nutrition, main process), the AI
 * recipe process generation and visualization job shapes, and the Recipe Process navigation
 * trail. Field names mirror the backend DTOs (RecipeDetailResponseDTO, RecipeIngredientDTO,
 * NutritionInfoDTO, RecipeProcessGeneration*DTO, Generated*DTO, VisualizationJobResponseDTO).
 */

import type { UnitType } from './kitchen'
import type { RecipeAiWorkflowResponse } from './recipeAiWorkflow'

/**
 * AI-generated recipe process structures (recipe/dto/Generated*.java) — semantic
 * data only, no React Flow node/edge ids, positions, or dimensions. A
 * subprocess reference is a temporary generation-scoped `ref` string
 * (resolved to a real or client-temporary process id by
 * features/recipe-tool/editor/adapters/recipeProcessGenerationConverter.ts), never a
 * database id.
 */
export interface GeneratedActionOnIngredient {
  ingredientId: string
  /** Null when no amount applies (e.g. unit "to-taste"). */
  quantity: number | null
  /** A catalog unit id (catalog/unitCatalog.ts); legacy UnitType values are still possible. */
  unit?: string | null
  preparationStyle?: string | null
  customIngredientName?: string | null
  /** Only meaningful when `unit` is "custom". */
  customUnit?: string | null
  /** Only meaningful when `preparationStyle` is "custom". */
  customPreparationStyle?: string | null
  /** Free-text detail with no structured field (e.g. a second preparation state). */
  notes?: string | null
}

export interface GeneratedActionOn {
  ingredients: GeneratedActionOnIngredient[]
  processes: string[]
  /** `stepId`s of earlier steps in the same process whose Expected Output this step uses. */
  steps?: string[] | null
}

export interface GeneratedRecipeStep {
  nodeType: 'STEP' | 'CONDITION'
  /** Generation-scoped slug (e.g. "s1"), unique within its process — mapped to a real node id on conversion. */
  stepId?: string | null

  // STEP-only
  action?: string | null
  customActionName?: string | null
  actionOn?: GeneratedActionOn | null
  temperatureValue?: number | null
  temperatureUnit?: string | null
  /** Legacy free-text temperature ("180 C"). */
  temperature?: string | null
  flameLevel?: string | null
  duration?: string | null
  repeatInterval?: string | null

  // CONDITION: the question. STEP: an optional short title (absent = derived from the action).
  title?: string | null
  expectedResult?: string | null

  // shared
  actionDescription: string
  expectedOutput: string
  /** STEP only: the spoken explanation of the step, continuing from the one before (used by narration). */
  summary?: string | null
  /** REFINE only: the id of the cook's node this step re-authors; the converted node keeps it (and its image). */
  sourceNodeId?: string | null
}

export interface GeneratedRecipeProcess {
  /** Absent/null for the MAIN process; a unique slug for a subprocess. */
  ref?: string | null
  name: string
  steps: GeneratedRecipeStep[]
}

export type ProcessGenerationMode = 'CREATE' | 'EDIT' | 'REFINE'

/**
 * One validated AI edit operation (recipe/dto/ProcessEditOperationDTO.java), applied in list order by
 * features/recipe-tool/editor/adapters/recipeProcessEditApplier.ts. Node references are real node ids, the
 * `ref` of a node an earlier operation added, or 'START'.
 */
export type ProcessEditOperationType =
  | 'ADD_STEP' | 'ADD_CONDITION' | 'UPDATE_STEP' | 'UPDATE_CONDITION'
  | 'ADD_INGREDIENT' | 'UPDATE_INGREDIENT' | 'REMOVE_INGREDIENT' | 'REPLACE_INGREDIENT'
  | 'DELETE_NODE' | 'MOVE_NODE'

export interface ProcessEditOperation {
  op: ProcessEditOperationType
  target?: string | null
  after?: string | null
  /** Temporary reference of the node an ADD_* operation creates. */
  ref?: string | null
  /** ADD_*: the full new node. UPDATE_*: only the fields that change (actionOn.steps/processes replace whole lists). */
  step?: Partial<GeneratedRecipeStep> | null
  /** UPDATE_STEP: fields to reset ('temperature' resets value and unit). */
  clear?: string[] | null
  ingredient?: GeneratedActionOnIngredient | null
  ingredientId?: string | null
}

export interface RecipeProcessEditResult {
  targetProcessId: number
  summary: string
  /** Set (with no operations) when the AI needs more information instead of changing anything. */
  clarification?: string | null
  operations: ProcessEditOperation[]
}

export interface RecipeProcessGenerationResult {
  /** Null on CREATE results and on results stored before modes existed. */
  mode?: ProcessGenerationMode | null
  /** CREATE only. */
  mainProcess: GeneratedRecipeProcess
  /** CREATE only: the preparation flows; each `name` is the flow's named output. */
  subprocesses: GeneratedRecipeProcess[]
  /** CREATE only: what the backend corrected in the model's answer (e.g. a value kept as a custom one). */
  repairs?: string[] | null
  /** CREATE only: accepted but worth attention (e.g. a preparation the main process never uses). */
  warnings?: string[] | null
  /** REFINE only: what was corrected in the cook's flow, one short line each. */
  changes?: string[] | null
  /** EDIT only. */
  edit?: RecipeProcessEditResult | null
  modelUsed?: string
  modelTier?: string
  usedFallback?: boolean
  fallbackReason?: string | null
}

/** One existing node of the process an EDIT request changes (recipe/dto/EditTargetNodeDTO.java). */
export interface EditTargetNode {
  nodeId: string
  /** The number the editor shows on a STEP. */
  stepNumber?: number | null
  /** Semantic content; actionOn.steps holds node ids and actionOn.processes holds process ids as strings. */
  content: GeneratedRecipeStep
  nextNodeIds?: string[]
  yesNodeId?: string | null
  noNodeId?: string | null
}

export interface EditTargetProcess {
  processId: number
  name: string
  /** In reading order. */
  nodes: EditTargetNode[]
  /** What a step may use: Preparation step outputs (`stepId`) by name; `processId` alone is a whole (legacy) process. */
  subprocesses: { processId: number; stepId?: string; name: string }[]
}

/** POST /api/v1/recipes/{recipeId}/processes/generate/jobs body. */
export interface RecipeProcessGenerationRequest {
  /** The recipe (CREATE) or the change instruction (EDIT). */
  recipeText: string
  clientRequestId?: string
  /** CREATE when omitted. */
  mode?: ProcessGenerationMode
  /** EDIT only. */
  targetProcess?: EditTargetProcess
  /** EDIT only: the node selected in the editor. */
  selectedNodeId?: string | null
  /** Models picked for this run (capability → model key); omitted capabilities use the account setting. */
  modelKeys?: Partial<Record<'TEXT_TO_TEXT' | 'TEXT_TO_IMAGE' | 'TEXT_TO_SPEECH', string>>
}

export type RecipeProcessGenerationJobStatus = 'QUEUED' | 'IN_PROGRESS' | 'COMPLETED' | 'FAILED'

export interface RecipeProcessGenerationJobResponse {
  jobId: string
  status: RecipeProcessGenerationJobStatus
  stage: string
  /** Which kind of job this is (older backends omit it: CREATE). */
  mode?: ProcessGenerationMode
  progressPercent: number
  result?: RecipeProcessGenerationResult | null
  errorMessage?: string | null
  /** True when the start request joined a generation already running for this recipe. */
  reused?: boolean
}

/**
 * Async recipe process visualization job (one generated image per STEP of a MAIN/SUBPROCESS —
 * CONDITION nodes are never included). Mirrors the backend's `VisualizationJobResponseDTO`.
 */
export type RecipeProcessVisualizationJobStatus = 'QUEUED' | 'IN_PROGRESS' | 'COMPLETED' | 'COMPLETED_WITH_ERRORS' | 'FAILED'

export interface RecipeProcessVisualizationStepResult {
  stepId: string
  success: boolean
  visualizationAssetId?: number
  imageUrl?: string | null
  errorMessage?: string | null
  modelKey?: string
  tier?: 'PAID' | 'OPEN_SOURCE'
  usedFallback?: boolean
}

export interface RecipeProcessVisualizationJobResponse {
  jobId: string
  recipeId: string
  processId: number
  status: RecipeProcessVisualizationJobStatus
  totalSteps: number
  completedSteps: number
  steps: RecipeProcessVisualizationStepResult[]
  errorMessage?: string | null
  /** True when the start request joined a visualization already running for this process. */
  reused?: boolean
}

/**
 * The caller's background AI jobs for one recipe, used to re-attach to them after a reload or after
 * navigating away and back. Mirrors the backend's `RecipeActiveJobsResponseDTO`.
 */
export interface RecipeActiveJobsResponse {
  /** The running generation, else a completed one whose result was never applied, else null. */
  generation: RecipeProcessGenerationJobResponse | null
  visualizations: RecipeProcessVisualizationJobResponse[]
  /** The open AI Recipe Creation workflow, else a recently finished one not yet dismissed (older backends: absent). */
  workflow?: RecipeAiWorkflowResponse | null
  /** The storyboard generation still running for this recipe (older backends: absent). */
  storyboard?: RecipeStoryboardResponse | null
}

/**
 * A recipe storyboard: the whole recipe told as panels in ONE generated image, which is also cut into one image per
 * panel and put on the steps each panel covers. The same shape is the running job (status, stage) and its result.
 * Mirrors the backend's `RecipeStoryboardResponseDTO`.
 */
export type RecipeStoryboardStatus = 'QUEUED' | 'IN_PROGRESS' | 'COMPLETED' | 'FAILED'

/** What a storyboard generation is working on: planning panels, writing the image prompt, drawing, cutting. */
export type RecipeStoryboardStage = 'PLAN' | 'PROMPT' | 'IMAGE' | 'CROP'

export interface RecipeStoryboardPanel {
  panelId: string
  sequence: number
  group: 'PREPARATION' | 'MAIN'
  component?: string | null
  /** Short title of the action the panel shows. */
  description: string
  /** Ids of the recipe nodes this panel stands for. */
  sourceStepIds: string[]
  /** Owner only. */
  imagePrompt?: string | null
  dependsOn: string[]
  referencePanels: string[]
  ingredients: string[]
  equipment: string[]
  expectedState?: string | null
  /** The panel cut out of the combined image; null when it could not be cut. */
  imageUrl?: string | null
}

/**
 * What happened to one step when the panel images were put on the steps: the last step of a panel (given the
 * panel's image, or keeping its own), or a step that lost the image an earlier storyboard had put on it.
 */
export interface RecipeStoryboardStep {
  processId: number
  stepId: string
  panelId: string
  visualizationAssetId?: number | null
  imageUrl?: string | null
  imagePrompt?: string | null
  /** True when the panel's image was put on the step; false when it kept the image it already had. */
  attached: boolean
  /** True when the image an earlier storyboard put on the step was removed (the step now has none). */
  cleared?: boolean
}

/** A "fix this step's image" request (StoryboardStepFixResponseDTO.java). */
export interface StoryboardStepFixResponse {
  fixId: string
  recipeId: number
  processId: number
  stepId: string
  status: 'QUEUED' | 'IN_PROGRESS' | 'COMPLETED' | 'FAILED'
  feedback: string
  reused: boolean
  imagePrompt?: string | null
  imageUrl?: string | null
  visualizationAssetId?: number | null
  previousImageUrl?: string | null
  previousPrompt?: string | null
  /** The step's current image was sent along for the model to redraw. */
  usedReference: boolean
  /** The text model gave no usable prompt, so the feedback was appended to the old one. */
  promptFromTemplate: boolean
  errorMessage?: string | null
  reverted: boolean
  createdAt?: string
  completedAt?: string | null
}

/** How a Visualize run treats what the recipe already has (see StoryboardMode.java). */
export type StoryboardMode = 'FILL' | 'REPLACE'

export interface RecipeStoryboardResponse {
  jobId: string
  recipeId: number
  status: RecipeStoryboardStatus
  stage?: RecipeStoryboardStage | null
  failedStage?: RecipeStoryboardStage | null
  errorMessage?: string | null
  warnings: string[]
  /** True when the start request joined a storyboard already being generated for this recipe. */
  reused?: boolean
  /** True when the recipe changed after this storyboard was made. */
  outdated?: boolean
  title?: string | null
  /** The combined storyboard image. */
  imageUrl?: string | null
  rows?: number | null
  columns?: number | null
  panels: RecipeStoryboardPanel[]
  omittedSteps: { stepId: string; reason?: string | null }[]
  /** The prompt the image was requested with (owner only). */
  masterPrompt?: string | null
  steps: RecipeStoryboardStep[]
  textModelKey?: string | null
  imageModelKey?: string | null
  createdAt?: string | null
  completedAt?: string | null
}

export interface RecipeIngredient {
  ingredientId: number
  quantity: number
  unit: UnitType
  notes?: string
  preparation?: string
}

/** One image or audio file a recipe file links to, for one step of the recipe being imported (RecipeAssetImportDTO). */
export type RecipeAssetRef = { processId: number; stepId: string; url: string; prompt?: string }

export type RecipeAssetImportRequest = { images: RecipeAssetRef[]; audio: RecipeAssetRef[] }

/** How many files of a kind were copied into the recipe, and which were not (with a reason to show). */
export type RecipeAssetImportOutcome = {
  copied: number
  failed: { processId: number | null; stepId: string | null; reason: string }[]
}

export type RecipeAssetImportResponse = { images: RecipeAssetImportOutcome; audio: RecipeAssetImportOutcome }

export interface NutritionInfo {
  calories?: number
  proteinGrams?: number
  carbohydratesGrams?: number
  fatGrams?: number
  fiberGrams?: number
  sodiumMilligrams?: number
  servings?: number
}

/** Nutrition values as the backend's DerivedNutrition.Values reports them (always numbers). */
export interface NutritionValues {
  calories: number
  proteinGrams: number
  carbohydratesGrams: number
  fatGrams: number
  fiberGrams: number
  sodiumMilligrams: number
}

export type NutritionSkipReason =
  | 'CUSTOM_INGREDIENT'
  | 'UNKNOWN_INGREDIENT'
  | 'NO_QUANTITY'
  | 'UNCONVERTIBLE_UNIT'
  | 'NUTRITION_PENDING'
  | 'NUTRITION_UNAVAILABLE'

/**
 * Nutrition calculated by the backend from the steps' ingredient lines (DerivedNutrition). Manual
 * NutritionInfo fields override it field by field.
 */
export interface DerivedNutrition {
  total: NutritionValues
  /** Null when the recipe has no servings. */
  perServing?: NutritionValues | null
  servings?: number | null
  totalLines: number
  countedLines: number
  /** countedLines / totalLines, 0..1. */
  coverage: number
  /** False while some ingredient's nutrition is still being estimated. */
  complete: boolean
  skipped: { name: string; reason: NutritionSkipReason }[]
  lowConfidence: string[]
  computedAt?: string
}

/**
 * One ancestor entry in a Process Editor's navigation trail (Recipe -> Main
 * Process -> ... -> the process currently open), carried as router state
 * between /process/:processId route entries rather than in any app-level
 * store — see App.tsx's RecipeProcessEditorRoute.
 */
export type RecipeProcessBreadcrumbEntry = {
  processId: number
  name: string
}

/**
 * The Recipe Tool's view of a recipe (RecipeDetailResponseDTO), built
 * on top of the same backend entity the existing `Recipe` type
 * (recipeApi.ts) reads via `/api/v1/process-templates` — kept as a
 * separate type since the two endpoints return different shapes.
 */
/** One entry of a recipe's version list (`GET /api/v1/recipes/{id}/versions`). */
export interface RecipeVersionSummary {
  /** The version's own recipe id: open it at `/recipes/{id}`. */
  id: number
  versionNumber: number
  versionLabel?: string | null
  primaryVersion: boolean
  createdFromVersionId?: number | null
  createdAt?: string
  updatedAt?: string
}

/** What a new version starts from: the newest version, the version being viewed, or an empty flow. */
export type RecipeVersionSource = 'LATEST' | 'THIS_VERSION' | 'EMPTY'

export interface RecipeDetail {
  id: number
  name: string
  description?: string
  createdBy?: number
  visibility?: 'PUBLIC' | 'PRIVATE'
  /** The public recipe this one was copied from ("Add to My Recipes"); null when it wasn't copied. */
  copiedFromRecipeId?: number | null
  /** The id shared by every version of this recipe (each version has its own `id`). */
  versionGroupId?: number
  versionNumber?: number
  /** The owner's name for this version; null when it has none. */
  versionLabel?: string | null
  /** Whether this is the recipe's main version: the one lists, Discover and other users see. */
  primaryVersion?: boolean
  /** The version this one was copied from; null when started empty or the first version. */
  createdFromVersionId?: number | null
  ingredients: RecipeIngredient[]
  /** Author-entered nutrition only; each field overrides the same field of derivedNutrition. */
  nutrition?: NutritionInfo | null
  /** Nutrition calculated from the steps' ingredients; null until first calculated. */
  derivedNutrition?: DerivedNutrition | null
  /** The recipe's own default preparation guidance; null/absent means the app's default text. */
  preparationNotes?: string | null
  /** The owner's tips for people cooking this recipe ("Chef's notes"); null/absent when there are none. */
  ownerNotes?: string | null
  mainProcessId?: number | null
  /** Optimistic-concurrency counter of the recipe-level process save (0 until first saved). */
  processRevision?: number
  createdAt?: string
  updatedAt?: string
}
