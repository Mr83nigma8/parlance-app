"""Stand-ins for Gemini and ChatGPT, only for the check on a real Android system in CI. Never part of the app.

They answer each kind of request with invented TEST DATA that fits the request's schema, and keep the
pictures and texts they were sent, so a person can see what Parlance would have sent. ChatGPT's also has a
sign-in page of its own, with an invented account.
"""
import base64
import hashlib
import html
import http.server
import json
import os
import ssl
import subprocess
import sys
import time
import urllib.parse

OUT, CERT, KEY = sys.argv[1:4]
count = {"n": 0}

CHAT = [
    ("them", "Okay your profile says you make the best chili in Austin. Bold claim."),
    ("me", "I stand by it. I have a ribbon. It's from my own kitchen but still."),
    ("them", "Self-awarded ribbons are the most honest kind"),
    ("me", "Exactly. Zero corruption, one judge, very hungry."),
    ("them", "Ha! I climb on Tuesdays so I'm basically always starving"),
    ("me", "Bouldering or the scary kind with ropes?"),
    ("them", "Bouldering. I like my falls short and embarrassing"),
    ("me", "That's also how I'd describe my dancing"),
    ("them", "Biscuit approved your photo by the way. He sniffed my phone for a full minute"),
    ("me", "High praise. Tell him I bring snacks."),
    ("them", "He'll hold you to that. So when do I get to judge this chili for myself?"),
]
DETAILS = [
    ("username", "CanyonSage42"), ("age", "34"), ("bio", "Bakes on Sundays, climbs on Tuesdays"),
    ("interest", "Bouldering"), ("interest", "Live jazz"), ("hobby", "Sourdough"),
    ("favorite", "Taco trucks"), ("preference", "A walk with no plan as a first date"),
]
IDEAS = [
    ("Thursday, my place smells like chili from six. Bring Biscuit and your harshest scorecard.", "She asked when, so this gives a day."),
    ("I need a real judge before the fame goes to my head. Are you free Thursday or Saturday?", "Two choices are easy to answer."),
    ("Chili this week, then you teach me to fall short and embarrassing on Tuesday. Deal?", "It ties both of your plans together."),
]
REWRITES = [
    ("yours", "You bake on Sundays and climb on Tuesdays. Which day do I get to show up hungry?", "Keeps your question, with her week in it."),
    ("them", "Sourdough and bouldering means you're patient and stubborn. I like those odds. Tacos this week?", "Built on her sourdough and her climbing."),
    ("fresh", "I'll trade you one very good taco truck for a slice of that bread.", "A trade is easy to say yes to."),
]


GPT_IDEAS = [
    ("Thursday. I cook, you judge, and Biscuit gets the final vote.", "A plan with everyone in it."),
    ("Careful, after this every other chili in Austin is ruined for you. Thursday?", "Confident, and easy to say yes to."),
    ("I'm saving you the seat next to the ribbon. Thursday or Saturday?", "Two choices, one running joke."),
]
GPT_REWRITES = [
    ("yours", "So which is it, the baker or the climber? I'd like to meet both.", "Your curiosity, said shorter."),
    ("them", "Anyone who bakes on Sundays and falls off walls on Tuesdays has stories. I'll bring tacos.", "Her two hobbies in one line."),
    ("fresh", "Teach me one bouldering move and I'll owe you a taco for every fall.", "Turns it into a deal."),
]
SITE = "https://10.0.2.2:8443"
signing = {}


