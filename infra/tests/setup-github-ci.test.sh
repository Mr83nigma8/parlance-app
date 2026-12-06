#!/usr/bin/env bash
# Tests infra/setup-github-ci.sh against the fake gcloud in infra/tests/fakes
# (no Google Cloud access): a fresh run, a second run where everything
# exists, billing off, no project selected, and new service accounts that
# take a while to be ready.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=infra/tests/lib.sh
source "${here}/lib.sh"
script="${here}/../setup-github-ci.sh"
work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT

CI_SA="github-ci@parlance-app.iam.gserviceaccount.com"
RUNTIME_SA="gateway-runtime@parlance-app.iam.gserviceaccount.com"
POOL="principalSet://iam.googleapis.com/projects/871449109873/locations/global/workloadIdentityPools/github"
MAIN_ONLY="${POOL}/attribute.ref/refs/heads/main"
WHOLE_REPOSITORY="${POOL}/attribute.repository/Mr83nigma8/parlance-app"

# Every grant the script should make, and nothing else: no Owner or Editor,
# Service Account User only on the gateway's own service account, and only
# builds of main may act as github-ci.
sort >"${work}/expected-grants" <<EOF
project projects/parlance-app/roles/ciFirebaseSetup serviceAccount:${CI_SA}
project roles/aiplatform.user serviceAccount:${RUNTIME_SA}
project roles/firebaseappdistro.admin serviceAccount:${CI_SA}
project roles/firebaseauth.viewer serviceAccount:${RUNTIME_SA}
project roles/run.admin serviceAccount:${CI_SA}
repository:parlance roles/artifactregistry.writer serviceAccount:${CI_SA}
service-account:${RUNTIME_SA} roles/iam.serviceAccountUser serviceAccount:${CI_SA}
service-account:${CI_SA} roles/iam.workloadIdentityUser ${MAIN_ONLY}
EOF

sort >"${work}/expected-apis" <<'EOF'
aiplatform.googleapis.com
artifactregistry.googleapis.com
cloudbilling.googleapis.com
cloudresourcemanager.googleapis.com
firebase.googleapis.com
firebaseappdistribution.googleapis.com
iam.googleapis.com
iamcredentials.googleapis.com
identitytoolkit.googleapis.com
run.googleapis.com
securetoken.googleapis.com
sts.googleapis.com
EOF

FIREBASE_ROLE_PERMISSIONS="firebase.clients.create,firebase.clients.get,firebase.clients.list,firebase.clients.update,firebase.projects.get,firebaseauth.configs.get,firebaseauth.configs.update,resourcemanager.projects.get"

# run_setup STATE_DIR [ARGS...]: runs the script against the fake gcloud with
# a fresh call log. The exit code goes to $status, the output to output.txt.
run_setup() {
  local dir="$1"
  shift
  mkdir -p "${dir}"
  : >"${dir}/calls.log"
  set +e
  env -u GOOGLE_CLOUD_PROJECT PATH="${here}/fakes:${PATH}" \
    FAKE_GCLOUD_STATE="${dir}" FAKE_SLEEP_LOG="${dir}/sleeps.log" \
    bash "${script}" "$@" >"${dir}/output.txt" 2>&1
  status=$?
  set -e
}

echo "== Fresh run, billing on"
dir="${work}/fresh"
before=${failures}
mkdir -p "${dir}" && : >"${dir}/billing-on"
run_setup "${dir}"
check "exits successfully" equals 0 "${status}"
check "turns on exactly the APIs the test build needs" \
  same_lines "${work}/expected-apis" <(sort -u "${dir}/enabled-apis")
for resource in pool provider sa-github-ci sa-gateway-runtime repo-parlance role-ciFirebaseSetup; do
  check "creates ${resource}" test -e "${dir}/resources/${resource}"
done
check "makes exactly the expected grants" \
  same_lines "${work}/expected-grants" <(sort -u "${dir}/grants")
check "never grants Service Account User project-wide" \
  lacks "${dir}/grants" "project roles/iam.serviceAccountUser"
check "never grants Owner or Editor" \
  bash -c '! grep -qE "roles/(owner|editor) " "$1"' _ "${dir}/grants"
check "gives the custom role only its listed permissions" \
  equals "${FIREBASE_ROLE_PERMISSIONS}" "$(<"${dir}/resources/role-ciFirebaseSetup")"
check "limits the identity provider to the repository and its owner's account ID" \
  contains "${dir}/resources/provider" "assertion.repository_owner_id == '362542827' && assertion.repository == 'Mr83nigma8/parlance-app'"
check "keeps the 5 newest images" \
  equals "5" "$(jq -r '.[] | select(.action.type == "Keep") | .mostRecentVersions.keepCount' "${dir}/cleanup-policy.json")"
