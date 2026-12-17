# X Assist screen-reading prototype

A throwaway test app that answers one question before the real X Assist is built: how reliably can Parlance read the conversation on screen in another app (a dating or messaging app) and turn it into clean, ordered text, entirely on the phone?

- **Screen reading (main method).** An accessibility service reads the chat that's on screen, but only at the moment you tap the floating bubble. It asks Android for no events, so nothing reaches it in the background. It never reads password fields or anything you can type in.
- **Clean, ordered lines.** It finds the conversation (on the Fold's inner screen, the pane above the message box rather than the chat list beside it), puts lines in screen order, and leaves out times, read receipts, button labels and the title bar. It guesses who sent each line from which side the bubble is on, marks it as a guess, and lets you fix it with a tap.
- **Floating bubble** over other apps ("Appear on top", asked for after a plain-language explanation). Drag it anywhere, drop it on the ✕ to hide it. It stays fully on screen through folds, unfolds and rotations.
- **Screenshot backup.** If screen reading finds no chat, "Read from a screenshot instead" asks Android's own screen-sharing question (one app or the entire screen), takes one picture, stops sharing at once, and reads the text on the phone with ML Kit Text Recognition (the Latin model is built into the app). The picture is thrown away as soon as it's read.
- **Share target.** "Share to Parlance Assist Test" takes shared text or a shared picture.
- **Prototype only:** no AI suggestions, just the text it read. No internet permission at all (CI fails the build if one appears), and nothing it reads is saved or logged. Closing a result forgets it, and the result screen is kept out of the recent-apps pictures Android saves.
- Package `app.parlance.prototype.assist`, signed with the test key, so it installs next to the main app.

## Test script for the owner (Galaxy Z Fold8)

### Install

1. On your phone, open the [prototype-assist-latest release](https://github.com/Mr83nigma8/parlance-app/releases/tag/prototype-assist-latest), tap **Parlance-Assist-Test.apk** and download it.
2. Open the download (from the notification, or **My Files > Downloads**) and tap **Install**.
   - If Android asks, let your browser (or My Files) **install unknown apps**.
   - If Samsung's **Auto Blocker** stops the install, turn it off for now (**Settings > Security and privacy > Auto Blocker**) and turn it back on afterwards.
   - If Google Play Protect warns about an unknown app, tap **More details > Install anyway**. It's the test app Claude built in GitHub.

### Turn on screen reading (and allow restricted settings)

3. Open **Parlance Assist Test**. Under step 1, tap **Open accessibility settings**, then **Installed apps > Parlance Assist Test**, and turn it on.
4. The first time, Android says **Restricted setting**. That's normal for an app installed from a file rather than the Play Store. Tap **OK**, then:
   1. Go back to Parlance Assist Test and tap **Open app info** (or go to **Settings > Apps > Parlance Assist Test**).
   2. Tap **⋮** at the top right, then **Allow restricted settings**, and confirm with your fingerprint, face or PIN.
   3. Go back to **Settings > Accessibility > Installed apps > Parlance Assist Test**, turn it on, and tap **Allow**. Android shows the same warning for every accessibility app, because it can see the screen. This one only looks when you tap the bubble.
5. Back in the app, step 1 should now say **Screen reading is on**.

### Allow the bubble

6. Under step 2, tap **Allow the bubble**, read the short explanation and tap **Continue**. Turn on the switch for Parlance Assist Test (Samsung calls it **Appear on top**), then go back. The round **P** bubble appears.

### Read some chats

7. Open a conversation in two or three different apps, for example Messages, WhatsApp and a dating app such as Hinge or Tinder. Tap the bubble.
8. Check what it read:
   - Are all the messages you can see there, in the right order?
   - Is **Me** or **Them** right? Tap a message to change it.
   - Tap **Show left-out text** to see what it left out (times, read receipts, buttons, the title bar). Was anything left out that's really a message?
9. If it found no chat (some apps hide their text from screen reading), or got it badly wrong, tap **Read from a screenshot instead**. Choose **A single app** and pick the chat app (or **Entire screen**). It takes one picture, stops sharing straight away, and shows what it read.
10. Try sharing: take a screenshot of a chat (or copy some messages), share it and choose **Share to Parlance Assist Test**.

### Fold, unfold and turn

11. With the bubble showing, fold and unfold the phone, and turn it sideways on each screen. The bubble should always stay fully on screen, on the same side. Drag it around, then drop it on the **✕** at the bottom to hide it (show it again from the app).
12. Open a result and fold or unfold: it should stay, as one column on the cover screen and two side-by-side panes on the inner screen.

### Tell Claude

- Your Android version (**Settings > About phone > Software information**).
- For each app: did screen reading find the messages? Anything missing, out of order, with the wrong Me or Them, or extra text that isn't a message? Roughly how long it took (the ms number on the result).
- The same for screenshot reading and sharing.
- Did the bubble ever end up partly off screen, under the camera cutout or behind the navigation bar?
- Anything in the setup that was confusing.

A screenshot of the result screen is fine if that's easier; it shows only what was on your own screen.

When you're done, delete the app: **Settings > Apps > Parlance Assist Test > Uninstall**. That also turns its screen reading off.

### If something goes wrong

- **No "Allow restricted settings" in the ⋮ menu:** first try to turn the app on in accessibility settings (step 3), so Android shows "Restricted setting" once. The menu item appears after that.
- **The switch stays greyed out:** if you've turned on Android's Advanced Protection, it can block accessibility apps like this one. Tell Claude rather than changing your security settings.
- **The bubble disappeared after a while:** Samsung may have put the app to sleep. Set **Settings > Apps > Parlance Assist Test > Battery** to **Unrestricted**, then open the app and tap **Show the bubble**.

## How it works

| Part | File |
| --- | --- |
| Accessibility service: no events; on a tap, reads the focused app window (never its own) | `AssistAccessibilityService.kt`, `res/xml/accessibility_service.xml` |
| Copies the node tree, skipping the text of password and editable fields and everything inside them | `NodeSnapshot.kt`, `SensitiveFieldFilter.kt` |
| Finds the conversation, orders lines, leaves out labels, guesses senders | `ChatExtractor.kt`, `LineOrdering.kt`, `TextCleanup.kt`, `SenderGuess.kt` |
| Floating bubble: drag, dock to an edge, hide on ✕, re-clamp on every display or configuration change | `BubbleController.kt`, `BubblePlacement.kt` |
| Screenshot backup: consent each time, foreground service of type mediaProjection, one frame, ML Kit | `ScreenshotConsentActivity.kt`, `ScreenCaptureService.kt`, `OcrReader.kt`, `ScreenshotLines.kt` |
| Share target for text and pictures | `ShareActivity.kt`, `SharedTextParser.kt` |
| Result panel: one column below 600 dp wide, two panes above; the reading stays in memory only | `ResultActivity.kt`, `CaptureResult.kt`, `res/layout*/activity_result.xml` |

**Tests (JVM, run in CI):** node-tree flattening and ordering (including a reversed list, a pager, and a chat list beside the conversation), the sender guess, text cleanup and time and status labels, the password-field filter, screenshot and shared-text parsing, and the bubble clamp at the Fold8's cover (about 475 × 751 dp) and inner (about 739 × 979 dp) sizes in both orientations. Robolectric runs the result panel at those sizes, folds and unfolds it, and checks that nothing it read reaches saved state.

**Not verified yet:** everything that needs the real phone: reading real apps, the restricted-settings flow, the bubble over other apps, screenshot capture, and folding with the bubble showing. These are marked "Awaiting physical-device verification" in `docs/REQUIREMENTS.md`.

**Known limits, by design for a quick test:** the sender guess is only a guess (centered or full-width lines stay "Not sure"); without a message box on screen, a chat list beside the conversation can be picked by mistake; relative times such as "Now" or "1 min" stay in as messages; screenshot reading guesses senders across the whole picture, so two-pane apps on the inner screen confuse it; and the bundled text recognition model reads Latin-script languages only. ML Kit's libraries try to send anonymous usage statistics, but without the internet permission nothing can leave the phone.
