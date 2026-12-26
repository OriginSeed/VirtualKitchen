# Virtual Kitchen: simplified app plan (PC and phone)

| | |
|---|---|
| **Status** | Agreed on 25 Dec 2026 with every recommendation in section 12. All six steps of section 11 are built in the web app, not released yet. Sections 2 and 4 describe the app before that |
| **Based on** | The code on `virtual-kitchen-v0.3` (25 Dec 2026). No user analytics were looked at |
| **Related** | [`docs/mobile/MOBILE_UX_ARCHITECTURE.md`](../mobile/MOBILE_UX_ARCHITECTURE.md), [`docs/AI_WORKFLOW.md`](../AI_WORKFLOW.md) |

## 1. The idea

The app should do one thing very well:

> **Tell us a dish. Get a recipe with steps, pictures and voice. Cook it. Share it.**

Everything on screen should help with that sentence. If it does not, it is hidden or removed.

The heart is four features:

1. **Create** a recipe with AI.
2. **Cook** it step by step, with pictures, voice and timers.
3. **Ask AI** to find, write or change a recipe.
4. **Discover** and share recipes.

The pantry, account, credits and admin support these four.

## 2. What makes the app feel heavy today

| Problem | What the code does now |
|---|---|
| Shopping is as big as cooking | Shop, cart, checkout, shop orders and a demo recipe order. About 4,000 lines of web code, and the payment in it is simulated |
| The pantry depends on the shop | A user can only fill the pantry by "buying". Adding directly is allowed for admins only |
| Creating has too many waits | "Creating…" → "Loading ingredients…" → "Loading recipe…" → "Loading processes…" → an AI form that starts itself → progress |
| Too many AI buttons | The editor's AI menu has 5 actions, and the AI assistant is a separate button |
| AI quality is asked everywhere | 9 places: create, generate, approve, retry, edit, pictures, fix a picture, chat and settings |
| The same button repeats | A new user sees "+ New recipe" three times on the first screen |
| Words for developers | "flow", "main process", "storyboard", "override with new flow" |
| Search is split | My Recipes and Discover each search only their own list, by name and description |

## 3. The new app map

Three places, plus Create. The same on PC and phone.

```text
Landing page (signed out)  ── info, sign up, log in

Signed in
├─ Kitchen    home: search box, continue, AI in progress, from the community
├─ Recipes    one list: All | Mine | Discover, with search and AI search
│   └─ Recipe page: Recipe | Edit steps, plus Cook, Ask AI, versions
├─ Pantry     Ingredients | Equipment, add and remove directly
├─ + Create   full page, with the AI chat beside it (PC) or over it (phone)
├─ Account    profile, credits, diet and allergies, AI quality, privacy, help
└─ Admin      admins only
```

**PC:** one top bar, no side menu.

```text
┌──────────────────────────────────────────────────────────────────────────────┐
│ Logo   Kitchen  Recipes  Pantry  (Admin)              ⚡ 44   [+ Create]   EL │
└──────────────────────────────────────────────────────────────────────────────┘
```

**Phone:** the bottom bar you already have, with "Kitchen" (the hub) replaced by "Pantry".

```text
┌──────────────────────────────────────┐
│  Home   Recipes   (+)   Pantry   Me  │
└──────────────────────────────────────┘
```

## 4. Keep, combine, hide, remove

### Keep (the heart)
- Create with AI, the recipe view, edit steps, cook mode, versions.
- Discover, add to my recipes, share link, publish.
- Nutrition, diet and allergy profile (the AI uses it), ratings, Chef's notes.
- Credits and Razorpay payments. These do not depend on the shop.

### Combine
| Today | Becomes |
|---|---|
| My Recipes + Discover | One **Recipes** page with All / Mine / Discover |
| Ingredients page + Equipment page + phone hub | One **Pantry** page with two tabs |
| Cook mode + Quick clip | One **Cook** button. "Save as video" moves into Share |
| AI menu (5 actions) + AI assistant | One **Ask AI** button |
| Pictures + narration + steps | One result: a complete recipe |
| Assistant tabs "Create" / "Ask about recipes" | No tabs. The page decides (see section 8) |
| Side menu + top bar | One top bar |

### Hide (still there, not in the way)
- AI quality: only in Account. Default is Low, as now.
- Import, export, print, report a problem: in the ⋯ menu.
- The readiness badge: show it only when something must be fixed.
- "Flow map" (the canvas): a button inside Edit steps on PC (see decision 2).

