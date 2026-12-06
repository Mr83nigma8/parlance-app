# Task: encrypted Connections storage and wrong-person protection

**Goal:** the encrypted on-phone storage for Connections (the people a user talks to), plus the core of wrong-person protection, as new modules in `android/`.

**Read:** `AGENTS.md`, then §10 (X Vault) and §27 (privacy and security) of `docs/spec/master-specification.txt`. Look at `android/build-logic` and `android/gradle/libs.versions.toml` before adding modules.

1. `:core:model`: pure Kotlin (`parlance.jvm.library`). It models a Connection with a permanent internal ID, confirmed channel links (app plus handle), notes and facts with provenance labels (user-entered, imported, inferred), and conversation sessions.
2. `:core:vault`: an encrypted local database. Use Room plus SQLCipher at their latest stable versions, with a random 256-bit database key that is itself encrypted by a non-exportable Android Keystore key. Pick the soundest current approach and record why. Provide repositories for Connections, links, facts and sessions. Deleting a Connection really deletes its data.
3. Wrong-person protection as tested logic: every read and write is scoped to one Connection ID, so code can't mix data from two Connections in one request. Merging and splitting Connections only happens with explicit confirmation. Include a strong test suite that tries to make data leak between two Connections and proves it can't.
4. Tests: JVM unit tests for all logic, using a fake key provider where the Android Keystore can't run on the JVM. List exactly what still needs a real device, and mark it "Awaiting physical-device verification" in `docs/REQUIREMENTS.md`.
5. Wire it into `:app` with Hilt only as far as needed to prove it builds. No UI yet.

**Done when:** the Android workflow is green on your pull request, the APK package names and labels are unchanged, and the log shows the vault and wrong-person tests passing. Add Technical rows at the top of `docs/DECISIONS.md` and update `docs/REQUIREMENTS.md` §10 and §27 as earned.
