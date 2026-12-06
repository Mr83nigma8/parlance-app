# Owner setup checklist

These are the steps only you can take, in the order they're needed. Claude keeps this list current. None of them asks you to paste a password, key or token into chat. The full list of accounts, services and costs is in the [review doc](https://claude.ai/artifact/Q7MgVYJ5GwBA8Hehr2coQC).

## Now

| Step | Status |
| --- | --- |
| Create the GitHub account `Mr83nigma8` | Done |
| Connect GitHub to Claude | Done, 2026-11-29 |
| Create the private repository `parlance-app` | Done, 2026-11-29 |
| Install both Claude GitHub apps (Claude, and Claude Github MCP Connector) | Done, 2026-11-29. Both can reach all your repositories. That's fine while `parlance-app` is the only one; limit them to it if you add others. |
| Connect GitHub Integration in claude.ai (Customize > Connectors), so Claude can add workflow files and work with git | Done, 2026-11-29 |
| Create the Firebase project | Done, 2026-11-29: `parlance-app` (project number 871449109873) |
| Send the build approval | Done, 2026-11-29, in chat |
| Choose the two-wave launch and parallel workers | Done, 2026-11-29, in chat |
| Confirm which wave X Dates, X Insights, rewarded ads, X Points and referrals belong to | Done, 2026-11-29: Dates, Insights and rewarded ads in wave 1; Points and referrals in wave 2 |
| Set a GitHub Actions budget (Settings > Billing and licensing > Budgets and alerts), for example $25 a month, so builds don't stop when the 2,000 free monthly minutes run out | Waiting |
| Confirm the US-only, English-only launch | Done, 2026-11-29: English only for now |
| Turn on billing: move the Firebase project to the Blaze (pay-as-you-go) plan, and set a budget alert of about $10 a month. Steps in [infra/README.md](../infra/README.md#before-you-run-it). | Waiting |
| Then run the updated `infra/setup-github-ci.sh` in Cloud Shell and send Claude the lines it prints. It sets up everything the concept test build needs: the AI gateway's hosting, Gemini, and test-build delivery. Steps in [infra/README.md](../infra/README.md#how-to-run-it). | Waiting, after billing |
| Later, when Claude says the test apps are registered: add testers' email addresses in the Firebase console (Release & Monitor > App Distribution > Testers & Groups > Testers > Add testers). Each tester gets an email invitation with install steps. | Later |

## Start now: these take weeks of calendar time

| Step | Status |
| --- | --- |
| Form the LLC and request its D-U-N-S number | Not started |
| Open the Google Play organization developer account once the D-U-N-S number arrives | Not started |
| Start the trademark attorney's clearance search for Parlance | Not started |
| Engage a lawyer to review the privacy policy, terms of service and dating-app terms (Claude drafts them) | Not started |

## Before the first Play Store test build

| Step | Status |
| --- | --- |
| Create the app's upload key and store it as a GitHub secret (Claude will send exact steps) | Not started |

## Before billing and ads testing

| Step | Status |
| --- | --- |
| Create RevenueCat and AdMob accounts and link them to Play (Claude will send exact steps) | Not started |

## Before launch

| Step | Status |
| --- | --- |
| Trademark clearance received | Not started |
| Lawyer's sign-off on the privacy policy, terms of service and dating-app terms | Not started |
