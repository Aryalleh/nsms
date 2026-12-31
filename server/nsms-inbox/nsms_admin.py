# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""
Web admin panel for nsms-inbox: GET /admin, and POST /admin/api/<op> for the page.

Login with ADMIN_PASSWORD gives an HttpOnly, SameSite=Strict session cookie (12 hours, kept in memory).
Every call must also carry the x-nsms-admin header, which another site cannot send.
"""
import hashlib
import hmac
import json
import logging
import os
import secrets
import threading
import time

from nsms_sip import SipError

VERSION = "4.23"
SESSION = 12 * 3600
MAX_FAILS, FAIL_WINDOW = 5, 900         # wrong passwords per address
MAX_FAILS_ALL = 60                      # and in total, in the same window
MAX_BODY = 64 * 1024
MAX_AUDIO = 3 * 1024 * 1024               # only for BIG_OPS, and only after login
BIG_OPS = ("menu_save", "vm_greeting")
MIN_PW = 8                              # کمینهٔ طول رمز پنل
COOKIE = "nsms_admin"
log = logging.getLogger("nsms-inbox")


class Admin:
    def __init__(self, password, gateway, panel, line, pw_file=None, sip=None, voice=None, routes=None, navatel=None):
        self.password, self.gw, self.panel, self.line = password.encode(), gateway, panel, line
        self.pw_file = pw_file   # فایل قابل‌نوشتن در پوشهٔ وضعیت سرویس؛ هنگام تغییر رمز بازنویسی می‌شود
        self.sip = sip           # مدیریت دروازه SIP از راه AMI (nsms_sip.Sip) یا None اگر پیکربندی نشده
        self.voice = voice       # nsms_voice.Voice یا None
        self.navatel = navatel   # nsms_navatel.Navatel یا None
        self.routes = routes     # nsms_routes.Routes یا None
        self.started = time.time()
        self.lock = threading.Lock()
        self.sessions = {}      # sha256(token) -> expiry
        self.fails = []         # (time, address)
        here = os.path.dirname(os.path.abspath(__file__))
        with open(os.path.join(here, "admin.html"), encoding="utf-8") as f:
            self.html = f.read()
        with open(os.path.join(here, "qrcode.js"), encoding="utf-8") as f:
            self.html = self.html.replace("__QRCODE_JS__", f.read())
        self.fonts = {}
        for w in ("Regular", "Bold"):
            f = os.path.join(here, "Vazirmatn-%s.woff2" % w)
            if os.path.exists(f):
                with open(f, "rb") as fh:
                    self.fonts["/admin/%s.woff2" % w.lower()] = fh.read()
        self.ops = {n[3:]: getattr(self, n) for n in dir(self) if n.startswith("op_")}

    # ------------------------------------------------------------ http

    def font(self, h, path):
        data = self.fonts[path]
        h.send_response(200)
        h.send_header("content-type", "font/woff2")
        h.send_header("content-length", str(len(data)))
        h.send_header("cache-control", "public, max-age=2592000")
        h.end_headers()
        h.wfile.write(data)

    def page(self, h):
        nonce = secrets.token_urlsafe(16)
        data = self.html.replace("__NONCE__", nonce).encode()  # qrcode.js already inlined at load
        h.send_response(200)
        h.send_header("content-type", "text/html; charset=utf-8")
        h.send_header("content-length", str(len(data)))
        h.send_header("cache-control", "no-store")
        h.send_header("content-security-policy",
                      "default-src 'none'; script-src 'nonce-%s'; style-src 'nonce-%s'; connect-src 'self'; font-src 'self'; img-src data:; media-src blob:; "
                      "base-uri 'none'; form-action 'none'; frame-ancestors 'none'" % (nonce, nonce))
        h.send_header("x-content-type-options", "nosniff")
        h.send_header("referrer-policy", "no-referrer")
        h.end_headers()
        h.wfile.write(data)

    def _reply(self, h, code, obj, cookie=None):
        data = json.dumps(obj, ensure_ascii=False).encode()
        h.send_response(code)
        h.send_header("content-type", "application/json; charset=utf-8")
        h.send_header("content-length", str(len(data)))
        h.send_header("cache-control", "no-store")
        if cookie is not None:
            path = h.path.split("?", 1)[0].split("/admin", 1)[0] + "/admin"
            secure = "; Secure" if h.headers.get("x-forwarded-proto") == "https" else ""
            h.send_header("set-cookie", "%s=%s; Path=%s; Max-Age=%d; HttpOnly; SameSite=Strict%s"
                          % (COOKIE, cookie, path, SESSION if cookie else 0, secure))
        h.end_headers()
        h.wfile.write(data)

    @staticmethod
    def _token(h):
        for part in h.headers.get("cookie", "").split(";"):
            k, _, v = part.strip().partition("=")
            if k == COOKIE:
                return hashlib.sha256(v.encode()).hexdigest()
        return ""

    def _logged_in(self, h):
        now = time.time()
        with self.lock:
            self.sessions = {k: v for k, v in self.sessions.items() if v > now}
            return self._token(h) in self.sessions

    def _login(self, h, body):
        # behind the reverse proxy the last X-Forwarded-For entry is the one the proxy added
        addr = h.headers.get("x-forwarded-for", "").split(",")[-1].strip() or h.client_address[0]
        now = time.time()
        with self.lock:
            self.fails = [f for f in self.fails if f[0] > now - FAIL_WINDOW]
            if len(self.fails) >= MAX_FAILS_ALL or sum(a == addr for _, a in self.fails) >= MAX_FAILS:
                return self._reply(h, 429, {"message": "too many attempts"})
            if not hmac.compare_digest(str(body.get("password") or "").encode(), self.password):
                self.fails.append((now, addr))
                log.warning("admin login failed from %s", addr)
                return self._reply(h, 401, {"message": "wrong password"})
            token = secrets.token_urlsafe(32)
            self.sessions[hashlib.sha256(token.encode()).hexdigest()] = now + SESSION
        log.info("admin login from %s", addr)
        self._reply(h, 200, {"ok": True}, cookie=token)

    def api(self, h, op):
        try:
            n = int(h.headers.get("content-length") or 0)
            if n < 0 or n > (MAX_AUDIO if op in BIG_OPS and self._logged_in(h) else MAX_BODY):
                raise ValueError("body too large")
            body = json.loads(h.rfile.read(n) or b"{}")
            if h.headers.get("x-nsms-admin") != "1" or not isinstance(body, dict):
                raise ValueError("bad request")
            if op == "login":
                return self._login(h, body)
            if not self._logged_in(h):
                return self._reply(h, 401, {"message": "login required"})
            if op == "logout":
                with self.lock:
                    self.sessions.pop(self._token(h), None)
                return self._reply(h, 200, {"ok": True}, cookie="")
            if op not in self.ops:
                return self._reply(h, 404, {"message": "not found"})
            self._reply(h, 200, self.ops[op](body))
        except (ValueError, TypeError, KeyError, AttributeError, OverflowError) as e:
            self._reply(h, 400, {"message": str(e)})
        except OSError:
            raise
        except Exception as e:
            log.exception("admin %s failed", op)
            self._reply(h, 502, {"message": str(e) if type(e).__name__ == "PanelError" else "server error"})

    # ------------------------------------------------------------ operations

    def _rows(self, sql, args=()):
        return self.gw.rows(sql, args)

    def op_overview(self, b):
        day = time.time() - 86400
        n = self._rows("SELECT (SELECT count(*) FROM messages) messages, "
                       "(SELECT count(*) FROM jobs WHERE created>? AND state='sent') sent, "
                       "(SELECT count(*) FROM jobs WHERE created>? AND state IN ('failed','expired','canceled')) failed",
                       (day, day))[0]
        return {"version": VERSION, "started": int(self.started), "keep_days": self.gw.keep // 86400, "counts": n,
                "navatel": {"configured": bool(self.panel), "token_expires": self.panel.token_exp() if self.panel else None, "line": self.line.info()},
                "devices": self.gw.handle("devices", {})["devices"], "days": self._days()}

    def _days(self):
        """شمار دریافتی و ارسالی هفت شبانه‌روز گذشته؛ بازه آخر همین ۲۴ ساعت اخیر است"""
        now = int(time.time() * 1000)
        out = [{"end": now - (6 - i) * 86400000, "in": 0, "out": 0} for i in range(7)]
        for r in self._rows("SELECT (? - ts) / 86400000 AS ago, type, count(*) AS n FROM messages "
                            "WHERE ts > ? AND ts <= ? GROUP BY ago, type", (now, now - 7 * 86400000, now)):
            if 0 <= r["ago"] < 7:
                out[6 - r["ago"]]["in" if r["type"] == 1 else "out"] += r["n"]
        return out

    def op_messages(self, b):
        where, args = ["1"], []
        if b.get("device"):
            where.append("device=?")
            args.append(str(b["device"]))
        if b.get("dir") in ("in", "out"):
            where.append("type=1" if b["dir"] == "in" else "type<>1")
        if b.get("q"):
            q = "%" + str(b["q"]).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            where.append("(body LIKE ? ESCAPE '\\' OR addr LIKE ? ESCAPE '\\')")
            args += [q, q]
        offset = max(0, int(b.get("offset") or 0))
        rows = self._rows("SELECT device,mid,addr,body,ts,type,sub FROM messages WHERE %s ORDER BY ts DESC, mid DESC "
                          "LIMIT 51 OFFSET ?" % " AND ".join(where), args + [offset])
        return {"messages": rows[:50], "more": len(rows) > 50}

    def op_jobs(self, b):
        return {"jobs": self._rows("SELECT id,device,sub,dest,text,state,code,created FROM jobs ORDER BY created DESC LIMIT 50")}

    def op_send(self, b):
        return self.gw.handle("send", {k: b.get(k) for k in ("device", "sub", "dest", "text", "id")})

    def op_cancel(self, b):
        return self.gw.handle("cancel", {"id": b.get("id")})

    def op_phone_vm(self, b):
        """پیام‌های صوتی روی خود گوشی؛ همان لحظه پرسیده می‌شود و این‌جا نمی‌ماند"""
        return self.gw.mailbox(b.get("device"), "vm:sound:" + str(b["id"]) if b.get("id") else "vm:list")

    def op_forget_device(self, b):
        dev = str(b["device"])
        for sql in ("DELETE FROM messages WHERE device=?", "DELETE FROM jobs WHERE device=?", "DELETE FROM devices WHERE id=?"):
            self._rows(sql, (dev,))
        return {"ok": True}

    def op_purge(self, b):
        self._rows("DELETE FROM messages")
        self._rows("DELETE FROM jobs WHERE state NOT IN ('queued','taken')")
        self.line.purge()
        return {"ok": True}

    def op_keys(self, b):
        return {"keys": self._keys()}

    def _keys(self):
        """The main key first (id 0), each with the phones that use it"""
        phones = {}
        for r in self._rows("SELECT k.key, d.name FROM key_devices k JOIN devices d ON d.id=k.device ORDER BY k.seen DESC"):
            phones.setdefault(r["key"], []).append(r["name"])
        ks = [{"id": 0, "name": "کلید اصلی (APP_KEY)", "created": None, "used": None, "api": int(self.gw.api_allowed(0))}]
        ks += self._rows("SELECT id,name,created,used,api FROM keys ORDER BY id")
        return [dict(k, phones=phones.get(k["id"], [])) for k in ks]

    def op_key_create(self, b):
        name = str(b.get("name") or "").strip()[:60]
        if not name:
            raise ValueError("name is required")
        return {"key": self.gw.key_create(name, bool(b.get("api")))}

    def op_key_revoke(self, b):
        self.gw.key_revoke(int(b["id"]))
        return {"ok": True}

    def op_change_password(self, b):
        old, new = str(b.get("old") or ""), str(b.get("new") or "")
        if not hmac.compare_digest(old.encode(), self.password):
            raise ValueError("رمز فعلی نادرست است")
        if not MIN_PW <= len(new) <= 128:
            raise ValueError("رمز تازه باید بین %d تا ۱۲۸ نویسه باشد" % MIN_PW)
        if any(c.isspace() for c in new) or any(c in new for c in "\"'\n\r"):
            raise ValueError("رمز نباید فاصله یا گیومه داشته باشد")
        if hmac.compare_digest(new.encode(), self.password):
            raise ValueError("رمز تازه با رمز فعلی یکی است")
        self._write_pw_file(new)
        with self.lock:
            self.password = new.encode()
            self.sessions = {}      # همه نشست‌ها، از جمله همین یکی، باید با رمز تازه وارد شوند
        log.info("admin password changed")
        return {"ok": True}

    def _write_pw_file(self, new):
        """رمز تازه را در پوشهٔ وضعیت سرویس ذخیره می‌کند تا پس از ری‌استارت هم بماند (این فایل بر ADMIN_PASSWORD اولویت دارد)."""
        if not self.pw_file:
            raise ValueError("ذخیرهٔ رمز روی این سرور ممکن نیست")
        try:
            tmp = self.pw_file + ".new"
            with open(tmp, "w", encoding="utf-8") as f:
                f.write(new + "\n")
            os.chmod(tmp, 0o600)
            os.replace(tmp, self.pw_file)
        except OSError:
            raise ValueError("ذخیرهٔ رمز روی سرور ممکن نشد (دسترسی فایل)")

    # ------------------------------------------------------------ SIP gateway

    def _sip(self, fn, *args, **kw):
        if not self.sip:
            raise ValueError("دروازه SIP روی این سرور پیکربندی نشده")
        try:
            return fn(self.sip)(*args, **kw)
        except (SipError, OSError) as e:
            raise ValueError(str(e) if isinstance(e, SipError) else "سرور SIP پاسخ نداد")

    def op_sip(self, b):
        if not self.sip:
            return {"configured": False}
        eps = self._sip(lambda s: s.endpoints)
        otps = [e for e in eps if e.get("trunk", {}).get("otp")]
        if otps and self.navatel:
            try:
                states = self.navatel.states()
            except ValueError:
                states = None
            for e in otps:
                e["login"] = "down" if states is None else states.get(e["trunk"]["otp"]["id"], "lost")
                e["registered"] = e["login"] == "registered"     # آستریسک هر ۱۵ ثانیه می‌پرسد؛ این وضعیت همین لحظه است
        return {"configured": True, "navatel": bool(self.navatel), "info": self.sip.info, "endpoints": eps,
                "default_out": self._sip(lambda s: s.default_out), "default_in": self._sip(lambda s: s.default_in),
                "menus": [{"name": m["name"], "label": m["label"]} for m in self._voice("menus")] if self.voice else []}

    def op_sip_save(self, b):
        return self._sip(lambda s: s.save, b.get("name"), b.get("label"), str(b.get("kind") or "user"),
                         b.get("password"), str(b.get("route") or ""), bool(b.get("create")), b.get("ext"),
                         b.get("inbound"), b.get("trunk"), web=bool(b.get("web")))

    def op_sip_default(self, b):
        self._sip(lambda s: s.set_default, b.get("out"), b.get("in"))
        return {"ok": True}

    def op_sip_route(self, b):
        if b.get("name"):
            self._sip(lambda s: s.set_route, b["name"], str(b.get("route") or ""))
        else:
            self._sip(lambda s: s.set_default, b.get("route"))
        return {"ok": True}

    def _navatel(self):
        if not self.navatel or not self.sip:
            raise ValueError("سرویس نواتل روی این سرور راه‌اندازی نشده")
        return self.navatel

    def op_nava_start(self, b):
        r = self._navatel().start(b.get("phone"))
        log.info("navatel code requested")
        return r

    def op_nava_finish(self, b):
        r = self._navatel().finish(b.get("ref"), b.get("otp"))
        eps = self._sip(lambda s: s.endpoints)
        old = next((e for e in eps if e.get("trunk", {}).get("otp", {}).get("phone") == r["phone"]), None)
        name = old["name"] if old else next(n for n in ("nava%d" % i for i in range(1, 99)) if all(e["name"] != n for e in eps))
        if not old or old["trunk"]["otp"]["id"] != r["id"]:
            label = old["label"] if old else b.get("label") or "نواتل 0" + r["phone"][2:]
            try:
                self._sip(lambda s: s.save, name, label, "trunk", create=not old, trunk={"format": old["trunk"]["format"] if old else "98"},
                          inbound=old["inbound"] if old else None, otp=r)
            except ValueError:
                if not old:
                    self.navatel.remove(r["id"])
                raise
        log.info("navatel number %d logged in: %s", r["id"], r["state"])
        return {"name": name, "state": r["state"], "created": not old}

    def op_sip_remove(self, b):
        otp = next((e["trunk"]["otp"] for e in self._sip(lambda s: s.endpoints) if e["name"] == b.get("name") and e.get("trunk", {}).get("otp")), None)
        self._sip(lambda s: s.remove, b.get("name"))
        if otp and self.navatel:
            try:
                self.navatel.remove(otp["id"])
            except ValueError as e:
                log.warning("navatel number %d not signed off: %s", otp["id"], e)
        return {"ok": True}

    # ------------------------------------------------------------ voice menus, voicemail, call history

    def _voice(self, fn, *args):
        if not self.voice:
            raise ValueError("دروازه SIP روی این سرور پیکربندی نشده")
        try:
            return getattr(self.voice, fn)(*args)
        except SipError as e:
            raise ValueError(str(e))
        except OSError:
            raise ValueError("سرور SIP پاسخ نداد")

    def op_sip_inbound(self, b):
        self._sip(lambda s: s.set_inbound, b.get("line"), b.get("target"))
        return {"ok": True}

    def op_voice(self, b):
        return {"menus": self._voice("menus"), "rules": self._voice("rules"), "messages": self._voice("voicemail"),
                "greeting": os.path.exists(self.voice._path("vm-greeting")), "calls": self._voice("calls")}

    def op_menu_save(self, b):
        return self._voice("menu_save", b)

    def op_menu_remove(self, b):
        self._voice("menu_remove", b.get("name"))
        return {"ok": True}

    def op_rules_save(self, b):
        self._voice("rules_save", b)
        return {"ok": True}

    def op_sound(self, b):
        return {"audio": self._voice("sound", b.get("name"))}

    def op_vm_greeting(self, b):
        self._voice("greeting", b.get("audio"))
        return {"ok": True}

    def op_vm_remove(self, b):
        self._voice("voicemail_remove", b.get("id"))
        return {"ok": True}

    # ------------------------------------------------------------ routing table

    def op_routes(self, b):
        return self.routes.table() if self.routes else {"configured": False}

    def op_route_save(self, b):
        self.routes.save(b)
        log.info("route saved: %r -> %r", str(b.get("dest"))[:80], b.get("exit"))
        return {"ok": True}

    def op_route_remove(self, b):
        self.routes.remove(b.get("dest"))
        log.info("route removed: %r", str(b.get("dest"))[:80])
        return {"ok": True}

    # ------------------------------------------------------------ the Navatel API line

    def op_api(self, b):
        return {"config": self.line.config(), "info": self.line.info(), "keys": self._keys()}

    def op_api_save(self, b):
        self.line.save(b)
        return {"ok": True}

    def op_api_send(self, b):
        return self.line.send(b, None)

    def op_api_messages(self, b):
        names = {k["id"]: k["name"] for k in self._keys()}
        r = self.line.recent(str(b.get("q") or ""), max(0, int(b.get("offset") or 0)))
        for m in r["messages"]:
            k = m.pop("key")
            m["by"] = "" if m["dir"] == "in" else "پنل مدیریت" if k is None else names.get(k, "کلید باطل‌شده")
        return r

    def op_key_api(self, b):
        self.gw.api_allow(int(b["id"]), bool(b.get("on")))
        log.info("API line permission of key %d: %s", int(b["id"]), bool(b.get("on")))
        return {"ok": True}
