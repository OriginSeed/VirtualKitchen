# packages/core

Plain TypeScript shared by the Virtual Kitchen web app (`frontEnd/`) and the coming mobile app (React Native /
Expo). No React, no DOM-only APIs, no Vite: everything here must run in a browser, in React Native and under
`node --test`. See [`docs/mobile/MOBILE_UX_ARCHITECTURE.md`](../../docs/mobile/MOBILE_UX_ARCHITECTURE.md) §6.

## What's here

| Folder | Contents |
|---|---|
| `api/` | HTTP client (auth header, 401 → session expiry, envelope unwrapping), endpoints, one module per backend area |
| `types/` | Domain types shared with the backend DTOs (recipe, process, kitchen, orders, AI workflow, …) |
| `format/`, `errors.ts` | Money / date / number formatting, model option labels, `errorMessage` |
| `recipe/model/` | Process-graph rules: readiness, Preparation flows, step annotations and titles, the step list, node types |
| `recipe/persistence/` | Editing-session snapshot, history, save coordination, recipe file import |
| `recipe/view/`, `recipe/workflow/`, `recipe/jobs/`, `recipe/walkthrough/` | Servings scaling, storyboard grouping, AI workflow selection/view, job poll timing, cook timers, narration player |
| `recipe/cooklanguage/` | Cook mode's fixed words in English, Telugu and Hindi, and amounts written in those languages |

## Platform setup (each app does this once at startup)

```ts
import { configureApi } from '…/packages/core/src/api/config.ts'
import { configureTokenStorage } from '…/packages/core/src/api/authToken.ts'

configureApi({ baseURL: 'https://api.example' })
await configureTokenStorage({ load, save, clear /*, read for a synchronous store */ })
```

- Web: `frontEnd/src/platform/webPlatform.ts` (Vite env + localStorage), imported first by `main.tsx`.
- Mobile: Expo config + `expo-secure-store` (async `load`; the token is kept in memory between calls).

## How it is wired (no package install)

There is no npm workspace yet: dependencies must come from the company's internal registry, which isn't set up
for this repo. Instead:

- The web app reaches core through relative imports and the `@vk/core/*` alias (`frontEnd/tsconfig.app.json`
  `paths`, `frontEnd/vite.config.ts` `resolve.alias` and `server.fs.allow`).
- The moved web files are one-line re-exports (`export * from '…/packages/core/src/…'`), so existing imports
  keep working; new code may import from `@vk/core/…` directly.
- The mobile app can point Metro at this folder (`watchFolders` + a resolver alias) the same way. Switching to npm
  workspaces later only changes the wiring, not the code.

## Rules

- Never import from `frontEnd/` (or React, React Flow, Vite, `window`/`document`/`localStorage` without a guard).
- Keep relative imports; use a `.ts` extension where a module is loaded by `node --test`.
- Check: from `frontEnd/`, `npm run typecheck:core` type-checks this folder on its own (strict, no web files).
  Unit tests stay in `frontEnd/tests/` for now.
