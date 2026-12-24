# Instructions for AI coding agents

Claude is Parlance's lead developer, and owns the architecture, design, integration, reviews and merging. **Two helpers take self-contained assignments** (owner decisions, 2026-12-19): ChatGPT Codex, and Gemini working as a remote agent in Google Antigravity. Claude writes each assignment as a GitHub issue labeled for exactly one helper, `agent: codex` or `agent: gemini`, and reviews and merges every pull request.

## How a helper gets an assignment
- The owner starts each helper himself, and that is authorized:
  - **Codex:** directly in ChatGPT (the usual way), or with an `@codex` comment on the issue. A typical request: "Do the next open `agent: codex` issue in Mr83nigma8/parlance-app, following AGENTS.md."
  - **Gemini:** in a remote conversation at antigravity.google.com with this repository attached. A typical request: "Do the next open `agent: gemini` issue in Mr83nigma8/parlance-app, following AGENTS.md."
- Take only issues labeled for you. Among them, take the open issue with the lowest order number ("Codex order" or "Gemini order") that has no open pull request and whose "Starts after" conditions are met. Work through your whole queue without stopping (owner decision, 2026-12-24): when a pull request is open, start the next issue on a new branch from `main` right away. Don't wait for CI, a review or a merge. Between issues, check your open pull requests and fix any that failed. Stop only when no open issue labeled for you is left without a pull request, and then say so.
- Several of your pull requests can be open together. They'll conflict in the docs and in `settings.gradle.kts`: leave that to Claude.
- If the owner asks for a proposal outside the repository, such as a design study, that's fine. Its implementation still goes through an issue and a pull request.

## Rules for helpers
- Before starting, read `CLAUDE.md` (its rules apply to you too), `docs/REQUIREMENTS.md`, `docs/DECISIONS.md` and `docs/OWNER_SETUP.md`.
- Stay inside the files the issue names. Never change `.github/`, signing files, `CLAUDE.md` or `AGENTS.md`, and never touch files that another open issue or pull request is changing, whether it is Claude's or the other helper's.
- Shared files: in `android/settings.gradle.kts` and `android/gradle/libs.versions.toml`, only add lines. In the docs, add rows at the top of `docs/DECISIONS.md` and edit only your issue's row in `docs/REQUIREMENTS.md`.
- Use a branch named `codex/<issue number>-<short name>` or `gemini/<issue number>-<short name>`. Open a pull request (a draft is fine until CI passes) whose body contains `Closes #<issue number>`. If you can push but can't open a pull request, push the branch and tell the owner, and Claude opens it. Never push to `main` and never merge.
- The Android build runs in GitHub Actions. Push, and let CI build and run the tests. If CI fails, fix it in the same pull request. Never change the Java, Gradle, Kotlin or Android Gradle plugin versions, or the CI setup, to suit your own environment.
- An issue may ask for a whole feature with its screen. Copy the pattern of `android/feature/recording`, and leave navigation and other modules alone: Claude adds the screen to the app.
- Builds are free while this repository is public, but they take 7 to 20 minutes. Everything you push can be read by anyone: no personal details, real chats or keys. Write the code and all its tests before the first push, fix every reported failure in one push, and don't push small fixups while a build runs.
- Use the latest stable version of anything you add (no alpha, beta or release candidates). Never commit secrets or keys.
- Privacy: never log message text, names, usernames or keys. Test data uses invented names, labeled TEST DATA.
- Never present mocked or untested work as finished. Add a Technical row at the top of `docs/DECISIONS.md` for each technical choice. Update your issue's row in `docs/REQUIREMENTS.md` honestly: anything that needs the phone is "Awaiting physical-device verification".
- If you notice a problem outside your assignment, describe it in your pull request instead of fixing it.
- When asked, a helper may review a pull request (for example `@codex review`). Reviews are comments only.

## If you are any other agent
Jules (read-only since 2026-11-11, closing on 2026-12-31) and other outside agents are not used. Stop: don't change files, push branches or open pull requests.
