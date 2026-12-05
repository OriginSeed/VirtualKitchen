# Virtual Kitchen — Mobile UI/UX Architecture

| | |
|---|---|
| **Status** | Agreed direction; Phases 1–5 implemented (web + `packages/core`) (branch `feature/mobileUx`) |
| **Applies to** | The mobile web (phones ≤ 640px) now; the native app (React Native / Expo) next |
| **Related** | [`frontEnd/FRONTEND_CODE_STRUCTURE.md`](../../frontEnd/FRONTEND_CODE_STRUCTURE.md), [`docs/AI_WORKFLOW.md`](../AI_WORKFLOW.md), [`docs/recipe-vocabulary-v2.md`](../recipe-vocabulary-v2.md) |

## 1. Why

Virtual Kitchen was built for desktop. On phones it is *responsive* but not *designed for phones*:

- Main navigation hid behind the avatar menu, and My Kitchen's sections became a sideways-scrolling strip.
- Dialogs are centred boxes or side drawers. About 60 controls explain themselves only in hover `title` tooltips.
- The recipe editor (a React Flow canvas) is blocked on phones, so several buttons led to a "not available on phones" notice:
  - the readiness badge and "Show me",
  - the AI job indicator,
  - "Edit recipe" and "Open in editor",
  - approving an AI-created recipe,
  - Ask AI's edit hand-off.

A native app is coming soon. This document is the single UX spec for the mobile web and the Expo app, so both offer the same experience on the same backend.

**Decisions (2026-12-01):**
- **Native stack:** React Native / Expo, sharing TypeScript logic with the web.
- **Scope:** every user feature on mobile: cook along, discover & save, quick AI capture, shop & order.
- **Authoring:** AI creation plus a simple step-list editor on phones. Branching checks (Yes/No wiring) stay on desktop.

## 2. Principles

1. **A different experience, the same data.** Mobile is a task-focused companion, not a shrunken desktop. It uses the same API, domain model and readiness rules (`recipeReadiness` is shared with the backend).
2. **Phone first means one column.** Navigation at the bottom, sheets instead of centred dialogs, 44px touch targets, no hover-only information, safe areas and the on-screen keyboard respected.
3. **Desktop-only on purpose, never a dead end.** These stay desktop-only:
   - the free-form canvas (positioning, Yes/No branch wiring, resizing, Auto Arrange),
   - AI analytics, AI evaluation and runtime config.

   A phone always shows what can be done instead, or "continue on a tablet or computer". It never shows a notice with nothing to do.
4. **Hands-busy cooking.** The kitchen is the phone's home turf: large controls, the screen kept awake, voice and narration, and timers.
5. **One spec, two clients.** The flows below apply to the mobile web and to the Expo app. The web stays the place for heavy authoring and admin work.

## 3. Information architecture

### 3.1 Bottom tab bar (phones ≤ 640px; native app root)

| Tab | Goes to | Content |
|---|---|---|
| 🏠 **Home** | `/kitchen` | Continue cooking, recent recipes, AI jobs running or waiting for approval, pantry and cart summary, recent orders |
| 📖 **Recipes** | `/kitchen/recipes` | My Recipes, with Discover one tap away (Mine / Discover), search and sort |
| ➕ **Create** (raised centre button) | `/kitchen/recipes?create=1` | Create sheet: Describe or paste (AI), Photo / Voice (native, later), Blank → step list, Import file |
| 🥕 **Kitchen** | `/kitchen/hub` | Pantry (Ingredients, Equipment), Shop, Cart, Orders as one list. On phones the hub and tabs replace My Kitchen's section strip |
| 👤 **Me** | a sheet, not a page | Account settings, AI credits, theme, feedback, Admin (admins), Log out |

`mobileTabOf(pathname, search)` in `frontEnd/src/features/kitchen/layout/kitchenSections.ts` decides which tab is highlighted. Discover counts as Recipes; settings, credits and admin count as Me.

### 3.2 Top bar on phones

The brand mark, the background-AI pill, the cart with its badge, the theme toggle and the avatar. "+ New recipe" moves to the Create tab, and the area links move to the tabs.

### 3.3 Full-screen flows (no tab bar, own header with Back)

These flows hide the tab bar; `isFullScreenFlow()` lists them:
- Recipe detail (Recipe Process) and the recipe tool
- Recipe order wizard

Planned: Cook mode, the step-list editor, AI Review, Assistant chat and Checkout.

On phones the recipe pages also hide the kitchen navbar. The recipe's own bar has Back and the actions.

### 3.4 Navigation map (mobile)

