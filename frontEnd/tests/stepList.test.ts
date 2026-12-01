import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { insertStep, moveStep, removeStep, stepChains, STEP_LIST_SPACING } from '../src/features/recipe-tool/model/stepList.ts'
import type { ProcessEdge, ProcessNode } from '../src/types/process.ts'

const step = (id: string, y = 0): ProcessNode => ({ id, kind: 'STEP', position: { x: 0, y } })
const check = (id: string): ProcessNode => ({ id, kind: 'CONDITION', position: { x: 0, y: 0 } })
const edge = (source: string, target: string): ProcessEdge => ({ id: `${source}-${target}`, source, target })
const ids = () => {
  let next = 0
  return () => `e${++next}`
}
/** The chain order the edges describe, from the head. */
const order = (graph: { nodes: ProcessNode[]; edges: ProcessEdge[] }) => stepChains(graph).map((chain) => chain.ids)

describe('stepChains', () => {
  it('reads a simple chain in edge order, whatever the node order', () => {
    const graph = { nodes: [step('c'), step('a'), step('b')], edges: [edge('a', 'b'), edge('b', 'c')] }
    assert.deepEqual(stepChains(graph), [{ ids: ['a', 'b', 'c'], editable: true }])
  })

  it('lists separate flows as separate chains', () => {
    const graph = { nodes: [step('a'), step('b'), step('x')], edges: [edge('a', 'b')] }
    assert.deepEqual(order(graph), [['a', 'b'], ['x']])
  })

  it('marks groups with checks, branches or loops read-only', () => {
    const withCheck = { nodes: [step('a'), check('q'), step('b')], edges: [edge('a', 'q'), edge('q', 'b')] }
    assert.equal(stepChains(withCheck)[0].editable, false)
    const branch = { nodes: [step('a'), step('b'), step('c')], edges: [edge('a', 'b'), edge('a', 'c')] }
    assert.equal(stepChains(branch)[0].editable, false)
    const loop = { nodes: [step('a'), step('b')], edges: [edge('a', 'b'), edge('b', 'a')] }
    assert.equal(stepChains(loop)[0].editable, false)
  })
})

describe('insertStep', () => {
  const graph = { nodes: [step('a', 0), step('b', 200)], edges: [edge('a', 'b')] }

  it('inserts between two steps and rewires', () => {
    const [chain] = stepChains(graph)
    const next = insertStep(graph, chain, 'a', step('n'), ids())
    assert.deepEqual(order(next), [['a', 'n', 'b']])
    assert.deepEqual(next.nodes.find((node) => node.id === 'n')?.position, { x: 0, y: STEP_LIST_SPACING })
  })

  it('inserts at the start and at the end', () => {
    const [chain] = stepChains(graph)
    assert.deepEqual(order(insertStep(graph, chain, null, step('n'), ids())), [['n', 'a', 'b']])
    assert.deepEqual(order(insertStep(graph, chain, 'b', step('n'), ids())), [['a', 'b', 'n']])
  })

  it('starts a new group when there is no chain', () => {
    const next = insertStep(graph, null, null, step('n'), ids())
    assert.deepEqual(order(next), [['a', 'b'], ['n']])
    assert.equal(next.nodes.find((node) => node.id === 'n')?.position?.y, 200 + STEP_LIST_SPACING)
    assert.deepEqual(order(insertStep({ nodes: [], edges: [] }, null, null, step('n'), ids())), [['n']])
  })

  it('keeps edges to other groups', () => {
    const mixed = { nodes: [...graph.nodes, step('x'), step('y')], edges: [...graph.edges, edge('x', 'y')] }
    const [chain] = stepChains(mixed)
    const next = insertStep(mixed, chain, 'a', step('n'), ids())
    assert.ok(next.edges.some((entry) => entry.id === 'x-y'))
  })
})

describe('removeStep', () => {
  it('joins the neighbours', () => {
    const graph = { nodes: [step('a'), step('b'), step('c')], edges: [edge('a', 'b'), edge('b', 'c')] }
    const next = removeStep(graph, stepChains(graph)[0], 'b', ids())
    assert.deepEqual(order(next), [['a', 'c']])
    assert.equal(next.nodes.length, 2)
  })

  it('removes the last step of a chain', () => {
    const graph = { nodes: [step('a')], edges: [] }
    assert.deepEqual(removeStep(graph, stepChains(graph)[0], 'a', ids()), { nodes: [], edges: [] })
  })
})

describe('moveStep', () => {
  const graph = { nodes: [step('a', 0), step('b', 200), step('c', 400)], edges: [edge('a', 'b'), edge('b', 'c')] }

  it('moves a step down and swaps positions', () => {
    const next = moveStep(graph, stepChains(graph)[0], 'a', 1, ids())
    assert.deepEqual(order(next), [['b', 'a', 'c']])
    assert.equal(next.nodes.find((node) => node.id === 'a')?.position?.y, 200)
    assert.equal(next.nodes.find((node) => node.id === 'b')?.position?.y, 0)
  })

  it('ignores moves past either end', () => {
    const [chain] = stepChains(graph)
    assert.equal(moveStep(graph, chain, 'a', -1, ids()), graph)
    assert.equal(moveStep(graph, chain, 'c', 1, ids()), graph)
  })
})
