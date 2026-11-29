#!/usr/bin/env bash
# Connects GitHub Actions in Mr83nigma8/parlance-app to your Google Cloud
# project through Workload Identity Federation, so cloud builds can reach
# Google Cloud without any stored keys.
#
# Run it once in Google Cloud Shell with your Firebase project selected:
#   bash setup-github-ci.sh              uses the selected project
#   bash setup-github-ci.sh PROJECT_ID   or name the project yourself
#
# Running it again is safe: anything that already exists is left as it is.
# The service account it creates gets no project roles. Each deploy job
# adds only the roles it needs later, never Owner or Editor.

set -euo pipefail
export CLOUDSDK_CORE_DISABLE_PROMPTS=1   # gcloud must never stop to ask

GITHUB_REPO="Mr83nigma8/parlance-app"
# GitHub's permanent numeric ID for the Mr83nigma8 account. It stays the
# same if the account is renamed, so an account that later takes the name
# still can't get in.
GITHUB_OWNER_ID="362542827"
POOL_ID="github"
PROVIDER_ID="parlance-app"
SA_NAME="github-ci"

project="${1:-${GOOGLE_CLOUD_PROJECT:-}}"
if [[ -z "${project}" ]]; then
  project="$(gcloud config get-value project 2>/dev/null || true)"
fi
if [[ -z "${project}" || "${project}" == "(unset)" ]]; then
  echo "No project is selected. Run: bash setup-github-ci.sh YOUR_PROJECT_ID" >&2
  exit 1
fi

echo "1/5 Turning on the APIs that keyless sign-in uses (no charge)..."
gcloud services enable iam.googleapis.com iamcredentials.googleapis.com \
  sts.googleapis.com cloudresourcemanager.googleapis.com \
  --project="${project}"

echo "2/5 Looking up the project..."
project_number="$(gcloud projects describe "${project}" --format='value(projectNumber)')"
if [[ -z "${project_number}" ]]; then
  echo "Couldn't read the project number for ${project}." >&2
  exit 1
fi
sa_email="${SA_NAME}@${project}.iam.gserviceaccount.com"
pool_name="projects/${project_number}/locations/global/workloadIdentityPools/${POOL_ID}"
echo "    Project ${project} (number ${project_number}), repository ${GITHUB_REPO}"

echo "3/5 Creating the GitHub identity pool and provider..."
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

echo "4/5 Creating the CI service account (no project roles)..."
if ! gcloud iam service-accounts describe "${sa_email}" \
    --project="${project}" >/dev/null 2>&1; then
  gcloud iam service-accounts create "${SA_NAME}" \
    --project="${project}" \
    --display-name="GitHub Actions CI" \
    --description="Used only by GitHub Actions in ${GITHUB_REPO}"
fi

echo "5/5 Letting only that repository use the service account..."
bind_repo() {
  gcloud iam service-accounts add-iam-policy-binding "${sa_email}" \
    --project="${project}" \
    --role="roles/iam.workloadIdentityUser" \
    --member="principalSet://iam.googleapis.com/${pool_name}/attribute.repository/${GITHUB_REPO}" \
    --condition=None >/dev/null
}
attempt=1
until bind_repo 2>/dev/null; do
  if (( attempt >= 6 )); then
    bind_repo   # last try, with the error shown
  fi
  echo "    The new service account isn't ready yet. Trying again in 10 seconds..."
  sleep 10
  attempt=$((attempt + 1))
done

cat <<EOF

Done. Copy the three lines below and send them to Claude. None of them is secret.

GCP_PROJECT_ID=${project}
GCP_WIF_PROVIDER=${pool_name}/providers/${PROVIDER_ID}
GCP_CI_SERVICE_ACCOUNT=${sa_email}
EOF
