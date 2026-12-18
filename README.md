# Parlance

**Confidence. Amplified.**

Parlance (working name Wingman X) is the owner's personal Android companion for dating and messaging. It helps write better messages and remember what matters about each person without mixing people up. It also helps choose and take better photos, plan dates and stay safe, working alongside the dating and messaging apps already on the phone. It is not a dating app, and it is never published on Google Play.

> **Personal app:** Parlance is built only for the owner's own phone (docs/DECISIONS.md, 2026-12-17). There are no subscriptions, ads or store listing, and no business or legal steps.

## Status

| Area | Status |
| --- | --- |
| Pre-implementation review | Done: [review doc](https://claude.ai/artifact/Q7MgVYJ5GwBA8Hehr2coQC) |
| Owner approval to start building | Given 2026-11-29 |
| Plan | Personal app, built feature by feature, starting with the core reply loop |
| Google Cloud project | `parlance-app`: billing set up and the Google AI Pro credit claimed (2026-12-17); it holds the Gemini key. Firebase features aren't used |
| Android app | In progress: welcome and reply screens, built and tested in CI |
| Backend and AI gateway | Built and tested in CI, but not used: the app calls Gemini directly. Kept for later server features |
| Target phone | Samsung Galaxy Z Fold8: every screen adapts to the cover and inner screens |
| Who builds it | Claude builds everything; each task is a GitHub issue |

The requirement-by-requirement checklist is in [docs/REQUIREMENTS.md](docs/REQUIREMENTS.md). Every product decision is logged in [docs/DECISIONS.md](docs/DECISIONS.md). Steps only the owner can take are in [docs/OWNER_SETUP.md](docs/OWNER_SETUP.md).

## Architecture at a glance

- **Android app** in Kotlin and Jetpack Compose, with native services for the keyboard (input method), the assistant session and the floating overlay. Layouts adapt to the window size, so each screen fits the Fold8's cover screen and its inner screen.
- **Private data stays on the phone.** Connections, writing-style profiles and notes are stored encrypted, with keys held in the Android Keystore. Other people's messages are analyzed in the moment and never stored word for word.
- **AI** is Gemini on the paid tier, called straight from the app with the owner's own key (stored encrypted on the phone) and paid for by the monthly Google Cloud credit in his Google AI Pro plan. Names are masked before anything is sent, a daily cap limits spending, and no message text is logged.
- **No server for now.** A Cloud Run gateway in TypeScript exists in `backend/` but isn't deployed; it's kept for later server features such as X Shield's check-in timers.
- **Installs** come from the fixed download link (the `parlance-latest` release): a release build that isn't debuggable, signed with the same checked-in key every time so each build installs over the last.

## Planned layout

```
android/    Android app: build-logic conventions, :app, :core (common, designsystem, gateway) and one module per feature (welcome, reply)
backend/    AI gateway for Cloud Run (TypeScript, Node.js 26, Fastify); built and tested in CI, not used by the personal build
infra/      Google Cloud setup scripts
docs/       Decisions, requirements checklist, privacy and security notes
```

## Builds

GitHub Actions builds every push in the cloud, so nothing has to compile on a Chromebook. Every push runs a secret scan, and changes to the Android app also build, test and lint it. Parlance is one app with every feature (issue #39). Each Android build also makes the release APK and checks that it isn't debuggable, has the right package and name, and is signed with the checked-in key (issue #41). The newest build of `main` is always at the [parlance-latest release](https://github.com/Mr83nigma8/parlance-app/releases/tag/parlance-latest), as one APK, `Parlance.apk`, that you can install directly. Debug builds are only for tests in CI.

## Secrets

Nothing secret is ever committed. GitHub Actions signs in to Google Cloud through Workload Identity Federation, so no service-account keys exist. Server API keys live in Google Secret Manager. The only key file in the repository is the checked-in test signing key. By the owner's choice it signs every build, the owner's app included, so each build installs over the last; anyone who can read the repository could sign an update too (docs/DECISIONS.md, 2026-12-18).

Google Cloud setup: see [infra/README.md](infra/README.md).
