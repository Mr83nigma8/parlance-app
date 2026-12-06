# Google Cloud setup

`setup-github-ci.sh` prepares the Google Cloud project behind Firebase (`parlance-app`) for the concept test build. Once it has run, GitHub Actions can deploy the AI gateway, register the app with Firebase and send test builds to testers. Each cloud build gets a short-lived token for that run only, so no service-account key ever exists.

## Before you run it

Billing must be on: Cloud Run, Artifact Registry and Vertex AI can't be turned on without it. The script checks this first, and stops with instructions if billing is off.

1. Open console.firebase.google.com and choose `parlance-app`.
2. Click **Upgrade** next to the Spark plan at the bottom of the left menu, choose **Blaze** and follow the steps.
3. When it offers a budget, set an alert at about $10 a month. (You can also do this later in the Google Cloud console under **Billing > Budgets & alerts**.) A budget alert emails you; it doesn't stop spending.

## How to run it

It takes about three minutes on the Chromebook.

1. Open console.cloud.google.com and choose the `parlance-app` project in the project picker at the top.
2. Click **Activate Cloud Shell** (the `>_` icon at the top right) and wait for the terminal to open. If it asks for authorization, click **Authorize**.
3. Paste the block Claude sends you and press Enter. The block saves this script in Cloud Shell, then runs it.
4. Copy the lines it prints at the end and send them to Claude. None of them is secret.

It's safe to run again: anything that already exists is left as it is, and anything missing is added.

## What it creates

- **The APIs the test build uses:** keyless sign-in (IAM, IAM Credentials, Security Token Service, Cloud Resource Manager), Cloud Billing (to check billing), Cloud Run, Artifact Registry, Vertex AI, Firebase Management, Firebase App Distribution, and Firebase Authentication's Identity Toolkit and Token Service.
- **An identity pool named `github` with a provider named `parlance-app`.** The provider accepts only GitHub Actions runs from `Mr83nigma8/parlance-app`. It checks GitHub's permanent account ID (362542827), so a renamed or look-alike account can't use it.
- **An Artifact Registry repository named `parlance`** (Docker, `us-central1`) for the AI gateway's container images. A cleanup policy keeps the 5 newest images and deletes older ones once they're 14 days old, so storage stays within a few cents a month.
- **Two service accounts, each with only what it needs.** Neither gets Owner or Editor.

| Who | Access | Why |
| --- | --- | --- |
| `gateway-runtime` (the AI gateway on Cloud Run) | Vertex AI User | Call Gemini |
| | Firebase Authentication Viewer | Check that a signed-in account hasn't been disabled or signed out |
| `github-ci` (GitHub Actions) | Workload Identity User, for workflows running on `main` in this repository only | Sign in without a key. Pull requests and other branches can't use it, even if they change a workflow file: outside coding agents push branches here. |
| | Cloud Run Admin | Deploy the gateway and keep it open to the app. Cloud Run Developer can't make a service public. |
| | Artifact Registry Writer, on the `parlance` repository only | Push the gateway's images |
| | Service Account User, on `gateway-runtime` only | Deploy the gateway as `gateway-runtime`. Not granted project-wide, so CI can't act as any other account. |
| | Firebase App Distribution Admin | Upload test builds and manage the tester group |
| | The custom role `CI Firebase setup` (`ciFirebaseSetup`) | Register Android apps and their certificate fingerprints, read their config files, and turn on sign-in methods. No predefined role is this narrow: the ones that can register apps can also read every Firebase product's data. |

## What happens next

After the script has run:

1. Claude runs the **Firebase setup** workflow (Actions > Firebase setup > Run workflow). It registers the four Android apps (`app.parlance.debug`, `app.parlance.full.debug`, `app.parlance` and `app.parlance.full`), adds the test signing key's SHA-1 and SHA-256 fingerprints to the two test apps, turns on Anonymous sign-in, creates the App Distribution group `testers`, and pushes `android/app/google-services.json` to the `firebase-config` branch for review. It's safe to run again.
2. Claude reviews and merges the `firebase-config` branch.
3. Claude adds the file `infra/gcp-ready`. From then on, every build of `main`:
   - deploys the AI gateway to Cloud Run as `parlance-gateway` and checks that it answers (`backend.yml`),
   - sends both test builds to the `testers` group in App Distribution (`android.yml`), as well as publishing the `test-latest` release.

   Until `infra/gcp-ready` exists, those jobs are skipped, so `main` stays green.

Two steps may need you in the Firebase console. Claude will tell you if they do:

- If the Firebase setup workflow says Authentication isn't started: open **Build > Authentication**, click **Get started**, then under **Sign-in method** switch on **Anonymous** and save.
- If the first upload says App Distribution couldn't find the app: open **Release & Monitor > App Distribution**, choose each test app and click **Get started**.

## Not verified yet

These scripts and workflows are tested in CI against stand-ins for `gcloud` and Google's APIs (`infra/tests`), never against Google Cloud itself. Until the owner has run the setup script, nothing here has touched the real project. The first real runs will confirm: that the custom role's permissions are enough for the Firebase setup, the first gateway deploy, the first App Distribution upload, and the Gemini model `gemini-3.8-flash` answering in `us-central1`.

## Undo

In Cloud Shell, replacing `PROJECT_ID` with your project ID:

```
gcloud run services delete parlance-gateway --region=us-central1
gcloud artifacts repositories delete parlance --location=us-central1
gcloud iam service-accounts delete gateway-runtime@PROJECT_ID.iam.gserviceaccount.com
gcloud iam service-accounts delete github-ci@PROJECT_ID.iam.gserviceaccount.com
gcloud iam roles delete ciFirebaseSetup --project=PROJECT_ID
gcloud iam workload-identity-pools delete github --location=global
```

Deleted roles and identity pools linger for about 30 days before they're gone for good, so ask Claude before running the script again after an undo: they may need restoring rather than creating.

## Where secrets live

| Secret | Where it lives |
| --- | --- |
| Google Cloud access for builds | Nowhere. Each run gets a short-lived token through Workload Identity Federation. |
| Server API keys (AI providers, RevenueCat and others) | Google Secret Manager. Only the service that needs a key can read it. |
| Google Play upload key | GitHub's encrypted Actions secrets, plus an offline backup you keep. Google holds the app signing key through Play App Signing. |
| Firebase's Android config file (`google-services.json`) | In the repository, on purpose. Firebase documents it as safe to ship in apps: its API key identifies the project, and access is controlled by sign-in and App Check. The secret scan allows this one file. |
| Your passwords and payment details | Never in this repository and never in chat. |

If a secret is ever exposed, revoke or rotate it first, then clean up the history. The CI secret scan checks every push.
