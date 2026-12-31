"""Prints the address of OpenAI's sign-in page with what Parlance asks for (ChatGptSignIn.kt), for a throwaway attempt.

The page's place comes from OpenAI's discovery document, given as a file, as in the app.
"""
import base64
import hashlib
import json
import secrets
import sys
import urllib.parse
import uuid

verifier = secrets.token_urlsafe(32)
challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
print(json.load(open(sys.argv[1]))["authorization_endpoint"] + "?" + urllib.parse.urlencode({
    "client_id": "dynamic_agent_client",
    "response_type": "code",
    "redirect_uri": "http://127.0.0.1:1455/auth/callback",
    "scope": "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct",
    "resource": "https://api.openai.com/v1",
    "state": secrets.token_urlsafe(32),
    "nonce": secrets.token_urlsafe(32),
    "code_challenge_method": "S256",
    "code_challenge": challenge,
    "ext_agent_host_id": f"urn:uuid:{uuid.uuid4()}",
    "agent_name_hint": "Parlance",
}))
