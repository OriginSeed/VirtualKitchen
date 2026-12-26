import { useCallback, useEffect, useMemo, useState } from 'react'
import { plural } from '@vk/core/format/number'
import { ProcessApi, RecipeDetailApi } from '../../../api'
import type { Process, ProcessNode } from '../../../types/process'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { ErrorState } from '../../../shared/components/page'
import { errorMessage } from '../../../shared/errors'
import RecipeStepPanel from '../editor/components/RecipeStepPanel'
import RecipeSaveStatus from '../editor/components/RecipeSaveStatus'
import { useResolveConflict } from '../session/useResolveConflict'
import { PREPARATION_NAME } from '../model/mergePreparations'
import { getPreparationProcess } from '../model/preparationFlows'
import { DEFAULT_NODE_SIZE, RECIPE_NODE_TYPES } from '../model/recipeNodeTypes'
import {
  applyRecipeStepFieldUpdate,
  createDefaultRecipeStepNodeData,
  normalizeRecipeStepNodeData,
  withoutAnnotationsOfRemovedTargets,
  withRecipeStepActionOnIngredients,
  withRecipeStepActionOnProcesses,
  withRecipeStepActionOnSteps,
  type ActionOnIngredient,
  type RecipeStepActionOnProcess,
  type RecipeStepNodeData,
} from '../model/recipeStepData'
import { buildStepOutputGraph } from '../model/recipeStepOutputs'
import { insertStep, moveStep, removeStep, stepChains, type StepChain } from '../model/stepList'
import { useRecipeSession } from '../session/sessionContext'
import { useRecipeReadiness } from '../session/useRecipeReadiness'
import { buildRecipePresentation, describeRef, type RecipeTimelineItem } from '../view/model/recipeView'
import { OutlineLines } from './RecipeOutline'
import './StepListEditor.css'

type StepListEditorProps = {
  recipeId: number
  onClose: () => void
  onMainProcessChanged: (mainProcessId: number) => void
  /** Closes the list and opens Ask AI, offered while there are no steps. */
  onAskAi: () => void
}

const newId = () => crypto.randomUUID()

const newStepNode = (): ProcessNode => ({
  id: newId(),
  kind: 'STEP',
  type: RECIPE_NODE_TYPES.step,
  data: createDefaultRecipeStepNodeData() as unknown as Record<string, unknown>,
  width: DEFAULT_NODE_SIZE.step.width,
  height: DEFAULT_NODE_SIZE.step.height,
  draggable: true,
  selectable: true,
  deletable: true,
})

/** What a row says: the step as the recipe page has it, or a check's question and where its answers lead. */
const rowText = (item: RecipeTimelineItem, node: ProcessNode) => {
  if (item.kind === 'check') {
    return {
      title: item.question,
      detail: item.outcomes
        .map(({ answer, direction, target }) => `${answer}: ${direction === 'back' ? 'back to ' : ''}${describeRef(target, false)}`)
        .join(' · '),
    }
  }
  const { step } = normalizeRecipeStepNodeData(node.data)
  if (!step.action && !step.actionDescription.trim()) return { title: 'New step: choose an action', detail: '' }
  return { title: item.name, detail: item.nameSaysAll ? '' : item.instructionText }
}

/**
 * Phones (and anywhere the canvas isn't open): a recipe's steps as lists, one for each thing made ready first, then
 * the cooking, with the recipe page's numbers and words. Steps are added, edited (with the editor's own step form),
 * reordered and deleted here; the connections follow the list order. Checks and branches are shown but need the
 * canvas. Every change goes through the recipe session, so undo, autosave and readiness work exactly as in the editor.
 */