check "checks billing before turning on any paid API" \
  equals "billing projects describe parlance-app --format=value(billingEnabled)" "$(sed -n 3p "${dir}/calls.log")"
check "hides the IAM policies gcloud prints" lacks "${dir}/output.txt" "bindings:"
check "prints the values for Claude" \
  contains "${dir}/output.txt" "GCP_WIF_PROVIDER=projects/871449109873/locations/global/workloadIdentityPools/github/providers/parlance-app"
check "prints the CI service account" contains "${dir}/output.txt" "GCP_CI_SERVICE_ACCOUNT=${CI_SA}"
show_output_if_failed "${before}" "${dir}/output.txt"

echo "== Second run, everything already exists"
before=${failures}
cp "${dir}/grants" "${work}/grants-after-first-run"
run_setup "${dir}"
check "exits successfully" equals 0 "${status}"
check "creates nothing new" bash -c '! grep -qE "( create | create-oidc )" "$1"' _ "${dir}/calls.log"
check "updates the custom role instead of creating it" contains "${dir}/calls.log" "iam roles update ciFirebaseSetup"
check "leaves the same grants in place" \
  same_lines "${work}/expected-grants" <(sort -u "${dir}/grants")
check "doesn't wait for anything" test ! -s "${dir}/sleeps.log"
show_output_if_failed "${before}" "${dir}/output.txt"

echo "== Upgrading from an earlier version that let every branch sign in"
dir="${work}/upgrade"
before=${failures}
mkdir -p "${dir}/resources" && : >"${dir}/billing-on"
for resource in pool provider sa-github-ci; do : >"${dir}/resources/${resource}"; done
echo "service-account:${CI_SA} roles/iam.workloadIdentityUser ${WHOLE_REPOSITORY}" >"${dir}/grants"
run_setup "${dir}"
check "exits successfully" equals 0 "${status}"
check "removes the grant to every branch" lacks "${dir}/grants" "${WHOLE_REPOSITORY}"
check "leaves exactly the expected grants" \
  same_lines "${work}/expected-grants" <(sort -u "${dir}/grants")
show_output_if_failed "${before}" "${dir}/output.txt"

echo "== Billing off"
dir="${work}/no-billing"
before=${failures}
run_setup "${dir}"
check "stops with an error" equals 1 "${status}"
check "tells the owner to move to the Blaze plan" contains "${dir}/output.txt" "Blaze"
check "suggests a budget alert" contains "${dir}/output.txt" "budget"
check "turns on only the free Cloud Billing API" \
  equals "cloudbilling.googleapis.com" "$(sort -u "${dir}/enabled-apis")"
check "creates nothing" bash -c '! grep -qE "( create | create-oidc )" "$1"' _ "${dir}/calls.log"
check "grants nothing" test ! -e "${dir}/grants"
show_output_if_failed "${before}" "${dir}/output.txt"

echo "== No project selected"
dir="${work}/no-project"
before=${failures}
mkdir -p "${dir}" && : >"${dir}/billing-on"
export FAKE_SELECTED_PROJECT=""
run_setup "${dir}"
unset FAKE_SELECTED_PROJECT
check "stops with an error" equals 1 "${status}"
check "explains how to name the project" contains "${dir}/output.txt" "No project is selected"
check "changes nothing" equals "1" "$(wc -l <"${dir}/calls.log" | tr -d ' ')"
show_output_if_failed "${before}" "${dir}/output.txt"

echo "== New service accounts take a while to be ready"
dir="${work}/slow-iam"
before=${failures}
mkdir -p "${dir}" && : >"${dir}/billing-on" && echo 3 >"${dir}/iam-not-ready"
run_setup "${dir}"
check "exits successfully" equals 0 "${status}"
check "waits and tries again" contains "${dir}/output.txt" "Trying again in 10 seconds"
check "waited three times" equals "3" "$(wc -l <"${dir}/sleeps.log" | tr -d ' ')"
check "still makes every grant" \
  same_lines "${work}/expected-grants" <(sort -u "${dir}/grants")
show_output_if_failed "${before}" "${dir}/output.txt"

echo "== A grant that keeps failing"
dir="${work}/broken-iam"
before=${failures}
mkdir -p "${dir}" && : >"${dir}/billing-on" && echo 100 >"${dir}/iam-not-ready"
run_setup "${dir}"
check "stops with an error" bash -c '(( $1 != 0 ))' _ "${status}"
check "shows Google Cloud's error on the last try" contains "${dir}/output.txt" "does not exist"
check "gives up after six tries" equals "5" "$(wc -l <"${dir}/sleeps.log" | tr -d ' ')"
show_output_if_failed "${before}" "${dir}/output.txt"

finish
