# Working rules for this repository

Parlance (working name Wingman X) is the owner's **personal** Android app. It is never published on Google Play, so business, store and legal requirements don't apply (docs/DECISIONS.md, 2026-12-17). It is built from the master specification in docs/spec/, minus those parts, and the pre-implementation review linked in README.md.

- Claude builds everything (owner decision, 2026-12-17). Outside agents such as Codex and Jules are not used. Work is tracked through GitHub Issues: one issue per task, labeled `agent: claude`. Stay inside the files the issue names, and write `Closes #N` in the pull request.
- Work runs on its own (owner request, 2026-12-18). Claude reviews each pull request and merges it once CI passes, restarts work that a usage limit paused through scheduled check-ins in this session, and messages the owner when something is ready to try or needs him.
- The owner's phone is a Samsung Galaxy Z Fold8. Every screen must work on both the cover screen and the inner screen, and switch layouts when the phone is folded or unfolded without losing what's on screen (issue #28).
- Before starting work, read `docs/REQUIREMENTS.md`, `docs/DECISIONS.md` and `docs/OWNER_SETUP.md`. Update them in the same commit as the change they describe.
- Mark a requirement Verified only after it has actually been tested. Never present mocks, stubs, sample data or untested integrations as finished work: label them in code and in the checklist.
- Never commit secrets, and never ask the owner to paste one into chat. Use Workload Identity Federation for CI, Secret Manager for server keys and GitHub encrypted secrets for any signing key other than the checked-in test key.
- The owner delegated product and design choices to Claude on 2026-12-18 ("I trust you to make this the best ever"). Make them, log them in `docs/DECISIONS.md` as Owner-delegated, and mention them in the next update. Still ask him first about anything that costs him money beyond his current plans, weakens privacy or security, deletes his data, or needs his accounts, phone or hands. Technical choices are logged as Technical.
- Pin GitHub Actions to full commit SHAs with a version comment. Dependabot keeps them current.
- Use the latest stable version of every tool, library, SDK and action (owner decision), and check for newer ones at the start of each milestone. No alpha, beta or release-candidate versions unless the owner asks. Dependabot doesn't track the Java and Gradle versions in CI, gitleaks, the build tools or some AndroidX libraries, so check those by hand.
- The owner works from an Android phone and a Chromebook. Give plain-language, step-by-step instructions, and run builds in CI rather than on a local machine.
