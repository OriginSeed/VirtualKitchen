import { useState } from 'react'
import { NavLink } from 'react-router-dom'
import '../../../styles/flow-ui.css'
import './RecipeToolNavbar.css'
import '../../assistant/components/assistant.css'
import type { RecipeDetail } from '../../../types/recipe'
import { recipeToolPath, type RecipeToolView } from '../recipeToolRoutes'
import RecipeSummarySection from './RecipeSummarySection'
import RecipeVersionSwitcher from './RecipeVersionSwitcher'
import AddToMyRecipesButton from './AddToMyRecipesButton'
import type { AddToMyRecipes } from './useAddToMyRecipes'
import ActionMenu, { type ActionMenuItem } from '../../../shared/components/ActionMenu'
import { useReadinessGate, useRecipeReadiness } from '../session/useRecipeReadiness'
import { useRecipeSession } from '../session/sessionContext'
import { useResolveConflict } from '../session/useResolveConflict'
import RecipeSaveStatus from '../editor/components/RecipeSaveStatus'
import type { ReadinessIssue } from '../model/recipeReadiness'
import { readinessChip } from './readinessChip'
import { useCookMode } from './useCookMode'
import { useRecipeClip } from '../clip/useRecipeClip'
import { downloadTextFile, exportRecipeFile } from '../session/recipeFile'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { useFeedback } from '../../../shared/feedback/feedbackContext'
import { errorMessage } from '../../../shared/errors'
import { PHONE_MAX_WIDTH, useRecipeEditorUnsupported, useViewport } from '../../../shared/hooks/useViewport'

const TABS: { id: RecipeToolView; label: string; icon: string }[] = [
  { id: 'editor', label: 'Edit steps', icon: '🧩' },
  { id: 'process', label: 'Recipe', icon: '📖' },
]

type RecipeToolNavbarProps = {
  recipe: RecipeDetail
  /** Someone else's recipe: no editor tab, just a "Read only" marker. */
  readOnly?: boolean
  /** Readers of a public recipe: "Add to My Recipes" / "Open your copy". */
  addToMyRecipes?: AddToMyRecipes | null
  onBack: () => void
  /**
   * Owners only: "Order". The app shows its ordering dialog; `ensureReady` (save, then refuse while the recipe has
   * blockers) runs before a (demo) order actually starts.
   */
  onOrderRecipe?: (ensureReady: () => Promise<boolean>) => void
  /** Opens a readiness issue in the editor. */
  onShowIssue?: (issue: ReadinessIssue) => void
  /** The order is being created. */
  ordering?: boolean
  /** Owners only: publish / unpublish; `blockers` lets the confirmation warn about an unfinished recipe. */
  onToggleVisibility?: (blockers: number) => void
  /** Public recipes: share a link anyone can open (social networks, copy link). */
  onShare?: () => void
  /** Owners only: the ⋯ menu's other recipe actions. */
  onEditDetails?: () => void
  onDeleteRecipe?: () => void
  /** Owners only: the tab being shown and a way to update this version's fields, for the version picker. */
  view?: RecipeToolView
  onRecipeChange?: (patch: Partial<RecipeDetail>) => void
  /** Opens / closes the recipe assistant chat. */
  onOpenAssistant?: () => void
  assistantOpen?: boolean
}

/** The readiness badge: green / amber / a neutral to-do count, opening the first issue in the editor. */
function ReadinessBadge({ onShowIssue }: { onShowIssue?: (issue: ReadinessIssue) => void }) {
  const readiness = useRecipeReadiness()
  if (!readiness) return null
  const chip = readinessChip({ blockers: readiness.blockers.length, warnings: readiness.warnings.length })
  const firstIssue = readiness.blockers[0] ?? readiness.warnings[0]
  const clickable = Boolean(onShowIssue && firstIssue)
  return (
    <button
      type="button"
      className={`rt-readiness is-${chip.tone}`}
      onClick={clickable ? () => onShowIssue?.(firstIssue) : undefined}
      disabled={!clickable}
      title={chip.title}
      aria-label={chip.title}
    >
      <span aria-hidden>{chip.tone === 'ready' ? '✓' : chip.tone === 'blocked' ? '○' : '⚠'}</span>
      <span className="rt-readiness-label">{chip.label}</span>
    </button>
  )
}

/** The save status, from either tab (owners only: readers never save). */
function SaveStatus() {
  const session = useRecipeSession()
  const resolveConflict = useResolveConflict()
  if (!session?.canEdit || session.loading) return null
  return (
    <span className={`rt-save-status${session.saveState.status === 'conflict' ? ' is-conflict' : ''}`}>
      <RecipeSaveStatus saveState={session.saveState} onResolveConflict={(choice) => void resolveConflict(choice)} />
    </span>
  )
}

/**
 * The Recipe Tool's header, the one place for the recipe as a whole on both tabs:
 * - left — Back, the recipe (details on click), its readiness and save status;
 * - centre — the Editor / Process tabs (owners) or a Read-only marker, and Cook mode;
 * - right — Publish / Share, Order (owners) or Add to My Recipes (readers), and the ⋯ menu.
 * Labels collapse to icons on narrow screens (Tailwind breakpoints), keeping tooltips and accessible names.
 */
