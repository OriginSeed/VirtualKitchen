/**
 * Which of two steps of a process comes first. The connections decide it where they lead from one step to the other;
 * the order of the steps decides it where they don't: in a loop (each leads to the other) and while steps are still
 * unconnected. The backend's StepOrder applies the same rule.
 */
export type StepOrder = {
  /** Node id -> its place in the process's node list. */
  nodeIndex: ReadonlyMap<string, number>
  /** Node id -> ids of the nodes it has a connection to. */
  successors: ReadonlyMap<string, readonly string[]>
}

export const buildStepOrder = (nodes: readonly { id: string }[], edges: readonly { source: string; target: string }[]): StepOrder => {
  const successors = new Map<string, string[]>()
  for (const edge of edges) {
    const list = successors.get(edge.source)
    if (list) list.push(edge.target)
    else successors.set(edge.source, [edge.target])
  }
  return { nodeIndex: new Map(nodes.map((node, index) => [node.id, index])), successors }
}

const reaches = (order: StepOrder, from: string, to: string): boolean => {
  const seen = new Set<string>([from])
  const queue = [...(order.successors.get(from) ?? [])]
  while (queue.length > 0) {
    const current = queue.shift() as string
    if (current === to) return true
    if (seen.has(current)) continue
    seen.add(current)
    queue.push(...(order.successors.get(current) ?? []))
  }
  return false
}

export const comesBefore = (order: StepOrder, firstId: string, secondId: string): boolean => {
  const forward = reaches(order, firstId, secondId)
  const backward = reaches(order, secondId, firstId)
  if (forward !== backward) return forward
  return (order.nodeIndex.get(firstId) ?? 0) < (order.nodeIndex.get(secondId) ?? 0)
}
