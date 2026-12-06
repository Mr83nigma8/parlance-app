#!/usr/bin/env python3
"""TEST FAKE: a local stand-in for the Google APIs that infra/firebase-setup.sh
and infra/distribute-test-builds.sh call. Used only by
infra/tests/firebase.test.sh; it never contacts Google.

It serves only the calls those scripts make, with the same paths and
response shapes, under three prefixes that the scripts' API host settings
point at: /firebase (Firebase Management API), /identitytoolkit (Identity
Toolkit admin API) and /appdistribution (App Distribution API).

Usage: fake_google_apis.py STATE_FILE PORT_FILE
The state lives in STATE_FILE (JSON), so tests can set it up and inspect it.
The chosen port is written to PORT_FILE once the server is listening.
"""

import base64
import json
import re
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlsplit

TOKEN = "test-access-token"
PROJECT_ID = "parlance-app"
PROJECT_NUMBER = "871449109873"

STATE_FILE, PORT_FILE = sys.argv[1], sys.argv[2]


class ApiError(Exception):
    def __init__(self, status, message, reason):
        super().__init__(message)
        self.status, self.message, self.reason = status, message, reason


def not_found(what):
    return ApiError(404, f"{what} not found (fake)", "NOT_FOUND")


def bad_request(why):
    return ApiError(400, f"{why} (fake)", "INVALID_ARGUMENT")


def next_id(state, prefix):
    state["counter"] = state.get("counter", 0) + 1
    return f"{prefix}{state['counter']}"


def find_app(state, app_id):
    for app in state["apps"]:
        if app["appId"] == app_id:
            return app
    raise not_found(f"App {app_id}")


def config_file(app):
    """A google-services.json holding the project and this one app."""
    return {
        "project_info": {
            "project_number": PROJECT_NUMBER,
            "project_id": PROJECT_ID,
            "storage_bucket": f"{PROJECT_ID}.firebasestorage.app",
        },
        "client": [
            {
                "client_info": {
                    "mobilesdk_app_id": app["appId"],
                    "android_client_info": {"package_name": app["packageName"]},
                },
                "oauth_client": [],
                "api_key": [{"current_key": "fake-api-key-for-tests"}],
                "services": {"appinvite_service": {"other_platform_oauth_client": []}},
            }
        ],
        "configuration_version": "1",
    }


# --- Firebase Management API (/firebase/v1beta1/...) -----------------------

def android_apps(state, method, body, _query):
    if method == "GET":
        apps = [a for a in state["apps"] if a.get("state") != "DELETED"]
        return {"apps": apps} if apps else {}
    if method == "POST":
        package = body.get("packageName", "")
        if not re.fullmatch(r"[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+", package):
            raise bad_request("packageName is invalid")
        if any(a["packageName"] == package for a in state["apps"]):
            raise ApiError(409, "Requested entity already exists (fake)", "ALREADY_EXISTS")
        app_id = f"1:{PROJECT_NUMBER}:android:{next_id(state, 'a')}"
        app = {
            "name": f"projects/{PROJECT_ID}/androidApps/{app_id}",
            "appId": app_id,
            "displayName": body.get("displayName", ""),
            "projectId": PROJECT_ID,
            "packageName": package,
            "state": "ACTIVE",
        }
        state["apps"].append(app)
        operation = f"operations/workflows/{next_id(state, 'op')}"
        state["operations"][operation] = {"name": operation, "done": True, "response": app}
        return {"name": operation}  # not done yet: the script must poll
    raise not_found("Method")


def firebase_operation(state, method, _body, _query, name):
    if method != "GET" or name not in state["operations"]:
        raise not_found(f"Operation {name}")
    return state["operations"][name]


def sha_certificates(state, method, body, _query, app_id):
    app = find_app(state, app_id)
    certs = state["certificates"].setdefault(app_id, [])
    if method == "GET":
        return {"certificates": certs} if certs else {}
    if method == "POST":
        sha, cert_type = body.get("shaHash", ""), body.get("certType", "")
        expected_type = {40: "SHA_1", 64: "SHA_256"}.get(len(sha))
        if not re.fullmatch(r"[0-9a-f]+", sha) or cert_type != expected_type:
            raise bad_request("shaHash or certType is invalid")
        cert = {"name": f"{app['name']}/sha/{next_id(state, 's')}", "shaHash": sha, "certType": cert_type}
        certs.append(cert)
        return cert
    raise not_found("Method")


def app_config(state, method, _body, _query, app_id):
    if method != "GET":
        raise not_found("Method")
    app = find_app(state, app_id)
    contents = base64.b64encode(json.dumps(config_file(app)).encode()).decode()
    return {"configFilename": "google-services.json", "configFileContents": contents}


# --- Identity Toolkit admin API (/identitytoolkit/admin/v2/...) -----------

def auth_config(state, method, body, query):
    if not state.get("auth_started", True):
        raise ApiError(404, "CONFIGURATION_NOT_FOUND", "NOT_FOUND")
    if method == "PATCH":
        if query.get("updateMask") != ["signIn.anonymous.enabled"]:
            raise bad_request("updateMask must name only signIn.anonymous.enabled")
        state["anonymous_enabled"] = bool(body["signIn"]["anonymous"]["enabled"])
    elif method != "GET":
        raise not_found("Method")
    return {
        "name": f"projects/{PROJECT_ID}/config",
        "signIn": {"anonymous": {"enabled": state.get("anonymous_enabled", False)}},
    }


# --- App Distribution API (/appdistribution/...) ---------------------------

