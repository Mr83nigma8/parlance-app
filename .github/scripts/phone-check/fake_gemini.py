"""A stand-in for Gemini, only for the check on a real Android system in CI. Never part of the app.

It answers each kind of request with invented TEST DATA that fits the request's schema, and keeps the
pictures it was sent, so a person can see what Parlance would have sent.
"""
import base64
import http.server
import json
import os
import ssl
import sys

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
    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        count["n"] += 1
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
        data = json.dumps(done).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


server = http.server.ThreadingHTTPServer(("0.0.0.0", 8443), Fake)
context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
context.load_cert_chain(CERT, KEY)
server.socket = context.wrap_socket(server.socket, server_side=True)
server.serve_forever()