def b64(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def identity(client):
    now = int(time.time())
    claims = {"iss": SITE, "aud": client, "sub": "test-user", "email": "test@example.com", "iat": now, "exp": now + 600}
    if "nonce" in signing:
        claims["nonce"] = signing["nonce"]
    text = b64(b'{"alg":"RS256","kid":"check"}') + "." + b64(json.dumps(claims).encode())
    signed = subprocess.run(["openssl", "dgst", "-sha256", "-sign", KEY], input=text.encode(), capture_output=True, check=True).stdout
    return text + "." + b64(signed)


def chatgpt_answer(body):
    schema = body["text"]["format"]["schema"]
    if "kind" in schema["properties"]["suggestions"]["items"]["properties"]:
        out = {"suggestions": [{"kind": k, "text": t, "why": w} for k, t, w in GPT_REWRITES]}
    else:
        out = {"suggestions": [{"text": t, "why": w} for t, w in GPT_IDEAS]}
    if "learnedFacts" in schema["properties"]:
        out["learnedFacts"] = []
    return json.dumps(out)


def answer(schema, pictures):
    keys = set(schema.get("properties", {}))
    if "messages" in keys:
        out = {"messages": [{"sender": who, "text": text} for who, text in CHAT]}
        for extra in keys - {"messages"}:
            out[extra] = {"person": "CanyonSage42"}.get(extra, "")
        return out
    if "details" in keys:
        return {"details": [{"kind": k, "text": t, "screenshot": 1} for k, t in DETAILS]}
    if "suggestions" in keys:
        if "kind" in schema["properties"]["suggestions"]["items"]["properties"]:
            return {"suggestions": [{"kind": k, "text": t, "why": w} for k, t, w in REWRITES]}
        out = {"suggestions": [{"text": t, "why": w} for t, w in IDEAS]}
        if "learnedFacts" in keys:
            out["learnedFacts"] = [{"category": "hobby", "text": "Climbs on Tuesdays"}]
        return out
    if "senders" in keys:
        return {"senders": ["them", "me"] * 100}
    if "ideas" in keys:
        return {"ideas": [{"title": "Night market walk", "why": "They like night markets.", "search": "night market Austin"}]}
    return {name: "OK" for name in keys}


class Fake(http.server.BaseHTTPRequestHandler):
    def reply(self, body, kind="application/json"):
        data = (body if isinstance(body, str) else json.dumps(body)).encode()
        self.send_response(200)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        path, _, query = self.path.partition("?")
        if path == "/.well-known/openid-configuration":
            names = {"authorization_endpoint": "authorize", "token_endpoint": "token", "jwks_uri": "keys", "revocation_endpoint": "revoke"}
            self.reply({"issuer": SITE, **{name: f"{SITE}/{at}" for name, at in names.items()}})
        elif path == "/keys":
            modulus = subprocess.run(["openssl", "rsa", "-in", KEY, "-noout", "-modulus"], capture_output=True, check=True, text=True).stdout
            n = b64(bytes.fromhex(modulus.strip().partition("=")[2]))
            self.reply({"keys": [{"kty": "RSA", "kid": "check", "use": "sig", "n": n, "e": "AQAB"}]})
        elif path == "/v1/models":
            self.reply({"models": [{"slug": s, "display_name": d, "visibility": "list"} for s, d in (("gpt-9.2-sol", "TEST Sol 9.2"), ("gpt-9.2-astra", "TEST Astra 9.2"))]})
        elif path == "/authorize":
            asked = dict(urllib.parse.parse_qsl(query))
            print("ChatGPT's page was opened with", sorted(asked), flush=True)
            signing.update(nonce=asked["nonce"], challenge=asked["code_challenge"])
            back = asked["redirect_uri"] + "?" + urllib.parse.urlencode({"code": "test-code", "state": asked["state"], "client_id": "oaiapp_check", "scope": asked["scope"], "iss": SITE})
            no = asked["redirect_uri"] + "?" + urllib.parse.urlencode({"error": "access_denied", "state": asked["state"]})
            self.reply(
                '<!doctype html><meta name="viewport" content="width=device-width"><body style="font:22px sans-serif;margin:15vh 24px">'
                f'<h1>TEST stand-in for ChatGPT</h1><p>Let Parlance use your plan?</p><p><a href="{html.escape(back)}">Allow</a></p><p><a href="{html.escape(no)}">Cancel</a></p>',
                "text/html; charset=utf-8",
            )
        else:
            self.send_error(404)

    def do_POST(self):
        raw = self.rfile.read(int(self.headers["Content-Length"]))
        if self.path == "/token":
            form = dict(urllib.parse.parse_qsl(raw.decode()))
            print("ChatGPT was asked for tokens:", form["grant_type"], flush=True)
            if form["grant_type"] == "authorization_code":
                assert b64(hashlib.sha256(form["code_verifier"].encode()).digest()) == signing["challenge"], "Wrong verifier"
            else:
                signing.pop("nonce", None)
            self.reply({
                "access_token": "test-access", "refresh_token": "test-refresh", "token_type": "Bearer", "expires_in": 3600,
                "id_token": identity(form["client_id"]), "scope": "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct",
            })
            return
        if self.path == "/revoke":
            self.reply({})
            return
        body = json.loads(raw)
        count["n"] += 1
        if self.path == "/v1/responses":
            assert self.headers["Authorization"] == "Bearer test-access", "Wrong token"
            with open(os.path.join(OUT, f"sent-{count['n']:02d}.txt"), "w") as f:
                shown = {k: v for k, v in body.items() if k not in ("instructions", "input", "text")}
                f.write(f"To ChatGPT: {json.dumps(shown)}, {len(body['instructions'])} characters of rules\n{body['input'][0]['content']}\n")
            events = [{"type": "response.output_text.delta", "delta": chatgpt_answer(body)}, {"type": "response.completed", "response": {"status": "completed"}}]
            self.reply("".join(f"event: {e['type']}\ndata: {json.dumps(e)}\n\n" for e in events), "text/event-stream")
            return
        n = count["n"]
        schema = body["generationConfig"].get("responseFormat", {}).get("text", {}).get("schema", {})
        pictures = [p["inlineData"] for c in body["contents"] for p in c["parts"] if p.get("inlineData")]
        for i, picture in enumerate(pictures):
            with open(os.path.join(OUT, f"sent-{n:02d}-{i + 1:02d}.jpg"), "wb") as f:
                f.write(base64.b64decode(picture["data"]))
        text = "\n".join(p["text"] for c in body["contents"] for p in c["parts"] if p.get("text"))
        with open(os.path.join(OUT, f"sent-{n:02d}.txt"), "w") as f:
            f.write(f"{sorted(schema.get('properties', {}))} {len(pictures)} pictures\n{text}\n")
        done = {"candidates": [{"content": {"parts": [{"text": json.dumps(answer(schema, pictures))}]}, "finishReason": "STOP"}]}
        self.reply(done)

    def log_message(self, *args):
        pass


server = http.server.ThreadingHTTPServer(("0.0.0.0", 8443), Fake)
context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
context.load_cert_chain(CERT, KEY)
server.socket = context.wrap_socket(server.socket, server_side=True)
server.serve_forever()
