# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""مدیریت دروازه SIP (Asterisk) از پنل nsms، از راه AMI روی ۱۲۷.۰.۰.۱.

سرویس nsms-inbox با کاربر محدود اجرا می‌شود و به /etc/asterisk دسترسی ندارد؛ پس
تنظیم‌ها از راه Asterisk Manager Interface انجام می‌شود (خود Asterisk فایل‌ها را
می‌نویسد). کاربران و گوشی‌ها در pjsip_wizard.conf مدیریت می‌شوند؛ gateway/test پایه‌اند.
"""
import hmac
import re
import secrets
import select
import socket
import threading
import time

BASE = {"gateway", "test"}          # نقطه‌های پایه در pjsip.conf (این‌جا مدیریت نمی‌شوند)
MANAGED_FILE = "pjsip_wizard.conf"
RESERVED = {"none", "default-out", "anonymous", "general", "global", "system"}
EXTS = [str(n) for n in range(201, 300)]    # 1xx نه: شماره‌های اضطراری مثل ۱۱۰ و ۱۱۲ آن‌جاست
NAME_RE = re.compile(r"[a-z][a-z0-9_-]{1,29}")   # با حرف شروع می‌شود تا با شماره تلفن اشتباه نشود


class SipError(Exception):
    pass


class Ami:
    """کلاینت کمینهٔ AMI: برای هر درخواست یک اتصال تازه (کم‌ترافیک)."""

    def __init__(self, host, port, user, secret):
        self.host, self.port, self.user, self.secret = host, int(port), user, secret
        self.lock = threading.Lock()

    @staticmethod
    def _request(s, d):
        """یک درخواست بفرست و پاسخ همان را (از روی ActionID) برگردان؛ رویدادهای دیگر نادیده گرفته می‌شوند."""
        aid = secrets.token_hex(6)
        if any("\n" in str(v) or "\r" in str(v) for v in d.values()):
            raise SipError("مقدار نامعتبر")
        s.sendall(("".join("%s: %s\r\n" % kv for kv in d.items()) + "ActionID: %s\r\n\r\n" % aid).encode())
        data, end = b"", time.time() + 8
        while time.time() < end:
            *blocks, data = data.split(b"\r\n\r\n")
            for b in blocks:
                if ("ActionID: " + aid).encode() in b:
                    return b.decode("utf-8", "replace")
            if not select.select([s], [], [], max(0, end - time.time()))[0]:
                break
            chunk = s.recv(65536)
            if not chunk:
                break
            data += chunk
        raise SipError("سرور SIP پاسخ نداد")

    def _run(self, d):
        with self.lock, socket.create_connection((self.host, self.port), 5) as s:
            s.settimeout(8)
            banner = b""
            while not banner.endswith(b"\n"):
                c = s.recv(1)
                if not c:
                    raise SipError("سرور SIP پاسخ نداد")
                banner += c
            if "Response: Success" not in self._request(s, {"Action": "Login", "Username": self.user, "Secret": self.secret, "Events": "off"}):
                raise SipError("AMI login failed")
            return self._request(s, d)

    def command(self, cli):
        out = self._run({"Action": "Command", "Command": cli})
        return "\n".join(ln[8:] for ln in out.split("\r\n") if ln.startswith("Output: "))

    def update_config(self, filename, actions):
        d = {"Action": "UpdateConfig", "SrcFilename": filename, "DstFilename": filename, "Reload": "yes"}
        for i, (act, cat, var, val) in enumerate(actions):
            k = "%06d" % i
            d["Action-" + k], d["Cat-" + k] = act, cat
            if var is not None:
                d["Var-" + k] = var
            if val is not None:
                d["Value-" + k] = val
        resp = self._run(d)
        if "Response: Success" not in resp:
            raise SipError("UpdateConfig failed: " + " ".join(resp.split())[:200])


class Sip:
    """کاربران VoIP و گوشی‌های دروازه.

    هر نقطه یک بخش [name] از نوع wizard در pjsip_wizard.conf است؛ Asterisk از روی آن endpoint و aor هم‌نام
    می‌سازد (نام aor باید با نام کاربری یکی باشد وگرنه REGISTER رد می‌شود). نام نمایشی و نوع در پایگاه nsms است و
    مسیر خروجی هر کاربر در AstDB تا dialplan آن را بخواند:
        nsms-user/<name> = user|phone     nsms-out/<user> = <phone>|none     nsms/default-out = <phone>
        nsms-ext/<201..299> = <name>      nsms-extof/<name> = <شماره داخلی>
    """

    def __init__(self, ami, info, rows=None):
        self.ami, self.info, self.rows = ami, info, rows
        self.lock = threading.RLock()
        self.fails = {}
        if rows:
            rows("CREATE TABLE IF NOT EXISTS sip_users(name TEXT PRIMARY KEY, label TEXT, kind TEXT, created REAL)")

    # ---- AstDB

    def _db(self, family):
        out = {}
        for ln in self.ami.command("database show " + family).splitlines():
            m = re.match(r"/%s/(\S+)\s*:\s*(\S*)\s*$" % re.escape(family), ln)
            if m:
                out[m.group(1)] = m.group(2)
        return out

    def _put(self, family, key, val):
        self.ami.command("database put %s %s %s" % (family, key, val))

    def _drop(self, family, key):
        self.ami.command("database del %s %s" % (family, key))

    def password(self, name):
        """رمز فعلی کاربر از خود Asterisk؛ فقط برای مقایسه"""
        out = self.ami._run({"Action": "GetConfig", "Filename": MANAGED_FILE, "Category": name})
        m = re.search(r"(?m)^Line-\d+-\d+: inbound_auth/password=(.*?)\r?$", out)
        return m.group(1) if m else ""

    # ---- داخلی‌ها

    def _exts(self, names):
        """{name: ext}؛ به هر کاربر بی‌داخلی اولین شماره آزاد را می‌دهد"""
        with self.lock:
            by = self._db("nsms-ext")
            cur = {n: e for e, n in by.items() if e in EXTS}
            for n in sorted(names):
                if n not in cur and n not in BASE:
                    e = next((x for x in EXTS if x not in by), None)
                    if not e:
                        break
                    self._set_ext(n, e, "")
                    by[e], cur[n] = n, e
            return cur

    def _set_ext(self, name, ext, old):
        if old and old != ext:
            self._drop("nsms-ext", old)
        self._put("nsms-ext", ext, name)
        self._put("nsms-extof", name, ext)

    def directory(self, user, password, ip=""):
        """فهرست داخلی‌ها برای خود اپ، با همان نام کاربری و رمز SIP؛ None یعنی ورود رد شد"""
        now = time.time()
        with self.lock:
            self.fails = {k: [t for t in v if now - t < 600] for k, v in self.fails.items() if v and now - v[-1] < 600}
            if len(self.fails.get(ip, ())) >= 10:
                return None
        ok = isinstance(user, str) and isinstance(password, str) and NAME_RE.fullmatch(user) and user not in BASE
        real = self.password(user) if ok else ""
        if not real or not hmac.compare_digest(real.encode(), password.encode()):
            with self.lock:
                self.fails.setdefault(ip, []).append(now)
            return None
        return [{"ext": e["ext"], "name": e["name"], "label": e["label"], "online": e["registered"], "me": e["name"] == user}
                for e in self.endpoints() if e["ext"]]

    # ---- خواندن

    def _live(self):
        eps = {}
        for ln in self.ami.command("pjsip show endpoints").splitlines():
            if "Endpoint:" not in ln or "<Endpoint" in ln:
                continue
            m = re.search(r"Endpoint:\s+(\S+?)(?:/\S+)?\s{2,}(\S.*?)(?:\s{2,}|$)", ln)
            if m:
                eps[m.group(1)] = m.group(2).strip()
        return eps

    def endpoints(self):
        live, out = self._live(), self._db("nsms-out")
        meta = {r["name"]: r for r in self.rows("SELECT name,label,kind FROM sip_users")} if self.rows else {}
        exts = self._exts(live)
        res = []
        for name, state in live.items():
            m = meta.get(name, {})
            res.append({
                "name": name,
                "label": m.get("label") or "",
                "kind": m.get("kind") or ("phone" if name == self.info.get("gateway_user") else "user"),
                "ext": exts.get(name, ""),
                "state": state,
                "registered": "Unavailable" not in state and "Invalid" not in state,
                "busy": "In use" in state and "Not in use" not in state,
                "route": out.get(name, ""),
                "base": name in BASE,
            })
        return sorted(res, key=lambda e: (e["kind"] != "phone", e["name"]))

    def default_out(self):
        return self._db("nsms").get("default-out", self.info.get("gateway_user") or "gateway")

    # ---- نوشتن

    @staticmethod
    def _name(name):
        name = str(name or "").strip().lower()
        if not NAME_RE.fullmatch(name) or name in RESERVED:
            raise SipError("نام کاربری نامعتبر است (حروف کوچک انگلیسی، عدد، - و _؛ ۲ تا ۳۰ نویسه)")
        return name

    def _phones(self, eps):
        return {e["name"] for e in eps if e["kind"] == "phone"}

    def save(self, name, label="", kind="user", password="", route="", create=False, ext=""):
        """ساخت یا ویرایش؛ هنگام ساخت، رمزِ خالی یعنی خود سرور رمز قوی بسازد. رمز فقط همین‌جا برگردانده می‌شود."""
        name = self._name(name)
        label = " ".join(str(label or "").split())[:40]
        password = str(password or "")
        ext = str(ext or "").strip()
        if ext and ext not in EXTS:
            raise SipError("شماره داخلی باید از ۲۰۱ تا ۲۹۹ باشد")
        if kind not in ("user", "phone"):
            raise SipError("نوع نامعتبر است")
        if password and not re.fullmatch(r"[!-~]{10,64}", password) or any(c in password for c in "\"';\\"):
            raise SipError("رمز باید ۱۰ تا ۶۴ نویسه انگلیسی و بدون فاصله، گیومه، ; یا \\ باشد")
        with self.lock:
            eps = {e["name"]: e for e in self.endpoints()}
            old = eps.get(name)
            if create and old:
                raise SipError("این نام کاربری از قبل هست")
            if not create and not old:
                raise SipError("این نقطه پیدا نشد")
            if route and route != "none" and route not in self._phones(eps.values()):
                raise SipError("گوشی خروجی پیدا نشد")
            by = self._db("nsms-ext")
            if ext and by.get(ext, name) != name:
                raise SipError("این شماره داخلی مال «%s» است" % by[ext])
            if name in BASE:
                if password or kind != old["kind"]:
                    raise SipError("رمز و نوع نقطه‌های پایه فقط روی سرور عوض می‌شود")
            else:
                if create and not password:
                    password = secrets.token_urlsafe(15)
                if old and old["kind"] == "phone" and kind == "user":
                    self._check_unused(name, eps.values())
                self._write(name, kind, password, create)
            if self.rows:
                self.rows("INSERT INTO sip_users(name,label,kind,created) VALUES(?,?,?,?) "
                          "ON CONFLICT(name) DO UPDATE SET label=excluded.label, kind=excluded.kind",
                          (name, label, kind, time.time()))
            self._put("nsms-user", name, kind)
            if name not in BASE:
                had = next((e for e, n in by.items() if n == name), "")
                ext = ext or had
                if ext:
                    self._set_ext(name, ext, had)
                else:
                    ext = self._exts([name]).get(name, "")
            if route and kind == "user":
                self._put("nsms-out", name, route)
            else:
                self._drop("nsms-out", name)
        return {"name": name, "password": password, "ext": ext}

    def _write(self, name, kind, password, create):
        ctx = "from-gateway" if kind == "phone" else "from-internal"
        if not create:
            acts = [("Update", name, "endpoint/context", ctx), ("Update", name, "aor/max_contacts", "1" if kind == "phone" else "3")]
            if password:
                acts.append(("Update", name, "inbound_auth/password", password))
        else:
            acts = [("NewCat", name, None, None)] + [("Append", name, k, v) for k, v in (
                ("type", "wizard"), ("accepts_registrations", "yes"), ("accepts_auth", "yes"),
                ("inbound_auth/username", name), ("inbound_auth/password", password),
                ("endpoint/context", ctx), ("endpoint/disallow", "all"), ("endpoint/allow", "ulaw,alaw"),
                ("endpoint/direct_media", "no"), ("endpoint/rtp_symmetric", "yes"), ("endpoint/force_rport", "yes"),
                ("endpoint/rewrite_contact", "yes"), ("endpoint/media_encryption", "sdes"),
                ("endpoint/media_encryption_optimistic", "yes"),
                ("aor/max_contacts", "1" if kind == "phone" else "3"), ("aor/remove_existing", "yes"),
                ("aor/qualify_frequency", "30"))]
        self.ami.update_config(MANAGED_FILE, acts)

    def _check_unused(self, name, eps):
        if name == self.default_out():
            raise SipError("این گوشی خروجی پیش‌فرض است؛ اول گوشی دیگری را پیش‌فرض کنید")
        users = [e["name"] for e in eps if e["route"] == name]
        if users:
            raise SipError("این گوشی خروجیِ این کاربران است: " + "، ".join(users))

    def set_default(self, name):
        name = self._name(name)
        with self.lock:
            if name not in self._phones(self.endpoints()):
                raise SipError("گوشی خروجی پیدا نشد")
            self._put("nsms", "default-out", name)

    def remove(self, name):
        name = self._name(name)
        if name in BASE:
            raise SipError("نقطه‌های پایه را نمی‌توان حذف کرد")
        with self.lock:
            self._check_unused(name, self.endpoints())
            self.ami.update_config(MANAGED_FILE, [("DelCat", name, None, None)])
            self._drop("nsms-user", name)
            self._drop("nsms-out", name)
            for e, n in self._db("nsms-ext").items():
                if n == name:
                    self._drop("nsms-ext", e)
            self._drop("nsms-extof", name)
            if self.rows:
                self.rows("DELETE FROM sip_users WHERE name=?", (name,))
