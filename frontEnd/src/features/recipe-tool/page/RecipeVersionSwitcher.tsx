import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { RecipeVersionApi } from '../../../api'
import type { RecipeDetail, RecipeVersionSource, RecipeVersionSummary } from '../../../types/recipe'
import ToolbarMenu, { MenuDivider, MenuHeading, MenuItem } from '../editor/components/ToolbarMenu'
import { useRecipeSession } from '../session/sessionContext'
import { forgetRecipeLocalState } from '../session/forgetRecipeLocalState'
import { useJobTracker } from '../jobs/useJobTracker'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { errorMessage } from '../../../shared/errors'
import { recipeToolPath, type RecipeToolView } from '../recipeToolRoutes'
import NewRecipeVersionModal, { RenameRecipeVersionModal } from './NewRecipeVersionModal'

type RecipeVersionSwitcherProps = {
  recipe: RecipeDetail
  /** The tab being shown, kept when switching to another version. */
  view: RecipeToolView
  /** This version's own fields changed (main flag, label). */
  onRecipeChange: (patch: Partial<RecipeDetail>) => void
}

/** "v3 · Less spicy" */
function versionName(version: { versionNumber?: number; versionLabel?: string | null }): string {
  const number = `v${version.versionNumber ?? 1}`
  return version.versionLabel ? `${number} · ${version.versionLabel}` : number
}

/**
 * Owners only: the recipe's version picker in the Recipe Tool header. Each version is a recipe of its own, so
 * switching is just opening another recipe id; unsaved edits are saved first so nothing is left behind.
 */