def groups(state, method, body, query):
    if method != "POST":
        raise not_found("Method")
    alias = query.get("groupId", [""])[0]
    if not re.fullmatch(r"[a-z0-9-]{4,63}", alias) or not body.get("displayName"):
        raise bad_request("groupId or displayName is invalid")
    if alias in state["groups"]:
        raise ApiError(409, "Group already exists (fake)", "ALREADY_EXISTS")
    state["groups"].append(alias)
    return {"name": f"projects/{PROJECT_NUMBER}/groups/{alias}", "displayName": body["displayName"]}


def group(state, method, _body, _query, alias):
    if method != "GET" or alias not in state["groups"]:
        raise not_found(f"Group {alias}")
    return {"name": f"projects/{PROJECT_NUMBER}/groups/{alias}"}


def upload(state, _method, raw, headers, app_id):
    find_app(state, app_id)
    if not state.get("appdistribution_started", True):
        raise not_found(f"App {app_id}")
    file_name = headers.get("X-Goog-Upload-File-Name", "")
    if headers.get("X-Goog-Upload-Protocol") != "raw" or not file_name or not raw:
        raise bad_request("expected a raw upload with a file name")
    release = f"projects/{PROJECT_NUMBER}/apps/{app_id}/releases/{next_id(state, 'r')}"
    state["releases"][release] = {
        "name": release,
        "displayVersion": "0.1.0",
        "buildVersion": "1",
        "fileName": file_name,
        "bytes": len(raw),
        "distributedTo": [],
    }
    operation = f"projects/{PROJECT_NUMBER}/apps/{app_id}/releases/-/operations/{next_id(state, 'u')}"
    state["operations"][operation] = {
        "name": operation,
        "done": True,
        "response": {"result": "RELEASE_CREATED", "release": state["releases"][release]},
    }
    return {"name": operation}


def release_notes(state, method, body, query, release):
    if method != "PATCH" or release not in state["releases"]:
        raise not_found(f"Release {release}")
    if query.get("updateMask") != ["release_notes.text"] or body.get("name") != release:
        raise bad_request("expected updateMask=release_notes.text and the release name")
    state["releases"][release]["releaseNotes"] = body["releaseNotes"]
    return state["releases"][release]


def distribute(state, method, body, _query, release):
    if method != "POST" or release not in state["releases"]:
        raise not_found(f"Release {release}")
    aliases = body.get("groupAliases", [])
    if not aliases or any(alias not in state["groups"] for alias in aliases):
        raise bad_request("unknown tester group")
    state["releases"][release]["distributedTo"].extend(aliases)
    return {}


ROUTES = [
    (r"/firebase/v1beta1/projects/parlance-app/androidApps", android_apps),
    (r"/firebase/v1beta1/(operations/.+)", firebase_operation),
    (r"/firebase/v1beta1/projects/parlance-app/androidApps/([^/]+)/sha", sha_certificates),
    (r"/firebase/v1beta1/projects/parlance-app/androidApps/([^/]+)/config", app_config),
    (r"/identitytoolkit/admin/v2/projects/parlance-app/config", auth_config),
    (r"/appdistribution/v1/projects/871449109873/groups", groups),
    (r"/appdistribution/v1/projects/871449109873/groups/([^/]+)", group),
    (r"/appdistribution/v1/(projects/[^/]+/apps/[^/]+/releases/-/operations/[^/]+)", firebase_operation),
    (r"/appdistribution/v1/(projects/[^/]+/apps/[^/]+/releases/[^/:]+)", release_notes),
    (r"/appdistribution/v1/(projects/[^/]+/apps/[^/]+/releases/[^/:]+):distribute", distribute),
]
UPLOAD_ROUTE = r"/appdistribution/upload/v1/projects/871449109873/apps/([^/]+)/releases:upload"


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_args):
        pass  # keep test output quiet

    def do_GET(self):
        self.handle_call("GET")

    def do_POST(self):
        self.handle_call("POST")

    def do_PATCH(self):
        self.handle_call("PATCH")

    def send_json(self, status, body):
        data = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def handle_call(self, method):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b""
        url = urlsplit(self.path)
        query = parse_qs(url.query)
        with open(STATE_FILE, encoding="utf-8") as f:
            state = json.load(f)
        state["requests"].append(f"{method} {url.path}")
        try:
            if self.headers.get("Authorization") != f"Bearer {TOKEN}":
                raise ApiError(401, "Request had invalid authentication credentials (fake)", "UNAUTHENTICATED")
            if state.get("fail_next", 0) > 0:  # a temporary outage, for retry tests
                state["fail_next"] -= 1
                raise ApiError(503, "The service is currently unavailable (fake)", "UNAVAILABLE")
            match = re.fullmatch(UPLOAD_ROUTE, url.path)
            if match and method == "POST":
                result = upload(state, method, raw, self.headers, *match.groups())
            else:
                body = json.loads(raw) if raw else {}
                for pattern, handler in ROUTES:
                    match = re.fullmatch(pattern, url.path)
                    if match:
                        result = handler(state, method, body, query, *match.groups())
                        break
                else:
                    raise not_found(f"Route {method} {url.path}")
            status = 200
        except ApiError as error:
            status, result = error.status, {
                "error": {"code": error.status, "message": error.message, "status": error.reason}
            }
        with open(STATE_FILE, "w", encoding="utf-8") as f:
            json.dump(state, f, indent=2)
        self.send_json(status, result)


def main():
    server = HTTPServer(("127.0.0.1", 0), Handler)
    with open(PORT_FILE, "w", encoding="utf-8") as f:
        f.write(str(server.server_address[1]))
    server.serve_forever()


if __name__ == "__main__":
    main()
