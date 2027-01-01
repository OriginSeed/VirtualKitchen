# Frontend Code Structure

How the Virtual Kitchen frontend is organised: what each folder owns, which way folders may import each other,
and the conventions that keep it that way.

## Tech stack

- React 19 + TypeScript, built with Vite 8
- React Router 7 (`BrowserRouter`, nested routes)
- `@xyflow/react` (React Flow) for the recipe process editor
- Tailwind 4 for layout/spacing, plain CSS files for component styling, `--flow-*` CSS variables for light/dark themes
- `node --test` unit tests in `tests/` (pure modules only; runtime imports there carry a `.ts` extension)

## Folder map

```text
src/
├── main.tsx          mounts the providers (theme, notifications, confirm, AI job tracker) and <App />
├── app/              the app shell
│   ├── App.tsx            the route table + signed-in / admin guards (see "Navigation" below)
│   ├── AppSplash.tsx      shown while a stored session is restored;  NotFoundPage.tsx: unknown addresses
│   ├── routes/            route components that read URL params and wire features together; recipeToolPage.ts
│   │                      downloads the (big) recipe page when a recipe is opened
│   └── session/           useAppSession (restore / login / logout / 401 notice), the SignedIn context,
│                          returnPath (where to land after sign-in; only /kitchen paths are accepted),
│                          localWork (whose drafts and unsaved steps this browser keeps)
├── platform/         webPlatform.ts: connects packages/core to the browser (API address, token in localStorage);
│                     imported first by main.tsx. nativeApp.ts: whether the page runs inside the Android app
│                     (docs/mobile/ANDROID_APP_SETUP.md)
├── api/              HTTP client (auth header, 401 → sign-out, envelope unwrapping) + one module per backend area
│                     — now in packages/core; these files re-export it (config.ts adds the web Google client id)
├── types/            domain types shared across features (kitchen, recipe, process, …)
├── shared/           feature-independent building blocks
│   ├── catalog/           step & ingredient catalogs (stepCatalogs.data.json is also read by the backend build)
│   ├── components/        confirm dialog, notifications, BottomSheet, ActionMenu, ListEnd, SearchableSelect, …
│   │   └── page/              PageHeader, EmptyState, ErrorState, PageLoading, SkeletonGrid + page.css (vk-btn, vk-chip, …)
│   │                      AmountInput: the one field for amounts (keeps "0." while typing, accepts a comma)
│   ├── format/            money, date, number formatting
│   ├── hooks/             useApiData (load/reload/mutate), useIncrementalReveal, useViewport (screen size;
│   │                      isTouchScreen: don't focus text fields by yourself there, it opens the keyboard),
│   │                      useCurrentLinkInView (tabs that scroll sideways: brings the open one into view),
│   │                      useOnReturn (the user comes back to this tab: read again what may have changed elsewhere)
│   ├── credits/           creditSignal (tells the top bar the balance changed), labels for purchases and changes
│   ├── navigation/        accountPaths: links to the Account page's sections
│   ├── drafts/  theme/
│   ├── brand.ts           LOGO_URL
│   ├── clipboard.ts       copyText(text)
│   └── errors.ts          errorMessage(error, fallback)
├── styles/           global.css (Tailwind), theme-tokens.css, flow-ui.css (shared flow-* component classes)
└── features/
    ├── home/              landing page (hero, sample recipe, FAQ)
    ├── auth/              login / signup / OTP / password reset
    ├── kitchen/           layout/ (top bar, phone tab bar, account menu, kitchenSections), home/ (search, AI in
    │                      progress, continue, community), pantry/ (add, change and remove ingredients and equipment)
    ├── recipes/           RecipesPage: All / Mine / Discover (`?show=`), search, and the AI search (useAiRecipeSearch)
    ├── create-recipe/     the Create page: the form, the chat beside it (a sheet on phones), saving before leaving
    ├── assistant/         the recipe chat used by Create and by a recipe
    ├── public-recipe/     a shared recipe, readable signed out
    ├── credits/           balance, buying and purchases, shown on the Account page
    ├── recipe-tool/       the recipe tool                                                       (public API: index.ts)
    ├── settings/          the Account page: profile, credits, diet & allergies, AI quality, privacy, help
    └── admin/             layout/ (sub-navbar, shared list styles), AI analytics, AI evaluation, users/, catalog/
                           (ingredients, equipment and their pictures), starter-recipes/ (AI makes and publishes many
                           recipes at once), feedback, runtime config
```

### Inside `features/recipe-tool`