### Remove
- Shop, cart, checkout, shop orders.
- Demo recipe order: confirm, ingredients, payment, receipt, tracking, delivery address.
- The "Step pictures" section with one big combined image. Each step already shows its own picture.
- "Refine my flow first", "Skip or regenerate" and separate picture / narration runs.
- Landing page text about ordering.

## 5. Create a recipe (the most important screen)

### PC

```text
┌──────────────────────────────────────────────────────────────────────────────┐
│ ← Create a recipe            Draft saved      ⋯      [ Create recipe  ⚡ ~6 ] │
├───────────────────────────────────────────────┬──────────────────────────────┤
│ Recipe name                                   │ ✨ Ask AI                  ✕ │
│ [ Paneer butter masala                      ] │                              │
│                                               │  (AI) Here is a mild,        │
│ Short description (optional)                  │  restaurant style recipe     │
│ [ Mild, creamy, for 4                       ] │  ┌────────────────────────┐  │
│                                               │  │ Paneer butter masala   │  │
│ How do you cook it?         [ ✨ Ask AI ]     │  │ 9 ingredients, 8 steps │  │
│ ┌───────────────────────────────────────────┐ │  │ [Use this recipe]      │  │
│ │ Write or paste your recipe here.          │ │  │ [Change it]            │  │
│ │ Ingredients, amounts and steps all help.  │ │  └────────────────────────┘  │
│ │                                           │ │                              │
│ │                                           │ │ [ How do I make Paneer    ]  │
│ └───────────────────────────────────────────┘ │ [ butter masala? …   Send ]  │
│ You get: steps, pictures and voice            │                              │
└───────────────────────────────────────────────┴──────────────────────────────┘
```

The chat is closed at first. The form is then centred and wide.

### Phone

```text
┌────────────────────────┐   ┌────────────────────────┐
│ ←  Create a recipe   ⋯ │   │ ✨ Ask AI            ✕ │
│                        │   │                        │
│ Recipe name            │   │ (AI) Here is a mild…   │
│ [                    ] │   │ ┌────────────────────┐ │
│ Short description      │   │ │ Paneer butter…     │ │
│ [                    ] │   │ │ 9 items, 8 steps   │ │
│ How do you cook it?    │   │ │ [Use this recipe]  │ │
│ ┌────────────────────┐ │   │ │ [Change it]        │ │
│ │                    │ │   │ └────────────────────┘ │
│ └────────────────────┘ │   │                        │
│ [✨ Ask AI to write it]│   │ [How do I make…      ] │
├────────────────────────┤   │ [               Send ] │
│ [ Create recipe  ⚡~6 ]│   └────────────────────────┘
└────────────────────────┘     full screen chat
   button stays in view
```

### How it works
1. **Ask AI** opens the chat with this text already typed, ready to send or change:
   *"How do I make {name}? {description}. Give me the full recipe."*
2. **Use this recipe** closes the chat and fills the name, description and cooking text. The new text is
   highlighted for a moment, with **Undo**. Undo replaces today's "Replace your unsaved recipe?" question.
3. **Create with an empty cooking box** opens the chat with that same text, instead of showing an error.
4. **Create** keeps the user on this page. The button says "Creating your recipe…" while the app saves the recipe,
   adds its main steps record and starts the AI. Only then does it open the recipe page, once.
5. **If the AI cannot start**, the user stays here, sees why, and can try again. The retry uses the same recipe, so
   no copy is made.

### Details to get right
- The create chat is one saved conversation per user. Start a fresh one for each new recipe, or the user sees the
  last dish.
- Load the ingredient list when the Create page opens, so its loading screen does not appear later.
- The recipe page still has to load its data. Show the page outline with the progress card at once, not a
  "Loading…" screen.

**Cost:** at Low quality a complete recipe is about 6 credits (steps 1, pictures 4, voice 1). A new account starts
with 50.

## 6. The recipe page

One page for reading, editing and cooking.

### PC

```text
┌──────────────────────────────────────────────────────────────────────────────┐
│ ← Paneer butter masala  v2 ▾   [Recipe | Edit steps]   ✨ Ask AI  Share  ⋯   │
│                                                              [ ▶ Cook ]      │
├──────────────────────────────────────────────────────────────────────────────┤
│ ┌ Making your recipe ──────────────────────────────────────────────────── ✕ ┐│
│ │ ✓ Steps written     ● Check the steps     ○ Pictures     ○ Voice          ││
│ │ Look over the steps below. Change anything you like.                      ││
│ │                                  [ Looks good, add pictures & voice ⚡~5 ] ││
│ └───────────────────────────────────────────────────────────────────────────┘│
│  Photo, time, servings                                                       │
│  Ingredients            Steps                                                │
│  Nutrition              1  …                                                 │
└──────────────────────────────────────────────────────────────────────────────┘
```

