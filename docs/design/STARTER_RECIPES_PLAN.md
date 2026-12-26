# Starter recipes: fill the app with public recipes (admin)

| | |
|---|---|
| **Status** | Built on 27 Dec 2026, with the owner's decisions (section 12). Tested without real AI calls; the first real run (sections 7 and 9) is still to do |
| **Based on** | The code on `feature/v0.3.1` (27 Dec 2026) and the local backend logs of 13 to 27 Dec 2026 |
| **Related** | [`SIMPLIFIED_APP_PLAN.md`](SIMPLIFIED_APP_PLAN.md), [`docs/AI_WORKFLOW.md`](../AI_WORKFLOW.md) |

## 1. The idea

An admin opens **Admin → Starter recipes**, picks a country, regions and a number, and presses one button. AI names the
top dishes, writes every recipe with steps, pictures and voice, and each one goes public when it is complete.

The admin can close the page. The run continues on the server.

## 2. What the admin sees

### Step 1: choose

```text
┌──────────────────────────────────────────────────────────────────────────────┐
│ Starter recipes                                                              │
│ AI picks the top dishes of a place, makes the recipes and publishes them.    │
│                                                                              │
│ Country            Regions (optional)                    Recipes per region  │
│ [ India        ▾]  [ Punjab ✕ ] [ Kerala ✕ ] [ add… ]    [ 10 ]              │
│                                                                              │
│ Anything else? (optional)                                                    │
│ [ Vegetarian only, no desserts                                             ] │
│                                                                              │
│                                              [ Find dishes   ⚡ 1 ]          │
└──────────────────────────────────────────────────────────────────────────────┘
```

| Setting | Rule |
|---|---|
| Country | Required |
| Regions | 0 to 10. With none, the dishes are the country's |
| Recipes per region | 1 to 100. With no region, it is the number for the country |
| Anything else | Optional, at most 300 characters. Covers diet, meal and exclusions in one field |

One run makes at most **100** recipes in total. The page says so when regions × number is higher.

Country and regions are plain text fields; regions are separated by commas.

### Step 2: check the dishes, then start

```text
┌──────────────────────────────────────────────────────────────────────────────┐
│ 20 dishes from India                                                         │
│ Punjab                                                                       │
│ [✓] Sarson ka saag       Mustard greens cooked slowly with ginger            │
│ [✓] Amritsari kulcha     Stuffed bread baked until crisp                     │
│ [ ] Dal makhani          Already public                                      │
│ Kerala                                                                       │
│ [✓] Avial                Mixed vegetables in coconut and curd                │
│ …                                                                            │
│ 19 recipes, up to ⚡ 133. You have ⚡ 400.      [ Make and publish 19 ]       │
└──────────────────────────────────────────────────────────────────────────────┘
```

All new dishes are ticked, so this is one click. It is the last moment before credits are spent, and the place to drop a
dish that does not belong.

### Step 3: follow the run

```text
┌──────────────────────────────────────────────────────────────────────────────┐
│ India: Punjab, Kerala                 12 of 19 public      [ Stop ]          │
│ ████████████████████░░░░░░░░░░░                                              │
│ Sarson ka saag        Public                                        Open     │
│ Amritsari kulcha      Pictures and voice…                           Open     │
│ Avial                 Needs a look: a preparation is never used     Open     │
│ Puttu                 Failed: no valid steps               [ Try again ]     │
│ Appam                 Waiting                                                │
└──────────────────────────────────────────────────────────────────────────────┘
```

Earlier runs are listed below, newest first. A finished run offers **Try failed again** and **Make all private**, which
takes back everything the run published. **Numbers of this run** shows what it measured (section 9).

## 3. What exists and what is missing

Most of the work is already in the app:

| Need | Already there |
|---|---|
| Only admins | `/api/v1/admin/**` needs the ADMIN role, and the admin area has a place for one more tab |
| Write a recipe from a dish name | The Create chat's prompt, checks and `RecipeDraftText` |
| Steps, pictures, voice, retries, credits | `RecipeAiWorkflowService` |
| Is the recipe complete? | `RecipeReadinessEvaluator` |
| Publish | `RecipeTemplateService.updateVisibility` |
| Never make the same recipe twice | `clientRequestId` on recipe creation |