```text
recipe-tool/
├── index.ts          everything other features and the app may use
├── recipeToolRoutes.ts
├── page/             RecipeToolPage (editor ⇄ view), its header (readiness, save status, Cook, Ask AI, ⋯ menu),
│                     RecipeAiHost (puts AI results into the recipe, on every screen size), MakingRecipeCard (AI
│                     progress and the one check, can be closed), UpdateMediaCard (pictures and voice),
│                     RecipePhoneBar and StepListEditor (phones), useCookMode, edit-details dialog;
│                     CookPreparation, CookLanguageRow, useCookLanguage: what comes before Cook mode, and its language
├── model/            the step/condition data model and graph logic, shared by every folder below
│                     (incl. preparationFlows / mergePreparations: the one Preparation and its flows,
│                     recipeReadiness: whole-recipe Preparation + Main checks, stepAnnotations: @ annotations
│                     in step descriptions, stepTitle: derived step titles)
├── session/          RecipeSessionProvider: the one in-memory editing session (autosave, undo/redo,
│                     crash recovery in useRecoveryMirror, generated images in useVisualsApplier,
│                     live readiness + the gate for cook mode in useRecipeReadiness, newer steps from another
│                     tab or device in useRefreshOnReturn)
├── jobs/             JobTracker: app-wide polling of AI work, found again after signing in on another device;
│                     AiNavStatus (top bar: progress and credits), AiWorkList (Kitchen home)
├── editor/           the React Flow editor: components/, hooks/, adapters/ (process ⇄ canvas, AI edits),
│                     model/ (layout, slides, deletion wording), nodes/, context/, styles/;
│                     components/annotations/: the @ description editor, its suggestions and amount popover
├── view/             the read-only "Recipe Process" view (recipeView.ts builds it from the graphs;
│                     processExplanation.ts: Preparation flow cards, main-process continuity;
│                     translatedCookSlides.ts: Cook mode's slides in Telugu or Hindi)
├── walkthrough/      step slideshow + narration player (used by the editor's Preview and the view's cook mode);
│                     narration/preparedNarrations.ts loads each step's voice ahead of it, without dead air and filler;
│                     narration/useNarrationPlayer.ts also plays Cook mode's Telugu and Hindi voice;
│                     cookTimerStore + CookTimerAlerts: step timers that ring wherever the user is in the app
├── clip/             "Save as video": the same slides and voice, at the same pace, as one short video
├── workflow/         AI Recipe Creation (generate → approve → visuals → narration); seedAiRecipeCreation
└── styles/           modals.css, RecipePropertiesPanel.css
```

## Navigation

```text
/                         landing page (sign-in dialog)          /auth?from=…  sign-in page, returns to `from`
/kitchen                  Kitchen home
/kitchen/recipes          Recipes (?show=mine | discover)        /kitchen/create  Create a recipe
/kitchen/pantry           Pantry: ingredients                    /kitchen/pantry/equipment
/kitchen/recipes/:id/tool/editor|process   the recipe (full screen on phones)
/kitchen/settings         Account; #credits, #diet-health, … open a section
/kitchen/admin/*          admin (ADMIN only)
```

The top bar has Kitchen, Recipes, Pantry and Admin (admins), then the AI progress, the credits, "+ Create" and the
account menu (which also holds the theme). `kitchen/layout/kitchenSections.ts` decides what is highlighted. Old
addresses (`/kitchen/shop`, `/kitchen/orders`, `/kitchen/inventory`, `/kitchen/discover`, `/kitchen/credits`,
`?create=1`, the standalone process pages) redirect.

There is no shop, cart or recipe order any more. The backend still has the order code and data for one release;
nutrition and the AI search use `RecipeRequirementCalculator` from it.

Breakpoints: phone ≤ 640px (or a landscape phone ≤ 500px tall), tablet 641–1024px, desktop above
(`styles/responsive.css`, `shared/hooks/useViewport.ts`). Older rules also use 480px, 768px (kitchen padding)
and 1000px (landing menu).

**Phones (≤ 640px)** follow [`docs/mobile/MOBILE_UX_ARCHITECTURE.md`](../docs/mobile/MOBILE_UX_ARCHITECTURE.md):
- `kitchen/layout/MobileTabBar` is a bottom tab bar (Home · Recipes · Create · Pantry · Me). It replaces the top
  bar's links and "+ Create"; Me opens an account `BottomSheet`. `kitchenSections.mobileTabOf` picks the active tab.
- Full-screen flows hide the tab bar (`isFullScreenFlow`: creating a recipe and the recipe pages), and on recipe
  pages the top bar too.
