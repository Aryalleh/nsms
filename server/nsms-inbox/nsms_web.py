# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""The web app for iPhones (/nsms/web/): its files, login, Web Push, and the gate in front of Asterisk's WebSocket.

    GET  /web/...        files of the folder web/
    POST /web/login      {user, pass} of a web user (made in the panel) -> cookie, {ext, contacts, lines, key}
    GET  /web/gate       204 with a valid cookie, else 401. Caddy asks this before it lets anyone reach Asterisk (/nsms/ws)
    POST /web/push       {sub} keeps the push subscription of this phone       POST /web/test  sends a test notification
    GET  /wake?u=&f=     only from this machine (dialplan, context nsms-webring): a call for user u from number f.
                         Answers 1 if a notification is on its way, else 0

Web Push needs python3-cryptography; without it everything else works and /wake answers 0.
"""
import base64
import hashlib
import hmac
import json
import logging
import os
import re
import secrets
import struct
import threading
import time
import urllib.error
import urllib.parse
import urllib.request

try:
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
except ImportError:
    ec = None

log = logging.getLogger("nsms-web")
COOKIE, SESSION = "nsms_web", 90 * 86400
TYPES = {"html": "text/html; charset=utf-8", "js": "text/javascript; charset=utf-8", "css": "text/css; charset=utf-8",
         "webmanifest": "application/manifest+json; charset=utf-8", "png": "image/png", "woff2": "font/woff2"}
# the server sends requests to this address, so only real push services are accepted
PUSH_HOSTS = re.compile(r"(?:[a-z0-9-]+\.)*(?:push\.apple\.com|fcm\.googleapis\.com|push\.services\.mozilla\.com|notify\.windows\.com)")
MAX_SUBS = 5


def b64(b):
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode()


def unb64(s):
    return base64.urlsafe_b64decode(s + "=" * (-len(s) % 4))


def _point(key):
    return key.public_bytes(serialization.Encoding.X962, serialization.PublicFormat.UncompressedPoint)


def _hkdf(salt, ikm, info, n):
    prk = hmac.new(salt, ikm, hashlib.sha256).digest()
    return hmac.new(prk, info + b"\x01", hashlib.sha256).digest()[:n]


def encrypt(data, p256dh, auth, own=None, salt=None):
    """RFC 8291 (aes128gcm), one record"""
    own, salt = own or ec.generate_private_key(ec.SECP256R1()), salt or os.urandom(16)
    theirs, mine = unb64(p256dh), _point(own.public_key())
    shared = own.exchange(ec.ECDH(), ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), theirs))
    ikm = _hkdf(unb64(auth), shared, b"WebPush: info\x00" + theirs + mine, 32)
    key, nonce = _hkdf(salt, ikm, b"Content-Encoding: aes128gcm\x00", 16), _hkdf(salt, ikm, b"Content-Encoding: nonce\x00", 12)
    return salt + struct.pack("!IB", 4096, len(mine)) + mine + AESGCM(key).encrypt(nonce, data + b"\x02", None)


class Web:
    def __init__(self, sip, rows, state_dir, contact):
        self.sip, self.rows, self.contact = sip, rows, contact
        self.dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "web")
        self.files = set(os.listdir(self.dir))
        self.secret = self._keep(os.path.join(state_dir, "web_secret"), lambda: secrets.token_hex(32).encode())
        self.key = None
        if ec:
            pem = self._keep(os.path.join(state_dir, "web_push.pem"), lambda: ec.generate_private_key(ec.SECP256R1()).private_bytes(
                serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
            self.key = serialization.load_pem_private_key(pem, None)
        self.last = {}

    @staticmethod
    def _keep(path, make):
        try:
            with open(path, "rb") as f:
                return f.read()
        except FileNotFoundError:
            data = make()
            with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as f:
                f.write(data)
            return data

    # ---- login. The password is part of the signature: a new password or a removed user ends every session

    def _sign(self, user, exp, password):
        return hmac.new(self.secret, ("%s|%s|%s" % (user, exp, password)).encode(), hashlib.sha256).hexdigest()

    def user(self, h):
        m = re.search(r"(?:^|;\s*)%s=([a-z][a-z0-9_-]{1,29})\.(\d{10})\.([0-9a-f]{64})(?:;|$)" % COOKIE, h.headers.get("cookie") or "")
        if not m or int(m.group(2)) < time.time() or not self.sip.is_web(m.group(1)):
            return None
        pw = self.sip.password(m.group(1))
        return m.group(1) if pw and hmac.compare_digest(self._sign(m.group(1), m.group(2), pw), m.group(3)) else None

    # ---- requests

    def get(self, h, path):
        if path == "/web/gate":
            return self._reply(h, 204 if self.user(h) else 401)
        name = path[len("/web"):].lstrip("/")
        if not name and not h.path.split("?", 1)[0].endswith("/"):
            h.send_response(301)
            h.send_header("location", h.path.split("?", 1)[0] + "/")
            h.send_header("content-length", "0")
            return h.end_headers()
        name = name or "index.html"
        if name not in self.files or name.rsplit(".", 1)[-1] not in TYPES:
            return self._reply(h, 404, {"message": "not found"})
        with open(os.path.join(self.dir, name), "rb") as f:
            data = f.read()
        host = h.headers.get("host") or ""
        wss = " wss://" + host if re.fullmatch(r"[A-Za-z0-9.-]+(:\d+)?", host) else ""     # older Safari does not count it as 'self'
        h.send_response(200)
        h.send_header("content-type", TYPES[name.rsplit(".", 1)[-1]])
        h.send_header("content-length", str(len(data)))
        h.send_header("cache-control", "public, max-age=2592000" if name.endswith((".woff2", ".png")) else "no-cache")
        h.send_header("content-security-policy", "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'%s; font-src 'self'; img-src 'self'; "
                      "media-src 'self' blob:; manifest-src 'self'; worker-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'" % wss)
        h.send_header("x-content-type-options", "nosniff")
        h.send_header("referrer-policy", "no-referrer")
        h.end_headers()
        h.wfile.write(data)

    def _reply(self, h, code, obj=None, cookie=None):
        data = b"" if obj is None else json.dumps(obj, ensure_ascii=False).encode()
        h.send_response(code)
        if data:
            h.send_header("content-type", "application/json; charset=utf-8")
        if code != 204:
            h.send_header("content-length", str(len(data)))
        h.send_header("cache-control", "no-store")
        if cookie:
            h.send_header("set-cookie", "%s=%s; Path=/nsms/; Max-Age=%d; HttpOnly; Secure; SameSite=Strict" % (COOKIE, cookie, SESSION))
        h.end_headers()
        h.wfile.write(data)

    def post(self, h, op):
        n = int(h.headers.get("content-length") or 0)
        if n < 0 or n > 4000:
            raise ValueError("body too large")
        b = json.loads(h.rfile.read(n) or b"{}")
        if op == "login":
            user, ip = b.get("user"), (h.headers.get("x-forwarded-for") or h.client_address[0]).split(",")[-1].strip()
            contacts = self.sip.directory(user, b.get("pass"), ip)
            if contacts is None:
                return self._reply(h, 401, {"message": "نام کاربری یا رمز درست نیست"})
            if not self.sip.is_web(user):
                return self._reply(h, 403, {"message": "این کاربر برای آیفون ساخته نشده؛ در پنل نوع «آیفون یا مرورگر» بسازید"})
            exp = str(int(time.time()) + SESSION)
            return self._reply(h, 200, {"user": user, "contacts": contacts, "lines": self.sip.lines_for(user),
                                        "key": b64(_point(self.key.public_key())) if self.key else ""},
                               "%s.%s.%s" % (user, exp, self._sign(user, exp, b["pass"])))
        user = self.user(h)
        if not user:
            return self._reply(h, 401, {"message": "دوباره وارد شوید"})
        if op == "push":
            s = b.get("sub") or {}
            url, k = urllib.parse.urlsplit(str(s.get("endpoint") or "")), s.get("keys") or {}
            if url.scheme != "https" or url.port not in (None, 443) or url.username or not PUSH_HOSTS.fullmatch(url.hostname or "") or len(s["endpoint"]) > 1000:
                raise ValueError("unknown push service")
            if len(unb64(str(k.get("p256dh")))) != 65 or len(unb64(str(k.get("auth")))) != 16:
                raise ValueError("bad push keys")
            # one phone belongs to one user
            self.rows("DELETE FROM web_push WHERE endpoint=?", (s["endpoint"],))
            self.rows("INSERT INTO web_push(endpoint,user,p256dh,auth,created) VALUES(?,?,?,?,?)", (s["endpoint"], user, k["p256dh"], k["auth"], time.time()))
            for r in self.rows("SELECT endpoint FROM web_push WHERE user=? ORDER BY created DESC", (user,))[MAX_SUBS:]:
                self.rows("DELETE FROM web_push WHERE endpoint=?", (r["endpoint"],))
            return self._reply(h, 200, {"ok": True})
        if op == "test":
            if time.time() - self.last.get(user, 0) < 5:
                return self._reply(h, 429, {"message": "چند ثانیه صبر کنید"})
            self.last[user] = time.time()
            return self._reply(h, 200, {"results": self.push(user, {"title": "اعلان آزمایشی nsms", "body": "اعلان‌ها کار می‌کنند ✓", "tag": "test"}, 60)})
        return self._reply(h, 404, {"message": "not found"})

    def wake(self, h):
        """from the dialplan; Caddy only passes on /nsms/... and adds x-forwarded-for, so nobody outside gets here"""
        q = urllib.parse.parse_qs(urllib.parse.urlsplit(h.path).query)
        user, num = (q.get("u") or [""])[0], re.sub(r"\D", "", (q.get("f") or [""])[0])[:20]
        if h.headers.get("x-forwarded-for") or h.client_address[0] != "127.0.0.1":
            return self._reply(h, 404, {"message": "not found"})
        go = bool(self.key and self.sip.is_web(user) and self.rows("SELECT 1 AS x FROM web_push WHERE user=? LIMIT 1", (user,)))
        if go:
            who = num
            if len(num) == 3:
                who = next((e["label"] or e["name"] for e in self.sip.endpoints() if e["ext"] == num), num)
            msg = {"title": "تماس ورودی", "body": (who or "شماره پنهان") + " · برای جواب دادن بزنید", "tag": "call"}
            threading.Thread(target=self.push, args=(user, msg, 40), daemon=True).start()
        data = b"1" if go else b"0"
        h.send_response(200)
        h.send_header("content-length", "1")
        h.end_headers()
        h.wfile.write(data)

    # ---- Web Push

    def _vapid(self, url):
        head, body = {"typ": "JWT", "alg": "ES256"}, {"aud": "https://" + url.netloc, "exp": int(time.time()) + 43200, "sub": self.contact}
        txt = ".".join(b64(json.dumps(x, separators=(",", ":")).encode()) for x in (head, body))
        r, s = decode_dss_signature(self.key.sign(txt.encode(), ec.ECDSA(hashes.SHA256())))
        return "vapid t=%s.%s, k=%s" % (txt, b64(r.to_bytes(32, "big") + s.to_bytes(32, "big")), b64(_point(self.key.public_key())))

    def push(self, user, msg, ttl):
        out = []
        for r in self.rows("SELECT * FROM web_push WHERE user=?", (user,)) if self.key else []:
            url = urllib.parse.urlsplit(r["endpoint"])
            try:
                req = urllib.request.Request(r["endpoint"], encrypt(json.dumps(msg, ensure_ascii=False).encode(), r["p256dh"], r["auth"]), {
                    "content-type": "application/octet-stream", "content-encoding": "aes128gcm", "ttl": str(ttl), "urgency": "high", "authorization": self._vapid(url)})
                with urllib.request.urlopen(req, timeout=10) as res:
                    code = res.status
            except urllib.error.HTTPError as e:
                code = e.code
                log.warning("push for %s refused by %s: %s %s", user, url.hostname, code, e.read(200))
                if code in (404, 410):
                    self.rows("DELETE FROM web_push WHERE endpoint=?", (r["endpoint"],))
            except Exception as e:
                code = 0
                log.warning("push for %s failed: %s", user, type(e).__name__)
            out.append(code)
        log.info("push %s for %s: %s", msg["tag"], user, out)
        return out
