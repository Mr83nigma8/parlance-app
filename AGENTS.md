# Instructions for AI coding agents (Codex, Jules and others)

This repository is built by several AI agents at once. Claude coordinates: it reviews every pull request and merges it. Before you change anything, read:

- `CLAUDE.md`: the working rules. They apply to every agent, not only Claude.
- `docs/DECISIONS.md`, `docs/REQUIREMENTS.md` and `docs/OWNER_SETUP.md`.
- `docs/spec/master-specification.txt`: the owner's full product specification. Read the sections your task names.
- Your task file in `docs/tasks/`, if the owner pointed you to one.

Rules for every agent:

1. Work on your own branch named `<agent>/<task>` (for example `codex/assist-capture`), and open a pull request into `main`. Never push to `main`, and never merge.
2. Change only what your task covers. Other agents are working in other folders at the same time.
3. Use the latest **stable** version of every library, tool and GitHub Action you add. Pin actions to full commit SHAs with a version comment.
4. Never commit secrets: no API keys, passwords, keystores (except the existing test key) or service-account files.
5. Nothing fake presented as done. Label stubs, samples and fakes in code and in `docs/REQUIREMENTS.md`.
6. Write tests for your logic. Your pull request must pass every CI check before Claude will merge it.
7. Add a Technical row at the top of the `docs/DECISIONS.md` table for each real decision you make.
8. Product, pricing, legal and brand choices belong to the owner. Leave a clearly labeled placeholder and say so in your pull request.

Project facts: Android app in `android/` (Kotlin 2.5, AGP 9.5, Compose, Hilt, Navigation 3, convention plugins in `android/build-logic`, versions only in `android/gradle/libs.versions.toml`); AI gateway in `backend/` (Node 26, TypeScript 6, Fastify); standalone prototypes in `prototypes/`. CI workflows are in `.github/workflows/`.
