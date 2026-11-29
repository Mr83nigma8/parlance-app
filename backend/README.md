# Parlance AI gateway

A small TypeScript service (Node.js 26, Fastify) that sits between the app and the AI models. It isn't deployed yet.

## What it does

- `GET /healthz` reports that the service is up.
- `POST /v1/replies` takes the chat so far, the user's goal and tone, and returns reply suggestions. It requires a Firebase sign-in token (`Authorization: Bearer …`) and a Firebase App Check token (`X-Firebase-AppCheck`).

Before anything reaches a model, names, handles, email addresses, phone numbers and links are swapped for placeholders such as `[[PERSON_1]]`, and they're put back in the answer. The chat goes to the model as quoted data inside a tag with a random per-request value, so text in a message can't act as instructions. Logs record only the method, route, status and timing, never message text, names or tokens. Requests over 64 KB are refused.

## Not connected yet

| Part | What it needs |
| --- | --- |
| Firebase token checks (`src/auth/firebase.ts`) | The service deployed in the `parlance-app` project |
| Gemini on Vertex AI (`src/models/gemini.ts`) | Vertex AI enabled in the project, and the model chosen after the bake-off |
| Request limits (`src/quota/quota.ts`) | A shared store: the in-memory version counts per server instance only |
| Plan limits (20 free and 500 Elite requests a day) | Placeholders until the owner sets the real limits |

The tests use stand-ins for all of these and never call a live model.

## Builds

The workspace can't download npm packages, so CI does everything (`.github/workflows/backend.yml`). On a pull request it first creates or refreshes `package-lock.json` and commits it to the branch, then installs from that lockfile and runs the typecheck, lint, tests, build and a Docker build. Builds of `main` install strictly from the committed lockfile.
