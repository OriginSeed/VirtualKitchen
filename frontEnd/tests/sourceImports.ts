/**
 * Lets a test load app modules that Vite resolves but plain Node doesn't: imports without a file extension, the
 * `@vk/core` alias, and JSON imported without an attribute. Import this file first, then load the module with
 * `await import(...)` (a static import would be resolved before the hooks are in place).
 */
import { existsSync, readFileSync } from 'node:fs'
import { registerHooks } from 'node:module'
import { fileURLToPath } from 'node:url'

const CORE = new URL('../../packages/core/src/', import.meta.url)
const ENDINGS = ['.ts', '.tsx', '/index.ts']

const isFile = (url: URL) => existsSync(fileURLToPath(url))

registerHooks({
  resolve(specifier, context, nextResolve) {
    const isCore = specifier.startsWith('@vk/core/')
    // Packages load their own files their own way.
    const isAppFile = specifier.startsWith('.') && !context.parentURL?.includes('/node_modules/')
    if (!isCore && !isAppFile) return nextResolve(specifier, context)
    const target = isCore ? new URL(specifier.slice('@vk/core/'.length), CORE) : new URL(specifier, context.parentURL)
    const ending = /\.(ts|tsx|js|mjs|json)$/.test(target.pathname) ? '' : ENDINGS.find((end) => isFile(new URL(target.href + end)))
    return nextResolve(ending === undefined ? specifier : target.href + ending, context)
  },
  load(url, context, nextLoad) {
    if (!url.startsWith('file:') || !url.endsWith('.json')) return nextLoad(url, context)
    return { format: 'module', shortCircuit: true, source: `export default ${readFileSync(new URL(url), 'utf8')}` }
  },
})
