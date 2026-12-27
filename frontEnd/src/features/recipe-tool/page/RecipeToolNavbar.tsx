import { NavLink } from 'react-router-dom'
import '../../../styles/flow-ui.css'
import './RecipeToolNavbar.css'
import '../../assistant/components/assistant.css'
import type { RecipeDetail } from '../../../types/recipe'
import { recipeToolPath, type RecipeToolView } from '../recipeToolRoutes'
import RecipeVersionSwitcher from './RecipeVersionSwitcher'
import AddToMyRecipesButton from './AddToMyRecipesButton'
import type { AddToMyRecipes } from './useAddToMyRecipes'
import ActionMenu, { type ActionMenuItem } from '../../../shared/components/ActionMenu'
import ToolbarMenu, { MenuItem } from '../editor/components/ToolbarMenu'
import { useRecipeReadiness } from '../session/useRecipeReadiness'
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
import { PHONE_MAX_WIDTH, useViewport } from '../../../shared/hooks/useViewport'
import type { MakingRecipe } from '../workflow/model/makingRecipe'

const TABS: { id: RecipeToolView; label: string; icon: string }[] = [
  { id: 'process', label: 'Recipe', icon: '📖' },
  { id: 'editor', label: 'Edit steps', icon: '✏️' },
]

type RecipeToolNavbarProps = {
  recipe: RecipeDetail
  /** Someone else's recipe: no editor tab, just a "Read only" marker. */
  readOnly?: boolean
  /** Readers of a public recipe: "Add to my recipes" / "Open your copy". */
  addToMyRecipes?: AddToMyRecipes | null
  onBack: () => void
  /** Opens a readiness issue in the editor. */
  onShowIssue?: (issue: ReadinessIssue) => void
  /** Owners only: publish / unpublish; `blockers` lets the confirmation warn about an unfinished recipe. */
  onToggleVisibility?: (blockers: number) => void
  /** Public recipes: share a link anyone can open (social networks, copy link). */
  onShare?: () => void
  /** Owners only: the ⋯ menu's other recipe actions. */
  onEditDetails?: () => void
  onDeleteRecipe?: () => void
  view: RecipeToolView
  /** Owners only: updates this version's fields, for the version picker. */
  onRecipeChange?: (patch: Partial<RecipeDetail>) => void
  /** Opens / closes Ask AI. */
  onAskAi: () => void
  assistantOpen: boolean
  /** AI is working on this recipe (or needs the user) and its card isn't on screen: shown as a small pill. */
  making: MakingRecipe | null
  onOpenMakingCard: () => void
  /** AI is still writing the steps, so what they miss is not for the user to finish yet. */
  writing: boolean
}

