# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""مدیریت دروازه SIP (Asterisk) از پنل nsms، از راه AMI روی ۱۲۷.۰.۰.۱.

سرویس nsms-inbox با کاربر محدود اجرا می‌شود و به /etc/asterisk دسترسی ندارد؛ پس
تنظیم‌ها از راه Asterisk Manager Interface انجام می‌شود (خود Asterisk فایل‌ها را
می‌نویسد). کاربران و گوشی‌ها در pjsip_wizard.conf مدیریت می‌شوند؛ gateway/test پایه‌اند.
"""
import hmac
import json
import re
import secrets
import select
import socket
import threading
import time

BASE = {"gateway", "test"}          # نقطه‌های پایه در pjsip.conf (این‌جا مدیریت نمی‌شوند)
MANAGED_FILE = "pjsip_wizard.conf"
RESERVED = {"none", "all", "vm", "ring", "go", "default-out", "anonymous", "general", "global", "system"}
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
        nsms-user/<name> = user|phone|trunk
        nsms-out/<name>  = none یا فهرست خط‌ها به ترتیب؛ هر خط: <phone>، <phone>.<سیم ۱|۲> یا <trunk>
        nsms-in/<خط>     = all|none|vm|@<منو> یا فهرست کاربران و گوشی‌ها          nsms/default-out، nsms/default-in، nsms/all-users
        nsms-fmt/<trunk> = 98|+98  قالب شماره برای این ارائه‌دهنده؛ نبودن یعنی همان که گرفته شده
        nsms-web/<name>  = 1  کاربر آیفون یا مرورگر: WebRTC، و تماس ورودی با اعلان بیدارش می‌کند
        nsms-own/<98...> = <trunk>  شماره خود این خط؛ تماس کاربران با آن از سرور بیرون نمی‌رود
        nsms-ext/<201..299> = <name>      nsms-extof/<name> = <شماره داخلی>
    """

    def __init__(self, ami, info, rows=None):
        self.ami, self.info, self.rows = ami, info, rows
        self.lock = threading.RLock()
        self.fails = {}
        if rows:
            rows("CREATE TABLE IF NOT EXISTS web_push(endpoint TEXT PRIMARY KEY, user TEXT, p256dh TEXT, auth TEXT, created REAL)")
            rows("CREATE TABLE IF NOT EXISTS sip_users(name TEXT PRIMARY KEY, label TEXT, kind TEXT, created REAL)")
            if "cfg" not in {c["name"] for c in rows("PRAGMA table_info(sip_users)")}:
                rows("ALTER TABLE sip_users ADD COLUMN cfg TEXT")      # تنظیمات ترانک، بدون رمز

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

    def _set(self, family, key, val):
        self._put(family, key, val) if val else self._drop(family, key)

    def _target_keys(self):
        """همه جاهایی که مقصد تماس ورودی دارند: [(family, key, value)]"""
        return ([("nsms-in", k, v) for k, v in self._db("nsms-in").items()]
                + [("nsms-menu", k, v) for k, v in self._db("nsms-menu").items() if not k.endswith(".ext")]
                + [("nsms", k, v) for k, v in self._db("nsms").items() if k in ("default-in", "noanswer", "closed")])

    def menu_names(self):
        return {k.split(".")[0] for k in self._db("nsms-menu")}

    def lines_for(self, user):
        """خط‌هایی که این کاربر در اپ می‌تواند برای تماس بیرونی انتخاب کند: همان فهرست مجاز خودش یا پیش‌فرض"""
        eps, out = {e["name"]: e for e in self.endpoints()}, []
        route = eps[user]["route"] if user in eps else "none"
        route = route or self.default_out()
        for x in route.split(",") if route != "none" else []:
            n, _, sim = x.partition(".")
            e = eps.get(n)
            if not e or n == user or e["kind"] not in ("phone", "trunk"):
                continue
            for s in ([sim] if sim else ["1", "2"]) if e["kind"] == "phone" else [""]:
                i = n + ("." + s if s else "")
                if all(o["id"] != i for o in out):
                    out.append({"id": i, "label": e["label"] or n, "sim": int(s or 0), "online": e["registered"]})
        return out

    def is_web(self, name):
        return self._db("nsms-web").get(name) == "1"

    def _drop(self, family, key):
        self.ami.command("database del %s %s" % (family, key))

    def password(self, name):
        """رمز فعلی کاربر از خود Asterisk؛ فقط برای مقایسه"""
        out = self.ami._run({"Action": "GetConfig", "Filename": MANAGED_FILE, "Category": name})
        m = re.search(r"(?m)^Line-\d+-\d+: (?:in|out)bound_auth/password=(.*?)\r?$", out)
        return m.group(1) if m else ""

    # ---- داخلی‌ها

    def _exts(self, names):
        """{name: ext}؛ به هر کاربر بی‌داخلی اولین شماره آزاد را می‌دهد"""
        with self.lock:
            by = self._db("nsms-ext")
            cur = {n: e for e, n in by.items() if e in EXTS}
            trunks = {n for n, k in self._db("nsms-user").items() if k == "trunk"}
            for n in sorted(names):
                if n not in cur and n not in BASE and n not in trunks:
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

    def login(self, user, password, ip=""):
        """ورود اپ با همان نام کاربری و رمز SIP؛ بعد از چند رمز اشتباه از یک نشانی، ده دقیقه بسته می‌ماند"""
        now = time.time()
        with self.lock:
            self.fails = {k: [t for t in v if now - t < 600] for k, v in self.fails.items() if v and now - v[-1] < 600}
            if len(self.fails.get(ip, ())) >= 10:
                return False
        ok = isinstance(user, str) and isinstance(password, str) and NAME_RE.fullmatch(user) and user not in BASE
        real = self.password(user) if ok and self._db("nsms-user").get(user) != "trunk" else ""
        if not real or not hmac.compare_digest(real.encode(), password.encode()):
            with self.lock:
                self.fails.setdefault(ip, []).append(now)
            return False
        return True

    def directory(self, user, password, ip=""):
        """فهرست داخلی‌ها برای خود اپ؛ None یعنی ورود رد شد"""
        if not self.login(user, password, ip):
            return None
        return [{"ext": e["ext"], "name": e["name"], "label": e["label"], "online": e["registered"], "me": e["name"] == user}
                for e in self.endpoints() if e["ext"] and e["kind"] != "trunk"]

    # ---- گفتگوی گروهی: کاربر در اتاق خودش است (room*) و بقیه از این‌جا به آن صدا می‌شوند

    ROOM_MAX = 8
    GUEST_RE = re.compile(r"[0-9]{10}")

    def _room(self, user):
        """(کاربر در اتاقش هست؟، {id: نام کانال}، {id: وصل شده؟})"""
        here, chans, up = False, {}, {}
        for ln in self.ami.command("core show channels concise").splitlines():
            f = ln.split("!")
            if len(f) < 6:
                continue
            if re.fullmatch(r"PJSIP/%s-[0-9a-f]{8}" % re.escape(user), f[0]) and f[5] == "ConfBridge":
                here = True
            m = re.fullmatch(r"Local/([0-9]{10})@nsms-add-[0-9a-f]+;1", f[0])
            i = m.group(1) if m else f[2] if f[1] == "nsms-guest" else ""      # دومی: طرف تماس SIP که به اتاق آورده شده
            if i:
                chans[i], up[i] = f[0], f[5] == "ConfBridge"
        return here, chans, up

    def _guests(self, user):
        return {i: v.split("/", 1)[1] for i, v in self._db("nsms-room").items() if v.split("/", 1)[0] == user and "/" in v}

    def room_list(self, user):
        _, chans, up = self._room(user)
        return [{"id": i, "to": to.split("*")[0], "active": up[i]} for i, to in sorted(self._guests(user).items()) if i in chans]

    def _move_call(self, user, call_id, peer):
        """هر دو سوی تماس SIP جاری کاربر را به اتاقش می‌برد؛ call_id شناسه SIP همان تماس روی گوشی است"""
        if not re.fullmatch(r"[\x21-\x7e]{1,200}", str(call_id or "")):
            raise SipError("گفتگوی گروهی باز نیست")
        rows = [ln.split("!") for ln in self.ami.command("core show channels concise").splitlines()]
        for f in rows:
            if len(f) < 14 or not f[-2] or not re.fullmatch(r"PJSIP/%s-[0-9a-f]{8}" % re.escape(user), f[0]):
                continue
            r = self.ami._run({"Action": "Getvar", "Channel": f[0], "Variable": "CHANNEL(pjsip,call-id)"})
            if not re.search(r"(?m)^Value: %s\r?$" % re.escape(call_id), r):
                continue
            other = [o[0] for o in rows if len(o) >= 14 and o[-2] == f[-2] and o[0] != f[0]]
            if len(other) != 1 or not re.fullmatch(r"PJSIP/[a-z0-9_-]+-[0-9a-f]{8}", other[0]):
                break
            i = self._new_guest(user, peer if re.fullmatch(r"\+?[0-9]{2,20}", str(peer or "")) else "0")
            r = self.ami._run({"Action": "Redirect", "Channel": f[0], "Context": "nsms-room", "Exten": "join", "Priority": 1,
                               "ExtraChannel": other[0], "ExtraContext": "nsms-guest", "ExtraExten": i, "ExtraPriority": 1})
            if "Response: Success" not in r:
                self._drop("nsms-room", i)
                break
            threading.Thread(target=self._room_watch, args=(user, i), daemon=True).start()
            threading.Thread(target=self._room_empty, args=(user,), daemon=True).start()
            return
        raise SipError("این تماس را نمی‌شود گروهی کرد")

    def _new_guest(self, user, to):
        i, taken = int(time.time()), self._db("nsms-room")       # به ترتیب افزوده شدن
        while str(i) in taken:
            i += 1
        self._put("nsms-room", str(i), user + "/" + to)
        return str(i)

    def _room_empty(self, user):
        """اتاقی که از تماس SIP ساخته شده بی‌مهمان معنا ندارد: تماس صاحبش هم تمام شود"""
        empty = away = 0
        while empty < 2 and away < 3:
            time.sleep(2)
            try:
                guests = self._guests(user)
                here, chans, _ = self._room(user)
                away = 0 if here else away + 1
                empty = 0 if any(i in chans for i in guests) else empty + 1
                if empty >= 2 and here:
                    for ln in self.ami.command("core show channels concise").splitlines():
                        f = ln.split("!")
                        if len(f) > 5 and f[1] == "nsms-room" and f[5] == "ConfBridge" and re.fullmatch(r"PJSIP/%s-[0-9a-f]{8}" % re.escape(user), f[0]):
                            self.ami.command("channel request hangup " + f[0])
            except (SipError, OSError):
                time.sleep(3)

    def room_add(self, user, to, call_id="", peer=""):
        """to را به اتاق کاربر صدا می‌زند؛ با call_id اگر اتاق باز نیست تماس SIP جاری اول به اتاق برده می‌شود"""
        to = str(to or "")
        if not re.fullmatch(r"\+?[0-9]{3,20}(\*[a-z][a-z0-9_.-]{0,40})?", to):
            raise SipError("شماره معتبر نیست")
        with self.lock:
            if self._db("nsms-extof").get(user) == to:
                raise SipError("این داخلی خودتان است")
            if call_id and to.split("*")[0] == str(peer or ""):
                raise SipError("این شماره در گفتگو هست")
            if call_id and not self._room(user)[0]:
                self._move_call(user, call_id, peer)
            for n in range(5):                  # شاید اتاق همین حالا باز شده باشد
                here, chans, _ = self._room(user)
                if here:
                    break
                time.sleep(.4)
            else:
                raise SipError("گفتگوی گروهی باز نیست")
            guests = self._guests(user)
            for i in [i for i in guests if i not in chans]:
                self._drop("nsms-room", i)
                guests.pop(i)
            if len(guests) >= self.ROOM_MAX:
                raise SipError("بیشتر از %d نفر نمی‌شود" % self.ROOM_MAX)
            if to.split("*")[0] in {v.split("*")[0] for v in guests.values()}:
                raise SipError("این شماره در گفتگو هست")
            i = self._new_guest(user, to)
            self.ami.command("channel originate Local/%s@nsms-add/n extension %s@nsms-guest" % (i, i))
            for n in range(10):                 # originate زودتر از ساخته شدن کانال برمی‌گردد؛ بدون صبر، افزودن بعدی این ردیف را رفته می‌داند
                if i in self._room(user)[1]:
                    break
                time.sleep(.1)
        threading.Thread(target=self._room_watch, args=(user, i), daemon=True).start()
        return i

    def room_drop(self, user, i):
        if not self.GUEST_RE.fullmatch(str(i or "")) or i not in self._guests(user):
            raise SipError("این نفر در گفتگو نیست")
        chan = self._room(user)[1].get(i)
        if chan:
            self.ami.command("channel request hangup " + chan)

    def _room_watch(self, user, i):
        """صاحب اتاق که رفت، زنگ این نفر هم قطع شود؛ در پایان ردیفش پاک می‌شود"""
        away = gone = 0
        while gone < 2:
            time.sleep(2)
            try:
                here, chans, _ = self._room(user)
                gone = 0 if i in chans else gone + 1
                away = 0 if here else away + 1
                if away >= 2 and i in chans:
                    self.ami.command("channel request hangup " + chans[i])
            except (SipError, OSError):
                time.sleep(3)
        try:
            self._drop("nsms-room", i)
        except (SipError, OSError):
            pass        # با افزودن بعدی پاک می‌شود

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
        live, out, inb = self._live(), self._db("nsms-out"), self._db("nsms-in")
        meta = {r["name"]: r for r in self.rows("SELECT name,label,kind,cfg FROM sip_users")} if self.rows else {}
        exts = self._exts(live)
        webs = self._db("nsms-web")
        regs = self._regs() if any(m["kind"] == "trunk" for m in meta.values()) else {}
        fmts = self._db("nsms-fmt") if any(m["kind"] == "trunk" for m in meta.values()) else {}
        own = self._db("nsms-own") if any(m["kind"] == "trunk" for m in meta.values()) else {}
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
                "inbound": {k: inb.get(name + ("." + k if k else ""), "") for k in ("", "1", "2")},
                "base": name in BASE,
                "web": webs.get(name) == "1",
            })
            if m.get("kind") == "trunk":
                res[-1]["trunk"] = c = json.loads(m.get("cfg") or "{}")
                c["format"] = fmts.get(name, "")
                c["own"] = sorted(n for n, t in own.items() if t == name)
                if c.get("register"):
                    res[-1]["state"] = regs.get(name, "")
                    res[-1]["registered"] = regs.get(name) == "Registered"
        return sorted(res, key=lambda e: (e["kind"] != "phone", e["name"]))

    def _regs(self):
        """{trunk: وضعیت ثبت‌نام نزد ارائه‌دهنده}"""
        out = {}
        for ln in self.ami.command("pjsip show registrations").splitlines():
            m = re.match(r"\s*(\S+?)-reg-\d+/\S+\s+\S+\s+(\w+)", ln)
            if m:
                out[m.group(1)] = m.group(2)
        return out

    def default_out(self):
        return self._db("nsms").get("default-out", self.info.get("gateway_user") or "gateway")

    def default_in(self):
        return self._db("nsms").get("default-in", "all")

    # ---- نوشتن

    @staticmethod
    def _own(text):
        """شماره‌های خود یک خط، جداشده با ویرگول یا سطر تازه، همه به شکل 98... که dialplan می‌سازد"""
        res = []
        for x in re.split(r"[,،;\n]", str(text or "")):
            n = "".join(str(int(c)) if c.isdecimal() else c for c in x if c not in " \t\r-()\u200c\u200e\u200f\u202a\u202c")
            if not n:
                continue
            n = re.sub(r"^(\+|00)", "", n) if re.match(r"\+|00", n) else re.sub(r"^0", "98", n) if n[0] == "0" else n if n.startswith("98") else ""
            if not re.fullmatch(r"[1-9][0-9]{7,14}", n):
                raise SipError("شماره این خط نامعتبر است: " + x.strip()[:30] + " (مثلاً 02112345678)")
            if n not in res:
                res.append(n)
        if len(res) > 20:
            raise SipError("برای هر خط حداکثر ۲۰ شماره")
        return res

    @staticmethod
    def _name(name):
        name = str(name or "").strip().lower()
        if not NAME_RE.fullmatch(name) or name in RESERVED:
            raise SipError("نام کاربری نامعتبر است (حروف کوچک انگلیسی، عدد، - و _؛ ۲ تا ۳۰ نویسه)")
        return name

    @staticmethod
    def _lines(route, eps, me=""):
        """فهرست خط‌های خروجی را بررسی و یکدست می‌کند؛ "" یعنی پیش‌فرض"""
        route = str(route or "").strip()
        if route in ("", "none"):
            return route
        kinds, res = {e["name"]: e["kind"] for e in eps}, []
        for x in route.split(","):
            n, dot, sim = x.partition(".")
            if n == me or kinds.get(n) not in ("phone", "trunk") or dot and (sim not in ("1", "2") or kinds[n] != "phone"):
                raise SipError("خط خروجی پیدا نشد: " + x[:40])
            if x not in res:
                res.append(x)
        if len(res) > 5:
            raise SipError("حداکثر ۵ خط خروجی")
        return ",".join(res)

    def _targets(self, val, eps, menus=None):
        val = str(val or "").strip()
        if val in ("", "all", "none", "vm"):
            return val
        if val.startswith("@"):
            if val[1:] not in (self.menu_names() if menus is None else menus):
                raise SipError("این منو پیدا نشد")
            return val
        users, res = {e["name"] for e in eps if e["kind"] in ("user", "phone")}, list(dict.fromkeys(val.split(",")))
        if not set(res) <= users:
            raise SipError("کاربر مقصد تماس ورودی پیدا نشد")
        if len(",".join(res)) > 240:
            raise SipError("تعداد کاربران زیاد است؛ «همه کاربران» را انتخاب کنید")
        return ",".join(res)

    def _put_in(self, name, kind, inbound):
        for k in ("", "1", "2"):
            key, v = name + ("." + k if k else ""), inbound.get(k, "") if kind != "user" and (not k or kind == "phone") else ""
            if v:
                self._put("nsms-in", key, v)
            else:
                self._drop("nsms-in", key)

    def set_inbound(self, line, target):
        """مقصد تماس ورودی یک خط: <گوشی>، <گوشی>.<سیم> یا <ترانک>؛ خالی یعنی پیش‌فرض"""
        line = str(line or "")
        with self.lock:
            eps = self.endpoints()
            if not line or line == "none" or "," in line or self._lines(line, eps) != line:
                raise SipError("خط پیدا نشد")
            self._set("nsms-in", line, self._targets(target, eps))

    def _sync_users(self):
        """فهرست «همه کاربران» برای dialplan"""
        names = [n for n, k in sorted(self._db("nsms-user").items()) if k == "user"]
        while len(",".join(names)) > 240:       # حد مقدار AstDB
            names.pop()
        if names:
            self._put("nsms", "all-users", ",".join(names))
        else:
            self._drop("nsms", "all-users")

    @staticmethod
    def _trunk(t):
        t = t if isinstance(t, dict) else {}
        c = {k: str(t.get(k) or "").strip() for k in ("host", "user", "caller", "transport")}
        try:
            c["port"] = int(t.get("port") or (5061 if c["transport"] == "tls" else 5060))
        except (TypeError, ValueError):
            c["port"] = 0
        c["register"] = bool(t.get("register"))
        if not re.fullmatch(r"(?=.*[A-Za-z0-9])[A-Za-z0-9]([A-Za-z0-9.-]{0,98}[A-Za-z0-9])?", c["host"]) or not 0 < c["port"] < 65536:
            raise SipError("نشانی یا پورت ارائه‌دهنده نامعتبر است")
        if c["transport"] not in ("udp", "tcp", "tls"):
            raise SipError("راه اتصال نامعتبر است")
        if any(not re.fullmatch(r"[A-Za-z0-9+_.@-]{0,64}", c[k]) for k in ("user", "caller")):
            raise SipError("نام کاربری یا شماره نمایش نامعتبر است")
        if c["register"] and not c["user"]:
            raise SipError("برای ثبت‌نام، نام کاربری لازم است")
        return c

    def _write_trunk(self, name, c, password, create):
        host, tls = "%s:%d" % (c["host"], c["port"]), c["transport"] == "tls"
        kv = [("type", "wizard"), ("transport", "transport-tls" if tls else "transport-trunk-" + c["transport"]), ("remote_hosts", host),
              ("sends_auth", "yes" if c["user"] else "no"), ("sends_registrations", "yes" if c["register"] else "no"),
              ("endpoint/context", "from-trunk"), ("endpoint/disallow", "all"), ("endpoint/allow", "opus" if c.get("otp") else "alaw,ulaw"),
              ("endpoint/direct_media", "no"), ("endpoint/rtp_symmetric", "yes"), ("endpoint/force_rport", "yes"),
              ("endpoint/from_domain", c["host"]), ("aor/qualify_frequency", "15" if c.get("otp") else "60"),
              ("endpoint/dtmf_mode", "auto")]       # کلیدهای منوی صوتی، هر جور که ارائه‌دهنده بفرستد
        if c["caller"] or c["user"]:
            kv.append(("endpoint/from_user", c["caller"] or c["user"]))
        if c["user"]:
            kv += [("outbound_auth/username", c["user"]), ("outbound_auth/password", password)]
        if c["register"]:
            kv += [("registration/retry_interval", "30"), ("registration/max_retries", "100000000"), ("registration/forbidden_retry_interval", "300"), ("registration/expiration", "300"),
                   ("registration/line", "yes"), ("registration/endpoint", name), ("registration/contact_user", c["user"].split("@")[0])]
        if tls:
            kv += [("endpoint/media_encryption", "sdes"), ("endpoint/media_encryption_optimistic", "yes")]
        if c["transport"] != "udp":
            t = ";transport=" + c["transport"]      # خود Asterisk هنگام نوشتن فایل ; را escape می‌کند
            kv += [("contact_pattern", "sip:${REMOTE_HOST}" + t), ("server_uri_pattern", "sip:${REMOTE_HOST}" + t)]
        acts = [] if create else [("DelCat", name, None, None)]
        self.ami.update_config(MANAGED_FILE, acts + [("NewCat", name, None, None)] + [("Append", name, k, v) for k, v in kv])

    def save(self, name, label="", kind="user", password="", route="", create=False, ext="", inbound=None, trunk=None, otp=None, web=False):
        """ساخت یا ویرایش؛ هنگام ساخت، رمزِ خالی یعنی خود سرور رمز قوی بسازد. رمز فقط همین‌جا برگردانده می‌شود."""
        name = self._name(name)
        label = " ".join(str(label or "").split())[:40]
        password = str(password or "")
        ext = str(ext or "").strip()
        if ext and ext not in EXTS:
            raise SipError("شماره داخلی باید از ۲۰۱ تا ۲۹۹ باشد")
        if kind not in ("user", "phone", "trunk"):
            raise SipError("نوع نامعتبر است")
        inbound = inbound if isinstance(inbound, dict) else {}
        # otp: شماره شخصی نواتل {id, phone}؛ خط آن سرویس navatel-gw روی همین سرور است و نشانی‌اش را پنل عوض نمی‌کند
        if kind == "trunk" and not otp and not create:
            otp = next((e["trunk"]["otp"] for e in self.endpoints() if e["name"] == name and e.get("trunk", {}).get("otp")), None)
        cfg = self._trunk({"host": "127.0.1.%d" % otp["id"], "port": 5062, "transport": "udp"} if otp else trunk) if kind == "trunk" else None
        if otp:
            cfg["otp"] = {"id": int(otp["id"]), "phone": str(otp["phone"])}
        fmt = str((trunk or {}).get("format") or "") if cfg else ""
        if fmt not in ("", "98", "+98"):
            raise SipError("قالب شماره نامعتبر است")
        # None یعنی دست نخورد (ورود دوباره نواتل یا پنل قدیمی)
        own = self._own(trunk["own"]) if cfg and (trunk or {}).get("own") is not None else None
        # رمز ترانک را ارائه‌دهنده تعیین می‌کند، پس حداقل طول ندارد
        if password and not re.fullmatch(r"[!-~]{%d,64}" % (1 if cfg else 10), password) or any(c in password for c in "\"';\\"):
            raise SipError("رمز باید ۱۰ تا ۶۴ نویسه انگلیسی و بدون فاصله، گیومه، ; یا \\ باشد")
        with self.lock:
            eps = {e["name"]: e for e in self.endpoints()}
            old = eps.get(name)
            if create and old:
                raise SipError("این نام کاربری از قبل هست")
            if not create and not old:
                raise SipError("این نقطه پیدا نشد")
            if old and "trunk" in (old["kind"], kind) and old["kind"] != kind:
                raise SipError("نوع ارائه‌دهنده را نمی‌توان عوض کرد؛ حذف کنید و دوباره بسازید")
            owned = self._db("nsms-own") if own is not None else {}
            for n in own or []:
                if owned.get(n, name) != name and owned[n] in eps:
                    raise SipError("شماره %s مال خط «%s» است" % (n, owned[n]))
            web = bool(web) if create else old["web"]       # رمزنگاری تماسش فرق دارد، پس بعداً عوض نمی‌شود
            if web and kind != "user":
                raise SipError("نوع کاربر آیفون یا مرورگر را نمی‌توان عوض کرد؛ حذف کنید و دوباره بسازید")
            route = self._lines(route, eps.values(), name) if kind != "trunk" else ""
            inbound = {k: self._targets(inbound.get(k), eps.values()) for k in ("", "1", "2")}
            by = self._db("nsms-ext")
            if ext and by.get(ext, name) != name:
                raise SipError("این شماره داخلی مال «%s» است" % by[ext])
            if name in BASE:
                if password or kind != old["kind"]:
                    raise SipError("رمز و نوع نقطه‌های پایه فقط روی سرور عوض می‌شود")
            else:
                if cfg:
                    if cfg["user"] and not password:
                        password = "" if create or not old["trunk"].get("user") else self.password(name)
                        if not password:
                            raise SipError("رمز ارائه‌دهنده را وارد کنید")
                elif create and not password:
                    password = secrets.token_urlsafe(15)
                if old and old["kind"] == "phone" and kind == "user":
                    self._check_unused(name, eps.values())
                if cfg:
                    self._write_trunk(name, cfg, password, create)
                    password = ""
                else:
                    self._write(name, kind, password, create, web)
            if self.rows:
                self.rows("INSERT INTO sip_users(name,label,kind,created,cfg) VALUES(?,?,?,?,?) "
                          "ON CONFLICT(name) DO UPDATE SET label=excluded.label, kind=excluded.kind, cfg=excluded.cfg",
                          (name, label, kind, time.time(), json.dumps(cfg) if cfg else None))
            self._put("nsms-user", name, kind)
            self._set("nsms-web", name, "1" if web else "")
            if cfg:
                self._set("nsms-fmt", name, fmt)
            if own is not None:
                for n, t in owned.items():
                    if t == name and n not in own:
                        self._drop("nsms-own", n)
                for n in own:
                    if owned.get(n) != name:
                        self._put("nsms-own", n, name)
            self._put_in(name, kind, inbound)
            self._sync_users()
            if name not in BASE and not cfg:
                had = next((e for e, n in by.items() if n == name), "")
                ext = ext or had
                if ext:
                    self._set_ext(name, ext, had)
                else:
                    ext = self._exts([name]).get(name, "")
            if route:
                self._put("nsms-out", name, route)
            else:
                self._drop("nsms-out", name)
        return {"name": name, "password": password, "ext": ext, "web": web}

    def _write(self, name, kind, password, create, web=False):
        many = "1" if kind == "phone" or web else "3"
        ctx = "from-gateway" if kind == "phone" else "from-internal"
        if not create:
            acts = [("Update", name, "endpoint/context", ctx), ("Update", name, "aor/max_contacts", many)]
            if password:
                acts.append(("Update", name, "inbound_auth/password", password))
        else:
            acts = [("NewCat", name, None, None)] + [("Append", name, k, v) for k, v in (
                ("type", "wizard"), ("accepts_registrations", "yes"), ("accepts_auth", "yes"),
                ("inbound_auth/username", name), ("inbound_auth/password", password),
                ("endpoint/context", ctx), ("endpoint/disallow", "all"), ("endpoint/allow", "opus,alaw,ulaw" if web else "ulaw,alaw"),
                ("endpoint/direct_media", "no"), ("endpoint/rtp_symmetric", "yes"), ("endpoint/force_rport", "yes"),
                ("endpoint/rewrite_contact", "yes"), *([("endpoint/webrtc", "yes")] if web else
                                                        [("endpoint/media_encryption", "sdes"), ("endpoint/media_encryption_optimistic", "yes")]),
                ("aor/max_contacts", many), ("aor/remove_existing", "yes"),
                ("aor/qualify_frequency", "30"))]
        self.ami.update_config(MANAGED_FILE, acts)

    def _check_unused(self, name, eps):
        uses = lambda route: name in [x.split(".")[0] for x in route.split(",")]
        if uses(self.default_out()):
            raise SipError("این خط خروجی پیش‌فرض است؛ اول خط دیگری را پیش‌فرض کنید")
        users = [e["name"] for e in eps if uses(e["route"])]
        if users:
            raise SipError("این خط خروجیِ این کاربران است: " + "، ".join(users))

    def set_default(self, out, inb=None):
        with self.lock:
            eps = self.endpoints()
            out = self._lines(out, eps)
            if out in ("", "none"):
                raise SipError("دست‌کم یک خط خروجی انتخاب کنید")
            inb = self._targets(inb, eps) if inb is not None else None
            self._put("nsms", "default-out", out)
            if inb:
                self._put("nsms", "default-in", inb)

    def set_route(self, name, route):
        """خط‌های خروجی یک کاربر یا گوشی؛ خالی یعنی مسیر پیش‌فرض"""
        name = self._name(name)
        with self.lock:
            eps = self.endpoints()
            if not any(e["name"] == name and e["kind"] != "trunk" for e in eps):
                raise SipError("این نقطه پیدا نشد")
            self._set("nsms-out", name, self._lines(route, eps, name))

    def remove(self, name):
        name = self._name(name)
        if name in BASE:
            raise SipError("نقطه‌های پایه را نمی‌توان حذف کرد")
        with self.lock:
            self._check_unused(name, self.endpoints())
            self.ami.update_config(MANAGED_FILE, [("DelCat", name, None, None)])
            self._drop("nsms-user", name)
            self._drop("nsms-out", name)
            self._drop("nsms-fmt", name)
            for n, t in self._db("nsms-own").items():
                if t == name:
                    self._drop("nsms-own", n)
            self._put_in(name, "user", {})
            self._sync_users()
            for fam, k, v in self._target_keys():                      # کاربر حذف‌شده از فهرست زنگ خوردن هم برود
                if name in v.split(","):
                    self._put(fam, k, ",".join(x for x in v.split(",") if x != name) or "none")
            for e, n in self._db("nsms-ext").items():
                if n == name:
                    self._drop("nsms-ext", e)
            self._drop("nsms-extof", name)
            self._drop("nsms-web", name)
            if self.rows:
                self.rows("DELETE FROM web_push WHERE user=?", (name,))
                self.rows("DELETE FROM sip_users WHERE name=?", (name,))