**One piece is missing.** The server writes the steps, but the *browser* turns them into the saved recipe
(`recipeProcessGenerationConverter.ts`, called by `useGeneratedProcessApplier.ts`), and the user then presses "Looks
good". With no browser open, a recipe stops there. The server has to do this itself.

### Two ways to close the gap

| | A. The server does it (recommended) | B. The admin's browser does it |
|---|---|---|
| Page can be closed | Yes | No, the tab stays open for the whole run |
| After a restart or lost connection | Continues by itself | Has to be continued by hand |
| New code | A Java version of the converter, plus the runner | The runner only |
| Risk | Two converters that must agree | Browsers slow down background tabs |

A is worth the extra code because a run takes long: roughly 25 to 50 minutes for 100 recipes (section 6).

The two converters are kept in step by **one shared set of test cases** that both the Java and the TypeScript tests
read. The app already does this for step annotations and recipe readiness.

## 4. How a run works

```text
 per dish:

 WAITING ─► WRITING ─► STEPS ─► MEDIA ─► checks ─┬─► PUBLISHED
            recipe     steps    pictures         └─► NEEDS_LOOK  (complete, stays private)
            text       saved    and voice
               └──────────┴────────┴─► FAILED    (after one automatic retry)
```

1. **Find dishes.** One AI call returns name, region and a one-sentence description for each dish. The prompt lists the
   dishes that are already public, so asking for "Punjab, 10" twice gives ten *more* dishes.
2. **WRITING.** One AI call writes the recipe text with amounts, servings and time, using the Create chat's prompt. The
   steps generator needs this text: it does not work from a name alone. If the system is busy, the dish waits longer
   each time, and fails after 20 tries (over an hour).
3. **STEPS.** Create the recipe (private), set its servings and start the normal workflow. When the steps are ready, the
   server converts and saves them, marks the result as loaded, and approves that exact revision. **Nobody has to press
   "Looks good" in a run.**
4. **MEDIA.** The normal pictures and voice jobs run.
5. **Checks, then publish** (section 5).

The runner is a small scheduled task that wakes every 5 seconds, moves each active dish one step forward and saves where
it is. It holds no thread while AI works. After a restart it reads the run and continues.

| Rule | Why |
|---|---|
| All recipes start at once | Nobody uses the app yet, and it tests the app under load. The thread pools make the work wait |
| "AI is busy" means wait, not fail | A full queue is normal in a run and must not cost a recipe |
| One active run at a time | Keeps the load and the duplicate check simple |
| A failed part is retried once | Only the failed part, as "Try again" does today. A server restart does not use up the retry |
| Steps that don't fit together start over | Once, from a new recipe text. A second attempt from the same text tends to repeat the mistake |
| Not enough credits for the next recipe: the run pauses | Otherwise the app silently switches to a cheaper model. **Continue** appears on the run |
| Stop | No new recipe starts. Those in progress finish |
| Only one server drives a run | The run is claimed for 30 seconds at a time |

### What happens with 100 recipes at once

The thread pools do queue the work, and their queues have no length limit:

| Work | At the same time | Setting |
|---|---|---|
| Recipe text | 4 | `STARTER_RECIPES_WRITING_THREADS`, for runs only |
| Steps | 4 recipes | `GENERATION_ORCHESTRATOR_THREADS` |
| Pictures | 6 recipes | `VISUALIZATION_ORCHESTRATOR_THREADS` |
| Voice | 12 steps, across all recipes | `NARRATION_THREADS` |

Three limits in front of or behind the pools would break a large run today:

| Limit today | What would happen | Change |
|---|---|---|
| 10 AI jobs per user, and 60 waiting in the whole app (`AiJobAdmission`) | The 11th recipe is refused with "You already have several AI tasks running" | Jobs of a run are not checked against these limits, and do not count towards them. Users keep both limits |
| At most 40 text calls in progress or waiting (`app.queue.ai-text-max-depth`) | Of 100 recipe texts asked for at once, about 60 are refused | Recipe texts get their own pool of 4. They share the 16 text threads with steps (4), pictures (6) and nutrition (1), so one stays free for the chat |
| A voice step may wait 15 minutes (`ai.narration.queued-lease-ms`) | A step that waits longer is **reported as failed while it is still in the queue**. The recipe reads as partly done, and a retry claims the step again | Raise it to 3 hours. A restart already frees interrupted voice steps, so a longer wait does not block them |

