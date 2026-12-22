#!/usr/bin/env python3
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""
nsms-inbox: received-SMS service for the nsms Android app.

Navatel's web service can only send. The panel (cp.navatel.ir) has an internal endpoint that lists
received messages, but it needs a panel login token that expires. This service keeps the panel
username/password on the server, logs in when the token is missing, about to expire or rejected,
and gives the phone the received messages. The phone only knows APP_KEY, never the panel password.

    POST /inbox     Authorization: Bearer <APP_KEY>
                    body: {"limit", "offset", "from_timestamp", "to_timestamp"}  (unix seconds)
                    reply: the panel's JSON, {"data": {"all_count", "messages": [...]}, "status": 200}
    GET  /health    {"ok": true, "token_expires": <unix or null>}

Config (environment, e.g. /etc/nsms-inbox.env):
    NAVATEL_USERNAME   panel username (phone number, e.g. 98912...)
    NAVATEL_PASSWORD   panel password
    APP_KEY            secret the app sends (generate: python3 -c "import secrets;print(secrets.token_urlsafe(32))")
    LISTEN_HOST        default 127.0.0.1
    LISTEN_PORT        default 8091
    STATE_DIR          default /var/lib/nsms-inbox (keeps the current panel token)

Standard library only (Python 3.8+).
"""
import base64
import hmac
import json
import logging
import os
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PANEL = "https://cp.navatel.ir"
UA = "Mozilla/5.0 (X11; Linux x86_64) nsms-inbox/1.0"
REFRESH_MARGIN = 300        # log in again this many seconds before the token expires
MIN_LOGIN_GAP = 60          # never log in more often than this (avoid locking the account)
MAX_BODY = 4096

log = logging.getLogger("nsms-inbox")


class PanelError(Exception):
    def __init__(self, http, message):
        super().__init__(message)
        self.http = http


def _post(path, service, url, body, token=None, with_token=True):
    headers = {
        "accept": "application/json",
        "content-type": "application/json",
        "x-api-method": "POST",
        "x-api-service": service,
        "x-api-url": url,
        "x-api-with": "true" if with_token else "false",
        "x-api-timeout": "0",
        "origin": PANEL,
        "referer": PANEL + "/",
        "user-agent": UA,
    }
    if token:
        headers["cookie"] = "accessToken=" + token
    req = urllib.request.Request(PANEL + path, data=json.dumps(body).encode(), headers=headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def _jwt_exp(token):
    try:
        part = token.split(".")[1]
        part += "=" * (-len(part) % 4)
        return int(json.loads(base64.urlsafe_b64decode(part)).get("exp") or 0) or None
    except Exception:
        return None


def _token_from_login(raw):
    """nlogin answers with the bare JWT as text, a JSON string, or {"data": "<jwt>", "status": 200}."""
    text = raw.decode("utf-8", "replace").strip()
    try:
        j = json.loads(text)
    except ValueError:
        j = text
    if isinstance(j, dict):
        if j.get("status") not in (None, 200):
            return None
        j = j.get("data")
    if isinstance(j, str) and j.count(".") == 2 and j.startswith("eyJ") and " " not in j:
        return j
    return None


def _is_auth_failure(http, raw):
    if http in (401, 403):
        return True
    text = raw[:2000].decode("utf-8", "replace").lower()
    return http >= 500 and ("expired jwt" in text or "invalid or expired" in text or "unauthorized" in text)


class Panel:
    def __init__(self, username, password, state_dir):
        self.username, self.password = username, password
        self.token_file = os.path.join(state_dir, "token")
        self.lock = threading.Lock()
        self.last_login = 0.0
        self.token = None
        try:
            with open(self.token_file) as f:
                self.token = f.read().strip() or None
        except OSError:
            pass

    def token_exp(self):
        return _jwt_exp(self.token) if self.token else None

    def _login(self):
        wait = MIN_LOGIN_GAP - (time.time() - self.last_login)
        if wait > 0:
            raise PanelError(503, "panel login was just tried; retry in %d s" % wait)
        self.last_login = time.time()
        http, raw = _post("/api/v2/nlogin", "ipbx", "nlogin",
                          {"username": self.username, "password": self.password}, with_token=False)
        token = _token_from_login(raw) if http == 200 else None
        if not token:
            # never log the body: on success it is the token itself
            log.warning("panel login failed: HTTP %s (%d bytes)", http, len(raw))
            raise PanelError(502, "panel login failed (check NAVATEL_USERNAME / NAVATEL_PASSWORD)")
        self.token = token
        tmp = self.token_file + ".tmp"
        fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(fd, "w") as f:
            f.write(token)
        os.replace(tmp, self.token_file)
        log.info("logged in to panel, token expires %s", _jwt_exp(token))

    def _valid_token(self, force=False):
        with self.lock:
            exp = self.token_exp()
            if force or not self.token or (exp and exp - time.time() < REFRESH_MARGIN):
                self._login()
            return self.token

    def inbounds(self, body):
        token = self._valid_token()
        http, raw = _post("/api/v2/job/inbounds", "sms", "job/inbounds", body, token)
        if _is_auth_failure(http, raw):
            log.info("panel rejected token (HTTP %s), logging in again", http)
            with self.lock:
                stale = self.token == token
            token = self._valid_token(force=stale)
            http, raw = _post("/api/v2/job/inbounds", "sms", "job/inbounds", body, token)
        if http != 200:
            raise PanelError(502, "panel error HTTP %s" % http)
        return raw


def _clean_body(raw):
    j = json.loads(raw or b"{}")
    now = int(time.time())
    out = {
        "limit": max(1, min(int(j.get("limit", 100)), 200)),
        "offset": max(0, int(j.get("offset", 0))),
        "from_timestamp": int(j.get("from_timestamp", now - 30 * 86400)),
        "to_timestamp": int(j.get("to_timestamp", now)),
    }
    if out["from_timestamp"] > out["to_timestamp"]:
        raise ValueError("from_timestamp > to_timestamp")
    return out


def make_handler(panel, app_key):
    key = app_key.encode()

    class Handler(BaseHTTPRequestHandler):
        server_version = "nsms-inbox"
        sys_version = ""

        def log_message(self, fmt, *args):
            log.debug("%s " + fmt, self.address_string(), *args)

        def _send(self, code, obj=None, raw=None):
            data = raw if raw is not None else json.dumps(obj, ensure_ascii=False).encode()
            self.send_response(code)
            self.send_header("content-type", "application/json; charset=utf-8")
            self.send_header("content-length", str(len(data)))
            self.send_header("cache-control", "no-store")
            self.end_headers()
            self.wfile.write(data)

        def _path(self):
            p = self.path.split("?", 1)[0].rstrip("/")
            return p[len("/nsms"):] if p.startswith("/nsms") else p   # works with or without a /nsms prefix

        def do_GET(self):
            if self._path() == "/health":
                return self._send(200, {"ok": True, "token_expires": panel.token_exp()})
            self._send(404, {"status": 404, "message": "not found"})

        def do_POST(self):
            if self._path() != "/inbox":
                return self._send(404, {"status": 404, "message": "not found"})
            auth = self.headers.get("authorization", "")
            given = auth[7:].strip().encode() if auth.lower().startswith("bearer ") else b""
            if not given or not hmac.compare_digest(given, key):
                return self._send(401, {"status": 401, "message": "invalid app key"})
            try:
                n = int(self.headers.get("content-length") or 0)
                if n > MAX_BODY:
                    raise ValueError("body too large")
                body = _clean_body(self.rfile.read(n))
            except (ValueError, TypeError) as e:
                return self._send(400, {"status": 400, "message": "bad request: %s" % e})
            try:
                raw = panel.inbounds(body)
            except PanelError as e:
                return self._send(e.http, {"status": e.http, "message": str(e)})
            except Exception:
                log.exception("inbox failed")
                return self._send(502, {"status": 502, "message": "panel unreachable"})
            self._send(200, raw=raw)

    return Handler


def main():
    logging.basicConfig(level=os.environ.get("LOG_LEVEL", "INFO"), format="%(levelname)s %(message)s")
    user, pw, app_key = (os.environ.get(k, "").strip() for k in ("NAVATEL_USERNAME", "NAVATEL_PASSWORD", "APP_KEY"))
    missing = [k for k, v in (("NAVATEL_USERNAME", user), ("NAVATEL_PASSWORD", pw), ("APP_KEY", app_key)) if not v]
    if missing:
        raise SystemExit("missing config: " + ", ".join(missing))
    if len(app_key) < 20:
        raise SystemExit("APP_KEY is too short (use at least 20 random characters)")
    state_dir = os.environ.get("STATE_DIR", "/var/lib/nsms-inbox")
    os.makedirs(state_dir, mode=0o700, exist_ok=True)
    panel = Panel(user, pw, state_dir)
    host, port = os.environ.get("LISTEN_HOST", "127.0.0.1"), int(os.environ.get("LISTEN_PORT", "8091"))
    log.info("listening on %s:%d", host, port)
    ThreadingHTTPServer((host, port), make_handler(panel, app_key)).serve_forever()


if __name__ == "__main__":
    main()
