# Backend configuration

`src/main/resources/application.properties` and the files it imports from `src/main/resources/config/` are
committed and hold **no secrets**. Every secret and environment-specific value is read from an environment variable
through a `${VAR}` placeholder.

| File | Holds |
|---|---|
| `application.properties` | Core: MongoDB, JWT / Google sign-in, admins, analytics consent, Swagger, CORS, rate limits, share links, request size, error responses, logging, Supabase |
| `config/mail.properties` | OTP limits and email (Resend) |
| `config/jobs.properties` | Thread pools, AI job admission and queue caps, stale-job reconciler, scheduler threads |
| `config/billing.properties` | Razorpay credit purchases: keys (from env), abuse limits, reconciler timing, default credit packs |
| `config/ai-platform.properties` | AI request timeouts and retries, welcome credits, artifact store, pricing version, nutrition estimates, quality levels, default model per capability |
| `config/ai-providers.properties` | Gemini, Ollama, DeepInfra, OpenAI and local TTS settings, narration, step-image profiles |
| `config/ai-models.yml` | The AI model registry (`ai.models`) and per-image / per-second prices. Keep the whole list in this one file: Spring replaces a list set in more than one place instead of merging it. |

- **Production:** set real environment variables on the server or in the container, or use your platform's secret
  manager.
- **Local development:** create `backend/.env` in properties format (`KEY=value`, one per line). It is
  git-ignored and loaded automatically (`spring.config.import` in `application.properties`). Real environment
  variables override it.

If a required variable is missing, the app fails at startup (for example `Could not resolve placeholder
'MONGODB_URI'`). A `JWT_SECRET` shorter than 32 characters also fails startup.

## Required