Waiting picture jobs and open voice charges are closed after 1 hour. That is enough for 100 recipes at the speeds in the
logs, but not by much, so both are raised to 3 hours as well.

The queues are first come, first served: a user who asks for a recipe during a run waits behind it. That is fine while
there are no users. `app.starter-recipes.at-once` lowers the number later without a code change.

## 5. What must be true before a recipe goes public

Nobody reads these recipes first, so the server checks:

- the recipe passes the readiness check (no blockers);
- the generator reported no warnings;
- every step has its picture and voice;
- it has ingredients;
- no public recipe has the same name by now.

If one fails, the recipe stays private as **Needs a look**, with the reason. The admin opens it, corrects it and uses the
normal "Make public".

These checks find *incomplete* recipes, not wrong ones. They cannot tell whether a cooking time is safe or a dish is
authentic. Reading a few recipes of each run is still a good idea.

"Top dishes" is the AI's general knowledge, not a ranking from a source.

## 6. What a run needs

Estimates from the local logs and files, not from a run of this size. The first run of 10 replaces them with real
numbers (section 9).

| | 50 recipes | 100 recipes |
|---|---|---|
| **Credits** (upper limit) | 351 | 701 |
| **AI cost** | about $0.60 (₹55) | about $1.10 (₹105) |
| **Storage in Supabase** | about 0.4 GB | about 0.8 GB |
| **Time** | about 15 to 30 min | about 25 to 50 min |

Allow twice the AI cost and a quarter more storage for retries and longer recipes.

### Credits

At the current Low quality level, a recipe takes up to **7**: text 1, steps 1, pictures 4 (2 text calls and 1 image),
voice 1. Finding the dishes costs 1 more per run. The page works this out from the live prices, not from this table.

The credits come from the admin's account. Another admin can grant up to 100,000 at a time in Admin → Users, so they
cost nothing extra.

### AI cost per recipe

| Part | Model | Cost | From |
|---|---|---|---|
| Recipe text | GPT-6 Luna | about $0.0005 | Create chat calls in the logs (20) |
| Steps | GPT-6 Luna | $0.0024 | Logs (8) |
| Picture plan and prompt | GPT-6 Luna | $0.0023 | Logs (3 recipes) |
| Picture | GPT Image 2, low | $0.0059 | OpenAI's price list |
| Voice | MiMo V2.5 on DeepInfra | $0 | DeepInfra lists it as "free for a limited time" |
| **Total** | | **about $0.011** | |

Two of these prices will change:

- **OpenAI switches GPT Image 2 off on 10 February 2027.** The replacements it names cost about $0.025 per picture, which
  makes it about $3 for 100 recipes. This affects the whole app, not only runs.
- The free voice has no end date on DeepInfra's page.

### Storage per recipe

| Files | Size | From |
|---|---|---|
| The combined picture, plus one cut picture per panel (PNG) | about 4.9 MB | 9 sample pictures of the same size, but **from another image model** |
| Voice (WAV), about 13 steps | about 3.4 MB | The 3 recipes in the logs: 1.9, 3.9 and 4.5 MB |
| **Total** | **about 8.3 MB** | |

| Supabase plan | Storage | Downloads per month | Fits |
|---|---|---|---|
| Free | 1 GB | 5 GB, or about 850 complete views of a recipe | 50 recipes, if little else is stored. **100 is too close** |
| Pro, from $25 a month | 100 GB | 250 GB | Both, easily |

On the Free plan, going over the limit can make Supabase refuse uploads **and downloads**, after a grace period. The
pictures and voice of every recipe in the app would then stop loading, not only the new ones.

If the project stays on Free, MP3 voice is the way to make room: DeepInfra supports it and it is a setting
(`DEEPINFRA_TTS_FORMAT=mp3`). Voice would shrink to a fraction. It has not been tried in Cook mode or the clip, so it
needs a test first.

MongoDB holds each picture and voice file only until it is uploaded, so it does not grow by these amounts.

### Time

| Stage | Per item | 50 recipes | 100 recipes |
|---|---|---|---|
| Steps, 4 at once | about 18 s | 4 min | 8 min |
| Pictures, 6 at once | 43 s, 57 s and 268 s in the logs | 8 to 17 min | 15 to 34 min |
| Voice, 12 steps at once | 10 to 24 s per step | 9 to 22 min | 18 to 43 min |

