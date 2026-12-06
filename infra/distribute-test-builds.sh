#!/usr/bin/env bash
# Sends test builds to the App Distribution tester group "testers". Run by
# .github/workflows/android.yml on main, signed in as github-ci through
# Workload Identity Federation.
#
# Usage: distribute-test-builds.sh "RELEASE NOTES" PACKAGE=APK [PACKAGE=APK...]
#   e.g. distribute-test-builds.sh "Commit abc1234" app.parlance.debug=Parlance-test.apk
#
# Needs: GOOGLE_ACCESS_TOKEN (from google-github-actions/auth), curl and jq.

set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=infra/lib/google-api.sh
source "${here}/lib/google-api.sh"

PROJECT_ID="${GCP_PROJECT_ID:-parlance-app}"
PROJECT_NUMBER="${GCP_PROJECT_NUMBER:-871449109873}"
TESTER_GROUP="testers"

(( $# >= 2 )) || die "Usage: distribute-test-builds.sh \"RELEASE NOTES\" PACKAGE=APK [PACKAGE=APK...]"
release_notes="$1"
shift

# upload_apk APP_ID APK: uploads one build. Leaves the finished upload
# operation in API_BODY.
upload_apk() {
  local app_id="$1" apk="$2"
  API_STATUS="$(curl --silent --show-error --request POST \
    --header "@${API_TMP}/auth-header" \
    --header "X-Goog-Upload-Protocol: raw" \
    --header "X-Goog-Upload-File-Name: $(basename "${apk}")" \
    --header "Content-Type: application/octet-stream" \
    --data-binary "@${apk}" \
    --output "${API_TMP}/response" --write-out '%{http_code}' \
    "${APP_DISTRIBUTION_API}/upload/v1/projects/${PROJECT_NUMBER}/apps/${app_id}/releases:upload")" \
    || API_STATUS="000"
  API_BODY="$(cat "${API_TMP}/response" 2>/dev/null || true)"
}

api_init
list_android_apps "${PROJECT_ID}"
apps_json="${API_BODY}"

for pair in "$@"; do
  package="${pair%%=*}"
  apk="${pair#*=}"
  [[ -f "${apk}" ]] || die "There's no build at ${apk}."
  app_id="$(android_app_id "${package}" "${apps_json}")"
  [[ -n "${app_id}" ]] \
    || die "Firebase doesn't know ${package} yet. Run the Firebase setup workflow first (Actions > Firebase setup)."

  echo "Uploading ${apk} for ${package}..."
  upload_apk "${app_id}" "${apk}"
  if [[ "${API_STATUS}" == "404" ]]; then
    die "App Distribution couldn't find ${package}. In the Firebase console, open App Distribution, choose ${package} and click Get started, then run this job again."
  fi
  api_succeeded || die "Couldn't upload ${apk} (HTTP ${API_STATUS}): $(api_error)"
  operation="$(jq -r '.name' <<<"${API_BODY}")"
  wait_for_operation "process ${apk}" "${APP_DISTRIBUTION_API}/v1/${operation}" 60 5
  release="$(jq -r '.response.release.name // empty' <<<"${API_BODY}")"
  [[ -n "${release}" ]] || die "App Distribution didn't return a release for ${apk}."
  version="$(jq -r '.response.release | "\(.displayVersion // "?") (\(.buildVersion // "?"))"' <<<"${API_BODY}")"
  result="$(jq -r '.response.result // "RELEASE_CREATED"' <<<"${API_BODY}")"

  api_ok "add release notes to ${package} ${version}" PATCH \
    "${APP_DISTRIBUTION_API}/v1/${release}?updateMask=release_notes.text" \
    "$(jq -cn --arg name "${release}" --arg text "${release_notes}" '{name: $name, releaseNotes: {text: $text}}')"
  api_ok "send ${package} ${version} to the ${TESTER_GROUP} group" POST \
    "${APP_DISTRIBUTION_API}/v1/${release}:distribute" \
    "$(jq -cn --arg group "${TESTER_GROUP}" '{groupAliases: [$group]}')"
  if [[ "${result}" == "RELEASE_UNMODIFIED" ]]; then
    echo "    ${package} ${version}: this exact build was uploaded before; sent to '${TESTER_GROUP}' again"
  else
    echo "    ${package} ${version}: sent to '${TESTER_GROUP}'"
  fi
done
