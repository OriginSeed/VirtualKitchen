import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import './sourceImports.ts'

const { convertGeneratedResultToProcesses } = await import('../src/features/recipe-tool/editor/adapters/recipeProcessGenerationConverter.ts')

/**
 * Shared with the backend's GeneratedRecipeConverterTest: the server saves the recipes of a starter run itself, and
 * must build the same steps this app builds from the same AI answer. Node ids are written as main1, main2, …,
 * prep1, …; the process ids are -1 (main) and -2 (Preparation). Where a node is drawn is left out. Every step in the
 * cases has a title: without one this app derives a heading from the ingredient names, each time it reads the step.
 */
type SharedCase = {
  name: string
  result: Parameters<typeof convertGeneratedResultToProcesses>[1]
  expected: { processes: unknown[]; problems: string[] }
}

const cases: SharedCase[] = JSON.parse(
  readFileSync(new URL('../../backend/src/test/resources/generation/generated-recipe-cases.json', import.meta.url), 'utf8'))

const LAYOUT_FIELDS = ['position', 'width', 'height', 'measured']

const comparable = ({ processes, problems }: ReturnType<typeof convertGeneratedResultToProcesses>) => {
  const aliases = processes.flatMap((process) =>
    process.nodes.map((node, index): [string, string] => [node.id, `${process.type === 'MAIN' ? 'main' : 'prep'}${index + 1}`]))
  const text = JSON.stringify({
    processes: processes.map(({ id, type, name, nodes, edges }) => ({
      id, type, name,
      nodes: nodes.map((node) => Object.fromEntries(Object.entries(node).filter(([key]) => !LAYOUT_FIELDS.includes(key)))),
      edges: edges.map((edge) => Object.fromEntries(Object.entries(edge).filter(([key]) => key !== 'id'))),
    })),
    problems,
  })
  return JSON.parse(aliases.reduce((all, [id, alias]) => all.replaceAll(id, alias), text))
}

describe('convertGeneratedResultToProcesses (shared cases)', () => {
  for (const testCase of cases) {
    it(testCase.name, () => {
      assert.deepEqual(comparable(convertGeneratedResultToProcesses(1, testCase.result, null, [])), testCase.expected)
    })
  }
})
