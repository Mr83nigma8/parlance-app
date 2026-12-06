#!/usr/bin/env bash
# Prepares the parlance-app Google Cloud project for the concept test build:
#   - keyless sign-in for GitHub Actions in Mr83nigma8/parlance-app
#     (Workload Identity Federation), so no service-account key ever exists,
#   - the APIs the test build uses,
#   - an Artifact Registry repository for the AI gateway's container images,
#   - two service accounts, each with only the access it needs:
#     github-ci (used by GitHub Actions) and gateway-runtime (the AI gateway
#     on Cloud Run).
#
# Run it in Google Cloud Shell with your Firebase project selected, after the
# project has moved to the Blaze plan:
#   bash setup-github-ci.sh              uses the selected project
#   bash setup-github-ci.sh PROJECT_ID   or name the project yourself
#
# Running it again is safe: anything that already exists is left as it is,
# and anything missing is added. It never grants Owner or Editor.

set -euo pipefail
export CLOUDSDK_CORE_DISABLE_PROMPTS=1   # gcloud must never stop to ask

GITHUB_REPO="Mr83nigma8/parlance-app"
# GitHub's permanent numeric ID for the Mr83nigma8 account. It stays the
# same if the account is renamed, so an account that later takes the name
# still can't get in.
GITHUB_OWNER_ID="362542827"
POOL_ID="github"
PROVIDER_ID="parlance-app"
CI_SA_NAME="github-ci"
RUNTIME_SA_NAME="gateway-runtime"
REGION="us-central1"
REPOSITORY="parlance"

# The APIs the concept test build uses. Billing must be on first: Cloud Run,
# Artifact Registry and Vertex AI can't be turned on without it.
APIS=(
  # Keyless sign-in for GitHub Actions
  iam.googleapis.com iamcredentials.googleapis.com sts.googleapis.com
  cloudresourcemanager.googleapis.com
  # The AI gateway: Cloud Run, its container images, and Gemini on Vertex AI
  run.googleapis.com artifactregistry.googleapis.com aiplatform.googleapis.com
  # Firebase: app registration, App Distribution, and sign-in (Firebase
  # Authentication's Identity Toolkit and Token Service APIs)
  firebase.googleapis.com firebaseappdistribution.googleapis.com
  identitytoolkit.googleapis.com securetoken.googleapis.com
)

# A custom role for CI's Firebase setup. No predefined role is narrow enough:
# the only ones that can register apps (Firebase Admin and Firebase Editor)
# can also read and change every Firebase product's data. This one can only
# register Android apps and their certificate fingerprints, read their config
# files, and change sign-in settings. It can't see users or app data.
FIREBASE_ROLE_ID="ciFirebaseSetup"
FIREBASE_ROLE_PERMISSIONS="firebase.clients.create,firebase.clients.get,firebase.clients.list,firebase.clients.update,firebase.projects.get,firebaseauth.configs.get,firebaseauth.configs.update,resourcemanager.projects.get"

project="${1:-${GOOGLE_CLOUD_PROJECT:-}}"
if [[ -z "${project}" ]]; then
  project="$(gcloud config get-value project 2>/dev/null || true)"
fi
if [[ -z "${project}" || "${project}" == "(unset)" ]]; then
  echo "No project is selected. Run: bash setup-github-ci.sh YOUR_PROJECT_ID" >&2
  exit 1
fi
ci_sa="${CI_SA_NAME}@${project}.iam.gserviceaccount.com"
runtime_sa="${RUNTIME_SA_NAME}@${project}.iam.gserviceaccount.com"

# Runs an IAM change, retrying for about a minute: a new service account can
# take a little while before Google Cloud lets you grant it anything.
with_retry() {
  local attempt
  for attempt in 1 2 3 4 5; do
    if "$@" >/dev/null 2>&1; then
      return 0
    fi
    echo "    Google Cloud isn't ready for this yet (attempt ${attempt}). Trying again in 10 seconds..."
    sleep 10
  done
  "$@" >/dev/null   # last try, with the error shown
}

grant_project_role() {   # MEMBER ROLE
  with_retry gcloud projects add-iam-policy-binding "${project}" \
    --member="$1" --role="$2" --condition=None
}

