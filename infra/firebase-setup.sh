#!/usr/bin/env bash
# Prepares Firebase for the concept test build. Run from the repository root
# by .github/workflows/firebase-setup.yml, signed in as github-ci through
# Workload Identity Federation. It:
#   1. registers the four Android apps in Firebase if they're missing,
#   2. adds the test signing key's SHA-1 and SHA-256 fingerprints to the two
#      test apps (computed here from android/app/test-signing.p12),
#   3. turns on Anonymous sign-in,
#   4. creates the App Distribution tester group "testers",
#   5. writes android/app/google-services.json with all four apps.
# Running it again is safe: anything already in place is left as it is.
#
# Needs: GOOGLE_ACCESS_TOKEN (from google-github-actions/auth), curl, jq and
# openssl.

set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=infra/lib/google-api.sh
source "${here}/lib/google-api.sh"

PROJECT_ID="${GCP_PROJECT_ID:-parlance-app}"
PROJECT_NUMBER="${GCP_PROJECT_NUMBER:-871449109873}"
KEYSTORE="${TEST_KEYSTORE:-android/app/test-signing.p12}"
# The test key's password is public (android/app/build.gradle.kts): the key
# only signs test builds and can't publish to Google Play.
KEYSTORE_PASSWORD="parlance-test"
OUTPUT="${GOOGLE_SERVICES_JSON:-android/app/google-services.json}"
TESTER_GROUP="testers"

# Package name | name shown in the Firebase console | signed with the test key?
APPS=(
  "app.parlance.debug|Parlance test build|yes"
  "app.parlance.full.debug|Parlance Full test build|yes"
  "app.parlance|Parlance|no"
  "app.parlance.full|Parlance Full|no"
)

owner_steps=()   # things only the owner can do in the Firebase console

# fingerprint sha1|sha256: the test key's certificate fingerprint, in
# lowercase hex without colons.
fingerprint() {
  local pem
  pem="$(openssl pkcs12 -in "${KEYSTORE}" -passin "pass:${KEYSTORE_PASSWORD}" -nokeys -clcerts 2>/dev/null)" \
    || die "Couldn't read the test key in ${KEYSTORE}."
  openssl x509 -noout -fingerprint "-$1" <<<"${pem}" | sed 's/^.*=//; s/://g' | tr 'A-F' 'a-f'
}

api_init

echo "1/5 Reading the test key's fingerprints from ${KEYSTORE}..."
sha1="$(fingerprint sha1)"
sha256="$(fingerprint sha256)"
[[ "${sha1}" =~ ^[0-9a-f]{40}$ && "${sha256}" =~ ^[0-9a-f]{64}$ ]] \
  || die "The test key's fingerprints don't look right."
echo "    SHA-1   ${sha1}"
echo "    SHA-256 ${sha256}"

echo "2/5 Registering the Android apps..."
list_android_apps "${PROJECT_ID}"
apps_json="${API_BODY}"
for entry in "${APPS[@]}"; do
  IFS='|' read -r package display_name _ <<<"${entry}"
  if [[ -n "$(android_app_id "${package}" "${apps_json}")" ]]; then
    echo "    ${package}: already registered"
    continue
  fi
  api_ok "register ${package}" POST "${FIREBASE_API}/v1beta1/projects/${PROJECT_ID}/androidApps" \
    "$(jq -cn --arg p "${package}" --arg d "${display_name}" '{packageName: $p, displayName: $d}')"
  operation="$(jq -r '.name' <<<"${API_BODY}")"
  wait_for_operation "register ${package}" "${FIREBASE_API}/v1beta1/${operation}"
  echo "    ${package}: registered"
done
list_android_apps "${PROJECT_ID}"
apps_json="${API_BODY}"

echo "3/5 Adding the test key's fingerprints to the test apps..."
for entry in "${APPS[@]}"; do
  IFS='|' read -r package _ test_key <<<"${entry}"
  [[ "${test_key}" == "yes" ]] || continue
  app_id="$(android_app_id "${package}" "${apps_json}")"
  [[ -n "${app_id}" ]] || die "${package} is missing after registration."
  sha_url="${FIREBASE_API}/v1beta1/projects/${PROJECT_ID}/androidApps/${app_id}/sha"
  api_ok "read the fingerprints of ${package}" GET "${sha_url}"
  existing="$(jq -c '[.certificates[]?.shaHash | ascii_downcase | gsub(":"; "")]' <<<"${API_BODY}")"
  for pair in "SHA_1:${sha1}" "SHA_256:${sha256}"; do
    cert_type="${pair%%:*}"
    hash="${pair#*:}"
    if jq -e --arg h "${hash}" 'any(.[]; . == $h)' <<<"${existing}" >/dev/null; then
      echo "    ${package}: ${cert_type} already added"
    else
      api_ok "add the ${cert_type} fingerprint to ${package}" POST "${sha_url}" \
        "$(jq -cn --arg h "${hash}" --arg t "${cert_type}" '{shaHash: $h, certType: $t}')"
      echo "    ${package}: ${cert_type} added"
    fi
  done
