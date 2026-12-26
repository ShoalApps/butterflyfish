"""
A Bluesky server, a Lemmy server and an RSS feed in one, just real enough for ci/smoke.py to sign in
and read. Nothing leaves the computer it runs on, and there are no real accounts.
"""
import base64
import hashlib
import io
import json
import math
import os
import ssl
import struct
import threading
import time
import wave
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature

NOW = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(time.time() - 600))
TESTER = {"did": "did:plc:tester", "handle": "tester.test", "displayName": "Tess Tester"}
FRIEND = {"did": "did:plc:friend", "handle": "friend.test", "displayName": "Fran Friend"}
seen = []  # what the app asked for, in order
problems = []  # requests a real server would have refused
oauth = {}


def post(n, text, **more):
    return {
        "uri": f"at://did:plc:friend/app.bsky.feed.post/{n}", "cid": f"cid{n}", "author": FRIEND, "indexedAt": NOW,
        "record": {"$type": "app.bsky.feed.post", "text": text, "createdAt": NOW, "langs": ["en"]},
        "likeCount": 3, "replyCount": 1, "repostCount": 0, "quoteCount": 0, "viewer": {}, "labels": [], **more,
    }


FIRST = post(1, "Hello from the pretend server")
QUOTE = post(2, "A post with a quote inside", embed={
    "$type": "app.bsky.embed.record#view",
    "record": {"$type": "app.bsky.embed.record#viewRecord", "uri": FIRST["uri"], "cid": "cid1", "author": FRIEND, "value": FIRST["record"], "indexedAt": NOW, "labels": []},
})


# 45 seconds of a test picture and a hum, made with ffmpeg.
with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "clip.ts"), "rb") as f:
    CLIP = f.read()
PLAYLIST = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:45\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:45.0,\nclip.ts\n#EXT-X-ENDLIST\n"


def with_video(base, n=4, text="A post with a video"):
    return post(n, text, embed={"$type": "app.bsky.embed.video#view", "cid": "video", "playlist": f"{base}/clip.m3u8?{n}", "aspectRatio": {"width": 16, "height": 9}})


notices_seen = []  # when the app said it had looked; one of the two it counts is never listed
chat = [{"$type": "chat.bsky.convo.defs#messageView", "id": "m1", "rev": "1", "text": "A pretend message", "sender": {"did": "did:plc:friend"}, "sentAt": NOW}]
chat_read = set()