export default function StepListEditor({ recipeId, onClose, onMainProcessChanged, onAskAi }: StepListEditorProps) {
  const session = useRecipeSession()
  const resolveConflict = useResolveConflict()
  const readiness = useRecipeReadiness()
  const confirm = useConfirm()
  const { notifyError } = useNotifications()
  const processes = useMemo(() => session?.getProcesses() ?? [], [session])
  const main = processes.find((process) => process.type === 'MAIN') ?? null
  const preparation = getPreparationProcess(processes)
  const { sections } = useMemo(() => buildRecipePresentation(processes), [processes])
  const [editing, setEditing] = useState<{ processId: number; nodeId: string } | null>(null)
  const [busy, setBusy] = useState(false)

  // Escape closes the step form first, then the list.
  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return
      // A sheet or dialog over the list closes by itself.
      if (document.querySelector('.vk-bottom-sheet-backdrop, .flow-canvas-export-modal-overlay')) return
      if (editing) setEditing(null)
      else onClose()
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [editing, onClose])

  const issueCount = useCallback((nodeId: string) =>
    (readiness?.issues ?? []).filter((issue) => issue.nodeId === nodeId).length, [readiness])

  /** One undoable change of a process's graph. */
  const applyGraph = useCallback((process: Process, graph: { nodes: ProcessNode[]; edges: Process['edges'] }) => {
    if (!session) return
    session.recordHistory({ focusProcessId: process.id })
    session.updateProcess(process.id, { nodes: graph.nodes, edges: graph.edges })
  }, [session])

  const addStep = (process: Process, chain: StepChain | null, afterId: string | null) => {
    const node = newStepNode()
    applyGraph(process, insertStep(process, chain, afterId, node, newId))
    setEditing({ processId: process.id, nodeId: node.id })
  }

  const deleteStep = async (process: Process, nodeId: string) => {
    const chain = stepChains(process).find((candidate) => candidate.ids.includes(nodeId))
    if (!chain?.editable) return
    const ok = await confirm({
      title: 'Delete this step?',
      message: 'Steps before and after it are joined up. You can undo this.',
      confirmLabel: 'Delete step',
      tone: 'danger',
    })
    if (!ok) return
    const graph = removeStep(process, chain, nodeId, newId)
    // Steps that used this step's result no longer can.
    const nodes = graph.nodes.map((node) => {
      if (node.kind !== 'STEP') return node
      const used = normalizeRecipeStepNodeData(node.data).step.actionOn.steps.map((entry) => entry.stepId)
      return used.includes(nodeId)
        ? { ...node, data: withRecipeStepActionOnSteps(node.data, used.filter((id) => id !== nodeId)) as unknown as Record<string, unknown> }
        : node
    })
    applyGraph(process, { nodes, edges: graph.edges })
    setEditing(null)
  }

  /** A copy of the step right after it, opened for editing. */
  const duplicateStep = (process: Process, nodeId: string) => {
    const chain = stepChains(process).find((candidate) => candidate.ids.includes(nodeId))
    const original = process.nodes.find((node) => node.id === nodeId)
    if (!chain?.editable || !original) return
    const copy: ProcessNode = { ...structuredClone(original), id: newId() }
    applyGraph(process, insertStep(process, chain, nodeId, copy, newId))
    setEditing({ processId: process.id, nodeId: copy.id })
  }

  const move = (process: Process, chain: StepChain, nodeId: string, direction: -1 | 1) =>
    applyGraph(process, moveStep(process, chain, nodeId, direction, newId))

  /** The recipe has no main process yet (a blank recipe): create it, then add its first step. */
  const createMainWithStep = async () => {
    if (!session) return
    setBusy(true)
    try {
      const created = await RecipeDetailApi.createMainProcess(recipeId)
      session.recordHistory({ focusProcessId: created.id })
      session.addProcess(created, { persisted: true })
      onMainProcessChanged(created.id)
      const node = newStepNode()
      session.updateProcess(created.id, insertStep(created, null, null, node, newId))
      setEditing({ processId: created.id, nodeId: node.id })
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to add the first step'))
    } finally {
      setBusy(false)
    }
  }

  /** Something else to make ready first: a new group (creating the recipe's Preparation when it has none). */
  const addPreparationFlow = async () => {
    if (!session) return
    let target = preparation
    if (!target) {
      setBusy(true)
      try {
        const created = await ProcessApi.create(recipeId, { type: 'SUBPROCESS', name: PREPARATION_NAME })
        session.recordHistory({ focusProcessId: created.id })
        session.addProcess(created, { persisted: true })
        target = created
      } catch (error) {
        notifyError(errorMessage(error, 'Unable to add a preparation'))
        return
      } finally {
        setBusy(false)
      }
    }
    addStep(target, null, null)
  }

  // ---- the step form's updaters (the same ones the canvas uses, applied to the session) ----
  const editingProcess = editing ? processes.find((process) => process.id === editing.processId) ?? null : null
  const editingNode = editingProcess?.nodes.find((node) => node.id === editing?.nodeId) ?? null
  const editingChainEditable = Boolean(editingProcess && editingNode
    && stepChains(editingProcess).find((chain) => chain.ids.includes(editingNode.id))?.editable)

  const updateStepData = useCallback((nodeId: string, coalesceField: string, update: (data: unknown) => RecipeStepNodeData) => {
    if (!session || !editing) return
    const process = session.getProcess(editing.processId)
    if (!process) return
    session.recordHistory({ focusProcessId: process.id, coalesceKey: `${process.id}:${nodeId}:${coalesceField}` })
    session.updateProcess(process.id, {
      nodes: process.nodes.map((node) => (node.id === nodeId ? { ...node, data: update(node.data) as unknown as Record<string, unknown> } : node)),
    })
  }, [session, editing])
  const updateStepField = useCallback((nodeId: string, field: string, value: string) =>
    updateStepData(nodeId, field, (data) => applyRecipeStepFieldUpdate(data, field, value)), [updateStepData])
  const updateActionOnIngredients = useCallback((nodeId: string, ingredients: ActionOnIngredient[]) =>
    updateStepData(nodeId, 'actionOn.ingredients', (data) =>
      withoutAnnotationsOfRemovedTargets(normalizeRecipeStepNodeData(data).step, withRecipeStepActionOnIngredients(data, ingredients))), [updateStepData])
  const updateActionOnProcesses = useCallback((nodeId: string, references: RecipeStepActionOnProcess[]) =>
    updateStepData(nodeId, 'actionOn.processes', (data) =>
      withoutAnnotationsOfRemovedTargets(normalizeRecipeStepNodeData(data).step, withRecipeStepActionOnProcesses(data, references))), [updateStepData])
  const updateActionOnSteps = useCallback((nodeId: string, stepIds: string[]) =>
    updateStepData(nodeId, 'actionOn.steps', (data) =>
      withoutAnnotationsOfRemovedTargets(normalizeRecipeStepNodeData(data).step, withRecipeStepActionOnSteps(data, stepIds))), [updateStepData])
  const stepOutputGraph = useMemo(
    () => buildStepOutputGraph(editingProcess?.nodes ?? [], editingProcess?.edges ?? []),
    [editingProcess],
  )

  const renderChain = (process: Process, chain: StepChain, part: string | null) => {
    const nodeById = new Map(process.nodes.map((node) => [node.id, node]))
    const section = sections.find((candidate) => candidate.key === String(process.id))
    const itemKey = (id: string) => `${process.id}:${id}`
    const itemIndex = new Map(section?.items.map((item, index) => [item.key, index]))
    const indexOf = (id: string) => itemIndex.get(itemKey(id)) ?? 0
    // What is made ready first is one step of the recipe: it has the number, and its steps are points under it.
    const flow = section?.flows?.find((candidate) => candidate.items.some((item) => item.key === itemKey(chain.ids[0])))
    const heading = flow ? `${flow.number} · ${flow.title}` : part
    // A part with checks or branches is listed in the order the recipe reads (an editable chain already is).
    const ids = chain.editable ? chain.ids : [...chain.ids].sort((a, b) => indexOf(a) - indexOf(b))
    return (
      <div className="step-list-chain" key={`${process.id}:${chain.ids[0]}`}>
        {heading && <h3 className="step-list-chain-title">{heading}</h3>}
        {!chain.editable && (
          <p className="step-list-note">Tap a step to change it. Because there are checks here, steps can only be added or moved on a computer or tablet.</p>
        )}
        <ol className="step-list-rows">
          {ids.map((id, index) => {
            const node = nodeById.get(id)
            const item = section?.items[indexOf(id)]
            if (!node || item?.key !== itemKey(id)) return null
            const text = rowText(item, node)
            const isCheck = item.kind === 'check'
            const issues = issueCount(id)
            return (
              <li key={id} className={`step-list-row${isCheck ? ' is-check' : ''}`}>
                <button
                  type="button"
                  className="step-list-row-main"
                  disabled={isCheck}
                  onClick={() => setEditing({ processId: process.id, nodeId: id })}
                >
                  <span className="step-list-number" aria-hidden="true">{isCheck ? '?' : flow ? '•' : item.number}</span>
                  <span className="step-list-text">
                    <strong>{text.title}</strong>
                    {text.detail && <small>{text.detail}</small>}
                  </span>
                  {issues > 0 && <span className="step-list-issues" aria-label={`${plural(issues, 'thing')} to finish`}>{issues}</span>}
                </button>
                {chain.editable && (
                  <span className="step-list-move">
                    <button type="button" aria-label="Move up" disabled={index === 0} onClick={() => move(process, chain, id, -1)}>↑</button>
                    <button type="button" aria-label="Move down" disabled={index === chain.ids.length - 1} onClick={() => move(process, chain, id, 1)}>↓</button>
                  </span>
                )}
              </li>
            )
          })}
        </ol>
        {chain.editable && (
          <button type="button" className="step-list-add" onClick={() => addStep(process, chain, chain.ids[chain.ids.length - 1])}>
            + Add step
          </button>
        )}
      </div>
    )
  }

  const preparationChains = preparation ? stepChains(preparation) : []
  const mainChains = main ? stepChains(main) : []

  return (
    <div className="step-list-editor" role="dialog" aria-modal="true" aria-label="Edit steps">
      <header className="step-list-header">
        <span className="step-list-save-status">
          {session && !session.loading && (
            <RecipeSaveStatus saveState={session.saveState} onSaveNow={() => void session.saveNow()} onResolveConflict={(choice) => void resolveConflict(choice)} />
          )}
        </span>
        <span className="step-list-header-actions">
          <button type="button" className="step-list-header-btn is-icon" aria-label="Undo" title="Undo" disabled={!session?.canUndo} onClick={() => session?.undo()}>↶</button>
          <button type="button" className="step-list-header-btn is-icon" aria-label="Redo" title="Redo" disabled={!session?.canRedo} onClick={() => session?.redo()}>↷</button>
          <button type="button" className="step-list-header-btn is-icon is-close" aria-label="Done: close Edit steps" title="Done" onClick={onClose}>✕</button>
        </span>
      </header>

      {!session || session.loading ? (
        <div className="step-list-body"><OutlineLines count={6} /></div>
      ) : session.loadError ? (
        <div className="step-list-body">
          <ErrorState title="The steps couldn’t be loaded" message={session.loadError} onRetry={session.retryLoad} />
        </div>
      ) : <div className="step-list-body">
        <section className="step-list-section" aria-label="Preparation">
          <h2 className="step-list-section-title">Preparation</h2>
          <p className="step-list-note">What to make ready before cooking, like chopped onions or a marinade.</p>
          {preparationChains.map((chain) => renderChain(preparation!, chain, null))}
          <button type="button" className="step-list-add is-secondary" disabled={busy} onClick={() => void addPreparationFlow()}>
            {preparationChains.length > 0 ? '+ Prepare something else' : '+ Prepare something first'}
          </button>
        </section>

        <section className="step-list-section" aria-label="Cooking">
          <h2 className="step-list-section-title">Cooking</h2>
          {mainChains.map((chain, index) => renderChain(main!, chain, mainChains.length > 1 ? `Part ${index + 1}` : null))}
          {main && mainChains.length === 0 && (
            <button type="button" className="step-list-add" onClick={() => addStep(main, null, null)}>+ Add the first step</button>
          )}
          {!main && (
            <button type="button" className="step-list-add" disabled={busy} onClick={() => void createMainWithStep()}>+ Add the first step</button>
          )}
          {(!main || mainChains.length === 0) && (
            <button type="button" className="step-list-add is-secondary" onClick={onAskAi}>
              ✨ Or ask AI to write the steps
            </button>
          )}
        </section>
      </div>}

      {editingProcess && editingNode && editingNode.kind === 'STEP' && (
        <div className="step-list-form" role="dialog" aria-modal="true" aria-label="Edit step">
          <RecipeStepPanel
            node={{ id: editingNode.id, data: editingNode.data }}
            recipeProcesses={processes}
            isPreparation={editingProcess.type === 'SUBPROCESS'}
            updateStepField={updateStepField}
            updateActionOnIngredients={updateActionOnIngredients}
            updateActionOnProcesses={updateActionOnProcesses}
            updateActionOnSteps={updateActionOnSteps}
            updateStepData={updateStepData}
            stepOutputGraph={stepOutputGraph}
            onDeleteNode={editingChainEditable ? (nodeId) => void deleteStep(editingProcess, nodeId) : undefined}
            onDuplicateNode={editingChainEditable ? (nodeId) => duplicateStep(editingProcess, nodeId) : undefined}
            recipeId={recipeId}
            processId={editingProcess.id}
            issues={(readiness?.issues ?? []).filter((issue) => issue.nodeId === editingNode.id)}
            variant="popup"
            onClose={() => setEditing(null)}
            onSaveAndClose={() => setEditing(null)}
          />
        </div>
      )}
    </div>
  )
}
