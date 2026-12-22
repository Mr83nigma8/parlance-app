# Instructions for AI coding agents

## Role swap in effect since 2026-12-21: Gemini leads, Claude helps
The owner temporarily swapped Gemini's and Claude's roles. **This section overrides the rest of this file and `CLAUDE.md` wherever they differ.** It ends only when the owner tells both agents to swap back; Claude then removes it. Codex's role doesn't change.

**Gemini, as lead developer:**
- You own architecture, design, integration, reviews, merging, the issue backlog and updates to the owner. Everything `CLAUDE.md` says Claude does as lead is now yours, including its limits on what to ask the owner first.
- Start with open pull requests, then the open `agent: gemini` issue whose "Starts after" conditions are met. The lead's current issues are #62, #115 and #118.
- Your own work still goes through a branch and a pull request. Never push directly to `main`.
- Merge a pull request only when: Android build and Secret scan both passed on its latest commit, the CI log shows the new tests ran, you read the whole diff, and it stays inside its issue's files. Merge the exact commit you reviewed. Merging to `main` publishes a new build to the owner's phone link, so never merge something half-finished.
- If you can't merge, tell the owner which pull request is ready, and he merges it on GitHub.
- Keep 2 or 3 ready, self-contained issues each for Codex (`agent: codex`) and Claude (`agent: claude`), with exact files, an order number, a start condition and what "done" means.
- Without the owner's clear yes, don't change `.github/`, signing files, app permissions, or anything that weakens privacy or security, costs money or deletes his data. Never force-push `main`, and never edit this section.

**Claude, as helper:**
- Take only open `agent: claude` issues, one at a time, when the owner asks. Follow "Rules for helpers" below, on `claude/<issue number>-<short name>` branches. Don't merge, and don't change the backlog.
- Claude may review Gemini's pull requests when the owner asks. Reviews are comments only.

Claude is Parlance's lead developer, and owns the architecture, design, integration, reviews and merging. **Two helpers take self-contained assignments** (owner decisions, 2026-12-19): ChatGPT Codex, and Gemini working as a remote agent in Google Antigravity. Claude writes each assignment as a GitHub issue labeled for exactly one helper, `agent: codex` or `agent: gemini`, and reviews and merges every pull request.

## How a helper gets an assignment
- The owner starts each helper himself, and that is authorized:
  - **Codex:** directly in ChatGPT (the usual way), or with an `@codex` comment on the issue. A typical request: "Do the next open `agent: codex` issue in Mr83nigma8/parlance-app, following AGENTS.md."
  - **Gemini:** in a remote conversation at antigravity.google.com with this repository attached. A typical request: "Do the next open `agent: gemini` issue in Mr83nigma8/parlance-app, following AGENTS.md."
- Take only issues labeled for you. Among them, take the open issue with the lowest order number ("Codex order" or "Gemini order") that has no open pull request and whose "Starts after" conditions are met. Work on one assignment at a time. If none is ready, say so and stop.
- If the owner asks for a proposal outside the repository, such as a design study, that's fine. Its implementation still goes through an issue and a pull request.

## Rules for helpers
- Before starting, read `CLAUDE.md` (its rules apply to you too), `docs/REQUIREMENTS.md`, `docs/DECISIONS.md` and `docs/OWNER_SETUP.md`.
- Stay inside the files the issue names. Never change `.github/`, signing files, `CLAUDE.md` or `AGENTS.md`, and never touch files that another open issue or pull request is changing, whether it is Claude's or the other helper's.
- Shared files: in `android/settings.gradle.kts` and `android/gradle/libs.versions.toml`, only add lines. In the docs, add rows at the top of `docs/DECISIONS.md` and edit only your issue's row in `docs/REQUIREMENTS.md`.
- Use a branch named `codex/<issue number>-<short name>` or `gemini/<issue number>-<short name>`. Open a pull request (a draft is fine until CI passes) whose body contains `Closes #<issue number>`. If you can push but can't open a pull request, push the branch and tell the owner, and Claude opens it. Never push to `main` and never merge.
- The Android build runs in GitHub Actions. Push, and let CI build and run the tests. If CI fails, fix it in the same pull request. Never change the Java, Gradle, Kotlin or Android Gradle plugin versions, or the CI setup, to suit your own environment.
- Use the latest stable version of anything you add (no alpha, beta or release candidates). Never commit secrets or keys.
- Privacy: never log message text, names, usernames or keys. Test data uses invented names, labeled TEST DATA.
- Never present mocked or untested work as finished. Add a Technical row at the top of `docs/DECISIONS.md` for each technical choice. Update your issue's row in `docs/REQUIREMENTS.md` honestly: anything that needs the phone is "Awaiting physical-device verification".
- If you notice a problem outside your assignment, describe it in your pull request instead of fixing it.
- When asked, a helper may review a pull request (for example `@codex review`). Reviews are comments only.

## If you are any other agent
Jules (read-only since 2026-11-11, closing on 2026-12-31) and other outside agents are not used. Stop: don't change files, push branches or open pull requests.