Pictures and voice run side by side and start as soon as a recipe's steps are saved, so the stages overlap. **Voice is the
slowest part.** DeepInfra allows 200 requests at once per model, so `NARRATION_THREADS` can go up if the run shows it
helps. OpenAI allows 20 pictures a minute on its lowest paid level; six at once should stay below that.

## 7. Before the first real run

1. **Voice storage: Supabase.** Set `NARRATION_STORAGE=supabase` in the backend's environment. Pictures already go there.
   By default voice is saved on the server's own disk with a `localhost:8080` address, and those recipes have **no voice
   for anyone else**. The page refuses to start a run while that is the case. The bucket must accept audio files, not
   only images.
2. **Room in Supabase.** Look up the plan and the storage in use, and compare with section 6.
3. **A separate admin account.** Add its address to `VK_ADMIN_EMAILS` in the backend's environment, verify the address in
   the app and sign in: it is an admin from then on. The recipes belong to this account and shared recipe pages show its
   first name as the author, so name it after the app. Then grant it credits.

## 8. Technical design

### Backend: new package `admin/starter`

| Class | Job |
|---|---|
| `StarterRecipeController` | The endpoints below. ADMIN only, by URL rule and `CurrentUser.requireAdmin()` |
| `DishSuggestionService` | The "find dishes" call: JSON schema, one corrective retry, duplicate marking. Same shape as `RecipeSearchService` |
| `RecipeDraftWriter` (in `ai/assistant`) | Dish to recipe text, with `RecipeCreatorPromptBuilder` and `RecipeCreatorReplyValidator` |
| `StarterRecipeRunService` | Start, stop, continue, retry, make private |
| `StarterRecipeRunner` | The 5-second task that moves dishes forward |
| `StarterRecipeWriter` | The first stage, on its own threads: recipe text, private recipe, workflow |
| `StarterRecipeChecks` | What must be true before a recipe is approved and published (section 5) |
| `StarterRecipeCredits` | What a recipe can cost at today's prices, and how many the balance covers |
| `StarterRunNumbers` | What a run measured, from the recorded AI requests and jobs (section 9) |
| `StarterRecipeRun`, `StarterRecipeRunStore` | The stored run (below). Each write changes one dish or the status, never the whole run |

And in `ai/recipe/generation`:

| Class | Job |
|---|---|
| `GeneratedRecipeConverter` | Generated result to processes: the Java twin of `recipeProcessGenerationConverter.ts` |
| `GeneratedRecipeApplier` | Claims the result, creates the processes, saves them with `ProcessService.updateAll`, marks the result as applied |

The converter has to match the TypeScript one on: node ids, links between steps, Yes/No edges of a check, `uses` and
`fromSteps` references, annotations in descriptions, "5 minutes" split into value and unit, and the output name of a
preparation. Any reference that resolves to nothing fails the recipe, as it does today. Positions are a simple grid with
three steps per row. "Auto Arrange" in the editor still works.

### Endpoints, under `/api/v1/admin/starter-recipes`

| Call | Does |
|---|---|
| `GET /settings` | Whether a run can start on this server, the prices and the balance |
| `POST /dishes` | Country, regions, number, wishes. Returns the dishes, each marked when it already exists |
| `POST /runs` | The chosen dishes and a request id. Starts the run (the same id twice starts one run) |
| `GET /runs`, `GET /runs/{id}` | The list, and one run with its dishes |
| `POST /runs/{id}/stop`, `/continue` | Stop, or continue a paused or stopped run |
| `POST /runs/{id}/retry` | Try failed dishes again: all, or one |
| `POST /runs/{id}/make-private` | Takes back what the run published |
| `GET /runs/{id}/numbers` | What the run measured |

### Stored run: collection `starter_recipe_run`

```text
id, startedBy, country, regions[], wishes
status       RUNNING | PAUSED | STOPPED | FINISHED
pauseReason
activeKey    unique while the run is active: one at a time
leaseOwner, leaseUntil   which server drives it
dishes[]     id, name, region, description, status, recipeId, workflowId, retried, retryable, problem,
             startedOn, postponed, notBefore, enteredAt (time of each status)
createdAt, updatedAt, finishedAt
```

