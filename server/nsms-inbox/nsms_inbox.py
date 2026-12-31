#!/usr/bin/env python3
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""
nsms-inbox: the server side of the nsms Android app.

The Navatel API key is set in the admin panel. Navatel's web service can only send. The panel (cp.navatel.ir) has an internal endpoint that lists
received messages, but it needs a panel login token that expires. This service keeps the panel
username/password on the server, logs in when the token is missing, about to expire or rejected,
and gives the phone the received messages. The phone only knows APP_KEY, never the panel password.

    POST /api/<op>  the Navatel line for phones that are allowed to use it, see nsms_api.py
    POST /inbox     (for app versions before 4.14, same permission)
                    Authorization: Bearer <APP_KEY>
                    body: {"limit", "offset", "from_timestamp", "to_timestamp"}  (unix seconds)
                    reply: the panel's JSON, {"data": {"all_count", "messages": [...]}, "status": 200}
    POST /gw/<op>   phone gateway: SMS through another phone's SIMs, see nsms_gateway.py
    /web/...        web app for iPhones: calls in the browser and notifications, see nsms_web.py
    GET  /admin      web admin panel (only when ADMIN_PASSWORD is set), see nsms_admin.py
    GET  /health    {"ok": true, "token_expires": <unix or null>}

Config (environment, e.g. /etc/nsms-inbox.env):
    NAVATEL_USERNAME   panel username (phone number, e.g. 98912...); leave both empty to run without the API line
    NAVATEL_PASSWORD   panel password
    ADMIN_PASSWORD     admin panel password, at least 12 characters; empty = panel off
    APP_KEY            secret the app sends (generate: python3 -c "import secrets;print(secrets.token_urlsafe(32))")
    LISTEN_HOST        default 127.0.0.1
    LISTEN_PORT        default 8091
    STATE_DIR          default /var/lib/nsms-inbox (keeps the current panel token and gateway.db)
    GW_KEEP_DAYS       default 7 (how long gateway message texts are kept)
    API_KEEP_DAYS      default 30 (how long messages of the API line are kept)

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

from nsms_admin import Admin, MIN_PW
from nsms_routes import Routes
from nsms_navatel import Navatel
from nsms_api import ApiLine
from nsms_gateway import Gateway
from nsms_sip import SipError

PANEL = "https://cp.navatel.ir"
UA = "Mozilla/5.0 (X11; Linux x86_64) nsms-inbox/1.0"
REFRESH_MARGIN = 300        # log in again this many seconds before the token expires
MIN_LOGIN_GAP = 60          # never log in more often than this (avoid locking the account)
MAX_BODY = 32 * 1024
MAX_GW_BODY = 3 * 1024 * 1024   # two minutes of voicemail as base64
# The panel's time filter is off by Iran's UTC offset: a message created at T (UTC) only matches as T - 3:30.
# Start the window that much earlier, or new messages are missed. The app drops duplicates by ulid.
PANEL_FILTER_SKEW = 12600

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
    out["from_timestamp"] = max(0, out["from_timestamp"] - PANEL_FILTER_SKEW)
    return out