def write_to_me(text):
    chat.append({**chat[0], "id": f"m{len(chat) + 1}", "rev": f"{len(chat) + 1}", "text": text, "sentAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())})
    chat_read.clear()


lemmy_read = set()  # replies the app has marked as read
lemmy_replies = {31: "A pretend answer to you"}  # the test adds another later


def lemmy_reply(n):
    return {**lemmy_post(), "comment_reply": {"id": n, "comment_id": n + 40, "read": n in lemmy_read}, "creator": {"name": "rae", "actor_id": "https://example.com/u/rae"},
            "comment": {"id": n + 40, "path": f"0.70.{n + 40}", "content": lemmy_replies[n], "published": NOW}, "counts": {"score": 1, "child_count": 0}}


def lemmy_post(vote=0):
    return {
        "post": {"id": 7, "name": "A pretend Lemmy post", "body": "Some **bold** words", "published": NOW, "ap_id": "https://example.com/post/7"},
        "creator": {"name": "lem", "actor_id": "https://example.com/u/lem"},
        "community": {"id": 5, "name": "testing", "title": "Testing", "actor_id": "https://example.com/c/testing"},
        "counts": {"score": 10 + vote, "comments": 1}, "my_vote": vote, "subscribed": "Subscribed", "saved": False,
    }


ARTICLES = ["The first article"]  # the test adds another later


def picture(width=120, height=63):
    """A plain blue PNG."""
    def part(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    rows = (b"\0" + b"\x20\x60\xc0" * width) * height
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress(rows)) + part(b"IEND", b"")


STORY = "<html><body><nav><p>The menu, which has nothing to do with the article at all.</p></nav><article><p>Words inside the article, as in the feed.</p>" + "".join(
    f"<p>Paragraph {n} of the story, with enough words in it to look like something worth reading.</p>" for n in ("two", "three", "four", "five")) + "</article></body></html>"
PAGE = """<!doctype html><html><head><title>Not this one</title><meta property="og:title" content="A page &amp; its preview">
<meta property="og:description" content="What the page is about"><meta property="og:image" content="/picture.png"></head><body></body></html>"""


def episode(seconds=120, rate=8000):
    """A quiet hum, long enough to stop halfway."""
    out = io.BytesIO()
    with wave.open(out, "wb") as f:
        f.setnchannels(1)
        f.setsampwidth(2)
        f.setframerate(rate)
        f.writeframes(b"".join(struct.pack("<h", int(800 * math.sin(n * 2 * math.pi * 220 / rate))) for n in range(rate)) * seconds)
    return out.getvalue()


EPISODE = episode()


def feed(base):
    sound = f'<enclosure url="{base}/episode.wav" type="audio/wav" length="{len(EPISODE)}"/>'
    items = "".join(f"""<item><guid>{a}</guid><title>{a}</title><link>{base}/story</link><pubDate>{time.strftime('%a, %d %b %Y %H:%M:%S GMT', time.gmtime())}</pubDate>
<description>&lt;p&gt;Words inside the &lt;b&gt;article&lt;/b&gt;&lt;/p&gt;</description>{sound if a == ARTICLES[0] else ""}</item>""" for a in ARTICLES)
    return f"""<?xml version="1.0" encoding="utf-8"?><rss version="2.0"><channel><title>Pretend News</title><link>https://example.com/</link>{items}</channel></rss>"""


def b64(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def unb64(text):
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


def check_proof(jwt, method, url, token=None):
    """A DPoP proof as RFC 9449 wants it, signature included. Raises if it isn't."""
    head, body, signature = jwt.split(".")
    header, claims, raw = json.loads(unb64(head)), json.loads(unb64(body)), unb64(signature)
    assert header["typ"] == "dpop+jwt" and header["alg"] == "ES256", header
    x, y = (int.from_bytes(unb64(header["jwk"][k]), "big") for k in "xy")
    key = ec.EllipticCurvePublicNumbers(x, y, ec.SECP256R1()).public_key()
    key.verify(encode_dss_signature(int.from_bytes(raw[:32], "big"), int.from_bytes(raw[32:], "big")), f"{head}.{body}".encode(), ec.ECDSA(hashes.SHA256()))
    assert claims["htm"] == method and claims["htu"] == url, claims
    assert claims.get("nonce") == "nonce-1", claims
    if token:
        assert claims["ath"] == b64(hashlib.sha256(token.encode()).digest()), claims


LEMMY_COMMUNITY = {"community": lemmy_post()["community"], "counts": {"subscribers": 12}, "subscribed": "NotSubscribed"}


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *_):
        pass

    def answer(self, body, status=200, kind="application/json"):
        data = body if isinstance(body, bytes) else body.encode() if isinstance(body, str) else json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("DPoP-Nonce", "nonce-1")
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        self.handle_any({})

    def do_POST(self):
        self.handle_any(self.body())

    do_PUT = do_POST

    def body(self):
        raw = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        if self.path.endswith("uploadBlob"):
            return {"type": self.headers.get("Content-Type"), "size": len(raw), "start": raw[:12]}
        raw = raw.decode()
        if "json" in self.headers.get("Content-Type", ""):
            return json.loads(raw or "{}")
        return {k: v[0] for k, v in parse_qs(raw).items()}

    def proved(self, url, token=None):
        """Whether the request carries a good proof. Like Bluesky, the first is refused for want of a nonce."""
        jwt = self.headers.get("DPoP", "")
        try:
            if "nonce" not in json.loads(unb64(jwt.split(".")[1])):
                self.answer({"error": "use_dpop_nonce"}, 400 if token is None else 401)
                return False
            check_proof(jwt, self.command, url, token)
            return True
        except Exception as e:  # noqa: BLE001 - whatever is wrong with it, the test should fail
            problems.append(f"bad proof for {url}: {e!r}")
            self.answer({"error": "invalid_dpop_proof"}, 400)
            return False

    def handle_any(self, body):
        path = urlparse(self.path).path
        base = "https://" + self.headers["Host"]
        seen.append((self.command, path, body))
        if path == "/feed.xml":
            return self.answer(feed(base), kind="application/rss+xml")
        if path == "/story":
            return self.answer(STORY, kind="text/html; charset=utf-8")
        if path == "/episode.wav":
            return self.answer(EPISODE, kind="audio/wav")
        if path == "/page":
            return self.answer(PAGE, kind="text/html; charset=utf-8")
        if path == "/picture.png":
            return self.answer(picture(), kind="image/png")
        if path == "/clip.m3u8":
            return self.answer(PLAYLIST, kind="application/vnd.apple.mpegurl")
        if path == "/clip.ts":
            return self.answer(CLIP, kind="video/mp2t")
        if path.startswith("/api/v3/"):
            return self.lemmy(path[8:], body)
        if path.startswith("/xrpc/"):
            return self.bluesky(path[6:], body, base)
        # Bluesky's sign-in page and what surrounds it.
        if path == "/.well-known/oauth-protected-resource":
            return self.answer({"resource": base, "authorization_servers": [base]})
        if path == "/.well-known/oauth-authorization-server":
            return self.answer({"issuer": base, "pushed_authorization_request_endpoint": base + "/par", "authorization_endpoint": base + "/authorize", "token_endpoint": base + "/token"})
        if path == "/.well-known/did.json":
            return self.answer({"id": "did:web:" + self.headers["Host"], "alsoKnownAs": ["at://" + TESTER["handle"]], "service": [{"id": "#atproto_pds", "type": "AtprotoPersonalDataServer", "serviceEndpoint": base}]})
        if path == "/par":
            if self.proved(base + path):
                oauth.update(body)
                self.answer({"request_uri": "urn:pretend", "expires_in": 60}, 201)
            return None
        if path == "/token":
            if self.proved(base + path):
                if body.get("code") != "good" or b64(hashlib.sha256(body["code_verifier"].encode()).digest()) != oauth["code_challenge"]:
                    problems.append(f"bad token request: {body}")
                    return self.answer({"error": "invalid_grant"}, 400)
                self.answer({"access_token": "oauth-token", "refresh_token": "again", "token_type": "DPoP", "sub": "did:web:" + self.headers["Host"], "scope": oauth.get("scope", "atproto")})
            return None
        return self.answer({"error": "NotFound"}, 404)

    def messages(self, name, body):
        if self.headers.get("atproto-proxy") != "did:web:api.bsky.chat#bsky_chat":
            return self.answer({"error": "MethodNotImplemented", "message": "Not passed on to Bluesky's messages"}, 501)
        if name == "sendMessage":
            chat.append({"$type": "chat.bsky.convo.defs#messageView", "id": f"m{len(chat) + 1}", "rev": f"{len(chat) + 1}", "text": body["message"]["text"], "sender": {"did": "did:web:" + self.headers["Host"]}, "sentAt": NOW})
            return self.answer({k: v for k, v in chat[-1].items() if k != "$type"})
        if name == "updateRead":
            chat_read.add(body["convoId"])
        convo = {"id": "talk", "rev": "1", "members": [FRIEND, {**TESTER, "did": "did:web:" + self.headers["Host"]}], "muted": False, "status": "accepted", "unreadCount": 0 if chat_read else 1, "lastMessage": chat[-1]}
        return self.answer({
            "listConvos": {"convos": [] if "status=request" in self.path else [convo]},
            "getConvo": {"convo": convo}, "getConvoForMembers": {"convo": convo}, "updateRead": {"convo": convo},
            "getMessages": {"messages": chat[::-1]},
            "getUnreadCounts": {"unreadAcceptedConvos": convo["unreadCount"], "unreadRequestConvos": 0},
        }.get(name, {}))

    def bluesky(self, name, body, base):
        if name == "com.atproto.server.describeServer":
            return self.answer({"did": "did:web:pretend", "availableUserDomains": [".test"]})
        if name == "com.atproto.server.createSession":
            if body.get("password") != "app-pass":
                return self.answer({"error": "AuthenticationRequired", "message": "Invalid identifier or password"}, 401)
            return self.answer({**TESTER, "accessJwt": "password-token", "refreshJwt": "again"})
        authorization = self.headers.get("Authorization", "")
        if authorization == "DPoP oauth-token":
            if not self.proved(base + "/xrpc/" + name, "oauth-token"):
                return None
        elif authorization != "Bearer password-token":
            return self.answer({"error": "AuthMissing", "message": "Authentication Required"}, 401)
        if name == "app.bsky.notification.updateSeen" and body["seenAt"] > NOW:
            notices_seen.append(body["seenAt"])
        if name == "com.atproto.server.getServiceAuth":
            # Keeps the video here rather than sending the app on to Bluesky's real video service.
            return self.answer({"error": "MethodNotImplemented", "message": "Method Not Implemented"}, 501)
        if name == "com.atproto.repo.uploadBlob":
            return self.answer({"blob": {"$type": "blob", "ref": {"$link": "bafyvideo"}, "mimeType": body["type"], "size": body["size"]}})
        if name.startswith("chat.bsky.convo."):
            return self.messages(name.rsplit(".", 1)[1], body)
        return self.answer({
            "app.bsky.feed.getTimeline": {"feed": [{"post": FIRST}, {"post": QUOTE}, {"post": with_video(base)}]},
            "app.bsky.feed.getFeed": {"feed": [{"post": with_video(base, 5, "The first video to swipe")}, {"post": FIRST}, {"post": with_video(base, 6, "The second video to swipe")}] if "thevids" in self.path else []},
            "app.bsky.feed.getPostThread": {"thread": {"$type": "app.bsky.feed.defs#threadViewPost", "post": FIRST, "replies": [
                {"$type": "app.bsky.feed.defs#threadViewPost", "post": post(3, "A reply in the thread"), "replies": []}]}},
            "app.bsky.actor.getPreferences": {"preferences": []},
            "app.bsky.actor.getProfile": {**TESTER, "description": "A pretend profile", "followersCount": 1, "followsCount": 2, "postsCount": 3, "viewer": {}, "labels": []},
            "app.bsky.notification.getUnreadCount": {"count": 0 if notices_seen else 2},
            "app.bsky.notification.listNotifications": {"notifications": [
                {"uri": "at://did:plc:friend/app.bsky.graph.follow/1", "cid": "n1", "author": FRIEND, "reason": "follow", "record": {"$type": "app.bsky.graph.follow", "createdAt": NOW}, "isRead": bool(notices_seen), "indexedAt": NOW, "labels": []}]},
            "com.atproto.repo.createRecord": {"uri": "at://did:plc:tester/record/1", "cid": "new", "validationStatus": "valid"},
            "com.atproto.repo.putRecord": {"uri": "at://did:plc:tester/record/1", "cid": "new", "validationStatus": "valid"},
            "app.bsky.feed.getAuthorFeed": {"feed": [{"post": FIRST}]},
        }.get(name, {}))

    def lemmy(self, name, body):
        if name == "user/login":
            if body.get("password") != "lemmy-pass":
                return self.answer({"error": "incorrect_login"}, 401)
            return self.answer({"jwt": "token-of-" + body["username_or_email"]})
        me = (self.headers.get("Authorization") or "").removeprefix("Bearer token-of-")
        signed_in = me in ("lemtester", "lemother")
        if name.startswith(("post/like", "comment/like")) and not signed_in:
            return self.answer({"error": "not_logged_in"}, 401)
        if name.startswith("user/") or name.endswith("mark_as_read"):
            if not signed_in:
                return self.answer({"error": "not_logged_in"}, 401)
            if name == "comment/mark_as_read":
                lemmy_read.add(body["comment_reply_id"])
        site = {"site_view": {"site": {"name": "Pretend Lemmy"}}}
        if signed_in:
            site["my_user"] = {"local_user_view": {"person": {"name": me}}}
        return self.answer({
            "site": site,
            "post/list": {"posts": [lemmy_post()]},
            "post": {"post_view": {**lemmy_post(), "post": {**lemmy_post()["post"], "name": (body or {}).get("name")}} if self.command == "POST" else lemmy_post()},
            "post/like": {"post_view": lemmy_post(body.get("score", 0))},
            "user/unread_count": {"replies": len(set(lemmy_replies) - lemmy_read), "mentions": 0, "private_messages": 4},
            "user/replies": {"replies": [lemmy_reply(n) for n in sorted(lemmy_replies, reverse=True)]},
            "user/mention": {"mentions": []},
            "comment/list": {"comments": [*map(lemmy_reply, lemmy_replies), {"comment": {"id": 70, "path": "0.70", "content": "A pretend comment", "published": NOW}, "creator": {"name": "com", "actor_id": "https://example.com/u/com"}, "counts": {"score": 2, "child_count": 0}}]},
            "community/list": {"communities": [LEMMY_COMMUNITY]},
            "search": {"communities": [LEMMY_COMMUNITY]},
            "community": {"community_view": LEMMY_COMMUNITY},
        }.get(name, {}))


def start(port, certificate, key):
    server = ThreadingHTTPServer(("0.0.0.0", port), Handler)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(certificate, key)
    server.socket = context.wrap_socket(server.socket, server_side=True, do_handshake_on_connect=False)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server
