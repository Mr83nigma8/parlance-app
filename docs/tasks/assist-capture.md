# Task: X Assist screen-reading prototype

**Goal:** a throwaway prototype the owner tests on his own phone. It answers one question: how reliably can Parlance read the conversation on screen in another app (a dating or messaging app) and turn it into clean, ordered text, entirely on the phone?

Parlance is the owner's **personal app**; it is never published on Google Play. That means Play's accessibility policy doesn't apply, and the **accessibility reader is the primary method**. Screenshot reading is the backup for apps whose text isn't exposed to accessibility.

**Read:** `AGENTS.md`, then §6 (X Assist) of `docs/spec/master-specification.txt`.

**Build** a standalone Gradle project in `prototypes/assist-capture/`, set up like `prototypes/keyboard-visit/`: same plugin versions, signed with `../../android/app/test-signing.p12` (alias `parlance-test`, password `parlance-test`). Package `app.parlance.prototype.assist`, app name "Parlance Assist Test".

1. **Accessibility reader (primary).** An AccessibilityService that reads the visible window's text only when the user taps the bubble. It never reads in the background, and it never reads password fields. It turns the node tree into chat lines in on-screen order, with a best guess of who sent each line (left- or right-aligned bubbles) and the guess clearly marked. Sideloaded apps on Android 13+ need "Allow restricted settings" before accessibility can be turned on, so the setup screen must explain that step in plain words.
2. **Floating bubble** over other apps (SYSTEM_ALERT_WINDOW, requested after a plain-language explanation screen). It can be dragged and dismissed. Tapping it reads the screen with method 1.
3. **Screenshot backup.** If the accessibility reader finds no chat text, offer "Read from a screenshot instead". That uses MediaProjection with the current Android 14 to 17 rules: a foreground service of type mediaProjection, per-session consent, and the system's single-app or full-screen choice. It captures one frame, stops immediately, and runs on-device text recognition with the latest stable ML Kit Text Recognition (bundled model). The bitmap is discarded at once.
4. Show the result in a panel: the ordered lines, who probably sent each one (editable with a tap), and which method was used. Nothing is saved. The app has **no INTERNET permission**.
5. A share target, "Share to Parlance Assist Test", that accepts text and images (images go through text recognition).
6. Label it as a prototype: no AI suggestions, only the text it read.
7. JVM unit tests for the pure logic: node-tree flattening and ordering, the sender guess, text cleanup, and excluding password fields.

**CI:** add `.github/workflows/prototype-assist.yml`, path-filtered to `prototypes/assist-capture/**` and itself, modeled on `prototype-keyboard.yml`. Pull requests build the APK, run the tests and lint, and print package, label, signer and permissions. On `main`, a separate job replaces a `prototype-assist-latest` pre-release with the APK. Reuse the action SHAs from the existing workflows.

**Docs:** `prototypes/assist-capture/README.md` with the owner's test script: install, allow restricted settings, turn on accessibility, allow the overlay, read a chat in two or three different apps, then report what worked and what was wrong or missing. Add one Technical row at the top of `docs/DECISIONS.md`.

**Done when:** the workflow is green on your pull request, and the log shows the APK details and passing tests.
