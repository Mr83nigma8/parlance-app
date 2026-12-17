# Instructions for AI coding agents (Codex, Jules and others)

This repository is built by several AI agents at once. Claude coordinates: it reviews every pull request and merges it. Before you change anything, read:

- `CLAUDE.md`: the working rules. They apply to every agent, not only Claude.
- `docs/DECISIONS.md`, `docs/REQUIREMENTS.md` and `docs/OWNER_SETUP.md`.
- `docs/spec/master-specification.txt`: the owner's full product specification. Read the sections your task names.
- Your GitHub issue. The owner gives you one issue number, and it links to a task file in `docs/tasks/`.

Rules for every agent:

1. Only work on the issue you were given, and only if it carries your label (`agent: codex` for Codex, `agent: jules` for Jules). Never start an issue labeled for another agent, even if it looks unassigned. That's how three agents avoid doing the same work.
2. Work on your own branch named `<agent>/<task>` (for example `codex/assist-capture`), and open a pull request into `main` whose description says `Closes #<issue>`. Never push to `main`, and never merge.
3. Change only the files your issue names. Other agents are working on other files at the same time.
4. Use the latest **stable** version of every library, tool and GitHub Action you add. Pin actions to full commit SHAs with a version comment.
5. Never commit secrets: no API keys, passwords, keystores (except the existing test key) or service-account files.
6. Nothing fake presented as done. Label stubs, samples and fakes in code and in `docs/REQUIREMENTS.md`.
7. Write tests for your logic. Your pull request must pass every CI check before Claude will merge it.
8. Add a Technical row at the top of the `docs/DECISIONS.md` table for each real decision you make.
9. Product, pricing, legal and brand choices belong to the owner. Leave a clearly labeled placeholder and say so in your pull request.

Parlance is the owner's personal app, never published on Google Play. Project facts: Android app in `android/` (Kotlin 2.5, AGP 9.5, Compose, Hilt, Navigation 3, convention plugins in `android/build-logic`, versions only in `android/gradle/libs.versions.toml`); AI gateway in `backend/` (Node 26, TypeScript 6, Fastify); standalone prototypes in `prototypes/`. CI workflows are in `.github/workflows/`.
