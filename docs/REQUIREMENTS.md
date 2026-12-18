# Requirements checklist

One row per section of the master specification. Status values: **Not started**, **In progress**, **Verified**, **Awaiting credentials**, **Awaiting physical-device verification**, **Blocked by platform**, **Alternative awaiting approval**. A feature is marked Verified only after it has been tested; nothing simulated counts. Parlance is the owner's personal app and is never published on Google Play (DECISIONS.md, 2026-12-17). The Wave column is build order: 1 first. "Not needed" rows were business or store requirements. The row marked "Device" is the owner's own requirement for his phone, not a section of the specification.

| § | Requirement | Plan or approved alternative | Status | Wave |
| --- | --- | --- | --- | --- |
| 1 | Complete, commercial Android app and business | This repository; see the review doc | In progress | Both |
| 2 | Review, approvals, no hidden gaps | Review delivered 2026-11-28; build approval given 2026-11-29 | In progress | Both |
| 3 | Technical freedom, Chromebook-friendly | Kotlin/Compose; the app calls Gemini directly (no server for now); every build runs in CI | In progress | Both |
| Device | Works on the owner's Galaxy Z Fold8 cover and inner screens | One column on the 5.5-inch cover screen, two panes on the 7.6-inch inner screen; the layout switches on fold and unfold without losing what's on screen; Robolectric tests at both sizes and orientations, then a check on the phone (issue #28) | Not started | 1 |
| 4 | Branding and visual identity | Name, palette and icon for the owner's own phone; no trademark clearance needed | Not started | 2 |
| 5 | Sign-in and onboarding | No sign-in needed for the AI (the app uses the owner's own Gemini key); Google sign-in only if backup needs it later; short first-run setup and permission explanations; no 18+ gate | Not started | 1 |
| 6 | X Assist floating assistant | One version with every feature (issue #39); What Now?, paste, screenshot and share fallbacks. Done and tested in CI: the paste and share-to-Parlance fallbacks, which open the reply screen. Screen-reading prototype (`prototypes/assist-capture`, issue #24): accessibility reading when the bubble is tapped, a floating bubble kept on screen through folds and rotations, a one-frame screenshot backup with on-phone text recognition, and a share target. Its logic is unit-tested in CI (line ordering, sender guess, password-field filter, bubble clamp at cover and inner sizes) and its result panel is layout-tested at both sizes. Awaiting physical-device verification: everything that needs the phone (reading real apps, restricted settings, the bubble over other apps, screenshot capture, folding with the bubble showing). In the app itself, the floating assistant, What Now? and screenshots are not started | In progress (prototype: Awaiting physical-device verification) | 1 |
| 7 | X Keyboard | Full input method on the AOSP engine, visit mode by default, sensitive-field guards, per-app controls, no ads | Not started | 1 |
| 8 | Conversation intelligence | Goal-aware coaching with optional explanations; interpretations shown as possibilities. The reply screen (goal, tone, up to 5 suggestions, optional "why", copy) is built and tested in CI against a test fake. Live suggestions need the direct Gemini connection (issue #26) and the owner's key | Awaiting credentials | 1 |
| 9 | X Voice | Imports of user-exported files, user's own writing only, style profiles, pause/reset/delete | Not started | 1 |
| 10 | X Vault and wrong-person protection | Encrypted local Connections, provenance labels, two-sided firewall, confirmed merge and split | Not started | 1 |
| 11 | Dashboard and reminders | Timelines, reminders, quiet hours, discreet notifications, no automatic messages | Not started | 1 |
| 12 | X Dates | Venues from Google Maps grounding with attribution; no automatic bookings | Not started | 1 |
| 13 | X Shield | Scam and pressure checks; server-side check-in timers; time-limited location sharing; essentials free | Not started | 1 |
| 14 | Photo library | Every photo stored on the phone (full photo access), plus Google Photos albums picked in Google's picker; categories; original and enhanced versions | Not started | 2 |
| 15 | X Discover | A first pass on the phone (blur, lighting, duplicates) over the whole phone library; the owner approves a shortlist before Gemini rates it (X Lab); ratings judge the photo, not looks | Not started | 2 |
| 16 | X Studio | Non-destructive on-device edits; AI cleanup on background areas only | Not started | 2 |
| 17 | X Pose | CameraX with on-device landmarks; consented auto-capture; nothing retained | Not started | 2 |
| 18 | X Lab | AI photo ratings: Gemini rates the owner's own photos and suggests the best lineup (owner decision, 2026-12-17) | Not started | 2 |
| 19 | X Makeover | Combined report and lineup; standalone purchase | Not started | 2 |
| 20 | X Insights | Versions and results labelled actual, user-reported or estimated | Not started | 1 (message results; photo results in 2) |
| 21 | Monetization | Not needed: personal app, no subscriptions or purchases | Not needed (personal app) | — |
| 22 | Rewarded ads | Not needed: personal app, no ads | Not needed (personal app) | — |
| 23 | X Points | Not needed: personal app | Not needed (personal app) | — |
| 24 | Referrals | Not needed: personal app | Not needed (personal app) | — |
| 25 | X Command | Not needed as a business dashboard; a small diagnostics and settings screen in the app covers one user | Not needed (personal app) | — |
| 26 | Cost protection and financial model | Paid by the monthly Google Cloud credit in the owner's Google AI Pro plan; a daily request cap on the phone; spending visible at aistudio.google.com/billing (issue #26) | In progress | 1 |
| 27 | Privacy and security | Encryption, minimization, prompt-injection defense, deletion and export, policy drafts for legal review. Done and tested in the AI gateway: masking, content-free logs, delimited prompts, request size limit; moving into the app, because the personal build calls Gemini directly (issue #26). Done and tested in the app: the reply screen keeps conversations in memory only and never logs them | In progress | 1 |
| 28 | Google Play compliance | Not needed: never published on Play. Android platform rules still apply (target API 37, foreground-service types, restricted settings for sideloaded accessibility) | Not needed (personal app) | — |
| 29 | Quality assurance | Unit, UI and end-to-end tests; wrong-person and prompt-injection suites; device matrix. Today: Android unit tests and Robolectric screen tests run in CI for every module | In progress | Both |
| 30 | Deliverables | Source, backend, CI, docs, and signed builds installable from the fixed download link | In progress | 1 |
| 31 | Launch and marketing | Not needed: personal app | Not needed (personal app) | — |
| 32 | Definition of completion | This checklist, kept current | In progress | Both |
| 33 | First response | Review delivered 2026-11-28 | Verified | Done |