ensure_service_account() {   # NAME DISPLAY_NAME DESCRIPTION
  if ! gcloud iam service-accounts describe "$1@${project}.iam.gserviceaccount.com" \
      --project="${project}" >/dev/null 2>&1; then
    gcloud iam service-accounts create "$1" --project="${project}" \
      --display-name="$2" --description="$3"
  fi
}

echo "1/9 Checking that billing is on..."
# The Cloud Billing API is free; the check below needs it.
gcloud services enable cloudbilling.googleapis.com --project="${project}"
if ! billing_enabled="$(gcloud billing projects describe "${project}" \
    --format='value(billingEnabled)')"; then
  echo "Couldn't check whether billing is on for ${project} (the error is above)." >&2
  exit 1
fi
if [[ "${billing_enabled,,}" != "true" ]]; then
  cat >&2 <<EOF

Billing isn't on for ${project} yet, so the script stopped here.

Move the Firebase project to the Blaze (pay-as-you-go) plan first:
  1. Open console.firebase.google.com and choose ${project}.
  2. Click "Upgrade" next to the Spark plan at the bottom of the left menu,
     choose Blaze and follow the steps.
  3. When it offers a budget, set an alert at about \$10 a month.
Then run this script again.
EOF
  exit 1
fi

echo "2/9 Turning on the APIs the test build uses (this can take a minute)..."
gcloud services enable "${APIS[@]}" --project="${project}"

echo "3/9 Looking up the project..."
project_number="$(gcloud projects describe "${project}" --format='value(projectNumber)')"
if [[ -z "${project_number}" ]]; then
  echo "Couldn't read the project number for ${project}." >&2
  exit 1
fi
pool_name="projects/${project_number}/locations/global/workloadIdentityPools/${POOL_ID}"
echo "    Project ${project} (number ${project_number}), repository ${GITHUB_REPO}"

echo "4/9 Creating the GitHub identity pool and provider..."
if ! gcloud iam workload-identity-pools describe "${POOL_ID}" \
    --project="${project}" --location=global >/dev/null 2>&1; then
  gcloud iam workload-identity-pools create "${POOL_ID}" \
    --project="${project}" --location=global \
    --display-name="GitHub Actions"
fi
if ! gcloud iam workload-identity-pools providers describe "${PROVIDER_ID}" \
    --project="${project}" --location=global \
    --workload-identity-pool="${POOL_ID}" >/dev/null 2>&1; then
  # Only runs from this one repository, in this one account, are accepted.
  gcloud iam workload-identity-pools providers create-oidc "${PROVIDER_ID}" \
    --project="${project}" --location=global \
    --workload-identity-pool="${POOL_ID}" \
    --display-name="parlance-app repository" \
    --issuer-uri="https://token.actions.githubusercontent.com" \
    --attribute-mapping="google.subject=assertion.sub,attribute.repository=assertion.repository,attribute.ref=assertion.ref" \
    --attribute-condition="assertion.repository_owner_id == '${GITHUB_OWNER_ID}' && assertion.repository == '${GITHUB_REPO}'"
fi

echo "5/9 Creating the two service accounts..."
ensure_service_account "${CI_SA_NAME}" "GitHub Actions CI" \
  "Used only by GitHub Actions in ${GITHUB_REPO}"
ensure_service_account "${RUNTIME_SA_NAME}" "AI gateway (Cloud Run)" \
  "Runs the Parlance AI gateway on Cloud Run"

echo "6/9 Letting only builds of main in that repository use the CI service account..."
# The provider above only accepts this repository. Within it, only workflows
# running on main (pushes to main, and manual runs started from main) may act
# as github-ci: other branches and pull requests can't, even if they change a
# workflow file.
with_retry gcloud iam service-accounts add-iam-policy-binding "${ci_sa}" \
  --project="${project}" \
  --role="roles/iam.workloadIdentityUser" \
  --member="principalSet://iam.googleapis.com/${pool_name}/attribute.ref/refs/heads/main" \
  --condition=None
# Earlier versions of this script let every branch of the repository use the
# account. Remove that grant if it's there.
gcloud iam service-accounts remove-iam-policy-binding "${ci_sa}" \
  --project="${project}" \
  --role="roles/iam.workloadIdentityUser" \
  --member="principalSet://iam.googleapis.com/${pool_name}/attribute.repository/${GITHUB_REPO}" \
  --condition=None >/dev/null 2>&1 || true

