/**
 * Pure helpers for swapping a whole snapshot into the Recipe session — from undo/redo history or
 * from a local recovery snapshot — without losing things that were never user edits.
 */

import type { Process, ProcessNode } from '../../types/process'
import { withStepPictureOf } from '../model/stepPicture.ts'

/** `node` with the picture `source` (the same step) has; pictures are the server's, never part of an edit. */
const carryPicture = (node: ProcessNode, source: ProcessNode | undefined): ProcessNode => {
  if (!source?.data || node.kind !== 'STEP') return node
  const data = withStepPictureOf(node.data ?? {}, source.data)
  return data === node.data ? node : { ...node, data }
}

/** `process` with the step pictures `source` has, for the steps both have; the same object when nothing changes. */
const withPicturesFrom = (process: Process, source: Process): Process => {
  const sourceNodes = new Map(source.nodes.map((node) => [node.id, node]))
  const nodes = process.nodes.map((node) => carryPicture(node, sourceNodes.get(node.id)))
  return nodes.some((node, index) => node !== process.nodes[index]) ? { ...process, nodes } : process
}

/**
 * The session with the step pictures the backend has now, and nothing else changed (unsaved edits stay). Returns
 * `current` itself when every picture is up to date.
 */
export const withBackendPictures = (current: Process[], backend: Process[]): Process[] => {
  const backendById = new Map(backend.map((process) => [process.id, process]))
  const next = current.map((process) => {
    const source = backendById.get(process.id)
    return source ? withPicturesFrom(process, source) : process
  })
  return next.some((process, index) => process !== current[index]) ? next : current
}

/**
 * The state to install when undo/redo restores `snapshot` over `current`: the snapshot's content,
 * except that each process keeps its current viewport (panning isn't an undoable edit) and each
 * STEP keeps images generated since (the visuals job already stored them on the backend; undo
 * must not quietly delete them again).
 */
export const restoreSnapshot = (snapshot: Process[], current: Process[]): Process[] => {
  const currentById = new Map(current.map((process) => [process.id, process]))
  return snapshot.map((process) => {
    const live = currentById.get(process.id)
    if (!live || live === process) return process
    const restored = withPicturesFrom(process, live)
    return live.viewport === process.viewport ? restored : { ...restored, viewport: live.viewport }
  })
}

/**
 * The session to install when the user recovers unsaved local changes: the recovered processes,
 * plus any backend process the recovery never knew about (created elsewhere after it was written)
 * — those must not be deleted just because the recovered snapshot lacks them. Processes the
 * recovery knew existed and deliberately removed stay removed.
 */
export const mergeRecoveredProcesses = (recovered: Process[], recoveredPersistedIds: number[], backend: Process[]): Process[] => {
  const known = new Set([...recoveredPersistedIds, ...recovered.map((process) => process.id)])
  return [...recovered, ...backend.filter((process) => !known.has(process.id))]
}
