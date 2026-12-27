# Cook mode in Telugu and Hindi

| | |
|---|---|
| **Status** | 27 Dec 2026: words and voice are built and tested, not released. No recipe has been translated with the real AI yet |
| **Branch** | `feature/v0.4`, started from `b45c24d`, before any language work |
| **Set aside** | The whole app in Telugu and Hindi: branch `feature/app-languages-te-hi`, plan `docs/design/LANGUAGE_PLAN.md` there |
| **Based on** | Reading the code on this branch, and one real test sentence in each voice |

## 1. The idea

Only Cook mode can be shown in Telugu or Hindi. **Everything else stays as it is, in English:** the recipe page, editor,
chat, lists, account and the video.

The recipe itself does not change. Its Telugu and Hindi words are stored beside it, and only Cook mode reads them.
Pictures are used again. Nobody has to choose an app language.

## 2. What the user sees

1. They press **Cook**. The first sheet, "Gather your ingredients", gets one row: **English · తెలుగు · हिन्दी**.
2. They choose Telugu.
   - **Already made for this recipe:** the sheet changes to Telugu at once. Free.
   - **Not made yet:** a button says "Show in Telugu · 4 credits". The words take some seconds. The voice of each step
     follows in the background. Cooking can start meanwhile.
   - **Some steps got no voice:** the words work, and the owner sees "2 steps have no Telugu voice yet" with **Add the voice**.
3. Cook mode opens fully in Telugu: steps, questions and answers, buttons, timers and voice. No English is shown beside it.
4. The choice is remembered on this device for the next recipe. It never spends credits by itself: a recipe that isn't made
   in Telugu yet shows the button again.

A recipe without ingredients skips the first sheet today. It then shows a small sheet with only the language row, and only
when the last choice was not English. Otherwise nothing changes for it.

### Who can make it

**Only the owner** (decided 27 Dec 2026). So the owner decides what is in their recipe, and pays for it.

| Who | Made already | Not made yet |
|---|---|---|
| **Owner** | Opens at once, free | "Show in Telugu · 4 credits" |
| **Reader of a public recipe** | Opens at once, free | "This recipe isn't in Telugu yet. Add it to your recipes to make it in Telugu." with **Add to my recipes**. Who already has a copy gets **Open your copy**. "Cook in English" always works |

The copy belongs to the reader, who then sees the owner's button. The price is shown there, before anything is spent.

"Ask the owner" is not in the first version: the app has no way to tell a user something (feedback only goes to the admins).
Proposed for later in section 10.

### When the recipe is changed later

The app compares each step's words with the ones that were translated. No "edited" mark has to be set, so none can be forgotten,
and undoing a change makes the translation valid again. A new picture, amount or time needs no update, as those are not
translated. The exception: older steps without a written spoken text say the time and heat aloud, so changing those counts.

| Who | What they see when they choose Telugu |
|---|---|
| **Owner** | "This recipe has changed. 2 steps need an update." with **Update Telugu** and its price, or "Cook in English" |
| **Reader** | "This recipe has changed since its Telugu version was made. Cook in English for now." and **Add to my recipes** |

Old Telugu words are never shown for a changed step, because following them could spoil the dish. Languages are never mixed.

## 3. What is translated, and how

| On the screen | Where the words come from | AI |
|---|---|---|
| Buttons, timers, voice messages | Fixed texts in `packages/core/src/recipe/cooklanguage/`, partly from the set-aside branch | No |
| Ingredient names, and units, cuts and notes the cook wrote | Translated with the steps, so an ingredient has the same name in the list and in the sentences. This replaces the name lists of the set-aside branch | Yes, same request |
| Amounts, units, heat, time | Numbers from the recipe, with a short list of units, heat levels and cutting styles (`packages/core/src/recipe/cooklanguage/`) | No |
| Step title, spoken text, what to look for, notes, questions, answers, names of prepared parts | Translated once and stored | **Yes, one request per recipe** |
| "Go back to step 3" | A fixed sentence with the step's number | No |
| Pictures | The same ones | No |

