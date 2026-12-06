# Requirements checklist

One row per section of the master specification. Status values: **Not started**, **In progress**, **Verified**, **Awaiting credentials**, **Awaiting physical-device verification**, **Blocked by platform**, **Alternative awaiting approval**. A feature is marked Verified only after it has been tested; nothing simulated counts. Wave 1 is the first Play release; wave 2 features follow as updates (see the launch plan in DECISIONS.md).

| § | Requirement | Plan or approved alternative | Status | Wave |
| --- | --- | --- | --- | --- |
| 1 | Complete, commercial Android app and business | This repository; see the review doc | In progress | Both |
| 2 | Review, approvals, no hidden gaps | Review delivered 2026-11-28; build approval given 2026-11-29 | In progress | Both |
| 3 | Technical freedom, Chromebook-friendly | Kotlin/Compose, Firebase plus Cloud Run; every build runs in CI. Concept-test cloud setup (setup script, Firebase setup workflow, gateway deploy, App Distribution delivery): written and tested against stand-ins only, **Awaiting credentials** (the owner turns on billing and runs `infra/setup-github-ci.sh`) | In progress | Both |
| 4 | Branding and visual identity | Parlance pending clearance; palette and logo after clearance | Not started | 1 |
| 5 | Sign-in, onboarding, 18+ eligibility | Google and email sign-in, deletion and export, birth-date gate plus Play Age Signals, permission ladder | Not started | 1 |
| 6 | X Assist floating assistant | `playSafe` and `full` build flavors; What Now?, paste, screenshot and share fallbacks | Not started | 1 |
| 7 | X Keyboard | Full input method on the AOSP engine, visit mode by default, sensitive-field guards, per-app controls, no ads | Not started | 1 |
| 8 | Conversation intelligence | Goal-aware coaching with optional explanations; interpretations shown as possibilities | Not started | 1 |
| 9 | X Voice | Imports of user-exported files, user's own writing only, style profiles, pause/reset/delete | Not started | 1 |
| 10 | X Vault and wrong-person protection | Encrypted local Connections, provenance labels, two-sided firewall, confirmed merge and split | Not started | 1 |
| 11 | Dashboard and reminders | Timelines, reminders, quiet hours, discreet notifications, no automatic messages | Not started | 1 |
| 12 | X Dates | Venues from Google Maps grounding with attribution; no automatic bookings | Not started | 1 |
| 13 | X Shield | Scam and pressure checks; server-side check-in timers; time-limited location sharing; essentials free | Not started | 1 |
| 14 | Photo library | System photo picker including Google Photos; categories; original and enhanced versions | Not started | 2 |
| 15 | X Discover | On-device batch analysis and deduplication; no attractiveness scores | Not started | 2 |
| 16 | X Studio | Non-destructive on-device edits; AI cleanup on background areas only | Not started | 2 |
| 17 | X Pose | CameraX with on-device landmarks; consented auto-capture; nothing retained | Not started | 2 |
| 18 | X Lab community | Voluntary photos, suitability ratings, give-to-get voting, moderation, report and block | Not started | 2 |
| 19 | X Makeover | Combined report and lineup; standalone purchase | Not started | 2 |
| 20 | X Insights | Versions and results labelled actual, user-reported or estimated | Not started | 1 (message results; photo results in 2) |
| 21 | Monetization | Free, Elite and one-time items through Play Billing and RevenueCat | Not started | 1 (one-time items arrive with their features) |
| 22 | Rewarded ads | AdMob rewarded video on one screen; server-verified; Elite ad-free | Not started | 1 |
| 23 | X Points | Server-authoritative ledger; self-improvement rewards; earned points never lost | Not started | 2 |
| 24 | Referrals | Codes and links through Play Install Referrer; fraud checks; no contact uploads | Not started | 2 |
| 25 | X Command | Analytics, finance, flags, moderation, support; MFA, roles, audit log | Not started | 1 essentials, 2 full dashboards |
| 26 | Cost protection and financial model | Routing, caps, on-device AI, caching, alerts; five-size model drafted in the review. Concept test: the gateway is capped at 3 Cloud Run instances, old images are cleaned up, and the owner sets a $10 budget alert | In progress | 1 |
| 27 | Privacy and security | Encryption, minimization, prompt-injection defense, deletion and export, policy drafts for legal review. Done and tested in the AI gateway: masking, content-free logs, delimited prompts, request size limit. CI signs in without keys and each service account has only the access it needs. **App Check is monitor-only for the concept test build** (labelled in code); production must enforce it | In progress | 1 |
| 28 | Google Play compliance | Target API 37 (set in the build); foreground-service, accessibility and Data safety declarations; UGC and AI-report rules | In progress | 1 |
| 29 | Quality assurance | Unit, UI and end-to-end tests; wrong-person and prompt-injection suites; device matrix. Today: Android unit tests and Robolectric screen tests run in CI for every module; the cloud setup scripts are tested against a fake `gcloud` and fake Google APIs | In progress | Both |
| 30 | Deliverables | Source, backend, admin, CI, docs, listing assets, signed-release instructions | In progress | 1 |
| 31 | Launch and marketing | Listing, positioning, launch budget (decision due around week 26) | Not started | 1 |
| 32 | Definition of completion | This checklist, kept current | In progress | Both |
| 33 | First response | Review delivered 2026-11-28 | Verified | Done |
