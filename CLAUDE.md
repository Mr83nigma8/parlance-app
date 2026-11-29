# Working rules for this repository

Parlance (working name Wingman X) is built from the owner's master specification and the pre-implementation review linked in README.md. Full implementation starts only after the owner sends the build approval.

- Before starting work, read `docs/REQUIREMENTS.md`, `docs/DECISIONS.md` and `docs/OWNER_SETUP.md`. Update them in the same commit as the change they describe.
- Mark a requirement Verified only after it has actually been tested. Never present mocks, stubs, sample data or untested integrations as finished work: label them in code and in the checklist.
- Never commit secrets, and never ask the owner to paste one into chat. Use Workload Identity Federation for CI, Secret Manager for server keys and GitHub encrypted secrets for the Play upload key.
- Product, pricing, legal and brand choices belong to the owner: ask, then log the answer in `docs/DECISIONS.md` as Owner. Technical choices may be made and logged as Technical.
- Pin GitHub Actions to full commit SHAs with a version comment. Dependabot keeps them current.
- Use the latest stable version of every tool, library, SDK and action (owner decision), and check for newer ones at the start of each milestone. No alpha, beta or release-candidate versions unless the owner asks. Dependabot doesn't track the Java and Gradle versions in CI, gitleaks, the build tools or some AndroidX libraries, so check those by hand.
- The owner works from an Android phone and a Chromebook. Give plain-language, step-by-step instructions, and run builds in CI rather than on a local machine.
