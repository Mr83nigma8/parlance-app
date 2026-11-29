# Decisions log

Newest first. "Owner" means the product owner decided. "Technical" means Claude decided under the spec's technical-freedom rule (§3); the owner can object to any of these.

| Date | Area | Decision | Decided by |
| --- | --- | --- | --- |
| 2026-11-29 | Launch plan | Two waves. Wave 1 (v1.0): sign-in and onboarding, X Assist (both builds), X Keyboard, conversation coaching, X Voice, Connections with wrong-person protection, dashboard and reminders, X Shield, the Elite subscription and the X Command essentials. Wave 2 follows as updates: photo library, X Discover, X Studio, X Pose, X Lab, X Makeover and the full X Command dashboards. Rough target for the wave 1 Play submission: weeks 21 to 22 (late April or early May 2027). X Dates, X Insights, rewarded ads, X Points and referrals are placed in wave 2 until the owner confirms. | Owner |
| 2026-11-29 | Parallel work | Independent parts are built by parallel workers on separate branches. Nothing is merged until its own CI passes, and Claude reviews and merges each pull request. | Owner |
| 2026-11-29 | CI layout | One workflow per area (secret scan, Android, then backend and X Command), each running only when its own files change. This saves build minutes and lets parallel work proceed without editing the same file. | Technical |
| 2026-11-29 | Test-build signing | Test builds (package names ending in `.debug`) are signed with a key checked into the repository, so each new test build installs over the last one and keeps its data. The key can't publish to Google Play; release builds use the Play upload key from GitHub secrets. The secret scanner allows this one file. | Technical |
| 2026-11-29 | Test-build downloads | Each passing build of `main` replaces the `test-latest` pre-release with fresh APKs, giving one fixed link for test installs until Firebase App Distribution or Play internal testing takes over. | Technical |
| 2026-11-29 | Versions | Use the latest stable version of every tool, library, SDK and GitHub Action. Alpha, beta and release-candidate versions only if the owner asks. | Owner |
| 2026-11-29 | Android build setup | AGP 9.5.3 with its built-in Kotlin, Kotlin 2.4.21, Gradle 9.9.2, Java 27 to run builds, build tools 37.0.0, compileSdk 37.2 (Android 17 QPR2) and targetSdk 37 (minor SDK versions can't be targets), Compose BOM 2026.11.01 (Compose 1.13), JUnit 4.13.2 (Android's test tools run on JUnit 4). App code compiles at the Java 17 language level. Dependabot proposes updates weekly; CI must pass before any is merged. | Technical |
| 2026-11-29 | Package name and minimum Android | `app.parlance`, to be confirmed before the first Play upload once the name is cleared. Minimum Android 10 (API 29), for the assistant role that X Assist uses. | Technical |
| 2026-11-29 | Side-by-side versions | The Full version installs as its own app (`app.parlance.full`), so both versions can be compared on one phone. Test builds add `.debug`. | Technical |
| 2026-11-29 | Android backup | Android cloud backup and device-to-device transfer are off for all app data. Parlance's own end-to-end encrypted backup replaces them. | Technical |
| 2026-11-29 | CI tooling | CI installs Gradle 9.9.2 directly and uses the open-source basic cache in gradle/actions, so no extra license terms apply. A Gradle wrapper is added once CI can generate it. Dependabot currently can't propose updates for some AndroidX libraries (its cooldown filter drops every version of them), so those are checked by hand. | Technical |
| 2026-11-29 | Cloud projects | Firebase project `parlance-app` (number 871449109873) is for development and internal testing. Production gets its own project, built from the setup scripts before the closed beta, so test data never mixes with real users' data. | Technical |
| 2026-11-28 | Name | Parlance replaces Wingman X, pending a trademark attorney's clearance. Flag for the attorney: Parlance Corporation (Woburn, MA) has used PARLANCE for speech-recognition call routing. | Owner |
| 2026-11-28 | Keyboard | Visit mode by default: X Keyboard inserts a reply, then switches back to the user's usual keyboard. It stays a full keyboard that users may set as their default. | Owner |
| 2026-11-28 | Dating-app terms | Help runs only when the user opens the app. The other person's messages are never stored verbatim, marketing names no dating apps, and a lawyer reviews before launch. | Owner |
| 2026-11-28 | X Assist screen reading | Two build flavors from one codebase: `playSafe` (assistant mode, bubble capture, share, paste) and `full` (adds an opt-in accessibility reader, submitted with Play's declaration). `playSafe` ships if Play refuses `full`. | Owner |
| 2026-11-28 | Pricing | Elite $14.99 a month or $99.99 a year, with an optional 7-day trial. One-time items as listed in spec §21. | Spec, confirmed in review |
| 2026-11-28 | Free plan | Basic overlay, keyboard and limited AI, plus wrong-person protection within each conversation. Saved Connections and X Pose are Elite, with previews or trials. | Spec §21 |
| 2026-11-28 | Launch market | United States, English only, for now. | Owner, confirmed 2026-11-29 |
| 2026-11-28 | Play developer account | Organization account through an LLC with a D-U-N-S number. | Default, awaiting owner confirmation |
| 2026-11-28 | Rewarded ads | AdMob rewarded video on one dedicated screen, never in the keyboard or overlay. Rewards are verified on the server, and no personal data reaches the ad SDK. | Technical |
| 2026-11-28 | Stack | Kotlin and Jetpack Compose; Firebase plus Cloud Run in TypeScript; Gemini paid tier behind our gateway; RevenueCat over Play Billing; React admin. | Technical |
| 2026-11-28 | Typing engine | Build on the Apache-2.0 AOSP keyboard engine. No GPL code, such as HeliBoard. | Technical |
| 2026-11-28 | Private data | Local-first encrypted storage on the phone, with an optional end-to-end encrypted backup. Admins cannot open users' Connections. | Technical |
| 2026-11-28 | Imports | X Voice imports files the user exports (SMS backups, Google Takeout mail, chat exports). No SMS permission and no Gmail API. | Technical, from platform rules |
| 2026-11-28 | Photo edits | Basic edits run on the phone and are non-destructive. AI cleanup regenerates only background areas, never the person. | Technical |
