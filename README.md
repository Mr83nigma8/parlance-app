# Parlance

**Confidence. Amplified.**

Parlance (working name Wingman X) is an Android dating and communication companion. It helps people write better messages and remember what matters about each connection without mixing people up. It also helps them choose and take better photos, plan dates and stay safe, working alongside the dating and messaging apps they already use. It is not a dating app.

> **Name status:** Parlance is the chosen name, pending a trademark attorney's clearance. Brand strings will live in one config file, so a rename stays cheap.

## Status

| Area | Status |
| --- | --- |
| Pre-implementation review | Done: [review doc](https://claude.ai/artifact/Q7MgVYJ5GwBA8Hehr2coQC) |
| Owner approval to start building | Given 2026-11-29 |
| Launch plan | Two waves; wave 1 targeted for weeks 23 to 24 (see docs/DECISIONS.md) |
| Google Cloud and Firebase project | Created: `parlance-app`, used for development |
| Android app | In progress: project skeleton, built in CI |
| Backend and AI gateway | Not started |
| X Command admin | Not started |

The requirement-by-requirement checklist is in [docs/REQUIREMENTS.md](docs/REQUIREMENTS.md). Every product decision is logged in [docs/DECISIONS.md](docs/DECISIONS.md). Steps only the owner can take are in [docs/OWNER_SETUP.md](docs/OWNER_SETUP.md).

## Architecture at a glance

- **Android app** in Kotlin and Jetpack Compose, with native services for the keyboard (input method), the assistant session and the floating overlay.
- **Private data stays on the phone.** Connections, writing-style profiles and notes are stored encrypted, with keys held in the Android Keystore. Other people's messages are analyzed in the moment and never stored word for word.
- **Backend** on Firebase (sign-in, App Check, Firestore, Storage, push, Remote Config) plus Cloud Run services in TypeScript, including the AI gateway.
- **AI** through Gemini on the paid tier, behind our own gateway. The gateway enforces plan limits, safety filters and name masking, and keeps no message text in logs.
- **Billing** through Google Play Billing and RevenueCat. Rewarded ads run through AdMob on one dedicated screen only.
- **X Command** admin as a React and TypeScript web app on Firebase Hosting.

## Planned layout

```
android/    Android app: build-logic conventions, :app, :core (common, designsystem) and one module per feature
backend/    AI gateway for Cloud Run (TypeScript, Node.js 26, Fastify); built and tested in CI, not deployed yet
command/    X Command admin web app (React, TypeScript)
infra/      Google Cloud setup scripts
docs/       Decisions, requirements checklist, privacy and security notes
```

## Builds

GitHub Actions will build every push in the cloud, so nothing has to compile on a Chromebook. Test builds will go to Google Play's internal testing track and install from the Play Store. Every push runs a secret scan, and changes to the Android app also build, test and lint both versions. The newest test build of `main` is always at the [test-latest release](https://github.com/Mr83nigma8/parlance-app/releases/tag/test-latest), as two APKs you can install directly.

## Secrets

Nothing secret is ever committed. GitHub Actions signs in to Google Cloud through Workload Identity Federation, so no service-account keys exist. Server API keys live in Google Secret Manager. The Play upload key lives in GitHub's encrypted secrets, with an offline backup the owner keeps.

Google Cloud setup: see [infra/README.md](infra/README.md).