def make_handler(panel, app_key, gateway, admin=None, line=None, web=None):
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
                return self._send(200, {"ok": True, "token_expires": panel.token_exp() if panel else None})
            if web and (self._path() + "/").startswith("/web/"):
                return self._web(lambda: web.get(self, self._path()))
            if web and self.path.startswith("/wake?"):         # without /nsms, so never through Caddy
                return self._web(lambda: web.wake(self))
            if admin and self._path() == "/admin":
                return admin.page(self)
            if admin and self._path() in admin.fonts:
                return admin.font(self, self._path())
            self._send(404, {"status": 404, "message": "not found"})

        def _web(self, f):
            try:
                f()
            except (ValueError, TypeError, KeyError, AttributeError) as e:
                self._send(400, {"message": "bad request: %s" % e})
            except SipError as e:
                log.warning("web app: %s", e)
                self._send(502, {"message": "SIP server unreachable"})

        def do_POST(self):
            path = self._path()
            if web and path.startswith("/web/"):
                return self._web(lambda: web.post(self, path[5:]))
            if admin and path.startswith("/admin/api/"):
                return admin.api(self, path[len("/admin/api/"):])
            if path == "/sip/contacts" and admin and admin.sip:
                return self._contacts()
            if path == "/sip/room" and admin and admin.sip:
                return self._room()
            if path not in ("/inbox", "/app/latest", "/app/apk") and not path.startswith(("/gw/", "/api/")):
                return self._send(404, {"status": 404, "message": "not found"})
            auth = self.headers.get("authorization", "")
            given = auth[7:].strip().encode() if auth.lower().startswith("bearer ") else b""
            kid = None if not given else 0 if hmac.compare_digest(given, key) else gateway.key_id(given)
            if kid is None:
                return self._send(401, {"status": 401, "message": "invalid app key"})
            if path.startswith("/app/"):
                return self._app(path[5:])
            if path.startswith("/gw/"):
                return self._gateway(path[4:], kid)
            if not gateway.api_allowed(kid):
                return self._send(403, {"status": 403, "message": "this key may not use the API line"})
            if path.startswith("/api/"):
                return self._api(path[5:], kid)
            try:
                n = int(self.headers.get("content-length") or 0)
                if n > MAX_BODY:
                    raise ValueError("body too large")
                body = _clean_body(self.rfile.read(n))
            except (ValueError, TypeError) as e:
                return self._send(400, {"status": 400, "message": "bad request: %s" % e})
            if not panel:
                return self._send(503, {"status": 503, "message": "Navatel login is not configured on this server"})
            try:
                raw = panel.inbounds(body)
            except PanelError as e:
                return self._send(e.http, {"status": e.http, "message": str(e)})
            except Exception:
                log.exception("inbox failed")
                return self._send(502, {"status": 502, "message": "panel unreachable"})
            self._send(200, raw=raw)

        def _app(self, op):
            """نسخه تازه اپ که publish-app.sh گذاشته است: app/app.json و app/nsms.apk کنار همین فایل"""
            here = os.path.join(os.path.dirname(os.path.abspath(__file__)), "app")
            try:
                with open(os.path.join(here, "app.json"), encoding="utf-8") as f:
                    info = json.load(f)
                if op == "latest":
                    return self._send(200, info)
                with open(os.path.join(here, "nsms.apk"), "rb") as f:
                    data = f.read()
            except (OSError, ValueError):
                return self._send(404, {"status": 404, "message": "no app version on this server"})
            self.send_response(200)
            self.send_header("content-type", "application/vnd.android.package-archive")
            self.send_header("content-length", str(len(data)))
            self.send_header("cache-control", "no-store")
            self.end_headers()
            self.wfile.write(data)

        def _api(self, op, kid):
            if not line or op not in ("messages", "send"):
                return self._send(404, {"status": 404, "message": "not found"})
            try:
                n = int(self.headers.get("content-length") or 0)
                if n < 0 or n > MAX_BODY:
                    raise ValueError("body too large")
                b = json.loads(self.rfile.read(n) or b"{}")
                if not isinstance(b, dict):
                    raise ValueError("body must be an object")
                reply = line.messages(b) if op == "messages" else line.send(b, kid)
            except (ValueError, TypeError, OverflowError) as e:
                return self._send(400, {"status": 400, "message": str(e)})
            except Exception:
                log.exception("api %s failed", op)
                return self._send(500, {"status": 500, "message": "server error"})
            self._send(200, reply)

        def _contacts(self):
            """فهرست داخلی‌ها برای اپ؛ ورود با همان حساب SIP"""
            try:
                n = int(self.headers.get("content-length") or 0)
                if n < 0 or n > 2000:
                    raise ValueError("body too large")
                b = json.loads(self.rfile.read(n) or b"{}")
                ip = (self.headers.get("x-forwarded-for") or self.client_address[0]).split(",")[-1].strip()
                r = admin.sip.directory(b.get("user"), b.get("pass"), ip)
                lines = [] if r is None else admin.sip.lines_for(b["user"])
            except (ValueError, TypeError, AttributeError) as e:
                return self._send(400, {"status": 400, "message": "bad request: %s" % e})
            except Exception:
                log.exception("sip contacts failed")
                return self._send(502, {"status": 502, "message": "SIP server unreachable"})
            if r is None:
                return self._send(401, {"status": 401, "message": "invalid SIP login"})
            self._send(200, {"contacts": r, "lines": lines, "room": True, "roomSip": True})

        def _room(self):
            """گفتگوی گروهی اپ: op یکی از list، add (to، و برای تماس SIP جاری call و peer) و drop (id)؛ ورود با همان حساب SIP"""
            try:
                n = int(self.headers.get("content-length") or 0)
                if n < 0 or n > 2000:
                    raise ValueError("body too large")
                b = json.loads(self.rfile.read(n) or b"{}")
                ip = (self.headers.get("x-forwarded-for") or self.client_address[0]).split(",")[-1].strip()
                sip, user, op = admin.sip, b.get("user"), b.get("op")
                if op not in ("list", "add", "drop"):
                    raise ValueError("bad op")
                if not sip.login(user, b.get("pass"), ip):
                    return self._send(401, {"status": 401, "message": "invalid SIP login"})
                if op == "add":
                    sip.room_add(user, b.get("to"), b.get("call") or "", b.get("peer") or "")
                elif op == "drop":
                    sip.room_drop(user, b.get("id"))
                guests = sip.room_list(user)
            except SipError as e:
                return self._send(409, {"status": 409, "message": str(e)})
            except (ValueError, TypeError, AttributeError) as e:
                return self._send(400, {"status": 400, "message": "bad request: %s" % e})
            except Exception:
                log.exception("sip room failed")
                return self._send(502, {"status": 502, "message": "SIP server unreachable"})
            self._send(200, {"guests": guests})

        def _gateway(self, op, kid):
            try:
                n = int(self.headers.get("content-length") or 0)
                if n < 0 or n > MAX_GW_BODY:
                    raise ValueError("body too large")
                b = json.loads(self.rfile.read(n) or b"{}")
                if op == "poll" and isinstance(b, dict):
                    gateway.key_seen(kid, b.get("device"))
                reply = gateway.handle(op, b)
            except (ValueError, TypeError, KeyError, AttributeError, OverflowError) as e:
                return self._send(400, {"status": 400, "message": "bad request: %s" % e})
            except Exception:
                log.exception("gateway %s failed", op)
                return self._send(500, {"status": 500, "message": "gateway error"})
            if reply is None:
                return self._send(404, {"status": 404, "message": "not found"})
            self._send(200, reply)

    return Handler


