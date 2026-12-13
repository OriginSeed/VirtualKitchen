import { useCallback, useEffect, useMemo, useState } from 'react'
import { ProcessApi, RecipeDetailApi } from '../../../api'
import type { Process, ProcessNode } from '../../../types/process'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { errorMessage } from '../../../shared/errors'
import RecipeStepPanel from '../editor/components/RecipeStepPanel'
import RecipeSaveStatus from '../editor/components/RecipeSaveStatus'
import { useResolveConflict } from '../session/useResolveConflict'
import { PREPARATION_NAME } from '../model/mergePreparations'
import { expectedOutputOf, getPreparationProcess } from '../model/preparationFlows'
import { normalizeConditionNodeData } from '../model/recipeConditionData'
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
import { toPlainText } from '../model/stepAnnotations'
import { insertStep, moveStep, removeStep, stepChains, type StepChain } from '../model/stepList'
import { getProcessReadingOrder } from '../model/processReadingOrder'
import { useRecipeSession } from '../session/sessionContext'
import { useRecipeReadiness } from '../session/useRecipeReadiness'
import type { RecipeAiTaskType } from '../../../types/recipeAiWorkflow'
import PhoneAiMenu from './PhoneAiMenu'
import PhoneAiStatusBar from './PhoneAiStatusBar'
import './StepListEditor.css'
import './PhoneAiCreation.css'