echo "7/9 Creating the store for the gateway's container images..."
if ! gcloud artifacts repositories describe "${REPOSITORY}" \
    --project="${project}" --location="${REGION}" >/dev/null 2>&1; then
  gcloud artifacts repositories create "${REPOSITORY}" \
    --project="${project}" --location="${REGION}" \
    --repository-format=docker \
    --description="Container images for Parlance's Cloud Run services"
fi
# Storage costs money, so old images are cleaned up: the 5 newest are always
# kept, and older ones go once they're 14 days old.
policy_file="$(mktemp)"
trap 'rm -f "${policy_file}"' EXIT
cat >"${policy_file}" <<'EOF'
[
  {"name": "keep-newest", "action": {"type": "Keep"}, "mostRecentVersions": {"keepCount": 5}},
  {"name": "delete-old", "action": {"type": "Delete"}, "condition": {"tagState": "any", "olderThan": "14d"}}
]
EOF
gcloud artifacts repositories set-cleanup-policies "${REPOSITORY}" \
  --project="${project}" --location="${REGION}" \
  --policy="${policy_file}" --no-dry-run >/dev/null

echo "8/9 Giving the AI gateway its access (Gemini, and checking sign-ins)..."
# Vertex AI User: call Gemini. Firebase Authentication Viewer: the gateway
# checks that a signed-in account hasn't been disabled or signed out.
grant_project_role "serviceAccount:${runtime_sa}" "roles/aiplatform.user"
grant_project_role "serviceAccount:${runtime_sa}" "roles/firebaseauth.viewer"

echo "9/9 Giving CI its access (deploys, test builds and Firebase setup)..."
if role_deleted="$(gcloud iam roles describe "${FIREBASE_ROLE_ID}" \
    --project="${project}" --format='value(deleted)' 2>/dev/null)"; then
  if [[ "${role_deleted,,}" == "true" ]]; then
    gcloud iam roles undelete "${FIREBASE_ROLE_ID}" --project="${project}" >/dev/null
  fi
  # Keeps the role's permissions in step with this script.
  gcloud iam roles update "${FIREBASE_ROLE_ID}" --project="${project}" \
    --permissions="${FIREBASE_ROLE_PERMISSIONS}" >/dev/null
else
  gcloud iam roles create "${FIREBASE_ROLE_ID}" --project="${project}" \
    --title="CI Firebase setup" \
    --description="Register Android apps and their fingerprints, read their config, change sign-in settings" \
    --permissions="${FIREBASE_ROLE_PERMISSIONS}" --stage=GA >/dev/null
fi
grant_project_role "serviceAccount:${ci_sa}" "projects/${project}/roles/${FIREBASE_ROLE_ID}"
# Cloud Run Admin: deploy the gateway and keep it open to the app (the
# gateway checks Firebase sign-in itself). Cloud Run Developer can't do the
# second part.
grant_project_role "serviceAccount:${ci_sa}" "roles/run.admin"
# Firebase App Distribution Admin: upload test builds and manage testers.
grant_project_role "serviceAccount:${ci_sa}" "roles/firebaseappdistro.admin"
# Push images to this one repository only.
with_retry gcloud artifacts repositories add-iam-policy-binding "${REPOSITORY}" \
  --project="${project}" --location="${REGION}" \
  --member="serviceAccount:${ci_sa}" --role="roles/artifactregistry.writer"
# Deploy the gateway as gateway-runtime: granted on that one service account,
# never project-wide, so CI can't act as any other account.
with_retry gcloud iam service-accounts add-iam-policy-binding "${runtime_sa}" \
  --project="${project}" \
  --member="serviceAccount:${ci_sa}" --role="roles/iam.serviceAccountUser" \
  --condition=None

cat <<EOF

Done. Google Cloud is ready for the concept test build.
Copy the lines below and send them to Claude. None of them is secret.

GCP_PROJECT_ID=${project}
GCP_PROJECT_NUMBER=${project_number}
GCP_WIF_PROVIDER=${pool_name}/providers/${PROVIDER_ID}
GCP_CI_SERVICE_ACCOUNT=${ci_sa}
GATEWAY_RUNTIME_SERVICE_ACCOUNT=${runtime_sa}
EOF
