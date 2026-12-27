# Voice check for Cook mode in Telugu and Hindi

Sends one sentence to each planned voice (step 1 of [`COOK_MODE_LANGUAGE_PLAN.md`](../../docs/design/COOK_MODE_LANGUAGE_PLAN.md)).
It answers how DeepInfra's Hindi model wants to be asked, and lets you hear both voices. It does not touch the app or its data.

From the main folder, first see what it would do. This sends nothing:

```powershell
node tools/cook-voice-check/check.mjs
```

Then start it. The keys `DEEPINFRA_API_KEY` and `GEMINI_API_KEY` are read from the server's settings file:

```powershell
node --env-file=backend/.env tools/cook-voice-check/check.mjs --go
```

The sounds are saved in `tools/cook-voice-check/out`. Hindi is asked in four ways, because the right one isn't documented;
some may fail. A file can also play well but read Hindi like English, so listen to each one.

**Result of 27 December 2026:** `hindi-2-extra-body-language-id` and `telugu-gemini` were chosen, and Cook mode is built with them.
Delete this folder once a Hindi speaker has listened too.