def main():
    logging.basicConfig(level=os.environ.get("LOG_LEVEL", "INFO"), format="%(levelname)s %(message)s")
    user, pw, app_key = (os.environ.get(k, "").strip() for k in ("NAVATEL_USERNAME", "NAVATEL_PASSWORD", "APP_KEY"))
    if bool(user) != bool(pw):
        raise SystemExit("set both NAVATEL_USERNAME and NAVATEL_PASSWORD, or neither")
    if len(app_key) < 20:
        raise SystemExit("APP_KEY is too short (use at least 20 random characters)")
    state_dir = os.environ.get("STATE_DIR", "/var/lib/nsms-inbox")
    os.makedirs(state_dir, mode=0o700, exist_ok=True)
    panel = Panel(user, pw, state_dir) if user else None
    gateway = Gateway(os.path.join(state_dir, "gateway.db"), int(os.environ.get("GW_KEEP_DAYS", "7")))
    line = ApiLine(gateway, panel, _clean_body, int(os.environ.get("API_KEEP_DAYS", "30")))
    line.start()
    admin_pw = os.environ.get("ADMIN_PASSWORD", "").strip()
    pw_file = os.path.join(state_dir, "admin_pw")   # رمزِ تغییریافته در پنل اینجا می‌ماند و بر ADMIN_PASSWORD اولویت دارد
    try:
        if os.path.exists(pw_file):
            saved = open(pw_file, encoding="utf-8").read().strip()
            if saved:
                admin_pw = saved
    except OSError:
        pass
    if admin_pw and len(admin_pw) < MIN_PW:
        raise SystemExit("ADMIN_PASSWORD is too short (use at least %d characters)" % MIN_PW)
    sip = voice = web = None
    if os.environ.get("AMI_PASS"):
        from nsms_sip import Ami, Sip
        ami = Ami(os.environ.get("AMI_HOST", "127.0.0.1"), os.environ.get("AMI_PORT", "5038"),
                  os.environ.get("AMI_USER", "nsms"), os.environ["AMI_PASS"])
        sip = Sip(ami, {
            "ts_host": os.environ.get("SIP_TS_HOST", ""),
            "pub_host": os.environ.get("SIP_PUB_HOST", ""),
            "port_udp": os.environ.get("SIP_PORT", "5060"),
            "port_tls": os.environ.get("SIP_PORT_TLS", "5061"),
            "rtp": os.environ.get("SIP_RTP", "10000-10100"),
            "gateway_user": os.environ.get("GATEWAY_USER", "gateway"),
        }, gateway.rows)
        from nsms_voice import Voice
        voice = Voice(sip, os.environ.get("VOICE_DIR", "/var/lib/nsms-voice"))
        from nsms_web import Web
        web = Web(sip, gateway.rows, state_dir, "https://" + (os.environ.get("SIP_PUB_HOST") or "github.com/Aryalleh/nsms"))
    admin = Admin(admin_pw, gateway, panel, line, pw_file, sip, voice, Routes(os.path.join(state_dir, "routes.json")),
                  Navatel(os.environ["NAVATEL_KEY"]) if os.environ.get("NAVATEL_KEY") else None) if admin_pw else None
    host, port = os.environ.get("LISTEN_HOST", "127.0.0.1"), int(os.environ.get("LISTEN_PORT", "8091"))
    log.info("listening on %s:%d", host, port)
    ThreadingHTTPServer((host, port), make_handler(panel, app_key, gateway, admin, line, web)).serve_forever()


if __name__ == "__main__":
    main()