export default function RecipeToolNavbar({
  recipe, readOnly = false, addToMyRecipes, onBack, onOrderRecipe, ordering = false, onShowIssue,
  onToggleVisibility, onShare, onEditDetails, onDeleteRecipe, view, onRecipeChange, onOpenAssistant, assistantOpen = false,
}: RecipeToolNavbarProps) {
  const [showDetails, setShowDetails] = useState(false)
  const readinessGate = useReadinessGate(onShowIssue)
  const readiness = useRecipeReadiness()
  const cookMode = useCookMode(recipe.id, { name: recipe.name, isPublic: recipe.visibility === 'PUBLIC', servings: recipe.nutrition?.servings })
  const clip = useRecipeClip(recipe.id, recipe.name)
  const isPublic = recipe.visibility === 'PUBLIC'
  const session = useRecipeSession()
  const { notifySuccess, notifyError } = useNotifications()
  const { openFeedback } = useFeedback()
  // Phones: the bar keeps Back, the version, readiness, Recipe Chat, Cook mode and the ⋯ menu; the recipe's details,
  // Order and Publish / Share move into the menu (AI Generate and Print sit above the recipe's title).
  const compact = useViewport().width <= PHONE_MAX_WIDTH
  const editorUnsupported = useRecipeEditorUnsupported()

  // Owners only: the recipe as a file anyone can import from "New recipe". Saved first, so the file holds
  // what is on screen.
  const exportRecipe = async () => {
    if (!session) return
    try {
      await session.saveNow()
      const file = await exportRecipeFile(recipe.id, session.getProcesses())
      downloadTextFile(file.json, file.fileName)
      notifySuccess(`Recipe exported as ${file.fileName}. Share it, or import it from New recipe.`)
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to export this recipe right now'))
    }
  }

  // Leaving the recipe: pending edits are flushed on the way out, and when saving is failing the user is warned
  // first (the same rule as the canvas's own back button), since edits that couldn't be saved would otherwise
  // be left behind silently.
  const goBack = () => {
    const status = session?.saveState.status
    if ((status === 'failed' || status === 'conflict')
      && !window.confirm('Your latest changes could not be saved yet. They are kept on this device and will be offered back when you reopen this recipe. Leave anyway?')) {
      return
    }
    if (session?.canEdit) void session.saveNow()
    onBack()
  }

  const menuItems: ActionMenuItem[] = [
    ...(clip.available ? [{ label: '🎬 Watch clip', onSelect: () => void clip.open() }] : []),
    ...(compact && onOrderRecipe
      ? [{ label: ordering ? '🧾 Starting order…' : '🧾 Order', onSelect: () => { if (!ordering) onOrderRecipe(() => readinessGate('ordering')) } }]
      : []),
    ...(compact && onToggleVisibility && !isPublic
      ? [{ label: '🌐 Publish', onSelect: () => onToggleVisibility(readiness?.blockers.length ?? 0) }]
      : []),
    ...(compact && isPublic && onShare ? [{ label: '📤 Share', onSelect: onShare }] : []),
    ...(onEditDetails ? [{ label: '✏️ Edit name & description', onSelect: onEditDetails }] : []),
    ...(compact ? [{ label: showDetails ? '🍳 Hide recipe details' : '🍳 Recipe details', onSelect: () => setShowDetails((value) => !value) }] : []),
    ...(session?.canEdit && !session.loading ? [{ label: '⤓ Export recipe', onSelect: () => void exportRecipe() }] : []),
    ...(onToggleVisibility && isPublic
      ? [{ label: '🔒 Make private', onSelect: () => onToggleVisibility(readiness?.blockers.length ?? 0) }]
      : []),
    { label: '🐞 Report a problem', onSelect: () => openFeedback({ source: 'recipe_tool', type: 'BUG', recipeId: recipe.id }) },
    ...(onDeleteRecipe ? [{ label: '🗑️ Delete recipe', onSelect: onDeleteRecipe, danger: true }] : []),
  ]

  return (
    <div className="recipe-tool-navbar rt-navbar">
      <div className="rt-navbar-left">
        <button type="button" onClick={goBack} className="rt-button" title="Back to your recipes" aria-label="Back to your recipes">
          ← <span className="hidden xl:inline">Back</span>
        </button>

        {!compact && (
        <button
          type="button"
          onClick={() => setShowDetails((value) => !value)}
          className={`rt-recipe-chip${showDetails ? ' is-open' : ''}`}
          title="View full recipe details"
          aria-expanded={showDetails}
        >
          <span aria-hidden className="rt-recipe-icon">🍳</span>
          <span className="hidden min-w-0 flex-col items-start lg:flex">
            <span className="rt-recipe-name">{recipe.name}</span>
            {recipe.description && <span className="rt-recipe-description hidden 2xl:inline">{recipe.description}</span>}
          </span>
          <span className={`rt-visibility hidden xl:inline-flex${isPublic ? ' is-public' : ''}`}>
            {isPublic ? 'Public' : 'Private'}
          </span>
          <span aria-hidden className="rt-chevron">▾</span>
        </button>
        )}

        {compact && readOnly && (
          <span className="rt-readonly" title="This is someone else's recipe — add it to your kitchen to edit it">
            <span aria-hidden>👀</span> Read only
          </span>
        )}

        {!readOnly && view && onRecipeChange && (
          <RecipeVersionSwitcher recipe={recipe} view={view} onRecipeChange={onRecipeChange} />
        )}

        {!readOnly && <ReadinessBadge onShowIssue={onShowIssue} />}
        {!readOnly && <span className="rt-save-slot hidden xl:inline-flex"><SaveStatus /></span>}
      </div>

      <div className="rt-navbar-center">
        {compact ? null : readOnly ? (
          <span className="rt-readonly" title="This is someone else's recipe — add it to your kitchen to edit it">
            <span aria-hidden>👀</span><span className="hidden sm:inline"> Read only</span>
          </span>
        ) : (
          <div className="rt-tabs" role="tablist" aria-label="Recipe views">
            {TABS.map((tab) => {
              const unavailable = tab.id === 'editor' && editorUnsupported
              const label = unavailable ? `${tab.label} (needs a tablet or computer)` : tab.label
              return (
              <NavLink
                key={tab.id}
                to={recipeToolPath(recipe.id, tab.id)}
                replace
                role="tab"
                className={({ isActive }) => `rt-tab${isActive ? ' is-active' : ''}${unavailable ? ' is-unavailable' : ''}`}
                aria-label={label}
                title={unavailable ? label : undefined}
              >
                <span aria-hidden>{tab.icon}</span><span className="hidden md:inline"> {tab.label}</span>
              </NavLink>
              )
            })}
          </div>
        )}
        {onOpenAssistant && compact && (
          <button
            type="button"
            onClick={onOpenAssistant}
            className={`rt-button assistant-launch${assistantOpen ? ' is-active' : ''}`}
            aria-pressed={assistantOpen}
            title="AI assistant: ask about this recipe"
            aria-label="AI assistant: ask about this recipe"
          >
            <span aria-hidden>💬</span>
          </button>
        )}
        {cookMode.available && (
          <button
            type="button"
            onClick={() => void cookMode.open()}
            className="rt-button"
            title="Cook mode: follow the whole recipe one step at a time, with narration"
            aria-label="Cook mode"
          >
            <span aria-hidden>▶</span><span className="hidden xl:inline"> Cook mode</span>
          </button>
        )}
      </div>

      <div className="rt-navbar-right">
        {onOpenAssistant && !compact && (
          <button
            type="button"
            onClick={onOpenAssistant}
            className={`rt-button assistant-launch${assistantOpen ? ' is-active' : ''}`}
            aria-pressed={assistantOpen}
            title="AI assistant: ask about this recipe — questions, healthier versions, substitutions"
            aria-label="AI assistant: ask about this recipe"
          >
            <span aria-hidden>💬</span>
            <span className="hidden lg:inline xl:hidden"> Ask AI</span>
            <span className="hidden xl:inline"> AI assistant</span>
          </button>
        )}
        {!compact && onToggleVisibility && !isPublic && (
          <button
            type="button"
            onClick={() => onToggleVisibility(readiness?.blockers.length ?? 0)}
            className="rt-button"
            title="Publish: let anyone find this recipe in Discover and add a copy to their kitchen"
            aria-label="Publish recipe"
          >
            <span aria-hidden>🌐</span><span className="hidden xl:inline"> Publish</span>
          </button>
        )}
        {!compact && isPublic && onShare && (
          <button type="button" onClick={onShare} className="rt-button" title="Share this public recipe on social media or copy its link" aria-label="Share recipe">
            <span aria-hidden>📤</span><span className="hidden xl:inline"> Share</span>
          </button>
        )}

        {addToMyRecipes && (
          <AddToMyRecipesButton action={addToMyRecipes} compact className="rt-button is-primary" />
        )}

        {onOrderRecipe && !compact && (
          <button
            type="button"
            onClick={() => onOrderRecipe(() => readinessGate('ordering'))}
            disabled={ordering}
            className="rt-button is-primary"
            aria-label={ordering ? 'Starting recipe order' : 'Order'}
            title="Order this recipe — chef-prepared delivery is coming soon; a demo is available"
          >
            <span aria-hidden>🧾</span>
            <span className="hidden lg:inline"> {ordering ? 'Starting…' : 'Order'}</span>
          </button>
        )}

        {menuItems.length > 0 && <ActionMenu items={menuItems} label={`More actions for ${recipe.name}`} placement="down" />}
      </div>

      {showDetails && (
        <div className="rt-details-popover">
          <RecipeSummarySection recipe={recipe} />
        </div>
      )}

      {cookMode.element}
      {clip.element}
    </div>
  )
}