```text
Tabs ─┬─ Home ───────────── recipe card ─► Recipe detail ─► Cook mode
      ├─ Recipes ─┬─ Mine ─ recipe card ─► Recipe detail ─┬─► Cook mode
      │           └─ Discover ─ card ───► Recipe detail   ├─► Ask AI (chat)
      │                                                   ├─► Edit steps (step-list editor, Phase 4)
      │                                                   ├─► Readiness sheet
      │                                                   └─► Order ─► order wizard ─► track
      ├─ Create ─ sheet ─┬─ Describe / paste ─► AI job ─► AI Review (list) ─► Approve ─► visuals + narration
      │                  ├─ Blank ─► step-list editor
      │                  └─ Import file
      ├─ Kitchen ─┬─ Pantry (Ingredients / Equipment)
      │           ├─ Shop ─► Cart sheet ─► Payment
      │           └─ Orders ─► Receipt / Track
      └─ Me ─ sheet ─► Settings · Credits · Theme · Feedback · Admin · Log out
```

## 4. Feature flows on mobile

### 4.1 Recipe detail
- The Recipe Process view *is* the recipe page on phones: hero, ingredients, the steps timeline, the storyboard and nutrition.
- **Actions:**
  - Cook, Ask AI and Share stay visible.
  - Order, Publish, Versions, Edit name and Delete sit in the ⋯ menu (already done at ≤ 640px).
  - Edit steps (step-list editor) arrives in Phase 4.
- **Readiness:** the badge opens a **Readiness sheet** listing blockers and warnings (Phase 1). In Phase 4, each issue links to the step in the step-list editor. Issues about branches say "fix on a tablet or computer".

### 4.2 Cook mode (the core mobile experience)
- Already there: the full-screen slideshow, swipe between steps, narration with word-by-word highlighting, Check choices that jump.
- **Phase 2 added (web):**
  - Screen Wake Lock while cook mode is open (`shared/hooks/useWakeLock`).
  - A timer on every step with a duration (`durationSeconds` on the step → `timerSeconds` on the slide). Several can
    run at once; a strip shows the others and jumps to their step. When one ends: a beep, a vibration and a toast
    (`walkthrough/cookTimers.ts`, `useCookTimers`, `CookTimerPanel`).
  - "Gather your ingredients" before the first step: a checklist with amounts scaled ½× / 1× / 2× / 3× (shown as
    servings when the recipe states them) (`page/CookPrepSheet`, `view/model/servingsScale.ts`).
- **Still to do:** scaled amounts inside the step sentences, ticks per step, resuming where you left off.
- **Native adds:**
  - Background narration (lock screen controls).
  - "Next / repeat" voice commands.
  - Timer notifications while the app is in the background.

### 4.3 Quick AI capture and AI Review
1. Create → **Describe or paste** (native also offers **Photo** and **Voice**, which become text through new backend endpoints).
2. The background AI job runs. The AI pill and Home show progress; native also sends a push notification.
3. **AI Review (list, no canvas):**
   - The generated recipe grouped as Preparation flows (each ending in its named output) then Main.
   - Readiness issues sit inline.
   - Edit a step's text and ingredients inline; remove or reorder steps.
4. **Approve** → visuals and narration run in the background, with a notification when they're done.

The workflow logic (`useRecipeAiWorkflow`, `jobTracker`, `workflow/model`) has no canvas dependency. **Phase 3:** applying a finished
draft moved out of the editor into `workflow/useGeneratedProcessApplier` (the editor uses it while mounted;
`page/PhoneAiCreation` uses it otherwise — one applier per recipe). On phones the draft is reviewed on the Recipe
Process page, a status bar offers "Approve…", and the approval card (models, keep/replace images) approves through the
same `useRecipeAiWorkflow.approve` (save, then approve the saved revision). Editing the draft inline arrives with the
step-list editor (Phase 4).

AI on an existing recipe (phones): `page/PhoneAiMenu` is the editor's "✨ AI" menu as a bottom sheet (Create Flow from
Text, Visualize, Narration, Do Everything, View Visuals, AI credits). It sits with the Recipe Process actions and in the
Edit steps header, and its button shows the running workflow's badge. `page/PhoneAiStatusBar` (writing, waiting for
approval, adding pictures and narration, needs attention, drawing visuals) shows on the Recipe Process and inside Edit
steps. A recipe with no steps also offers "Describe it for AI". "Edit Process with AI" stays canvas-only; Ask AI covers
changes on phones.

### 4.4 Step-list editor (phones; desktop keeps the canvas) — Phase 4 ✅ (web)
- **Opened from:** "✏️ Edit steps" on the Recipe Process page, "✏️ Add steps" in its empty state, and "Fix in Edit
  steps" in the readiness sheet (`page/StepListEditor`). Only while the canvas isn't mounted: both edit the same
  processes and the canvas keeps its own copy.