export default function RecipeVersionSwitcher({ recipe, view, onRecipeChange }: RecipeVersionSwitcherProps) {
  const navigate = useNavigate()
  const session = useRecipeSession()
  const confirm = useConfirm()
  const { notifySuccess, notifyError } = useNotifications()
  const [versions, setVersions] = useState<RecipeVersionSummary[] | null>(null)
  const [creating, setCreating] = useState(false)
  const [renaming, setRenaming] = useState(false)
  const [busy, setBusy] = useState(false)
  const jobTracker = useJobTracker()
  const [listAttempt, setListAttempt] = useState(0)
  const [listFailed, setListFailed] = useState(false)

  useEffect(() => {
    let cancelled = false
    RecipeVersionApi.list(recipe.id)
      .then((result) => {
        if (cancelled) return
        setVersions(result)
        setListFailed(false)
      })
      .catch(() => { if (!cancelled) setListFailed(true) })
    return () => { cancelled = true }
  }, [recipe.id, listAttempt])

  const currentNumber = recipe.versionNumber ?? 1
  const latestNumber = versions?.reduce((max, version) => Math.max(max, version.versionNumber), currentNumber) ?? currentNumber
  const isPrimary = recipe.primaryVersion !== false
  const onlyVersion = !listFailed && (versions?.length ?? 1) <= 1

  /** Saves pending edits; false (with a message) when they couldn't be saved. */
  const saveFirst = async (): Promise<boolean> => {
    if (!session?.canEdit || session.loading) return true
    const result = await session.saveNow()
    if (!result.ok) {
      notifyError(result.error ?? 'Your latest changes couldn’t be saved. Fix that before switching versions.')
      return false
    }
    return true
  }

  const open = async (versionId: number, targetView: RecipeToolView = view) => {
    if (versionId === recipe.id) return
    if (!(await saveFirst())) return
    navigate(recipeToolPath(versionId, targetView))
  }

  const create = async (source: RecipeVersionSource, label: string) => {
    if (!(await saveFirst())) throw new Error('Your latest changes couldn’t be saved, so the new version wasn’t created.')
    const created = await RecipeVersionApi.create(recipe.id, source, label)
    setCreating(false)
    notifySuccess(`Created ${versionName(created)}. It stays private until you set it as the main version.`)
    navigate(recipeToolPath(created.id, 'editor'))
  }

  const rename = async (label: string) => {
    const updated = await RecipeVersionApi.rename(recipe.id, label)
    setRenaming(false)
    onRecipeChange({ versionLabel: updated.versionLabel ?? null })
    setVersions((current) => current?.map((version) => (
      version.id === recipe.id ? { ...version, versionLabel: updated.versionLabel ?? null } : version
    )) ?? current)
  }

  const makePrimary = async () => {
    const confirmed = await confirm({
      eyebrow: 'Main version',
      title: `Make ${versionName(recipe)} the main version?`,
      message: 'The main version is the one shown in your recipes and, when the recipe is public, the one others see in Discover and through shared links.',
      confirmLabel: 'Set as main',
      tone: 'default',
    })
    if (!confirmed) return
    setBusy(true)
    try {
      setVersions(await RecipeVersionApi.setPrimary(recipe.id))
      onRecipeChange({ primaryVersion: true })
      notifySuccess(`${versionName(recipe)} is now the main version.`)
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to change the main version'))
    } finally {
      setBusy(false)
    }
  }

  const remove = async () => {
    const confirmed = await confirm({
      eyebrow: 'Delete version',
      title: `Delete ${versionName(recipe)}?`,
      message: `This version's steps, images and notes will be permanently removed. The other versions are not affected.${
        isPrimary ? ' The newest remaining version becomes the main version.' : ''} This cannot be undone.`,
      confirmLabel: 'Delete version',
    })
    if (!confirmed) return
    setBusy(true)
    try {
      const remaining = await RecipeVersionApi.delete(recipe.id)
      forgetRecipeLocalState(recipe.id)
      jobTracker.forgetRecipe(recipe.id)
      notifySuccess(`${versionName(recipe)} deleted.`)
      const next = remaining.find((version) => version.primaryVersion) ?? remaining[remaining.length - 1]
      if (next) navigate(recipeToolPath(next.id, view), { replace: true })
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to delete this version'))
      setBusy(false)
    }
  }

  return (
    <>
      <ToolbarMenu
        label={(
          <>
            <span className="rt-version-name">{versionName(recipe)}</span>
            {isPrimary && <span className="rt-version-main">Main</span>}
            <span aria-hidden className="rt-chevron">▾</span>
          </>
        )}
        ariaLabel={`Version: ${versionName(recipe)}${isPrimary ? ' (main)' : ''}. Switch or manage versions`}
        title="Recipe versions"
        buttonClassName="rt-version-chip"
        placement="bottom-start"
        width={280}
        disabled={busy}
      >
        <MenuHeading>Versions</MenuHeading>
        {listFailed && (
          <MenuItem label="The versions couldn’t be loaded. Try again" onSelect={() => setListAttempt((attempt) => attempt + 1)} />
        )}
        {(versions ?? [{ id: recipe.id, versionNumber: currentNumber, versionLabel: recipe.versionLabel, primaryVersion: isPrimary }]).map((version) => (
          <MenuItem
            key={version.id}
            icon={version.id === recipe.id ? '●' : '○'}
            label={versionName(version)}
            trailing={version.primaryVersion ? 'Main' : undefined}
            onSelect={() => void open(version.id)}
            title={version.id === recipe.id ? 'The version you are viewing' : `Open ${versionName(version)}`}
          />
        ))}
        <MenuDivider />
        <MenuItem icon="＋" label="New version…" onSelect={() => setCreating(true)} />
        <MenuDivider />
        <MenuHeading>This version</MenuHeading>
        <MenuItem
          icon="★"
          label="Set as main version"
          disabled={isPrimary}
          title={isPrimary ? 'This is already the main version' : undefined}
          onSelect={() => void makePrimary()}
        />
        <MenuItem icon="✏️" label="Rename version" onSelect={() => setRenaming(true)} />
        <MenuItem
          icon="🗑️"
          label="Delete version"
          disabled={onlyVersion}
          title={onlyVersion ? 'A recipe’s only version can’t be deleted — delete the recipe instead' : undefined}
          onSelect={() => void remove()}
        />
      </ToolbarMenu>

      {creating && (
        <NewRecipeVersionModal
          currentVersionNumber={currentNumber}
          latestVersionNumber={latestNumber}
          onCreate={create}
          onClose={() => setCreating(false)}
        />
      )}
      {renaming && (
        <RenameRecipeVersionModal
          versionNumber={currentNumber}
          label={recipe.versionLabel ?? ''}
          onSave={rename}
          onClose={() => setRenaming(false)}
        />
      )}
    </>
  )
}