type StepListEditorProps = {
  recipeId: number
  onClose: () => void
  onMainProcessChanged: (mainProcessId: number) => void
  /** Opens AI Recipe Creation (with `tasks` pre-ticked); adds the AI menu and AI status bar here. */
  onOpenAi?: (tasks?: RecipeAiTaskType[]) => void
  /** Opens the recipe's visuals. */
  onOpenVisuals?: () => void
  /** Opens "Create or edit flow with AI" (Override with new flow / Edit current flow). */
  onOpenFlow?: () => void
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

/** What a row says about a node: a step's derived title and timing, or a check's question. */
const rowText = (node: ProcessNode) => {
  if (node.kind === 'CONDITION') {
    const question = normalizeConditionNodeData(node.data).condition.question.trim()
    return { title: question || 'Check', detail: 'Check · edit branches on a computer', isCheck: true }
  }
  const data = normalizeRecipeStepNodeData(node.data)
  const { step } = data
  // References to other steps or ingredients are stored as `@[label](kind:id)`: show their labels, never the ids.
  const description = toPlainText(step.actionDescription).trim()
  const parts = [
    step.durationValue && step.durationUnit ? `${step.durationValue} ${step.durationUnit}` : '',
    step.actionOn.ingredients.length > 0
      ? `${step.actionOn.ingredients.length} ingredient${step.actionOn.ingredients.length === 1 ? '' : 's'}`
      : '',
  ].filter(Boolean)
  return {
    title: data.title.trim() || 'New step: choose an action',
    detail: parts.join(' · ') || description.slice(0, 70),
    isCheck: false,
  }
}

/**
 * Phones (and anywhere the canvas isn't open): a recipe's steps as lists — one per Preparation flow, then the main
 * process. Steps are added, edited (with the editor's own step form), reordered and deleted here; the connections
 * follow the list order. Checks and branches are shown but need the canvas. Every change goes through the recipe
 * session, so undo, autosave and readiness work exactly as in the editor.
 */
export default function StepListEditor({ recipeId, onClose, onMainProcessChanged, onOpenAi, onOpenVisuals, onOpenFlow }: StepListEditorProps) {
  const session = useRecipeSession()
  const resolveConflict = useResolveConflict()
  const readiness = useRecipeReadiness()
  const confirm = useConfirm()
  const { notifyError } = useNotifications()
  const processes = useMemo(() => session?.getProcesses() ?? [], [session])
  const main = processes.find((process) => process.type === 'MAIN') ?? null
  const preparation = getPreparationProcess(processes)
  const [editing, setEditing] = useState<{ processId: number; nodeId: string } | null>(null)
  const [busy, setBusy] = useState(false)

  // Escape closes the step form first, then the list.
  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return
      // The AI menu sheet or an AI dialog over the list closes by itself.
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
      notifyError(errorMessage(error, 'Unable to start the main process'))
    } finally {
      setBusy(false)
    }
  }

  /** A new Preparation flow (creating the recipe's Preparation first when it has none). */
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
        notifyError(errorMessage(error, 'Unable to add the Preparation'))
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

  const renderChain = (process: Process, chain: StepChain, heading: string | null) => {
    const nodeById = new Map(process.nodes.map((node) => [node.id, node]))
    // A part with checks or branches is listed in the order the recipe reads (an editable chain already is).
    const readingIndex = new Map(getProcessReadingOrder(process).map((node, index) => [node.id, index]))
    const ids = chain.editable
      ? chain.ids
      : [...chain.ids].sort((a, b) => (readingIndex.get(a) ?? 0) - (readingIndex.get(b) ?? 0))
    // Steps are numbered; checks aren't.
    let stepNumber = 0
    return (
      <div className="step-list-chain" key={`${process.id}:${chain.ids[0]}`}>
        {heading && <h3 className="step-list-chain-title">{heading}</h3>}
        {!chain.editable && (
          <p className="step-list-note">This part has checks or branches: reorder or add steps here on a tablet or computer. You can still edit each step.</p>
        )}
        <ol className="step-list-rows">
          {ids.map((id, index) => {
            const node = nodeById.get(id)
            if (!node) return null
            const text = rowText(node)
            if (!text.isCheck) stepNumber += 1
            const issues = issueCount(id)
            return (
              <li key={id} className={`step-list-row${text.isCheck ? ' is-check' : ''}`}>
                <button
                  type="button"
                  className="step-list-row-main"
                  disabled={text.isCheck}
                  onClick={() => setEditing({ processId: process.id, nodeId: id })}
                >
                  <span className="step-list-number" aria-hidden="true">{text.isCheck ? '?' : stepNumber}</span>
                  <span className="step-list-text">
                    <strong>{text.title}</strong>
                    {text.detail && <small>{text.detail}</small>}
                  </span>
                  {issues > 0 && <span className="step-list-issues" aria-label={`${issues} readiness issue${issues === 1 ? '' : 's'}`}>{issues}</span>}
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
            <RecipeSaveStatus saveState={session.saveState} onResolveConflict={(choice) => void resolveConflict(choice)} />
          )}
        </span>
        <span className="step-list-header-actions">
          {onOpenAi && onOpenVisuals && onOpenFlow && (
            <PhoneAiMenu recipeId={recipeId} onOpenAi={onOpenAi} onOpenVisuals={onOpenVisuals} onOpenFlow={onOpenFlow} variant="header" />
          )}
          <button type="button" className="step-list-header-btn is-icon" aria-label="Undo" title="Undo" disabled={!session?.canUndo} onClick={() => session?.undo()}>↶</button>
          <button type="button" className="step-list-header-btn is-icon" aria-label="Redo" title="Redo" disabled={!session?.canRedo} onClick={() => session?.redo()}>↷</button>
          <button type="button" className="step-list-header-btn is-icon is-close" aria-label="Done: close Edit steps" title="Done" onClick={onClose}>✕</button>
        </span>
      </header>

      {onOpenAi && onOpenVisuals && (
        <PhoneAiStatusBar recipeId={recipeId} onOpenAi={() => onOpenAi()} onOpenVisuals={onOpenVisuals} />
      )}

      <div className="step-list-body">
        <section className="step-list-section" aria-label="Preparation">
          <h2 className="step-list-section-title">Preparation</h2>
          <p className="step-list-note">Each flow prepares one component (its last step names it) for the main process.</p>
          {preparationChains.map((chain, index) => {
            const last = preparation!.nodes.find((node) => node.id === chain.ids[chain.ids.length - 1])
            const output = last ? expectedOutputOf(last) : ''
            return renderChain(preparation!, chain, `Flow ${index + 1}${output ? ` · ${output}` : ''}`)
          })}
          <button type="button" className="step-list-add is-secondary" disabled={busy} onClick={() => void addPreparationFlow()}>
            + New preparation flow
          </button>
        </section>

        <section className="step-list-section" aria-label="Main process">
          <h2 className="step-list-section-title">Main process</h2>
          {mainChains.map((chain, index) => renderChain(main!, chain, mainChains.length > 1 ? `Part ${index + 1}` : null))}
          {main && mainChains.length === 0 && (
            <button type="button" className="step-list-add" onClick={() => addStep(main, null, null)}>+ Add the first step</button>
          )}
          {!main && (
            <button type="button" className="step-list-add" disabled={busy} onClick={() => void createMainWithStep()}>+ Add the first step</button>
          )}
          {(!main || mainChains.length === 0) && onOpenAi && (
            <button type="button" className="step-list-add is-secondary" onClick={() => onOpenAi(['PROCESS'])}>
              ✨ Or describe it and let AI write the steps
            </button>
          )}
        </section>
      </div>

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
