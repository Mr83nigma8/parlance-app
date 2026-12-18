# Owner setup checklist

These are the steps only you can take. Claude keeps this list current. None of them asks you to paste a password, key or token into chat. Parlance is your personal app, so there are no store, business or legal steps.

## Now

| Step | Status |
| --- | --- |
| Create the GitHub account, the private repository and Claude's access | Done, 2026-11-29 |
| Create the Firebase project `parlance-app` (project number 871449109873) | Done, 2026-11-29 |
| Claim your Gemini plan's monthly Google Cloud credit and set up billing in AI Studio, on the `parlance-app` project. Check spending any time at aistudio.google.com/billing | Done, 2026-12-17 |
| Put your Gemini key into Parlance, once the pull request for issue #26 is merged. Never paste the key into a chat, including this one with Claude:<br>1. On your phone, install the newest test build from the [test-latest release](https://github.com/Mr83nigma8/parlance-app/releases/tag/test-latest), as before.<br>2. In Chrome, open **aistudio.google.com** and sign in with the Google account that has your Gemini plan. Open **API keys** (in the menu, or **Get API key**).<br>3. Find **Parlance Key** on the **parlance-app** project and tap its **copy** button. If it isn't there, tap **Create API key**, choose **parlance-app**, and copy the new key.<br>4. Open Parlance and tap the **gear** at the top right. Under **Gemini API key**, tap **Paste**, then **Save key**. Parlance shows only the key's last four characters from then on.<br>5. Tap **Test the key**. "The key works" means you're done. If it says anything else, tell Claude what it says (never the key).<br>6. Optional: delete the key from your keyboard's clipboard history (Samsung Keyboard: clipboard button, then delete it).<br>7. Open **Get reply ideas**, paste a chat, tap **Get reply ideas**, and tell Claude whether ideas appear, on the cover screen and on the inner screen.<br>Parlance allows 50 requests a day; you can change that in Settings. Spending is at aistudio.google.com/billing | Waiting on the app (issue #26) |
| Decide what X Lab becomes: AI ratings, a link friends vote on, or nothing | Done, 2026-12-17: AI photo ratings |
| Approve merging the Play-safe and Full versions into one | Done, 2026-12-17 |
| Set a GitHub Actions budget (Settings > Billing and licensing > Budgets and alerts), so builds don't stop when the 2,000 free monthly minutes run out | Waiting |
| Only if you started a Jules or Codex task: cancel it, because Claude now builds everything. You can also remove their access under GitHub Settings > Applications | Only if needed |

## Trying things on your phone

| Step | Status |
| --- | --- |
| Try the test keyboard (prototype-keyboard-latest release) and report what happened | Done, 2026-12-17: it worked, including in Messages or WhatsApp. The password box refused, as it should. Your keyboard sometimes came back by itself and sometimes needed the keyboard list |
| Try the X Assist screen-reading prototype (prototype-assist-latest release, once issue #24's pull request is merged):<br>1. On your phone, open the [prototype-assist-latest release](https://github.com/Mr83nigma8/parlance-app/releases/tag/prototype-assist-latest) and tap **Parlance-Assist-Test.apk**. Open the download and tap **Install**. If asked, let your browser install unknown apps. If Samsung's **Auto Blocker** stops it, turn Auto Blocker off for the install (**Settings > Security and privacy > Auto Blocker**) and back on afterwards.<br>2. Open **Parlance Assist Test**, tap **Open accessibility settings**, then **Installed apps > Parlance Assist Test**, and try to turn it on.<br>3. Android says **Restricted setting**, because the app came from a file. Tap **OK**. Go to **Settings > Apps > Parlance Assist Test**, tap **⋮** at the top right, choose **Allow restricted settings** and confirm with your fingerprint or PIN.<br>4. Go back to **Settings > Accessibility > Installed apps > Parlance Assist Test**, turn it on and tap **Allow**.<br>5. In the app, tap **Allow the bubble > Continue** and turn on **Appear on top**.<br>6. Open a chat in two or three apps and tap the bubble. Fold, unfold and turn the phone with the bubble showing.<br>7. Tell Claude what worked and what was wrong or missing. Full steps: `prototypes/assist-capture/README.md` | Waiting |
| Check each screen on your Fold8's cover and inner screens (issue #28), once the change for it is merged: install the newest test build from the test-latest release, open Reply ideas, type a chat, get ideas, then fold and unfold. Expect one column on the cover screen, two side-by-side panes on the inner screen, and nothing you typed or chose disappearing. Tell Claude what you see | Waiting |
| Let Parlance stay open when you fold the phone: open Settings, tap Display, tap Continue apps on cover screen, and choose Always (or Swipe up to continue app, if you'd rather swipe up on the cover screen first). With Never, folding locks the phone instead of keeping Parlance open | Waiting |
| Switch to the one Parlance app, once issue #39's pull request is merged. There is no separate Full version any more:<br>1. On your phone, open the [test-latest release](https://github.com/Mr83nigma8/parlance-app/releases/tag/test-latest) and tap `Parlance-test.apk` to download it.<br>2. Open the download and tap Update (or Install, if Parlance isn't on your phone yet). It installs over your "Parlance" test app.<br>3. Uninstall the old "Parlance Full" test app: open Settings, tap Apps, tap Parlance Full, then tap Uninstall. It won't get updates any more, and Parlance doesn't store anything in it yet, so nothing is lost.<br>4. Tell Claude whether the update installed | Waiting |

## Not needed for a personal app

The LLC and D-U-N-S number, a Google Play developer account and upload key, trademark clearance, a lawyer's review, and RevenueCat and AdMob accounts.