| Variable | Used for |
|---|---|
| `MONGODB_URI` | MongoDB connection string, including the database name |
| `JWT_SECRET` | JWT signing key, 32+ random characters (`openssl rand -hex 32`) |
| `GOOGLE_CLIENT_ID` | Google sign-in; must match the frontend's `VITE_GOOGLE_CLIENT_ID` |
| `MAIL_FROM` | Sender of OTP, verification and reset emails, e.g. `Virtual Kitchen <no-reply@your-domain>`. Its domain must be verified in Resend. |
| `RESEND_API_KEY` | Resend API key used to send those emails (see [Email (Resend)](#email-resend)). The app starts without it, but every email then fails with 502. |
| `SUPABASE_URL`, `SUPABASE_SERVICE_KEY` | Image and audio storage |

## AI providers (blank = provider unavailable)

| Variable | Used for |
|---|---|
| `GEMINI_API_KEY` | Gemini text, image and speech |
| `OPENAI_API_KEY` | OpenAI text, image and speech (`OPENAI_ENABLED=false` hides these models) |
| `DEEPINFRA_API_KEY` | DeepInfra text, image and speech |

## Credit purchases (Razorpay)

Leave these blank and buying credits is switched off (the Buy credits page says so); everything else runs normally.

| Variable | Used for |
|---|---|
| `RAZORPAY_KEY_ID` | Public key id (`rzp_test_...` locally, `rzp_live_...` only on the production server). Sent to the browser for Checkout. |
| `RAZORPAY_KEY_SECRET` | Server-side API calls and the checkout signature check. Never logged or sent to the browser. |
| `RAZORPAY_WEBHOOK_SECRET` | The secret set on the Razorpay webhook; its HMAC signature is what authenticates the webhook. |

Razorpay dashboard setup:
1. **Payment capture: automatic.** Credits are added only for a captured payment.
2. **Webhook** to `https://<backend>/api/v1/billing/webhooks/razorpay` with the secret above, events `payment.captured`,
   `order.paid`, `payment.failed`, `refund.processed`, `payment.dispute.created`, `payment.dispute.won`,
   `payment.dispute.lost`.
3. **Refunds** are issued from the dashboard; the `refund.processed` webhook takes the refunded share of the credits
   back (the balance may go negative if they were already spent, which blocks AI spending until it is paid off).

Credits are added exactly once per purchase whichever of the checkout callback, the webhook or the reconciler
(`CreditPurchaseReconciler`, every 5 minutes) sees the payment first. Pack prices are edited under
Admin > Config > Credit packs; a change applies to new orders only.

New accounts get a one-time welcome grant (`ai.credits.signup-grant`, Admin > Config > Models & Credits). Credits
never reset or expire.

## Production settings

| Variable | Default | Meaning |
|---|---|---|
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://127.0.0.1:5173,https://localhost` | Comma-separated frontend origin(s). Set the real domain, e.g. `https://app.example.com`, and add `https://localhost` for the Android app (the address its pages have inside the app). `*` is refused at startup. |
| `SWAGGER_ENABLED` | `false` | Swagger UI (`/ui`) and `/v3/api-docs`. Local development only; leave unset in production. |
| `RATE_LIMIT_ENABLED` | `true` | Per-client request rate limits (see below). |
| `RATE_LIMIT_TRUST_FORWARDED` | `false` | Set `true` only behind a reverse proxy or load balancer that sets `X-Forwarded-For`; otherwise every client looks like the proxy. |
| `RESEND_BASE_URL`, `RESEND_TIMEOUT_MS` | `https://api.resend.com`, `10000` | Resend API endpoint and per-send timeout. |
| `FRONTEND_BASE_URL` | the first `CORS_ALLOWED_ORIGINS` address that isn't localhost, else `http://localhost:5173` | The app's public address; shared-recipe links open `FRONTEND_BASE_URL/r/{token}`. |
| `SHARE_PUBLIC_BASE_URL` | empty: people post `FRONTEND_BASE_URL/r/{token}`, which has no preview card | Public address serving `/s/**`, the recipe link people post (a page with social preview tags that redirects to the app). This API's address, or the frontend's domain if hosting proxies `/s/*` to this API. |
| `FEEDBACK_NOTIFY_EMAILS` | empty | Comma-separated addresses emailed about each new feedback report; empty means every ADMIN account. Sent through Resend (needs `RESEND_API_KEY` and `MAIL_FROM`). |
| `FEEDBACK_NOTIFY_ENABLED` | `true` | Set `false` to stop the feedback emails (reports still reach the admin inbox). |
| `JWT_EXPIRATION_MS` | `86400000` (24 h) | Access token lifetime. |
| `VK_ADMIN_EMAILS` | empty | Emails promoted to ADMIN at sign-in. |
| `VK_ADMIN_SECRET_EDITING` | `false` | Admin panel "Keys" section; also needs `VK_CONFIG_ENC_KEY`. |
| `VK_CONFIG_ENC_KEY` | empty | Passphrase that encrypts provider keys stored from the admin panel. |

Other tuning variables (thread pools, model defaults, narration storage, ...) are listed next to their
properties in the `config/` files above.

## Email (Resend)

OTP emails (sign-up verification, sign-in codes, password reset) are sent through the
[Resend](https://resend.com) REST API (`POST /emails`) by `auth/service/ResendEmailClient`. There is no SMTP
configuration any more; the old `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_HOST` and `MAIL_PORT` variables are unused.

### Set up Resend

1. Create an account at resend.com.
2. **Domains → Add domain**: add the domain you send from (e.g. `mail.your-domain.com`) and create the DNS records
   it shows (SPF / DKIM, optionally DMARC) at your DNS provider. Wait until the domain shows **Verified**.
   Until then only Resend's test sender `onboarding@resend.dev` works, and it only delivers to your own account's
   address.
3. **API Keys → Create API key**: permission **Sending access**, restricted to that domain. Copy the key (it starts
   with `re_`); it is shown only once.
4. Set `MAIL_FROM` to an address on the verified domain, optionally with a display name:
   `Virtual Kitchen <no-reply@mail.your-domain.com>`.

### Local development

Add `RESEND_API_KEY=` and `MAIL_FROM=` with your values to `backend/.env` (see `env.template`). Never commit the key.

### Google Cloud Run (Secret Manager)

Keep the key in Secret Manager and expose it to the service as an environment variable; `MAIL_FROM` is not secret.
Replace `PROJECT_ID`, `REGION`, `SERVICE` and the service account with your own values.

```sh
# 1. Store the key (paste it on stdin so it never lands in shell history)
gcloud secrets create resend-api-key --replication-policy=automatic --project=PROJECT_ID
gcloud secrets versions add resend-api-key --data-file=- --project=PROJECT_ID

# 2. Let the service's runtime service account read it
gcloud secrets add-iam-policy-binding resend-api-key --project=PROJECT_ID \
  --member=serviceAccount:RUNTIME_SA@PROJECT_ID.iam.gserviceaccount.com \
  --role=roles/secretmanager.secretAccessor

# 3. Wire it into the service and drop the old SMTP variables (the MAIL_* ones that exist)
gcloud run services update SERVICE --region=REGION --project=PROJECT_ID \
  --set-secrets=RESEND_API_KEY=resend-api-key:latest \
  --update-env-vars="MAIL_FROM=Virtual Kitchen <no-reply@mail.your-domain.com>" \
  --remove-env-vars=MAIL_USERNAME,MAIL_HOST,MAIL_PORT
```

If `MAIL_PASSWORD` was mounted from a secret, remove it with `--remove-secrets=MAIL_PASSWORD` instead. To rotate
the key, add a new secret version and deploy a new revision (`:latest` is resolved when a revision starts).

### Test delivery

1. Start the backend and use **Forgot password** (or sign up) with an address you can read.
2. The backend logs `event=email_sent provider=resend purpose=... recipientDomain=... messageId=...`.
3. In the Resend dashboard, **Emails** lists the message and its delivery status.

On failure the client gets `502` "Unable to send verification email. Please try again later." and the backend logs
`event=email_send_failed provider=resend reason=<NOT_CONFIGURED|REJECTED|PROVIDER_ERROR|NETWORK> status=...
providerError=...`. `REJECTED` with status 401/403 usually means a wrong key or an unverified sender domain;
`NOT_CONFIGURED` means `RESEND_API_KEY` or `MAIL_FROM` is empty. API keys, codes, recipient addresses and email
bodies are never logged. The admin panel's **Keys** section can replace the key at runtime (stored encrypted).

## Rate limits

Token buckets per client, in memory (`app.ratelimit.*` in `application.properties`):

| Tier | Default | Applies to |
|---|---|---|
| Auth | 20/min per address (`RATE_LIMIT_AUTH_PER_MINUTE`) | `POST /api/v1/auth/**` (sign-in, sign-up, OTP, password reset). Users behind one office network or proxy share an address; behind a reverse proxy set `RATE_LIMIT_TRUST_FORWARDED=true`. |
| AI start | 10/min per user | POSTs that start paid AI work (generation, visualization, storyboard, step fix, narration batch, Cook mode translation, AI workflows, chat) |
| Billing | 10/min per user (`app.ratelimit.billing-per-minute`) | `POST /api/v1/billing/orders` and `.../verify` (opening and verifying credit purchases) |
| Public | 60/min per address | Signed-out shared-recipe reads: `GET /api/v1/public/**` and the link-preview pages `GET /s/**` |
| General | 300/min per user | Everything else, including job polling |

Over the limit, the API answers 429 with `Retry-After` and error code `RATE_LIMITED`. The counters live in one JVM,
so with several backend instances each limits on its own.

## AI job capacity

Background AI work runs on in-memory thread pools. The sizes below suit about 10–50 concurrent users. Tune them to
your AI providers' rate limits: more threads means more simultaneous provider calls.

| Variable | Default | Meaning |
|---|---|---|
| `VISUALIZATION_THREADS` | 8 | Images drawn at once |
| `VISUALIZATION_ORCHESTRATOR_THREADS` | 6 | Whole visualization / storyboard jobs running at once |
| `GENERATION_ORCHESTRATOR_THREADS` | 4 | Recipe generation jobs running at once |
| `AI_TEXT_THREADS` | 16 | Text AI calls at once |
| `STEP_FIX_THREADS` | 2 | Step-image fixes at once (their own pool, so they never wait behind whole-recipe jobs) |
| `NARRATION_THREADS` | 12 | Narration audio generated at once |
| `AI_JOBS_MAX_ACTIVE_PER_USER` | 10 | AI jobs one user may have queued or running |
| `AI_JOBS_MAX_QUEUED` | 60 | AI jobs waiting system-wide; beyond it new jobs get 429 `AI_BUSY` |

These live in `config/jobs.properties`. A job still queued after `app.jobs.queued-stale-after-ms` (3 hours), or a running job not updated for
`app.jobs.stale-after-ms` (15 min), is marked failed. A failed job never starts or writes again, so no AI work is
paid for twice.

## Cook mode in Telugu and Hindi

Each language has one voice model of its own and never uses another one. Telugu needs `GEMINI_API_KEY`, Hindi `DEEPINFRA_API_KEY`.
The prices are the `ai.narration.languages.*` lines in `config/ai-providers.properties`.

| Variable | Default | Meaning |
|---|---|---|
| `COOK_TELUGU_VOICE_MODEL` | `gemini-flash-lite-tts-telugu` | Telugu's voice, a key of `config/ai-models.yml`. Without a model, or with a switched-off one, only the words are offered |
| `COOK_HINDI_VOICE_MODEL` | `deepinfra-chatterbox-hindi` | The same for Hindi |

## Starter recipes

Admin → Starter recipes makes many public recipes in one run (`docs/design/STARTER_RECIPES_PLAN.md`). A run only starts
when others can hear the voice it makes: set `NARRATION_STORAGE=supabase`, unless the server has a public address.

| Variable | Default | Meaning |
|---|---|---|
| `STARTER_RECIPES_ENABLED` | true | Off: no run can be started, and none is moved on |
| `STARTER_RECIPES_AT_ONCE` | 100 | Recipes of a run in progress at once. Lower it when users should not wait behind a run |
| `STARTER_RECIPES_MAX_PER_RUN` | 100 | Recipes one run may make |
| `STARTER_RECIPES_WRITING_THREADS` | 4 | Recipe texts written at once. Each also holds one of the `AI_TEXT_THREADS` |

The jobs of a run are not limited by `AI_JOBS_MAX_ACTIVE_PER_USER` and `AI_JOBS_MAX_QUEUED`, and don't count towards them.

## Database connections

MongoDB client settings (`app.mongo.*`, see `MongoClientTuningConfig`): a 60 s socket timeout so a stuck connection
can't hold a request forever, a 10 s wait for a free connection, 5 warm connections, and at most 100. These override
the same options in `MONGODB_URI`.

## Request limits

- **Request body:** at most 5 MB (`app.http.max-body-bytes`). A larger body gets 413 and code `PAYLOAD_TOO_LARGE`.
- **Text and list fields:** limited by `@Size` on the request DTOs. The limits are in
  `common/web/InputLimits.java`, and the frontend mirrors them in `frontEnd/src/shared/inputLimits.ts`.

## Error responses

Every failed request returns:

```json
{"timestamp": "...", "status": 429, "error": "Too Many Requests", "message": "<safe to show users>",
 "code": "RATE_LIMITED", "requestId": "<quote to support>"}
```

The values of `code` are listed in `common/web/ErrorCode.java`. Stack traces, exception messages and AI providers'
own error text are logged and never sent to clients.