### Phone

```text
┌────────────────────────┐
│ ←  Paneer…   v2 ▾    ⋯ │
│ ┌ Making your recipe ✕┐│
│ │ ✓ Steps  ● Check    ││
│ │ [Looks good ⚡~5]    ││
│ └─────────────────────┘│
│ Photo                  │
│ Ingredients            │
│ Steps                  │
├────────────────────────┤
│ ▶ Cook  ✨ Ask AI  ✏️  │
└────────────────────────┘
```

- **Progress card:** opens by itself after Create. Closing it leaves a small pill in the header. AI keeps working.
- **Where Create lands:** the Recipe tab, because it is the easiest place to check the steps. Edit steps is one tap
  away on the same page.
- **Versions:** the `v2 ▾` menu stays: switch, new version, set as main, rename, delete.
- **⋯ menu:** edit name and description, publish or make private, save as video, print, export, report a problem,
  delete.
- **Someone else's recipe:** Cook, Ask AI, Share and **Add to my recipes**. No edit controls.

### Cook
One button, one player: gather ingredients → step by step with picture, voice and timers.
Cook mode and the clip are different today. Cook mode waits for you and has timers. The clip plays by itself and can be
saved as a video file. So Cook mode is the one player, and the clip becomes **Save as video** under Share.

### Pictures and voice always together
You asked for no separate generation. That needs one extra piece: after a user edits steps, the old pictures and voice
no longer match. So:

- When steps changed, show one button: **Update pictures & voice** (up to about 5 credits at Low).
- The backend already supports this. It remakes only voice lines that changed, and costs nothing if nothing changed.
- Pictures are drawn as one image for the whole recipe, so an update can also change pictures of steps the user did not
  edit. Say so on the button's note.
- Keep **Fix this picture** on a single step. It is a correction, and the only way to fix one bad picture without
  redrawing them all.
- If only pictures or only voice fails, show **Try again** for that part.

## 7. Recipes and search

```text
PC                                                   Phone
┌───────────────────────────────────────────────┐    ┌────────────────────────┐
│ [ 🔍 Search all recipes…            ] [✨ AI] │    │ [🔍 Search…      ] [✨]│
│ (All) (Mine) (Discover)          Newest ▾     │    │ (All) (Mine) (Discover)│
│ ┌──────┐ ┌──────┐ ┌──────┐ ┌──────┐           │    │ ┌────────────────────┐ │
│ │ card │ │ card │ │ card │ │ card │           │    │ │ card               │ │
│ └──────┘ └──────┘ └──────┘ └──────┘           │    │ └────────────────────┘ │
└───────────────────────────────────────────────┘    └────────────────────────┘
```

**Normal search:** finds the typed words in the name and description, across your own and public recipes. Free and
instant. Treat the text as plain words, not as a raw regex: a user typing `(` should not break search. Add ingredient
names later.

**AI search (✨):** the user asks in their own words, for example "light dinner, high protein, no nuts".
- Show the best **5** as normal recipe cards, each with a short reason. **Show more** adds up to **10** more.
- Ask the AI once for up to 15 in order, show 5 and keep 10. "Show more" is then instant and costs nothing extra.
- Most of this exists in "Ask about recipes". It already sends name, description, nutrition and main ingredients, so
  keep that. It gives better health answers than title and description alone. Today it returns 8 at most.
- If nothing fits: **Create it with AI**, which opens the Create page with the question filled in.

## 8. Ask AI: one button, the page decides

| Where | What it does |
|---|---|
| Kitchen, Recipes | **Finds** a recipe (AI search) |
| Create | **Writes** a recipe into the form |
| A recipe | **Answers** questions and **changes** this recipe |

In a recipe, the main button on an AI answer is **Use these changes** (applies here, with Undo). **Save as new version**
is the second choice. The user still sees the changes before they apply.

A trade-off: the chat answers first and edits second, so a tiny change takes two AI calls. For tiny changes, editing the
step by hand is faster and free.

## 9. Other screens

**Kitchen (home).** One search box ("What do you want to cook?") with Find and ✨, then: continue where you left off, AI
in progress, a row from the community. A new user sees one card: **Create your first recipe**.

