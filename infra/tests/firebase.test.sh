#!/usr/bin/env bash
# Tests infra/firebase-setup.sh and infra/distribute-test-builds.sh against
# fake_google_apis.py, a local fake of the Google APIs they call (no network
# access): a first run, a second run, Authentication not started, a missing
# token, temporary errors, and sending builds to testers.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=infra/tests/lib.sh
source "${here}/lib.sh"
root="$(cd "${here}/../.." && pwd)"
work="$(mktemp -d)"
server_pid=""
cleanup() {
  if [[ -n "${server_pid}" ]]; then kill "${server_pid}" 2>/dev/null || true; fi
  rm -rf "${work}"
}
trap cleanup EXIT

# The test key's fingerprints, worked out separately with keytool.
EXPECTED_SHA1="336cbeea09c19a4719fe8961ac80506724ee37e0"
EXPECTED_SHA256="7931477e4a090e809fefa378888d0e953d52787d79588da41c0e1cd8dd61a133"
SEEDED_APP="1:871449109873:android:seeded"
TEST_APPS=(app.parlance.debug app.parlance.full.debug)
ALL_APPS=(app.parlance app.parlance.debug app.parlance.full app.parlance.full.debug)

state="${work}/state.json"
output_json="${work}/google-services.json"

python3 "${here}/fake_google_apis.py" "${state}" "${work}/port" &
server_pid=$!
# The state file must exist before the first request; the port file appears
# once the fake is listening.
echo '{}' >"${state}"
for _ in $(seq 100); do
  [[ -s "${work}/port" ]] && break
  sleep 0.1
done
[[ -s "${work}/port" ]] || { echo "The fake Google APIs didn't start."; exit 1; }
base="http://127.0.0.1:$(<"${work}/port")"

# set_state JQ_FILTER: changes the fake's state and clears its request log.
set_state() {
  jq "$1 | .requests = []" "${state}" >"${state}.new" && mv "${state}.new" "${state}"
}
q() { jq -r "$1" "${state}"; }   # reads the fake's state

# run OUTPUT_FILE SCRIPT [ARGS...]: runs a script against the fake. The exit
# code goes to $status.
run() {
  local out="$1"
  shift
  set +e
  env PATH="${here}/fakes:${PATH}" FAKE_SLEEP_LOG="${work}/sleeps.log" \
    GOOGLE_ACCESS_TOKEN="${TOKEN-test-access-token}" \
    FIREBASE_API="${base}/firebase" IDENTITY_TOOLKIT_API="${base}/identitytoolkit" \
    APP_DISTRIBUTION_API="${base}/appdistribution" \
    TEST_KEYSTORE="${root}/android/app/test-signing.p12" GOOGLE_SERVICES_JSON="${output_json}" \
    GITHUB_STEP_SUMMARY="${work}/summary.md" \
    bash "$@" >"${out}" 2>&1
  status=$?
  set -e
}

certs_of() {   # PACKAGE: the app's certificates as "TYPE HASH" lines
  jq -r --arg p "$1" \
    '(.apps[] | select(.packageName == $p) | .appId) as $id | .certificates[$id][]? | "\(.certType) \(.shaHash)"' \
    "${state}"
}

echo "== First run: one test app already registered with its SHA-1"
before=${failures}
out="${work}/first.txt"
cat >"${state}" <<EOF
{
  "apps": [{"name": "projects/parlance-app/androidApps/${SEEDED_APP}", "appId": "${SEEDED_APP}",
            "displayName": "Parlance test build", "projectId": "parlance-app",
            "packageName": "app.parlance.debug", "state": "ACTIVE"}],
  "certificates": {"${SEEDED_APP}": [{"name": "projects/parlance-app/androidApps/${SEEDED_APP}/sha/old",
                   "shaHash": "33:6C:BE:EA:09:C1:9A:47:19:FE:89:61:AC:80:50:67:24:EE:37:E0", "certType": "SHA_1"}]},
  "operations": {}, "auth_started": true, "anonymous_enabled": false, "groups": [],
  "releases": {}, "requests": []
}
EOF
run "${out}" "${root}/infra/firebase-setup.sh"
check "exits successfully" equals 0 "${status}"
check "reads the test key's SHA-1" contains "${out}" "SHA-1   ${EXPECTED_SHA1}"
check "reads the test key's SHA-256" contains "${out}" "SHA-256 ${EXPECTED_SHA256}"
check "registers the three missing apps" equals 3 "$(q '[.requests[] | select(. == "POST /firebase/v1beta1/projects/parlance-app/androidApps")] | length')"
check "ends with all four apps" equals "${ALL_APPS[*]}" "$(q '[.apps[].packageName] | sort | join(" ")')"
check "keeps the existing app's ID" equals "app.parlance.debug" \
  "$(q ".apps[] | select(.appId == \"${SEEDED_APP}\") | .packageName")"
for package in "${TEST_APPS[@]}"; do
  check "${package} has the SHA-1 once" equals 1 "$(certs_of "${package}" | grep -c '^SHA_1 ')"
  check "${package} has the SHA-256" contains <(certs_of "${package}") "SHA_256 ${EXPECTED_SHA256}"