done

echo "4/5 Turning on Anonymous sign-in and the tester group..."
auth_config_url="${IDENTITY_TOOLKIT_API}/admin/v2/projects/${PROJECT_ID}/config"
api GET "${auth_config_url}"
if api_succeeded && [[ "$(jq -r '.signIn.anonymous.enabled // false' <<<"${API_BODY}")" == "true" ]]; then
  echo "    Anonymous sign-in: already on"
elif api_succeeded || [[ "${API_STATUS}" == "404" ]]; then
  api PATCH "${auth_config_url}?updateMask=signIn.anonymous.enabled" \
    '{"signIn":{"anonymous":{"enabled":true}}}'
  if api_succeeded; then
    echo "    Anonymous sign-in: turned on"
  elif [[ "${API_STATUS}" == "404" ]]; then
    # Firebase Authentication hasn't been started in this project yet.
    echo "    Anonymous sign-in: Firebase Authentication isn't started yet"
    owner_steps+=("In the Firebase console, open Build > Authentication and click Get started. Then, under Sign-in method, choose Anonymous, switch it on and save. (Or run this workflow again afterwards.)")
  else
    die "Couldn't turn on Anonymous sign-in (HTTP ${API_STATUS}): $(api_error)"
  fi
else
  die "Couldn't read the sign-in settings (HTTP ${API_STATUS}): $(api_error)"
fi

group_url="${APP_DISTRIBUTION_API}/v1/projects/${PROJECT_NUMBER}/groups"
api GET "${group_url}/${TESTER_GROUP}"
if api_succeeded; then
  echo "    Tester group '${TESTER_GROUP}': already there"
elif [[ "${API_STATUS}" == "404" ]]; then
  api_ok "create the tester group" POST "${group_url}?groupId=${TESTER_GROUP}" '{"displayName":"Testers"}'
  echo "    Tester group '${TESTER_GROUP}': created"
else
  die "Couldn't check the tester group (HTTP ${API_STATUS}): $(api_error)"
fi

echo "5/5 Writing ${OUTPUT}..."
configs=()
for entry in "${APPS[@]}"; do
  IFS='|' read -r package _ _ <<<"${entry}"
  app_id="$(android_app_id "${package}" "${apps_json}")"
  api_ok "download the config of ${package}" GET \
    "${FIREBASE_API}/v1beta1/projects/${PROJECT_ID}/androidApps/${app_id}/config"
  config_file="${API_TMP}/config-${package}.json"
  jq -r '.configFileContents' <<<"${API_BODY}" | base64 --decode >"${config_file}"
  configs+=("${config_file}")
done
# One file for every app: each download holds the project's details and at
# least its own app's entry. Entries are kept once each, sorted by package.
jq -s '{
    project_info: .[0].project_info,
    client: ([.[].client[]] | unique_by(.client_info.android_client_info.package_name)),
    configuration_version: (.[0].configuration_version // "1")
  }' "${configs[@]}" >"${API_TMP}/google-services.json"
for entry in "${APPS[@]}"; do
  IFS='|' read -r package _ _ <<<"${entry}"
  jq -e --arg p "${package}" 'any(.client[]; .client_info.android_client_info.package_name == $p)' \
    "${API_TMP}/google-services.json" >/dev/null || die "The config file has no entry for ${package}."
done
mkdir -p "$(dirname "${OUTPUT}")"
cp "${API_TMP}/google-services.json" "${OUTPUT}"

summary="${GITHUB_STEP_SUMMARY:-/dev/null}"
{
  echo
  echo "Firebase app IDs (not secret):"
  for entry in "${APPS[@]}"; do
    IFS='|' read -r package _ _ <<<"${entry}"
    echo "- ${package}: $(android_app_id "${package}" "${apps_json}")"
  done
} | tee -a "${summary}"

if (( ${#owner_steps[@]} > 0 )); then
  {
    echo
    echo "Almost done. One step needs the owner in the Firebase console:"
    for step in "${owner_steps[@]}"; do
      echo "- ${step}"
    done
  } | tee -a "${summary}"
  exit 1
fi
echo
echo "Firebase is ready." | tee -a "${summary}"
