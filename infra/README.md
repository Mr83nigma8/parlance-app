# Google Cloud setup

`setup-github-ci.sh` connects GitHub Actions in this repository to the Google Cloud project behind Firebase. Once it has run, each cloud build gets a short-lived token for that run only, so no service-account key ever exists.

## What it creates

- **Four APIs that keyless sign-in uses:** IAM, IAM Credentials, Security Token Service and Cloud Resource Manager. Turning them on is free.
- **An identity pool named `github` with a provider named `parlance-app`.** The provider accepts only GitHub Actions runs from `Mr83nigma8/parlance-app`. It checks GitHub's permanent account ID (362542827), so a renamed or look-alike account can't use it.
- **A service account named `github-ci` with no project roles.** Each deploy job adds only the roles it needs, when that job is written. It never gets Owner or Editor.
- **Permission for that one repository to act as `github-ci`.**

## How to run it

It takes about two minutes on the Chromebook.

1. Open console.cloud.google.com and choose the `parlance-app` project in the project picker at the top.
2. Click **Activate Cloud Shell** (the `>_` icon at the top right) and wait for the terminal to open. If it asks for authorization, click **Authorize**.
3. Paste the block Claude sends you and press Enter. The block saves this script in Cloud Shell, then runs it.
4. Copy the three lines it prints at the end and send them to Claude. None of them is secret.

It's safe to run again: anything that already exists is left as it is.

## Undo

In Cloud Shell, replacing `PROJECT_ID` with your project ID:

```
gcloud iam service-accounts delete github-ci@PROJECT_ID.iam.gserviceaccount.com
gcloud iam workload-identity-pools delete github --location=global
```

## Where secrets live

| Secret | Where it lives |
| --- | --- |
| Google Cloud access for builds | Nowhere. Each run gets a short-lived token through Workload Identity Federation. |
| Server API keys (AI providers, RevenueCat and others) | Google Secret Manager. Only the service that needs a key can read it. |
| Google Play upload key | GitHub's encrypted Actions secrets, plus an offline backup you keep. Google holds the app signing key through Play App Signing. |
| Your passwords and payment details | Never in this repository and never in chat. |

If a secret is ever exposed, revoke or rotate it first, then clean up the history. Once it's added, the CI secret scan will check every push.
