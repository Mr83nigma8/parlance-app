# Parlance AI gateway

A small TypeScript service (Node.js 26, Fastify) that sits between the app and the AI models. It isn't deployed yet: builds of `main` deploy it to Cloud Run once Google Cloud is set up (see [Deployment](#deployment)).

## What it does

- `GET /healthz` reports that the service is up.
- `POST /v1/replies` takes the chat so far, the user's goal and tone, and returns reply suggestions. It requires a Firebase sign-in token (`Authorization: Bearer …`) and a Firebase App Check token (`X-Firebase-AppCheck`), unless App Check is monitor-only (below).

Before anything reaches a model, names, handles, email addresses, phone numbers and links are swapped for placeholders such as `[[PERSON_1]]`, and they're put back in the answer. The chat goes to the model as quoted data inside a tag with a random per-request value, so text in a message can't act as instructions. Logs record only the method, route, status and timing, never message text, names or tokens. Requests over 64 KB are refused.

## Settings

| Environment variable | Meaning |
| --- | --- |
| `GOOGLE_CLOUD_PROJECT` | The Google Cloud project for Firebase and Vertex AI. Required; Cloud Run doesn't set it, so the deploy job does. |
| `GEMINI_MODEL` | The Gemini model. Required. |
| `GEMINI_LOCATION` | The Vertex AI location. Defaults to `global`; the deploy job uses `us-central1`. |
| `APP_CHECK_MODE` | `enforce` (the default) refuses requests without a valid App Check token. `monitor` allows them and logs each one (`app_check_missing` or `app_check_invalid`); sign-in is still required. **`monitor` is for the concept test build only**, because test installs from App Distribution can't pass Play Integrity. Production must enforce App Check. |
| `FREE_DAILY_REPLY_REQUESTS`, `ELITE_DAILY_REPLY_REQUESTS` | Daily request limits per plan (placeholders: 20 and 500). |
| `PORT` | Set by Cloud Run. Defaults to 8080. |

## Deployment

The `deploy` job in `.github/workflows/backend.yml` runs on pushes to `main` after the checks pass, but only once the file `infra/gcp-ready` exists (it's added after the owner runs `infra/setup-github-ci.sh`). It builds the image, pushes it to `us-central1-docker.pkg.dev/parlance-app/parlance/gateway`, deploys the Cloud Run service `parlance-gateway` as the `gateway-runtime` service account, prints the service's address and checks that `/healthz` answers.

The concept test build runs with `gemini-3.8-flash` in `us-central1`, `APP_CHECK_MODE=monitor`, and at most 3 instances. The service is open to the internet; the gateway itself checks the Firebase sign-in token on every reply request.

## Not connected yet

| Part | What it needs |
| --- | --- |
| Firebase token checks (`src/auth/firebase.ts`) | The first deploy, after the owner runs the setup script |
| Gemini on Vertex AI (`src/models/gemini.ts`) | The first deploy; the long-term model is chosen after the bake-off |
| App Check | Enforcement before any production use: the concept test build only monitors it |
| Request limits (`src/quota/quota.ts`) | A shared store: the in-memory version counts per server instance only |
| Plan limits (20 free and 500 Elite requests a day) | Placeholders until the owner sets the real limits |

The tests use stand-ins for all of these and never call a live model.

## Builds

The workspace can't download npm packages, so CI does everything (`.github/workflows/backend.yml`). On a pull request it first creates or refreshes `package-lock.json` and commits it to the branch, then installs from that lockfile and runs the typecheck, lint, tests, build and a Docker build. Builds of `main` install strictly from the committed lockfile.
