# Task: X Assist screen-capture prototype

**Goal:** a throwaway prototype the owner tests on his own phone. It answers one question: can a floating bubble capture what's on the screen in another app, with per-session consent, and turn it into text entirely on the phone?

**Read:** `AGENTS.md`, then §6 (X Assist) of `docs/spec/master-specification.txt`.

**Build** a standalone Gradle project in `prototypes/assist-capture/`, set up like `prototypes/keyboard-visit/`: same plugin versions, signed with `../../android/app/test-signing.p12` (alias `parlance-test`, password `parlance-test`). Package `app.parlance.prototype.assist`, app name "Parlance Assist Test".

1. A floating bubble over other apps (SYSTEM_ALERT_WINDOW, requested after a plain-language explanation screen). It can be dragged and dismissed.
2. Tapping the bubble asks for screen-capture consent through MediaProjection, following the current Android 14 to 17 rules: a foreground service of type mediaProjection, per-session consent, and the system's single-app or full-screen choice. It captures one frame, then stops the projection immediately.
3. On-device text recognition of that frame with the latest stable ML Kit Text Recognition, bundled model, so nothing leaves the phone. The recognized text is shown in a panel. The bitmap is discarded at once and nothing is saved. The app has **no INTERNET permission**.
4. A share target: "Share to Parlance Assist Test" accepts text and images, and runs text recognition on images.
5. Label it as a prototype: no AI suggestions, only the recognized text.
6. JVM unit tests for the pure logic (text cleanup, ordering of recognized blocks).

**CI:** add `.github/workflows/prototype-assist.yml`, path-filtered to `prototypes/assist-capture/**` and itself, modeled on `prototype-keyboard.yml`. Pull requests build the APK, run tests and lint, and print package, label, signer and permissions. On `main`, a separate job replaces a `prototype-assist-latest` pre-release with the APK. Reuse the action SHAs from the existing workflows.

**Docs:** `prototypes/assist-capture/README.md` with the owner's test script (install, allow the overlay, capture a chat, what to report back), and one Technical row at the top of `docs/DECISIONS.md`.

**Done when:** the workflow is green on your pull request, and the log shows the APK details and passing tests.
