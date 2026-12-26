import { useCallback, useEffect, useMemo, useState, useSyncExternalStore } from 'react'
import type { ReactNode } from 'react'
import { ProcessApi, RecipeDetailApi, httpStatusOf } from '../../../api'
import type { Process } from '../../../types/process'
import type { RecipeDetail } from '../../../types/recipe'
import { remapActionOnProcessRefs } from '../model/subprocessReferences'
import { useJobTracker } from '../jobs/useJobTracker'
import { SaveCoordinator } from './persistence/saveCoordinator'
import { SessionHistory } from './persistence/sessionHistory'
import { fingerprint, persistSnapshot, remapProcessIds, type PersistenceApi } from './persistence/snapshotPersistence'
import { browserStorage, clearRecovery, pruneRecoveries, readRecovery, type RecoverySnapshot } from './persistence/recoveryStore'
import { mergeRecoveredProcesses, restoreSnapshot, withBackendPictures } from './persistence/sessionSnapshot'
import { SessionStore } from './persistence/sessionStore'
import { RecipeSessionContext, type RecipeSessionContextValue } from './sessionContext'
import RecoveryPrompt from './RecoveryPrompt'
import { useRecoveryMirror } from './useRecoveryMirror'
import { useRefreshOnReturn } from './useRefreshOnReturn'
import { useVisualsApplier } from './useVisualsApplier'
import { withoutStrayMainProcesses } from '../model/mainProcess'
import { loadNewIngredientsOf } from './newIngredients'
import { errorMessage } from '../../../shared/errors'
import { otherOpenPages, PAGE_ID } from '../../../shared/openPage'

/** Pause in editing after which the session autosaves. */
const AUTOSAVE_DEBOUNCE_MS = 1500
/** Recovery copies nobody came back for are dropped after this long. */
const RECOVERY_MAX_AGE_MS = 30 * 24 * 60 * 60 * 1000

type RecoveryOffer = { snapshot: RecoverySnapshot; backendChanged: boolean; openPages: ReadonlySet<string> }

type RecipeSessionProviderProps = {
  recipeId: number
  canEdit?: boolean
  /** The recipe's details, when the page has just loaded them: saves asking for them again. */
  detail?: RecipeDetail
  /** The recipe's details were read again and may have changed elsewhere. */
  onDetailRefreshed?: (detail: RecipeDetail) => void
  children: ReactNode
}

/** What the backend has now. */
const fetchRecipe = async (recipeId: number, known: RecipeDetail | null) => {
  // The revision is read *before* the processes: a save landing between the two reads can then
  // only cause a false conflict later, never a silent overwrite.
  const detail = known ?? await RecipeDetailApi.getRecipeDetail(recipeId)
  // A MAIN process created twice at once is briefly duplicated on the backend; never keep the doomed copy.
  const processes = withoutStrayMainProcesses(await ProcessApi.listByRecipe(recipeId), detail.mainProcessId)
  await loadNewIngredientsOf(processes)
  return { detail, revision: detail.processRevision ?? 0, processes }
}