/** What is still missing before the recipe can be cooked, opening the first issue. Nothing once it is ready. */
function ReadinessBadge({ onShowIssue }: { onShowIssue?: (issue: ReadinessIssue) => void }) {
  const readiness = useRecipeReadiness()
  if (!readiness || readiness.blockers.length === 0) return null
  const chip = readinessChip({ blockers: readiness.blockers.length, warnings: readiness.warnings.length })
  const firstIssue = readiness.blockers[0]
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

/** The save status while editing (owners only); on the Recipe tab only when saving needs the user. */
function SaveStatus({ editing }: { editing: boolean }) {
  const session = useRecipeSession()
  const resolveConflict = useResolveConflict()
  if (!session?.canEdit || session.loading) return null
  const { status } = session.saveState
  if (!editing && status !== 'conflict' && status !== 'failed') return null
  return (
    <span className={`rt-save-status${status === 'conflict' ? ' is-conflict' : ''}`}>
      <RecipeSaveStatus saveState={session.saveState} onSaveNow={() => void session.saveNow()} onResolveConflict={(choice) => void resolveConflict(choice)} />
    </span>
  )
}

/**
 * The recipe page's header, the same on both tabs:
 * - left: Back, the recipe's name and version, and what needs attention (AI at work, things to finish, saving);
 * - centre: Recipe / Edit steps (owners) or a Read-only marker;
 * - right: Ask AI, Share, Add to my recipes (readers), Cook, and the ⋯ menu.
 * Phones keep Back, the name, the version and ⋯ here; Cook, Ask AI and Edit are in the bar at the bottom
 * (RecipePhoneBar).
 */
export default function RecipeToolNavbar({
  recipe, readOnly = false, addToMyRecipes, onBack, onShowIssue, onToggleVisibility, onShare, onEditDetails, onDeleteRecipe,
  view, onRecipeChange, onAskAi, assistantOpen, making, onOpenMakingCard, writing,
}: RecipeToolNavbarProps) {
  const readiness = useRecipeReadiness()
  const cookMode = useCookMode(recipe.id, { name: recipe.name, isPublic: recipe.visibility === 'PUBLIC', servings: recipe.nutrition?.servings }, addToMyRecipes)
  const clip = useRecipeClip(recipe.id, recipe.name)
  const isPublic = recipe.visibility === 'PUBLIC'
  const session = useRecipeSession()
  const { notifySuccess, notifyError } = useNotifications()
  const { openFeedback } = useFeedback()
  const compact = useViewport().width <= PHONE_MAX_WIDTH

  // Owners only: the recipe as a file anyone can import on the Create page. Saved first, so the file holds
  // what is on screen.
  const exportRecipe = async () => {
    if (!session) return
    try {
      await session.saveNow()
      const file = await exportRecipeFile(recipe.id, session.getProcesses())
      downloadTextFile(file.json, file.fileName)
      notifySuccess(`Recipe exported as ${file.fileName}. Anyone can import it when they create a recipe.`)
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

  const publish = onToggleVisibility && (() => onToggleVisibility(readiness?.blockers.length ?? 0))
  // Sharing: a header button with a menu, or on phones part of the ⋯ menu.
  const shareItems: { icon: string; label: string; description: string; onSelect: () => void }[] = [
    ...(isPublic && onShare ? [{ icon: '🔗', label: 'Share the recipe', description: 'Send a link, or post it', onSelect: onShare }] : []),
    ...(!isPublic && publish ? [{ icon: '🌐', label: 'Publish and share', description: 'Let anyone find this recipe and add a copy', onSelect: publish }] : []),
    ...(clip.available ? [{ icon: '🎬', label: 'Save as video', description: 'The steps, pictures and voice as a short video', onSelect: () => void clip.open() }] : []),
  ]

  const menuItems: ActionMenuItem[] = [
    ...(onEditDetails ? [{ label: '✏️ Edit name & description', onSelect: onEditDetails }] : []),
    ...(compact ? shareItems.map(({ icon, label, onSelect }) => ({ label: `${icon} ${label}`, onSelect })) : []),
    ...(publish && isPublic ? [{ label: '🔒 Make private', onSelect: publish }] : []),
    ...(view === 'process' ? [{ label: '🖨️ Print', onSelect: () => window.print() }] : []),
    ...(session?.canEdit && !session.loading ? [{ label: '⬇️ Export', onSelect: () => void exportRecipe() }] : []),
    { label: '🐞 Report a problem', onSelect: () => openFeedback({ source: 'recipe_tool', type: 'BUG', recipeId: recipe.id }) },
    ...(onDeleteRecipe ? [{ label: '🗑️ Delete recipe', onSelect: onDeleteRecipe, danger: true }] : []),
  ]

  return (
    <div className="recipe-tool-navbar rt-navbar">
      <div className="rt-navbar-left">
        <button type="button" onClick={goBack} className="rt-button" title="Back to your recipes" aria-label="Back to your recipes">←</button>

        <span className="rt-recipe-name" title={recipe.description || recipe.name}>{recipe.name}</span>

        {!readOnly && onRecipeChange && (
          <RecipeVersionSwitcher recipe={recipe} view={view} onRecipeChange={onRecipeChange} />
        )}

        {making && (
          <button type="button" className={`rt-making-pill is-${making.phase}`} onClick={onOpenMakingCard} title={`${making.title}: open`}>
            {making.pill}
          </button>
        )}
        {!readOnly && !making && !writing && <ReadinessBadge onShowIssue={onShowIssue} />}
        {!readOnly && <span className="rt-save-slot"><SaveStatus editing={view === 'editor'} /></span>}
      </div>

      <div className="rt-navbar-center">
        {compact ? null : readOnly ? (
          <span className="rt-readonly" title="This is another cook’s recipe: add it to your recipes to change it">
            <span aria-hidden>👀</span><span className="hidden sm:inline"> Read only</span>
          </span>
        ) : (
          <div className="rt-tabs" role="tablist" aria-label="Recipe views">
            {TABS.map((tab) => (
              <NavLink
                key={tab.id}
                to={recipeToolPath(recipe.id, tab.id)}
                replace
                role="tab"
                className={({ isActive }) => `rt-tab${isActive ? ' is-active' : ''}`}
                aria-label={tab.label}
              >
                <span aria-hidden>{tab.icon}</span><span className="hidden md:inline"> {tab.label}</span>
              </NavLink>
            ))}
          </div>
        )}
      </div>

      <div className="rt-navbar-right">
        {!compact && (
          <button
            type="button"
            onClick={onAskAi}
            className={`rt-button assistant-launch${assistantOpen ? ' is-active' : ''}`}
            aria-pressed={assistantOpen}
            title="Ask AI about this recipe, or have it changed"
            aria-label="Ask AI about this recipe"
          >
            <span aria-hidden>✨</span><span className="hidden lg:inline"> Ask AI</span>
          </button>
        )}
        {!compact && shareItems.length > 0 && (
          <ToolbarMenu
            label={<><span aria-hidden>📤</span><span className="hidden lg:inline"> Share</span></>}
            ariaLabel="Share this recipe"
            buttonClassName="rt-button"
            placement="bottom-end"
            width={280}
          >
            {shareItems.map((item) => <MenuItem key={item.label} {...item} />)}
          </ToolbarMenu>
        )}

        {!compact && addToMyRecipes && (
          <AddToMyRecipesButton action={addToMyRecipes} className="rt-button" />
        )}

        {!compact && clip.available && (
          <button
            type="button"
            onClick={() => void cookMode.open()}
            className="rt-button is-primary"
            title="Cook: follow the recipe one step at a time, with pictures and voice"
            aria-label="Cook this recipe"
          >
            <span aria-hidden>▶</span> Cook
          </button>
        )}

        {menuItems.length > 0 && <ActionMenu items={menuItems} label={`More actions for ${recipe.name}`} placement="down" />}
      </div>

      {cookMode.element}
      {clip.element}
    </div>
  )
}