- **Sections:** Preparation (one list per flow, titled with its output) with "+ New preparation flow" (creates the
  Preparation when the recipe has none), then Main ("+ Add the first step" creates it for a blank recipe).
- **Rows:** the derived title, duration and ingredient count, a red count of readiness issues, ↑ / ↓ to reorder.
- **Edit:** tapping a row opens the editor's own step form (`RecipeStepPanel`, popup variant) full screen, with
  Duplicate and Delete. Every change goes through the session (undo/redo in the header, autosave, readiness).
- **Edges come from list order** (`model/stepList.ts`, pure and tested): insert / remove / move rewrite the edges inside
  the chain; a new step is placed under the one it follows and swaps position when moved (Auto Arrange on a computer
  tidies the rest).
- **Checks (branches):** a group with checks, branches or loops is listed read-only for structure ("reorder or add
  steps here on a tablet or computer"); its steps can still be edited.
- **Still to do:** a chip picker instead of the @-mention description editor on phones (the panel's own editor is
  used for now), drag-to-reorder.

### 4.5 Discover & save
- Card feed (one column), Add to My Recipes, Open your copy.
- Sharing uses `navigator.share`, which opens the phone's native share sheet.
- **Ask AI (global)** is a full-screen chat:
  - The input stays above the on-screen keyboard (`visualViewport`).
  - Safe-area padding.
  - Recommended recipes appear as tappable cards.

### 4.6 Shop & orders
- **Shop:** a two-column grid.
- **Cart:** a bottom sheet on phones (Phase 2): items scroll, the total and "Proceed to payment" stay at the bottom. The floating cart button sits above the tab bar (Phase 1).
- **Recipe orders:** the wizard (confirm → ingredients → payment → receipt → track) is already phone-ready.
- **Order status:** push notifications in native.
- **AI credits:** bought through Razorpay; native uses the Razorpay SDK against the same order / verify / webhook endpoints.
  - ⚠️ **Product decision before an iOS launch:** Apple's in-app purchase rules for digital credits.

### 4.7 Me, settings, admin
- **Me sheet:** settings, credits, theme, feedback and log out.
- **Settings and Credits:** already single-column.
- **Admin:** desktop-only by design. On mobile only the Feedback inbox is meant for use (read and reply); analytics, evaluation and config show "best on a computer".

## 5. Component system

| Web (now) | Native (Expo) | Use |
|---|---|---|
| `shared/components/BottomSheet` (Phase 1) | Bottom sheet | Menus, short dialogs, readiness, cart |
| `kitchen/layout/MobileTabBar` (Phase 1) | Tab navigator | Root navigation |
| Recipe tool bar / page header | Stack header | Title, back, actions |
| StickyActionBar (Phase 2) | Same | Cook / Approve / Checkout at the bottom |
| `vk-chip`, segmented control | Same | Filters, Mine / Discover |
| Toasts at the bottom (already) | Toast | Feedback above the tab bar |

**Rules:**
- **Touch targets:** at least 44px. A small visual control gets a larger invisible tap area (`::after` with `inset`), as the ⋯ menu and the Overview zoom badge do.
- **No hover-only information.** Anything in a `title` that matters gets helper text or a tap-to-reveal ⓘ (see `OrderEntryDialog`).
- **Safe areas:** `viewport-fit=cover` is set in `index.html`, and fixed elements use `env(safe-area-inset-*)`.
- **Above the tab bar:** fixed elements near the bottom offset by `--vk-bottom-nav-height`, which is set while the tab bar is on screen. Today that is the floating cart and the consent banner; toasts already sit 5rem up.
- **Breakpoints:** phone ≤ 640 (or a landscape phone ≤ 500 tall), tablet 641–1024, desktop above that. `shared/hooks/useViewport.ts` is the source of truth in code. New rules should not add other breakpoints.
- **Inputs:** at least 16px on touch screens (prevents iOS zoom).

## 6. Shared code and the native app

### 6.1 Monorepo layout (Phase 5 ✅ — see `packages/core/README.md`)

Done as a path-aliased folder (no npm workspace yet: installs must go through the internal registry). Still in the
web app and to move later: the step/ingredient catalogs (JSON + fetch), `recipeView` / `cookModeSlides`, drafts,
consent, analytics queue and the recovery store (need a key-value storage adapter).

```text
packages/core        pure TypeScript shared by web and native
  types/             ← frontEnd/src/types
  api/               ← frontEnd/src/api/*Api.ts, endpoints.ts, client (with adapters)
  recipe/            ← recipe-tool/model, view/model, workflow/model (minus runModels.ts),
                       session/persistence, editor/model/processLayout.ts, walkthrough/narration/narrationPlayer.ts
  jobs/              ← pollTiming, activeJobsSummary, jobTracker (with adapters)
  shared/            ← format, errors, drafts/draftStore, privacy/consent, analytics/eventQueue, shareTargets
frontEnd/            web (React + Vite), consumes packages/core
mobile/              Expo app, consumes packages/core
```

Most of this code is already covered by the `node --test` suite in `frontEnd/tests/`. Moving it must keep that suite green, with no behaviour change.

### 6.2 Adapters injected into core

| Concern | Web | Native |
|---|---|---|
| Auth token | localStorage | expo-secure-store |
| Drafts and recovery copies | localStorage | AsyncStorage |
| Visibility, for job polling | `document.visibilityState` | `AppState` |
| Timers | `window.setTimeout` | global `setTimeout` |
| Narration audio | `createHtmlNarrationAudio` | expo-av behind the same `NarrationAudio` interface |
| IDs | `crypto.randomUUID` | polyfill |
| Config | `import.meta.env` | Expo config |

### 6.3 Backend work for native

1. **Google sign-in:** accept a *list* of client IDs (web, iOS, Android) as the token audience in `GoogleTokenVerifierService`.
2. **Sessions:** refresh tokens or longer-lived sessions. Today the JWT lasts 24 hours and there is no refresh.
3. **Push:** a device-token registration endpoint plus push (Expo push / FCM / APNs) for AI job completion, approvals waiting, and order status.
4. **Deep links:** Universal / App Links for the share links `/s/r/{token}` and `/r/{token}`.
5. **Capture:** photo-to-recipe and voice-to-recipe endpoints (later).

No change is needed for CORS (native sends no Origin), images (public Supabase URLs) or Razorpay (server, webhook and reconciler don't depend on the client).

New dependencies (Expo, React Native libraries) are installed only through the company's internal registry, with lockfiles committed.

## 7. Roadmap

| Phase | Where | Scope |
|---|---|---|
| **1 ✅** | Web | Bottom tab bar, Me sheet, slimmer phone top bar, shared `BottomSheet`. Dead ends removed: the readiness sheet replaces "Show me", the AI pill opens the recipe, and editor links are hidden on phones. Recipe pages are full screen on phones. `viewport-fit=cover` and `theme-color`. 44px tap areas. Fixed elements sit above the tab bar |
| **2 ✅** | Web | Cook mode: wake lock, step timers, ingredient checklist with servings scaling. Cart as a bottom sheet. Kitchen hub page (`/kitchen/hub`), section strip hidden on phones. Assistant chat: full screen, above the keyboard, safe areas, 16px input. `BottomSheet` gains a footer and is a centred dialog on wider screens |
| **2b ✅** | Web | Confirm, share, feedback, recipe modals and the Order dialog are bottom sheets on phones (CSS on their shared frames). AI quality "unavailable" shown on the button, not only in a tooltip |
| **3 ✅** | Web | AI Recipe Creation on phones: "Describe it for AI" in the create dialog, the draft loaded into the recipe without the canvas (`workflow/useGeneratedProcessApplier`, shared with the editor), reviewed as the Recipe Process list and approved from the approval card (`page/PhoneAiCreation` with its status bar). Readiness issues scroll to their step |
| **4 ✅** | Web | Step-list editor: per-flow and main lists, add / duplicate / delete / reorder, the editor's step form, undo/redo; edges follow list order (`model/stepList.ts`) |
| **5 ✅** | Repo | `packages/core` (types, API client + modules, formatting, recipe model/persistence/view/workflow/jobs/walkthrough logic) with platform adapters (`configureApi`, `configureTokenStorage`). Wired by path alias, no install; old web paths re-export. `npm run typecheck:core` checks it standalone |
| 6 | Native | Expo app: auth, Home, Recipes/Discover, Recipe detail, Cook mode, AI capture and Review. Backend items 1–4 |
| 7 | Native | Step-list editor, Shop/Orders/Credits (IAP decision), push for jobs and orders, photo/voice capture |

## 8. Open questions

- **Credits on iOS:** Razorpay or Apple IAP for digital credits?
- **Offline:** should Cook mode work offline (cache the recipe, images and narration on the device)?
- **Admin on mobile:** is the Feedback inbox enough, or does anyone need analytics on a phone?
- **Tablets:** should they get the canvas *and* the step-list editor (a toggle), or the canvas only?