**Amounts are shown as a list, not inside the sentence.** In English the app builds "Fry 2 onions in 1 tbsp oil" with about
300 lines of English grammar. That cannot work in Telugu. So a translated step shows the spoken sentence large, and below it a line
such as "ఉల్లిపాయలు 2 · నూనె 1 టేబుల్ స్పూన్ · మీడియం మంట · 8 నిమి.".

This is also safer: the numbers come from the recipe and never from AI, and they still follow "for 8 people".

## 4. Voice

| Language | Model | Why | Cost to us per recipe (estimate) |
|---|---|---|---|
| English | MiMo, as today | Unchanged | Free for now |
| **Telugu** | **Gemini 3.8 Flash-Lite TTS** | Among the two cheapest found; the app can already talk to Gemini | ₹1.30, about ₹2.60 from 1 January |
| **Hindi** | **Chatterbox Multilingual** on DeepInfra | Cheapest found; the same account and key as today's voice | About ₹0.11 |

**How the Hindi model is asked** was found by trying four ways and listening (27 Dec 2026): `extra_body: { "language_id": "hi" }`, without
a voice. DeepInfra lists Hindi as supported but doesn't document this field. A Hindi speaker should listen once more before release.
If it ever sounds poor, Hindi can use Gemini too: that is one setting, but costs us about ₹2.60 per recipe.

**No falling back to an English voice.** Today a failing voice model hands over to the next one. For Telugu that would be MiMo
reading Telugu letters. So each language has exactly one model of its own. If it fails, the text still works, the credits for the steps
without a voice come back, and the owner can add the voice later. A model that is switched off is not offered at all.

## 5. Credits

| | Text | Voice | Together |
|---|---|---|---|
| Telugu | 1 | 1 for every 3 steps, at most 3 | **up to 4** |
| Hindi | 1 | 1 for the recipe, free up to 3 steps | **2** |
| Update, up to 3 changed steps | 1 | Telugu 1, Hindi 0 | **2**, Hindi **1** |
| Update, 4 to 6 steps | 1 | Telugu 2, Hindi 1 | 3, Hindi 2 |
| Opening it again, or by somebody else | | | Free |

- The button shows the exact price. It is only started when the owner can pay for words and voice together.
- One credit is meant to cover about $0.01 (₹0.94). Text costs us well under ₹0.50.
- Only the owner makes and pays. Everybody who can open the recipe uses it for free.
- Copying a recipe also copies what is made already, so nobody pays twice for that.
- A recipe **without** an English voice gets only the words, for 1 credit.

## 6. Technical design

### Server

| Part | Change |
|---|---|
| `cook_translation` (new collection) | One record per recipe and language. For each step or question: a fingerprint of its English texts, and the translated ones. A changed fingerprint means that only that part is made again |
| `CookTextCollector` (new) | Collects a recipe's English texts from the saved steps. The app never sends text to translate: otherwise anybody could store any words in a public recipe |
| `CookTranslationService` (new) | One text request through the existing queue and credits. Checks the answer: every id is there, numbers are kept, the right letters are used. One corrective retry, then a clear failure and no charge |
| `GET /api/v1/recipes/{id}/cook-translations/{language}` | The texts, what is out of date, how far the voice is, and the price. With `/voice`: the recordings by step |
| `POST` on the same address | Makes the words, then starts the voice in the background. Owner only, checked on the server. A second click joins the running one |
| `step_narration` | New field `language`; empty means English. Other languages use the key `recipeId::stepId::te`. **The English key, fingerprint and `v1` stay the same**, so no recording becomes out of date |
| `TranslatedNarrationService` (new) | Speaks the stored translation with the language's own model, through the same queue and storage as English. One charge for all steps together (`CreditBundleService.openFixed`), settled to what was really made |
| `StepNarrationService` | Shared by both. For English it does the same as before |
| `ai-models.yml`, `ai-providers.properties` | Two new voice models, in no quality level; `ai.narration.languages.*`: each language's model and price |
| `DeepInfraTtsProvider` | Sends the language when the model's options have a `language-id`, then without a voice or style. MiMo's request stays exactly the same |