**Pantry.** Two tabs and one **+ Add** button.

```text
┌─────────────────────────────────────────────┐
│ (Ingredients) (Equipment)          [+ Add]  │
│ [ 🔍 Search my pantry ]                     │
│ Paneer     400 g    [-] [+]   ⋯             │
│ Tomatoes   6        [-] [+]   ⋯             │
└─────────────────────────────────────────────┘
+ Add → search the ingredient list → pick → amount → Add (many in one go)
```

Give the pantry a job, or it is only a list: add **Use my pantry** to the create chat. Today users type what they have by
hand.

**Landing page.** Hero, three features (Create, Cook, Share), a sample recipe, FAQ, sign up. Two texts are wrong today:
the page says credits are a **monthly** allowance, but they are a one-time 50.

**Account.** One page: profile, credits and payment history, diet and allergies, AI quality, privacy, help and feedback.

**Admin.** Keep AI analytics, AI evaluation, feedback and config. Two screens are missing:
- **Catalog:** add ingredients and equipment and their pictures. The backend can do it, but there is no screen. It
  matters more once users add pantry items themselves.
- **Users:** find a user, see credits and purchases. Today granting credits needs the user's id.

## 10. Must, should, could

| Must have | Should have | Could have (later) |
|---|---|---|
| Create page with chat | One Recipes page, search over everything | Step list as the default editor on PC |
| One wait, one move to the recipe page | AI search, 5 then 10 more | Visitors browse Discover before sign up |
| Progress card you can close | New Kitchen home | Recipe from a photo or voice |
| Steps, pictures and voice as one | Simpler landing page | Native phone app |
| One Cook button, one Ask AI button | Admin catalog and users | Real shopping or delivery |
| Pantry add / edit / remove | "Use my pantry" in the chat | |
| Shop and orders removed | One Account page, simple words | |

## 11. Build order

Each step can be released alone.

| # | Step | Main work |
|---|---|---|
| 1 | **Create flow** | New `/kitchen/create` page from `CreateRecipeModal`. Chat beside the form. Save, create main steps and start AI before leaving. `?create=1` links go to the new page |
| 2 | **Recipe page** | Progress card in place of the AI dialogs, one Ask AI, one Cook, "Update pictures & voice", shorter header |
| 3 | **Pantry, then remove shop and orders** | New user endpoints to add, set and remove items in their own kitchen. Then remove the shop and order screens and redirect old links to Pantry |
| 4 | **Recipes and search** | One list, search over all, AI search |
| 5 | **Home, menu, landing, account** | New top bar, Kitchen home, corrected texts |
| 6 | **Admin** | Catalog and users |

Things to watch:
- **Pantry before shop removal.** Without the add screen, users have no way to fill the pantry.
- **Do not delete the order backend at once.** Nutrition and AI search use `RecipeRequirementCalculator` from the
  `recipeorder` package. Move it first. Keep stored orders in the database.
- **Commit the open nutrition changes first.** They touch two of the three files that use that class.
- **Discover loads every public recipe at once.** Fine now. Search on the server with pages when the list grows.

## 12. Decisions

All three were decided as recommended.

1. **After AI writes the steps, should the user check them before pictures and voice?**
   Recommended: **yes, one check.** Pictures and voice are 5 of the 6 credits, so a wrong recipe would waste them. The
   landing page also promises "AI drafts, you approve". Running everything without a stop also needs backend work: today
   the browser loads the steps into the recipe, so a closed tab would stop the run there.
2. **Which editor opens first on PC?**
   Recommended: keep the canvas for now. Later make the simple step list (already used on phones) the default, with the
   canvas behind a **Flow map** button. The canvas is still needed for yes/no branches.
3. **Shop and orders: remove or only hide?**
   Recommended: remove the screens, keep the backend and data for one release, then clean up.

## 13. Left for later

- Pictures for ingredients and equipment. They show icons until an admin makes pictures in Admin → Catalog. The backend
  adds 69 common pieces of equipment when it starts (`backend/src/main/resources/equipment-catalog.json`, only what is
  missing; `vk.catalog.seed-equipment.enabled=false` switches it off).
- Remove the order backend after one release (decision 3), and with it `AssistantScope.GLOBAL`.
- The step list as the default editor on PC, with the canvas behind "Flow map" (decision 2).
- Visitors browsing Discover before signing up, and searching Discover on the server with pages.