/** Provides one recipe's editing session (see RecipeSessionContextValue) to the editor and recipe view. */
export function RecipeSessionProvider({ recipeId, canEdit = true, detail, onDetailRefreshed, children }: RecipeSessionProviderProps) {
  // Good for the first load only: a later one is there to see what changed since.
  const [initialDetail] = useState(() => new Map(detail ? [[0, detail]] : []))
  const [store] = useState(() => new SessionStore())
  const [history] = useState(() => new SessionHistory<Process[]>())
  const [loadNonce, setLoadNonce] = useState(0)
  const [loadResult, setLoadResult] = useState<{ key: string; error: string | null } | null>(null)
  const [version, setVersion] = useState(0)
  const [focusRequest, setFocusRequest] = useState<{ processId: number; token: number } | null>(null)
  const [historyFlags, setHistoryFlags] = useState({ canUndo: false, canRedo: false })
  const [recoveryOffer, setRecoveryOffer] = useState<RecoveryOffer | null>(null)
  const [storage] = useState(browserStorage)
  const jobTracker = useJobTracker()

  // Loading is derived from which load finished last, so a reload (another recipe, or "reload" after a
  // conflict) shows as loading at once without resetting state inside the effect.
  const loadKey = `${recipeId}:${canEdit}:${loadNonce}`
  const loading = loadResult?.key !== loadKey
  const loadError = loading ? null : loadResult.error

  const bumpVersion = useCallback(() => setVersion((v) => v + 1), [])
  const notifyReseed = useCallback(() => store.notifyReseed(), [store])
  const subscribeReseed = useCallback((listener: () => void) => store.subscribeReseed(listener), [store])

  const syncHistoryFlags = useCallback(() => {
    setHistoryFlags((flags) => (flags.canUndo === history.canUndo && flags.canRedo === history.canRedo
      ? flags
      : { canUndo: history.canUndo, canRedo: history.canRedo }))
  }, [history])

  /** A save created processes for real: swap their temporary ids everywhere the session keeps them. */
  const applyAssignedIds = useCallback((idMap: Map<number, number>) => {
    store.setProcesses(remapProcessIds(store.processes, idMap, remapActionOnProcessRefs))
    history.map((snapshot) => remapProcessIds(snapshot, idMap, remapActionOnProcessRefs), (id) => idMap.get(id) ?? id)
    store.addAliases(idMap)
    notifyReseed()
    bumpVersion()
  }, [store, history, notifyReseed, bumpVersion])

  const [coordinator] = useState(() => {
    const api: PersistenceApi = {
      createMainProcess: () => RecipeDetailApi.createMainProcess(recipeId),
      createProcess: (request) => ProcessApi.create(recipeId, request),
      updateAll: (items, baseRevision, save) => ProcessApi.updateAll(recipeId, items, baseRevision, save, { uiAction: 'editor.save' }),
      listProcesses: () => ProcessApi.listByRecipe(recipeId),
      deleteProcess: async (processId) => {
        try {
          await ProcessApi.delete(recipeId, processId)
        } catch (error) {
          if (httpStatusOf(error) !== 404) throw error // already gone is what we wanted
        }
      },
    }
    return new SaveCoordinator({
      // Reads the session's latest content at call time; persistSnapshot validates/saves it exactly
      // like an explicit Save would — there is no separate, weaker autosave path.
      save: async () => {
        await persistSnapshot(store.processes, store.persisted, api, remapActionOnProcessRefs, applyAssignedIds)
      },
      statusOf: httpStatusOf,
      autosave: canEdit,
      debounceMs: AUTOSAVE_DEBOUNCE_MS,
    })
  })
  const saveState = useSyncExternalStore(coordinator.subscribe, coordinator.getState)

  const { noteChange, mirrorNow } = useRecoveryMirror({ recipeId, canEdit, coordinator, store, storage })

  // --- loading -------------------------------------------------------------------------------

  /** Starts the session over from what the backend has. */
  const install = useCallback((processes: Process[], revision: number) => {
    store.load(processes, revision)
    history.clear()
    coordinator.reset()
    syncHistoryFlags()
    bumpVersion()
    notifyReseed()
  }, [store, history, coordinator, syncHistoryFlags, bumpVersion, notifyReseed])

  useEffect(() => {
    let cancelled = false
    const load = async () => ({
      ...await fetchRecipe(recipeId, initialDetail.get(loadNonce) ?? null),
      openPages: canEdit ? await otherOpenPages() : new Set<string>(),
    })
    load()
      .then(({ revision, processes, openPages }) => {
        if (cancelled) return
        install(processes, revision)

        if (canEdit) {
          pruneRecoveries(storage, RECOVERY_MAX_AGE_MS)
          const recovered = readRecovery(storage, recipeId, openPages)
          if (recovered && fingerprint(recovered.processes) === store.persisted.fingerprint) {
            clearRecovery(storage, recipeId, openPages) // the backend already has exactly this
          } else if (recovered) {
            setRecoveryOffer({ snapshot: recovered, backendChanged: recovered.baseRevision !== revision, openPages })
          }
        }
        setLoadResult({ key: loadKey, error: null })
        // Re-attach to any generation/visuals job still running (or finished while the user was
        // away) — the visuals applier below then fills in the steps generated so far.
        void jobTracker.discover(recipeId)
      })
      .catch((error) => {
        if (!cancelled) setLoadResult({ key: loadKey, error: errorMessage(error, 'Unable to load this recipe\'s processes') })
      })
    return () => {
      cancelled = true
    }
  }, [loadKey, loadNonce, initialDetail, recipeId, canEdit, jobTracker, store, storage, install])

  const retryLoad = useCallback(() => setLoadNonce((nonce) => nonce + 1), [])

  const refresh = useCallback(async () => {
    const { detail: latest, revision, processes } = await fetchRecipe(recipeId, null)
    onDetailRefreshed?.(latest)
    if (revision > store.persisted.revision && !coordinator.hasPendingChanges()) {
      install(processes, revision)
      return true
    }
    // An older revision can only be an answer that crossed with a save from here: its steps are out of date, but the
    // pictures on them are not part of any save.
    const pictured = withBackendPictures(store.processes, processes)
    if (pictured !== store.processes) {
      store.setProcesses(pictured)
      notifyReseed()
      bumpVersion()
    }
    return false
  }, [recipeId, store, coordinator, install, notifyReseed, bumpVersion, onDetailRefreshed])

  const handlePicturesApplied = useCallback(() => {
    notifyReseed()
    bumpVersion()
  }, [notifyReseed, bumpVersion])
  const handlePicturesFinished = useCallback(() => {
    refresh().catch((error) => console.error('Unable to load the newest pictures:', error))
  }, [refresh])
  useVisualsApplier({
    enabled: !loading && !loadError, recipeId, jobTracker, store, onApplied: handlePicturesApplied, onFinished: handlePicturesFinished,
  })
  useRefreshOnReturn({ enabled: canEdit && !loading && !loadError, recipeId, jobTracker, refresh })

  // --- mutations -----------------------------------------------------------------------------

  const getProcesses = useCallback(() => store.processes, [store])
  const getProcess = useCallback((processId: number) => store.processes.find((process) => process.id === processId), [store])
  const getPersistedRevision = useCallback(() => store.persisted.revision, [store])
  const resolveProcessId = useCallback((processId: number) => store.resolveId(processId), [store])

  const updateProcess = useCallback<RecipeSessionContextValue['updateProcess']>((processId, patch) => {
    const current = store.processes
    const index = current.findIndex((process) => process.id === processId)
    if (index === -1) return

    const next = current.slice()
    next[index] = { ...current[index], ...patch }
    store.setProcesses(next)
    // Looking around (pan, zoom) is not an edit: it goes along with the next save.
    if (Object.keys(patch).every((key) => key === 'viewport')) return
    bumpVersion()
    noteChange()
  }, [store, noteChange, bumpVersion])

  const addProcess = useCallback<RecipeSessionContextValue['addProcess']>((process, options) => {
    if (options?.persisted) store.markPersisted(process)
    const current = store.processes
    const index = current.findIndex((existing) => existing.id === process.id)
    store.setProcesses(index === -1
      ? [...current, process]
      : current.map((existing, i) => (i === index ? process : existing)))
    if (index !== -1) notifyReseed()
    bumpVersion()
    noteChange()
  }, [store, noteChange, notifyReseed, bumpVersion])

  const removeProcess = useCallback((processId: number) => {
    store.setProcesses(store.processes.filter((process) => process.id !== processId))
    bumpVersion()
    noteChange()
  }, [store, noteChange, bumpVersion])

  // --- history -------------------------------------------------------------------------------

  const recordHistory = useCallback<RecipeSessionContextValue['recordHistory']>(({ before, ...options }) => {
    history.record(before ?? store.processes, options)
    syncHistoryFlags()
  }, [store, history, syncHistoryFlags])

  const restore = useCallback((entry: { snapshot: Process[]; focusProcessId: number | null } | null) => {
    if (!entry) return
    store.setProcesses(restoreSnapshot(entry.snapshot, store.processes))
    const focusProcessId = entry.focusProcessId
    if (focusProcessId != null) setFocusRequest((request) => ({ processId: focusProcessId, token: (request?.token ?? 0) + 1 }))
    syncHistoryFlags()
    notifyReseed()
    bumpVersion()
    noteChange()
  }, [store, syncHistoryFlags, noteChange, notifyReseed, bumpVersion])

  const undo = useCallback(() => restore(history.undo(store.processes)), [store, history, restore])
  const redo = useCallback(() => restore(history.redo(store.processes)), [store, history, restore])

  // --- saving / recovery / conflicts ------------------------------------------------------------

  const saveNow = useCallback(async () => {
    const ok = await coordinator.flush()
    return { ok, error: ok ? null : coordinator.getState().error }
  }, [coordinator])

  const resolveConflict = useCallback(async (choice: 'reload' | 'keepMine') => {
    if (choice === 'reload') {
      clearRecovery(storage, recipeId, await otherOpenPages())
      coordinator.reset()
      setLoadNonce((nonce) => nonce + 1)
      return
    }
    // Rebase this session onto what the recipe is now and save it over that.
    const { revision, processes } = await fetchRecipe(recipeId, null)
    store.rebase(processes, revision)
    coordinator.resolveConflict()
    await coordinator.flush()
  }, [coordinator, store, storage, recipeId])

  const recoverChanges = useCallback(() => {
    if (!recoveryOffer) return
    const { snapshot, openPages } = recoveryOffer
    // Undoable like any other operation: Undo returns to what the backend had.
    history.record(store.processes, { focusProcessId: null })
    // A recovered copy can hold a MAIN process the backend has since dropped as a duplicate; keep the backend's.
    const backendMainId = store.processes.find((process) => process.type === 'MAIN')?.id
    store.setProcesses(withoutStrayMainProcesses(mergeRecoveredProcesses(snapshot.processes, snapshot.persistedIds, store.processes), backendMainId))
    setRecoveryOffer(null)
    syncHistoryFlags()
    notifyReseed()
    bumpVersion()
    noteChange() // autosave persists it; this page's recovery copy is cleared once that's confirmed
    mirrorNow() // from here on this page keeps the copy, so the one it came from can go
    clearRecovery(storage, recipeId, new Set([...openPages, PAGE_ID]))
  }, [store, storage, recipeId, recoveryOffer, history, syncHistoryFlags, noteChange, mirrorNow, notifyReseed, bumpVersion])

  const discardRecovery = useCallback(() => {
    clearRecovery(storage, recipeId, recoveryOffer?.openPages)
    setRecoveryOffer(null)
  }, [storage, recipeId, recoveryOffer])

  const value = useMemo<RecipeSessionContextValue>(() => ({
    recipeId,
    loading,
    loadError,
    retryLoad,
    canEdit,
    version,
    getProcesses,
    getProcess,
    anyDirty: saveState.status !== 'saved',
    updateProcess,
    addProcess,
    removeProcess,
    saveState,
    saveNow,
    getPersistedRevision,
    recordHistory,
    undo,
    redo,
    canUndo: historyFlags.canUndo,
    canRedo: historyFlags.canRedo,
    subscribeReseed,
    focusRequest,
    resolveProcessId,
    refresh,
    resolveConflict,
  }), [recipeId, loading, loadError, retryLoad, canEdit, version, getProcesses, getProcess, saveState, updateProcess, addProcess, removeProcess,
    saveNow, getPersistedRevision, recordHistory, undo, redo, historyFlags, subscribeReseed, focusRequest, resolveProcessId, refresh, resolveConflict])

  return (
    <RecipeSessionContext.Provider value={value}>
      {children}
      {recoveryOffer && !loading && (
        <RecoveryPrompt
          writtenAt={recoveryOffer.snapshot.writtenAt}
          backendChanged={recoveryOffer.backendChanged}
          onRecover={recoverChanges}
          onDiscard={discardRecovery}
        />
      )}
    </RecipeSessionContext.Provider>
  )
}
