/**
 * The step-list editor's view of a process graph (phones and tablets edit steps as a list, not on the canvas).
 *
 * A process is read as its connected groups of nodes — the Main process is normally one, the Preparation has one
 * per flow. A group that is a simple chain of steps (no checks, no branches, no loops) is a `StepChain` the list
 * can edit: insert, remove and move steps, with the edges rewritten to follow the list order. Any other group
 * (checks, branches) is listed read-only — its wiring needs the canvas.
 *
 * Graph only, and pure (no catalog or React imports), so it is unit-tested. Step data (fields, references between
 * steps) is the caller's concern.
 */
import type { ProcessEdge, ProcessNode } from '../../../types/process'

type Graph = { nodes: ProcessNode[]; edges: ProcessEdge[] }

export type StepChain = {
  /** Node ids in cooking order. */
  ids: string[]
  /** A simple chain of steps the list may restructure. */
  editable: boolean
}

/** Vertical gap between a step and the one inserted after it (the canvas's Auto Arrange tidies the rest). */
export const STEP_LIST_SPACING = 220

/** Connected groups of nodes (edges ignored for direction), in the order their first node appears. */
const groupsOf = ({ nodes, edges }: Graph): string[][] => {
  const neighbours = new Map<string, string[]>(nodes.map((node) => [node.id, []]))
  for (const edge of edges) {
    if (!neighbours.has(edge.source) || !neighbours.has(edge.target)) continue
    neighbours.get(edge.source)!.push(edge.target)
    neighbours.get(edge.target)!.push(edge.source)
  }
  const seen = new Set<string>()
  const groups: string[][] = []
  for (const node of nodes) {
    if (seen.has(node.id)) continue
    const group: string[] = []
    const queue = [node.id]
    seen.add(node.id)
    while (queue.length > 0) {
      const id = queue.shift()!
      group.push(id)
      for (const next of neighbours.get(id) ?? []) {
        if (!seen.has(next)) {
          seen.add(next)
          queue.push(next)
        }
      }
    }
    groups.push(group)
  }
  return groups
}

/** The group as a chain in edge order when it is a simple path of STEP nodes, else null. */
const asSimpleChain = (group: string[], graph: Graph): string[] | null => {
  const inGroup = new Set(group)
  const kinds = new Map(graph.nodes.map((node) => [node.id, node.kind]))
  if (group.some((id) => kinds.get(id) !== 'STEP')) return null
  const groupEdges = graph.edges.filter((edge) => inGroup.has(edge.source) && inGroup.has(edge.target))
  if (groupEdges.length !== group.length - 1) return null
  const next = new Map<string, string>()
  const incoming = new Map<string, number>()
  for (const edge of groupEdges) {
    if (next.has(edge.source) || edge.source === edge.target) return null
    next.set(edge.source, edge.target)
    incoming.set(edge.target, (incoming.get(edge.target) ?? 0) + 1)
  }
  const heads = group.filter((id) => !incoming.has(id))
  if (heads.length !== 1 || [...incoming.values()].some((count) => count > 1)) return null
  const ordered = [heads[0]]
  while (next.has(ordered[ordered.length - 1])) ordered.push(next.get(ordered[ordered.length - 1])!)
  return ordered.length === group.length ? ordered : null
}

/** The process as the list shows it: one chain per connected group. */
export const stepChains = (graph: Graph): StepChain[] =>
  groupsOf(graph).map((group) => {
    const chain = asSimpleChain(group, graph)
    return chain ? { ids: chain, editable: true } : { ids: group, editable: false }
  })

/** Edges of `ids` in order: a → b → c. */
const chainEdges = (ids: string[], newId: () => string): ProcessEdge[] =>
  ids.slice(1).map((target, index) => ({ id: newId(), source: ids[index], target }))

/** Replaces the edges inside a chain with ones following `ordered` (edges to anything else are kept). */
const rewireChain = (graph: Graph, ordered: string[], newId: () => string): Graph => {
  const members = new Set(ordered)
  const kept = graph.edges.filter((edge) => !(members.has(edge.source) && members.has(edge.target)))
  return { nodes: graph.nodes, edges: [...kept, ...chainEdges(ordered, newId)] }
}

/**
 * Adds `node` to a chain right after `afterId` (null: at the start), connected in. With `chain` null the node
 * starts a new group on its own (a new Preparation flow, or the first step of an empty Main). Positioned under
 * the step it follows.
 */
export const insertStep = (
  graph: Graph,
  chain: StepChain | null,
  afterId: string | null,
  node: ProcessNode,
  newId: () => string,
): Graph => {
  const nodeById = new Map(graph.nodes.map((entry) => [entry.id, entry]))
  if (!chain) {
    const lowest = graph.nodes.reduce((max, entry) => Math.max(max, entry.position?.y ?? 0), 0)
    const placed = { ...node, position: { x: 0, y: graph.nodes.length > 0 ? lowest + STEP_LIST_SPACING : 0 } }
    return { nodes: [...graph.nodes, placed], edges: graph.edges }
  }
  const at = afterId == null ? 0 : chain.ids.indexOf(afterId) + 1
  const ordered = [...chain.ids.slice(0, at), node.id, ...chain.ids.slice(at)]
  const anchor = nodeById.get(afterId ?? chain.ids[0])
  const position = {
    x: anchor?.position?.x ?? 0,
    y: (anchor?.position?.y ?? 0) + (afterId == null ? -STEP_LIST_SPACING : STEP_LIST_SPACING),
  }
  return rewireChain({ nodes: [...graph.nodes, { ...node, position }], edges: graph.edges }, ordered, newId)
}

/** Removes a step from its chain; the steps before and after it are joined up. */
export const removeStep = (graph: Graph, chain: StepChain, nodeId: string, newId: () => string): Graph => {
  const ordered = chain.ids.filter((id) => id !== nodeId)
  const withoutNode = {
    nodes: graph.nodes.filter((node) => node.id !== nodeId),
    edges: graph.edges.filter((edge) => edge.source !== nodeId && edge.target !== nodeId),
  }
  return rewireChain(withoutNode, ordered, newId)
}

/** Moves a step one place up (-1) or down (+1) in its chain; the step positions swap with it. */
export const moveStep = (graph: Graph, chain: StepChain, nodeId: string, direction: -1 | 1, newId: () => string): Graph => {
  const from = chain.ids.indexOf(nodeId)
  const to = from + direction
  if (from < 0 || to < 0 || to >= chain.ids.length) return graph
  const ordered = [...chain.ids]
  ;[ordered[from], ordered[to]] = [ordered[to], ordered[from]]
  const other = chain.ids[to]
  const positionOf = new Map(graph.nodes.map((node) => [node.id, node.position]))
  const nodes = graph.nodes.map((node) => {
    if (node.id === nodeId) return { ...node, position: positionOf.get(other) }
    if (node.id === other) return { ...node, position: positionOf.get(nodeId) }
    return node
  })
  return rewireChain({ nodes, edges: graph.edges }, ordered, newId)
}
