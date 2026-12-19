# Instructions for AI coding agents

Claude leads Parlance. **ChatGPT Codex helps with self-contained tasks** (owner decision, 2026-12-19). Claude picks those tasks, writes the issues, and reviews and merges every pull request.

## If you are Codex
- Work only on GitHub issues labeled `agent: codex`, one at a time. If no open issue has that label, stop.
- Before starting, read `CLAUDE.md` (its rules apply to you too), `docs/REQUIREMENTS.md`, `docs/DECISIONS.md` and `docs/OWNER_SETUP.md`.
- Stay inside the files the issue names. Never change `.github/`, signing files, `CLAUDE.md` or `AGENTS.md`, and never touch the work of an open `agent: claude` issue.
- Use a branch named `codex/<issue number>-<short name>`. Open a pull request whose body contains `Closes #<issue number>`. Never push to `main` and never merge.
- You can't build Android here. Push, and let GitHub Actions build and run the tests. If CI fails, fix it in the same pull request.
- Use the latest stable version of anything you add (no alpha, beta or release candidates). Never commit secrets or keys.
- Privacy: never log message text, names, usernames or keys. Test data uses invented names, labeled TEST DATA.
- Never present mocked or untested work as finished. Add a Technical row at the top of `docs/DECISIONS.md` for each technical choice, and update the issue's row in `docs/REQUIREMENTS.md` honestly: anything that needs the phone is "Awaiting physical-device verification".

## If you are any other agent
Jules and other outside agents are not used. Stop: don't change files, push branches or open pull requests.
