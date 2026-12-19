# Instructions for AI coding agents

Claude is Parlance's lead developer, and owns the architecture, design, integration, reviews and merging. **ChatGPT Codex helps with self-contained assignments** (owner decisions, 2026-12-19). Claude writes each assignment as a GitHub issue labeled `agent: codex`, and reviews and merges every pull request.

## How Codex gets an assignment
- The owner starts Codex directly in ChatGPT, which is the usual way, or with an `@codex` comment on the issue. Both are authorized. A typical request: "Do the next open `agent: codex` issue in Mr83nigma8/parlance-app, following AGENTS.md."
- Take the open `agent: codex` issue with the lowest "Codex order" number that has no open pull request and whose "Starts after" conditions are met. Work on one assignment at a time.
- If the owner asks for a proposal outside the repository, such as a design study, that's fine. Its implementation still goes through an issue and a pull request.

## Rules for Codex
- Before starting, read `CLAUDE.md` (its rules apply to you too), `docs/REQUIREMENTS.md`, `docs/DECISIONS.md` and `docs/OWNER_SETUP.md`.
- Stay inside the files the issue names. Never change `.github/`, signing files, `CLAUDE.md` or `AGENTS.md`, and never touch files that an open `agent: claude` issue or pull request is changing.
- Shared files: in `android/settings.gradle.kts` and `android/gradle/libs.versions.toml`, only add lines. In the docs, add rows at the top of `docs/DECISIONS.md` and edit only your issue's row in `docs/REQUIREMENTS.md`.
- Use a branch named `codex/<issue number>-<short name>`. Open a pull request (a draft is fine until CI passes) whose body contains `Closes #<issue number>`. Never push to `main` and never merge.
- You can't build Android here. Push, and let GitHub Actions build and run the tests. If CI fails, fix it in the same pull request.
- Use the latest stable version of anything you add (no alpha, beta or release candidates). Never commit secrets or keys.
- Privacy: never log message text, names, usernames or keys. Test data uses invented names, labeled TEST DATA.
- Never present mocked or untested work as finished. Add a Technical row at the top of `docs/DECISIONS.md` for each technical choice. Update your issue's row in `docs/REQUIREMENTS.md` honestly: anything that needs the phone is "Awaiting physical-device verification".
- If you notice a problem outside your assignment, describe it in your pull request instead of fixing it.
- When asked, Codex may review a pull request (`@codex review`). Reviews are comments only.

## If you are any other agent
Jules and other outside agents are not used. Stop: don't change files, push branches or open pull requests.