- Fixed elements near the bottom offset by `--vk-bottom-nav-height`.
- The recipe chat fills the screen above the keyboard (`shared/hooks/useKeyboardInset`).
- Cook mode (all screen sizes) opens with `CookPrepSheet` (ingredient checklist, servings scale), keeps the screen
  on (`shared/hooks/useWakeLock`) and offers step timers (`CookTimerPanel`), which keep going after it is closed.
  Only Cook mode can be in Telugu or Hindi: its fixed words are in `packages/core/src/recipe/cooklanguage`, the
  recipe's own come from the server (`docs/design/COOK_MODE_LANGUAGE_PLAN.md`). All other screens are English.
- The recipe's canvas isn't offered (`useRecipeEditorUnsupported`), so nothing links into it: the readiness badge
  and "Show me" open `ReadinessIssuesSheet` (issues scroll to their step).
- Cook, Ask AI and Edit are in a bar at the bottom (`page/RecipePhoneBar`).
- Dialogs on the confirm / recipe-modal frames become bottom sheets.
- Steps are edited as lists (`page/StepListEditor`, graph rules in `model/stepList.ts`), reusing `RecipeStepPanel`
  and writing through the session; opened from "Edit" in the bottom bar and from the readiness sheet.

## Shared code: `packages/core`

Types, the API client and modules, formatting/errors and the pure recipe logic live in `../packages/core/src`
(shared with the mobile app — see its README). Their old paths here (`src/types`, `src/api`, `shared/format`,
`shared/errors.ts`, and many `features/recipe-tool/**/model` files) are one-line re-exports, so imports keep working;
new code may import `@vk/core/...`. Core never imports from this folder. `npm run typecheck:core` checks it alone.

## Dependency rules

Imports only go downward; there are no cycles between folders.

```text
app ──► features ──► shared / api / types
kitchen/home ──► recipes;  create-recipe, recipe-tool ──► assistant ──► kitchen/pantry ("Use my pantry")
home, recipes, create-recipe, kitchen, admin ──► recipe-tool (its index.ts, and its paths)
admin ──► kitchen (catalog pictures and search)
kitchen/layout ──► recipe-tool for AiNavStatus
recipe-tool: page ──► editor / view / workflow ──► session / jobs / walkthrough ──► model
```

- Code outside `recipe-tool` imports only from its `index.ts` and `recipeToolRoutes.ts`.
- `recipe-tool` imports no other feature than `assistant`: actions it needs from elsewhere (e.g. going back) are
  passed in as props by the app's route components.
- `shared` never imports a feature; `api` only imports `types`.

## Conventions

- **Data loading:** `useApiData(key, load)` for fetch-on-mount/reload (it handles cancellation, stale responses
  and derived `loading`); don't hand-write `loading`/`error` state with a fetch inside `useEffect`. Show a failed
  load with `ErrorState` and its `onRetry`.
- **Pages:** `App.tsx` loads all but the most used ones with `lazy()`. A page that crashes, or can't be downloaded,
  is replaced by `ErrorBoundary`; the navigation stays.
- **Several tabs and devices:** never send back a whole object that this page read earlier. Send what the user
  changed, and give a request that creates or charges something a `requestId`, so that sending it again is safe.
- **Errors:** show `errorMessage(error, 'fallback')`; `ApiError` carries the backend's message and status
  (`httpStatusOf`). A 401 on a signed-in request signs the user out (`api/authToken.ts`).
- **Contexts:** keep the context object and its `useX` hook in a `.ts` file and the provider component in a
  `.tsx` file (React Fast Refresh needs component-only files).
- **Types:** shared domain types go in `types/`; a type used by one feature stays in that feature.
- **Page width:** `.vk-page` (or `--vk-page-width` with `--vk-page-gutter`): up to 1360px of content, with 56px of air at
  the sides of a laptop screen. Don't give a page its own narrower `max-width`; use the room for a second column instead.
- **Density:** PC and tablets get smaller headings, controls and cards than phones, so more fits on the screen. A page
  puts those sizes in one block at the end of its CSS file, `@media (min-width: 641px) and (min-height: 501px)`, and
  mouse-only control heights in the same query with `and (pointer: fine)`. Phones, also held sideways, keep the base
  rules. Shared sizes are tokens: `--vk-title-size`, `--vk-control-height`, `--vk-card-gap` (`styles/responsive.css`).
- **Styles:** Tailwind for layout; a component's own CSS file for its look; `--flow-*` tokens for colours.

## Request flow

```text
Route (app/routes) → feature page → hook (useApiData / feature hook) → api/<area>.ts → api/client → backend
```

Slow AI work runs as backend jobs; `recipe-tool/jobs/JobTracker` polls them app-wide so progress survives
navigation and reloads.