### Traps found in the code

1. **Copying a recipe** ("Add to my recipes") copies all its voice by step. Telugu voice would take the English place. The copier must keep
   the language, and also copy the translation.
2. **A batch of voice is charged at the user's quality level.** Naming a model directly skips the batch price, so each step would
   be charged on its own. The language's own models and price must go through the same batch code.
3. **A named model that is switched off** must stop with a message, never move on to the default voice.
4. **The slideshow is also the editor's preview.** That one must stay English, so the language is passed in, never set for the whole app.
5. **The voice service cuts filler with English rules.** They find nothing in Telugu or Hindi, so nothing is cut. A test must prove it.

### Web app

| Part | Change |
|---|---|
| `CookLanguageRow`, `useCookLanguage` (new) | The chosen language, the button with the price, progress and failure. Its fixed texts load only when needed |
| `CookPrepSheet` | Shows the row, and the checklist in the language |
| `cookModeSlides` | A second builder for translated slides: the same steps, order, pictures and timers with other words. The English one is not touched |
| Slideshow, voice controls, timers | Their words are passed in; without them, today's English |
| Style | More line height for Telugu and Hindi, only inside Cook mode |

A running timer keeps the words it was started with.

### What we take from the set-aside branch

| Take | Leave there |
|---|---|
| The `cook` texts and the few prep-sheet texts | `t()` and `message.ts`, all other pages, the name lists, the first language screen, the account setting, `X-App-Language`, the translated email, server messages |
| The rules and checks of `tools/language-trial`, rewritten in Java | The test tool itself |

Only these files are copied over. The branch is not merged.

## 7. Build order

| # | Step | Result |
|---|---|---|
| 1 | One real call to each voice, started by the owner with their keys | **Done**, both sound good to the owner |
| 2 | Words: server translation, storing, language row, Cook mode without voice | **Done** |
| 3 | Voice: a model per language, credits, playing | **Done** |
| 4 | Copying, deleting, changed steps, screens at phone and PC size | **Done**, with sample data |
| 5 | A few real recipes, checked by somebody who reads each language | Before release |

## 8. Tests

- English Cook mode: today's tests pass without edits, and voice keys and fingerprints stay the same.
- Translation checks: missing step, lost number, wrong letters, retry, failure without a charge.
- One changed step: only that one is made again.
- The owner in two tabs at once: one translation, one charge.
- Failing Telugu voice: MiMo is never called; credits come back; the text works.
- Copying a recipe: each language's voice goes to its own place. Deleting: nothing can be read any more.
- MiMo's request is the same as before, byte for byte.
- A private recipe's translation can't be read by others. A reader can't start one, also not by calling the server directly.
- A changed step is found, undoing it makes it valid again, and a new picture or amount asks for no update, unless the spoken text says it.

Several backend tests use the real database, so only the new and changed test classes are run.

## 9. Questions for the owner

| # | Question | Suggested |
|---|---|---|
| 1 | Credits: Telugu up to 4, Hindi 2? | Built this way. Four settings change it |
| 2 | Who can make it? | **Answered: only the owner** |
| 3 | Amounts as a list below the sentence? | Built this way. Exact, and works with more servings |
| 4 | If the cheap Hindi voice sounds poor, use Gemini for Hindi? | **Answered:** the cheap voice is good |

## 10. Not in this version

**Ask the owner for Telugu or Hindi.** The simplest form: a button counts the requests, and the owner sees "5 people asked for
Telugu" on their own recipe. No messages between users, and one request per person.

The recipe page, the video, chat and search in other languages; correcting a translation by hand; more languages. A new
language later needs its texts, its names, one voice model and somebody who can read it.