The recipe itself gets no new field. Country and region go into its description, so searching "Punjab" finds it. The run
keeps the exact values, so a cuisine filter in Discover can be filled in from there later.

### Changes to existing code

| Where | Change |
|---|---|
| `RecipeAiWorkflow` | Remembers the run it belongs to. `/ai/open-workflows` leaves those out, so the admin's browser does not announce every recipe of a run |
| `config/jobs.properties` | `app.starter-recipes.*`: enabled, at once (100), max per run (100), tick (5 s), writing threads (4). Waiting limits raised to 3 hours |
| `config/ai-providers.properties` | `ai.narration.queued-lease-ms` raised to 3 hours |
| `AiJobAdmission` and the jobs it counts | Jobs of a run are marked, not refused, and not counted against users |
| Test settings | The runner is **off** in tests. They use the real database, so a test run could otherwise pick up a live run and spend credits |
| `RateLimitFilter` | `POST /dishes` and `POST /runs` count as AI starts |

The runner takes the result with the existing "one page at a time" claim. If the admin opens a recipe while it is being
made, the browser therefore cannot load the same steps a second time.

### Frontend: `features/admin/starter-recipes`

`StarterRecipesPage.tsx` (form, dishes, runs), `StarterRunCard.tsx`, `starterRecipesApi.ts`, and `starterRun.ts` for the
pure logic (totals, texts, limits), and `useRunUpdates.ts`. One entry in `adminSections.ts` and one route in `App.tsx`. The page asks for the
run every 4 seconds while it is active and visible, as Catalog pictures do.

## 9. Tests

| What | How |
|---|---|
| Converter | Shared cases read by Java and TypeScript: preparations, checks, references, custom ingredients, durations |
| Runner | Every move between states, retry once, busy means wait, pause on low credits, stop, continue after a restart, two servers |
| Publish checks | One case per rule in section 5 |
| Dish list | Duplicates ("Dal Makhani" and "dal makhani"), too few dishes, unreadable answer |
| Security | 401 signed out, 403 for a normal user, on every endpoint |
| For real | One run of 2 recipes, then open both as another user: steps, pictures, voice, Discover, share link |

### The run as a load test

Every run records its own numbers, and the run page shows them when it ends:

| Measured | Tells |
|---|---|
| Total time, and recipes finished per minute | How far the app scales |
| Per stage: time waiting and time working (typical and slowest) | Which pool holds the run up |
| Calls slowed down by a provider, retries, switches to a second model | Whether we ask for too much at once |
| Failed and "Needs a look" recipes, with reasons | How reliable the flow is |
| Files and MB stored, credits and dollars | The real numbers for section 6 |

Most of this is already stored per AI request and per file. The run adds the time each dish enters a stage.

Go up in three runs: **10, then 50, then 100**, for different places. Every recipe is one to keep, so nothing is wasted.
The next size starts only when the last one had no unexplained failures.

## 10. Build order

Each step works on its own and can be its own commit.

1. Converter and applier, with the shared cases. *Done*
2. Dish list and recipe text. *Done*
3. Run, runner, publish checks and endpoints. *Done*
4. Admin page. *Done*
5. **To do:** a real run of 2 recipes, then the load test: 10, 50, 100 (section 9).

## 11. Not in this version

- A cuisine filter in Discover. The data for it is kept (section 8).
- Paging in Discover. It loads every public recipe at once, which should be looked at before there are several hundred.
- Runs on a schedule, and recipes in other languages.
- Replacing GPT Image 2 before 10 February 2027 (section 6). It is needed for the whole app and is its own task.
- Using the server's converter for normal users too. That would remove the browser's copy, but it changes how every
  recipe is created.

## 12. Decisions

| # | Question | Decision |
|---|---|---|
| 1 | Does the server or the browser drive the run? | The server (section 3). *Decided* |
| 2 | Who owns the recipes? | A separate admin account. *Decided* |
| 3 | Publish without a person reading first? | Yes. Steps are approved automatically. *Decided.* Incomplete recipes stay private (section 5) |
| 4 | How many at once? | All of them, up to 100. *Decided* |
| 5 | Where do the files go? | Supabase, voice included. *Decided* |
| 6 | Which Supabase plan? | *Open.* Free is enough for 50, and too close for 100 (section 6) |