done
check "adds the SHA-1 to the newly registered test app" contains <(certs_of app.parlance.full.debug) "SHA_1 ${EXPECTED_SHA1}"
for package in app.parlance app.parlance.full; do
  check "${package} (signed by Play, not the test key) gets no fingerprints" equals "" "$(certs_of "${package}")"
done
check "turns on Anonymous sign-in" equals true "$(q '.anonymous_enabled')"
check "creates the testers group" equals "testers" "$(q '.groups | join(",")')"
check "writes one config entry per app, sorted" equals "${ALL_APPS[*]}" \
  "$(jq -r '[.client[].client_info.android_client_info.package_name] | join(" ")' "${output_json}")"
check "the config names the project" equals "parlance-app" "$(jq -r '.project_info.project_id' "${output_json}")"
check "lists the app IDs in the job summary" contains "${work}/summary.md" "app.parlance.full.debug: 1:871449109873:android:"
check "never prints the access token" lacks "${out}" "test-access-token"
show_output_if_failed "${before}" "${out}"

echo "== Second run: everything is in place"
before=${failures}
out="${work}/second.txt"
cp "${output_json}" "${work}/first-google-services.json"
set_state '.'
run "${out}" "${root}/infra/firebase-setup.sh"
check "exits successfully" equals 0 "${status}"
check "changes nothing in Firebase" equals 0 "$(q '[.requests[] | select(startswith("GET ") | not)] | length')"
check "writes the same config file" cmp -s "${work}/first-google-services.json" "${output_json}"
show_output_if_failed "${before}" "${out}"

echo "== Firebase Authentication not started yet"
before=${failures}
out="${work}/no-auth.txt"
rm -f "${output_json}"
set_state '.auth_started = false | .anonymous_enabled = false'
run "${out}" "${root}/infra/firebase-setup.sh"
check "fails so the coordinator notices" equals 1 "${status}"
check "tells the owner what to click" contains "${out}" "Authentication and click Get started"
check "still writes the config file" test -s "${output_json}"
show_output_if_failed "${before}" "${out}"

echo "== Google has a temporary outage"
before=${failures}
out="${work}/outage.txt"
: >"${work}/sleeps.log"
set_state '.auth_started = true | .anonymous_enabled = true | .fail_next = 2'
run "${out}" "${root}/infra/firebase-setup.sh"
check "exits successfully" equals 0 "${status}"
check "waits and tries again" contains "${out}" "Google answered 503; trying again"
check "waited twice" equals 2 "$(wc -l <"${work}/sleeps.log" | tr -d ' ')"
show_output_if_failed "${before}" "${out}"

echo "== No access token"
before=${failures}
out="${work}/no-token.txt"
set_state '.'
TOKEN=""
run "${out}" "${root}/infra/firebase-setup.sh"
unset TOKEN
check "stops with an error" equals 1 "${status}"
check "explains the sign-in is missing" contains "${out}" "GOOGLE_ACCESS_TOKEN isn't set"
check "calls nothing" equals 0 "$(q '.requests | length')"
show_output_if_failed "${before}" "${out}"

echo "== Sending both test builds to the testers"
before=${failures}
out="${work}/distribute.txt"
head -c 2048 /dev/urandom >"${work}/Parlance-test.apk"
head -c 4096 /dev/urandom >"${work}/Parlance-Full-test.apk"
set_state '.'
run "${out}" "${root}/infra/distribute-test-builds.sh" "Test build from commit abc1234" \
  "app.parlance.debug=${work}/Parlance-test.apk" "app.parlance.full.debug=${work}/Parlance-Full-test.apk"
check "exits successfully" equals 0 "${status}"
check "uploads two builds" equals 2 "$(q '.releases | length')"
check "uploads each file whole" equals "2048 4096" "$(q '[.releases[].bytes] | sort | map(tostring) | join(" ")')"
check "sends each to the testers group" equals "testers testers" "$(q '[.releases[].distributedTo[]] | join(" ")')"
check "adds the release notes" equals "Test build from commit abc1234" "$(q '[.releases[].releaseNotes.text] | unique | join("|")')"
check "uploads to the right apps" equals "app.parlance.debug app.parlance.full.debug" \
  "$(jq -r '[.releases[].name | split("/")[3]] as $ids
        | [.apps[] | select(.appId as $a | $ids | any(. == $a)) | .packageName] | sort | join(" ")' "${state}")"
show_output_if_failed "${before}" "${out}"

echo "== A package Firebase doesn't know"
before=${failures}
out="${work}/unknown.txt"
set_state '.'
run "${out}" "${root}/infra/distribute-test-builds.sh" "notes" "app.parlance.other=${work}/Parlance-test.apk"
check "stops with an error" equals 1 "${status}"
check "points to the Firebase setup workflow" contains "${out}" "Run the Firebase setup workflow first"
check "uploads nothing" equals 0 "$(q '[.requests[] | select(contains("releases:upload"))] | length')"
show_output_if_failed "${before}" "${out}"

echo "== App Distribution not started for the app"
before=${failures}
out="${work}/not-started.txt"
set_state '.appdistribution_started = false'
run "${out}" "${root}/infra/distribute-test-builds.sh" "notes" "app.parlance.debug=${work}/Parlance-test.apk"
check "stops with an error" equals 1 "${status}"
check "tells the owner what to click" contains "${out}" "click Get started"
show_output_if_failed "${before}" "${out}"

finish
