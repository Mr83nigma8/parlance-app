# shellcheck shell=bash
# shellcheck disable=SC2034  # the API hosts are used by the scripts that source this file
#
# Helpers for calling Google's REST APIs from GitHub Actions with the
# short-lived access token that google-github-actions/auth mints through
# Workload Identity Federation. Sourced by the infra scripts, not run.
#
# Needs: curl, jq, and GOOGLE_ACCESS_TOKEN in the environment.

# Google's API hosts. Only the infra tests change these, to point at a local
# fake; CI always uses Google's.
FIREBASE_API="${FIREBASE_API:-https://firebase.googleapis.com}"
IDENTITY_TOOLKIT_API="${IDENTITY_TOOLKIT_API:-https://identitytoolkit.googleapis.com}"
APP_DISTRIBUTION_API="${APP_DISTRIBUTION_API:-https://firebaseappdistribution.googleapis.com}"

API_STATUS=""   # HTTP status of the last call ("000" if there was no answer)
API_BODY=""     # response body of the last call
API_TMP=""

die() {
  echo "ERROR: $*" >&2
  exit 1
}

# Sets up a private folder for responses, and gives curl the token in a file,
# so it never appears on a command line.
api_init() {
  [[ -n "${GOOGLE_ACCESS_TOKEN:-}" ]] || die "GOOGLE_ACCESS_TOKEN isn't set: sign in to Google Cloud first."
  API_TMP="$(mktemp -d)"
  trap 'rm -rf "${API_TMP}"' EXIT
  ( umask 077 && printf 'Authorization: Bearer %s\n' "${GOOGLE_ACCESS_TOKEN}" >"${API_TMP}/auth-header" )
}

# api METHOD URL [JSON_BODY]: one call, retried up to 3 times while Google
# answers with a temporary error. Sets API_STATUS and API_BODY.
api() {
  local method="$1" url="$2" body="${3-}" attempt
  local args=(--silent --show-error --request "${method}"
    --header "@${API_TMP}/auth-header"
    --output "${API_TMP}/response" --write-out '%{http_code}')
  if [[ -n "${body}" ]]; then
    args+=(--header "Content-Type: application/json" --data-binary "${body}")
  fi
  for attempt in 1 2 3; do
    rm -f "${API_TMP}/response"
    API_STATUS="$(curl "${args[@]}" "${url}")" || API_STATUS="000"
    API_BODY="$(cat "${API_TMP}/response" 2>/dev/null || true)"
    case "${API_STATUS}" in
      000 | 429 | 500 | 502 | 503 | 504) ;;
      *) return 0 ;;
    esac
    if (( attempt < 3 )); then
      echo "    Google answered ${API_STATUS}; trying again in 5 seconds..." >&2
      sleep 5
    fi
  done
}

api_succeeded() { [[ "${API_STATUS}" == 2* ]]; }

# The error message in a failed response, if there is one.
api_error() {
  jq -r '.error.message // empty' <<<"${API_BODY}" 2>/dev/null || true
}

# api_ok DESCRIPTION METHOD URL [JSON_BODY]: like api, but stops the script
# with Google's error unless the call succeeded.
api_ok() {
  local description="$1"
  shift
  api "$@"
  if ! api_succeeded; then
    die "Couldn't ${description} (HTTP ${API_STATUS}): $(api_error)"
  fi
}

# wait_for_operation DESCRIPTION OPERATION_URL [TRIES [SECONDS]]: polls a
# long-running operation until it's done. Leaves the finished operation in
# API_BODY, and stops the script if the operation failed or took too long.
wait_for_operation() {
  local description="$1" url="$2" tries="${3:-60}" pause="${4:-2}" attempt
  for (( attempt = 1; attempt <= tries; attempt++ )); do
    api_ok "check on: ${description}" GET "${url}"
    if [[ "$(jq -r '.done // false' <<<"${API_BODY}")" == "true" ]]; then
      if jq -e '.error' <<<"${API_BODY}" >/dev/null; then
        die "Couldn't ${description}: $(jq -r '.error.message // "unknown error"' <<<"${API_BODY}")"
      fi
      return 0
    fi
    sleep "${pause}"
  done
  die "Timed out waiting to ${description}."
}

# android_app_id PACKAGE_NAME APPS_JSON: the Firebase app ID registered for
# a package name, or nothing. APPS_JSON is a Firebase Management API
# androidApps list response.
android_app_id() {
  jq -r --arg package "$1" \
    '[.apps[]? | select(.packageName == $package and (.state // "ACTIVE") != "DELETED")][0].appId // empty' \
    <<<"$2"
}

# list_android_apps PROJECT_ID: leaves the project's Android apps in API_BODY.
list_android_apps() {
  api_ok "list the Firebase Android apps" GET \
    "${FIREBASE_API}/v1beta1/projects/$1/androidApps?pageSize=100"
}
