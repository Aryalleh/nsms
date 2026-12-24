# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""
The Navatel API line, run completely on the server: this file sends, receives and stores its messages.

Phones never see the Navatel key. Each app key has its own permission for this line (admin panel, "خط API"),
checked here on every call; a key without it gets 403.

    POST /api/messages {after?, limit?, wait?}   -> {messages: [{id, dir, addr, text, ts, state, code, error}], last, more, info}
    POST /api/send     {id, dest, text}   -> {id, state, code, error}

With "wait" (at most 20 seconds) the call stays open until there is something new; meanwhile the server asks Navatel every
LISTEN seconds. "after" is the "last" of the previous reply. A message comes again when its state changes.
States: sending -> sent | failed | unknown. "unknown" = Navatel did not answer in time, so it may have been sent.
A send is tied to its id: repeating a call with the same id never sends a second SMS.
"""
import json
import logging
import re
import socket
import threading
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone

SEND_URL = "https://navaphone.com/sms/api/v2/send/pattern"
FIRST_DAYS = 30
EVERY = 300             # seconds between background fetches
LISTEN = 30             # the same while a phone is waiting for new messages
MAX_WAIT = 20
FRESH = 15              # a phone asking for messages triggers a fetch if the last one is older than this
AFTER_ERROR = 60        # do not hammer the panel login after a failure
PAGE, MAX_PAGES = 100, 50
MAX_TEXT = 2000
ID_RE = re.compile(r"[A-Za-z0-9_-]{8,64}")
DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩", "01234567890123456789")
CODES = {
    1000: "گیرنده‌ای وجود ندارد یا همه گیرنده‌ها مسدود شده‌اند", 1001: "موجودی پنل کافی نیست", 1002: "شماره مقصد معتبر نیست",
    1003: "فرمت فایل اشتباه است", 1005: "تعداد پیامک‌ها به این شماره از سقف مجاز در ساعت بیشتر شده",
    1006: "قبلاً برای این شماره کد یکبار مصرف ارسال شده", 1007: "قالب پیدا نشد؛ شناسه قالب را در پنل مدیریت بررسی کنید",
    500: "خطای سرور نواتل", 401: "کلید API نواتل نامعتبر است", 403: "نواتل دسترسی را رد کرد؛ کلید API را بررسی کنید",
}
log = logging.getLogger("nsms-inbox")


def mobile(raw):
    """09xxxxxxxxx, or None"""
    p = re.sub(r"[\s()-]", "", str(raw or "").translate(DIGITS)).lstrip("+")
    p = re.sub(r"^(?:0098|98|0)?(?=9\d{9}$)", "0", p, flags=re.A)
    return p if re.fullmatch(r"09[0-9]{9}", p) else None


def _ms(text):
    try:
        t = datetime.fromisoformat(re.sub(r"\.(\d{1,6})\d*", lambda m: "." + m.group(1).ljust(6, "0"), str(text)).replace("Z", "+00:00"))
        return int((t if t.tzinfo else t.replace(tzinfo=timezone.utc)).timestamp() * 1000)
    except (ValueError, OverflowError):
        return int(time.time() * 1000)


class ApiLine:
    def __init__(self, gateway, panel, clean_body, keep_days=30, url=SEND_URL):
        self.gw, self.panel, self.clean_body, self.url = gateway, panel, clean_body, url
        self.keep = keep_days * 86400
        self.cv = threading.Condition()
        self.want = self.busy = False
        self.gen, self.last_try, self.last_ok, self.error = 0, 0.0, 0.0, ""
        self.listen = 0.0       # phones are waiting until about this time
        gateway.rows("CREATE TABLE IF NOT EXISTS api_messages(id TEXT PRIMARY KEY, seq INTEGER, dir TEXT, addr TEXT, body TEXT, "
                     "ts INTEGER, state TEXT, code INTEGER, error TEXT, key INTEGER)")
        gateway.rows("CREATE INDEX IF NOT EXISTS api_seq ON api_messages(seq)")
        for r in gateway.rows("SELECT id FROM api_messages WHERE state='sending'"):     # the service stopped during a send
            self._finish(r["id"], "unknown", 0, "نتیجه ارسال مشخص نشد")

    def start(self):
        threading.Thread(target=self._loop, name="api-line", daemon=True).start()

    # ------------------------------------------------------------ settings

    def config(self):
        """Never contains the key itself."""
        g = self.gw.setting
        return {"src": g("api_src"), "template": g("api_template"), "param": g("api_param") or "text",
                "bearer": g("api_bearer") == "1", "has_key": bool(g("api_key"))}

    def save(self, b):
        src, template = (re.sub(r"[\s+-]", "", str(b.get(k) or "").translate(DIGITS)) for k in ("src", "template"))
        param, key = str(b.get("param") or "text").strip().strip("#"), str(b.get("key") or "").strip()
        if not re.fullmatch(r"[0-9]{4,15}", src):
            raise ValueError("شماره فرستنده معتبر نیست")
        if not re.fullmatch(r"[1-9][0-9]{0,11}", template):
            raise ValueError("شناسه قالب باید عدد باشد")
        if not re.fullmatch(r"[^\s#]{1,40}", param):
            raise ValueError("نام متغیر معتبر نیست")
        if key and not re.fullmatch(r"[!-~]{4,500}", key):
            raise ValueError("کلید API معتبر نیست")
        if not key and not self.gw.setting("api_key"):
            raise ValueError("کلید API را وارد کنید")
        if src != self.gw.setting("api_src"):
            self.gw.set_setting("api_since", "0")       # another line: look at the last 30 days again
        for k, v in (("src", src), ("template", template), ("param", param), ("bearer", "1" if b.get("bearer") else "0")):
            self.gw.set_setting("api_" + k, v)
        if key:
            self.gw.set_setting("api_key", key)
        with self.cv:
            self.last_try = 0.0
            self.want = True
            self.cv.notify_all()

    def ready(self):
        c = self.config()
        return bool(c["has_key"] and c["src"] and c["template"])

    def info(self):
        return {"ready": self.ready(), "src": self.gw.setting("api_src"), "receive": bool(self.panel),
                "fetched": int(self.last_ok), "error": self.error}

    # ------------------------------------------------------------ store

    def _seq(self):
        n = int(self.gw.setting("api_seq") or 0) + 1
        self.gw.set_setting("api_seq", str(n))
        self.gw.cond.notify_all()           # wakes the waiting phones
        return n

    def _add(self, mid, dirn, addr, body, ts, state, key=None):
        with self.gw.cond:
            if self.gw.rows("SELECT 1 FROM api_messages WHERE id=?", (mid,)):
                return False
            self.gw.rows("INSERT INTO api_messages VALUES(?,?,?,?,?,?,?,0,'',?)", (mid, self._seq(), dirn, addr, body, ts, state, key))
            return True

    def _finish(self, mid, state, code, error):
        with self.gw.cond:
            self.gw.rows("UPDATE api_messages SET state=?, code=?, error=?, seq=? WHERE id=?", (state, code, error, self._seq(), mid))

    def messages(self, b):
        after, limit = int(b.get("after") or 0), max(1, min(int(b.get("limit") or 200), 500))
        wait = max(0.0, min(float(b.get("wait") or 0), MAX_WAIT))
        if wait:
            with self.cv:
                self.listen = time.time() + 90
                self.cv.notify_all()
        else:
            self._refresh()
        end = time.time() + wait
        with self.gw.cond:
            while int(self.gw.setting("api_seq") or 0) == after and time.time() < end:
                self.gw.cond.wait(end - time.time())
            top = int(self.gw.setting("api_seq") or 0)
            if after > top or after < 0:            # the server's data was reset
                after = 0
            rows = self.gw.rows("SELECT id,dir,addr,body AS text,ts,state,code,error,seq FROM api_messages WHERE seq>? ORDER BY seq LIMIT ?",
                                (after, limit + 1))
        more = len(rows) > limit
        rows = rows[:limit]
        last = rows[-1]["seq"] if more else top
        for r in rows:
            del r["seq"]
        return {"messages": rows, "last": last, "more": more, "info": self.info()}

    def recent(self, q="", offset=0):
        """For the admin panel, newest first."""
        like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        rows = self.gw.rows("SELECT id,dir,addr,body,ts,state,code,error,key FROM api_messages WHERE body LIKE ? ESCAPE '\\' OR addr LIKE ? ESCAPE '\\' "
                            "ORDER BY ts DESC, seq DESC LIMIT 51 OFFSET ?", (like, like, offset))
        return {"messages": rows[:50], "more": len(rows) > 50}

    def purge(self):
        with self.gw.cond:
            self.gw.set_setting("api_purged", str(int(time.time() * 1000)))     # so the next fetch does not bring them back
            self.gw.rows("DELETE FROM api_messages WHERE state<>'sending'")

    # ------------------------------------------------------------ send

    def send(self, b, key):
        """key: id of the app key that asks (0 = main key, None = admin panel)"""
        mid, text = b.get("id"), b.get("text")
        if not isinstance(mid, str) or not ID_RE.fullmatch(mid):
            raise ValueError("bad id")
        dest = mobile(b.get("dest"))
        if not dest:
            raise ValueError("خط API فقط به شماره موبایل ایران ارسال می‌کند")
        if not isinstance(text, str) or not text.strip() or len(text) > MAX_TEXT:
            raise ValueError("متن پیامک معتبر نیست")
        if not self.ready():
            raise ValueError("خط API روی سرور تنظیم نشده است")
        if self._add(mid, "out", dest, text, int(time.time() * 1000), "sending", key):
            try:
                res = self._post(dest, text)
            except Exception:
                log.exception("api send failed")
                res = ("unknown", 0, "نتیجه ارسال مشخص نشد")
            self._finish(mid, *res)
            log.info("api send by key %s: %s (code %s)", key, res[0], res[1])
        return self.gw.rows("SELECT id,state,code,error FROM api_messages WHERE id=?", (mid,))[0]

    def _post(self, dest, text):
        c = self.config()
        body = {"src_phone": c["src"], "template_id": int(c["template"]), "phone": dest, "parameters": [{"name": c["param"], "value": text}]}
        req = urllib.request.Request(self.url, data=json.dumps(body).encode(), method="POST", headers={
            "content-type": "application/json; charset=utf-8", "accept": "application/json", "user-agent": "nsms",
            "authorization": ("Bearer " if c["bearer"] else "") + self.gw.setting("api_key")})
        try:
            with urllib.request.urlopen(req, timeout=18) as r:
                http, raw = r.status, r.read(65536)
        except urllib.error.HTTPError as e:
            http, raw = e.code, e.read(65536)
        except urllib.error.URLError as e:
            if isinstance(e.reason, (socket.gaierror, ConnectionRefusedError)):      # certainly not sent
                return "failed", 0, "سرور به نواتل وصل نشد"
            return "unknown", 0, "نواتل پاسخ نداد؛ شاید پیامک ارسال شده باشد"
        except OSError:
            return "unknown", 0, "نواتل پاسخ نداد؛ شاید پیامک ارسال شده باشد"
        code, message = http, ""
        try:
            j = json.loads(raw)
            code = int(next((j[k] for k in ("status", "code") if j.get(k) is not None), http))
            message = str(j.get("message") or "")[:200]
        except (ValueError, TypeError, AttributeError):
            pass
        if code == 200 and http < 400:
            return "sent", 200, ""
        return "failed", code, CODES.get(code) or message or "خطای ناشناخته (HTTP %s)" % http

    # ------------------------------------------------------------ receive

    def _refresh(self, wait=8):
        """Fetch now if the stored messages are not fresh, and wait a little for it."""
        if not self.panel or not self.gw.setting("api_src"):
            return
        with self.cv:
            if not self.busy:
                if time.time() - self.last_try < (AFTER_ERROR if self.error else FRESH):
                    return
                self.want = True
                self.cv.notify_all()
            gen = self.gen
            self.cv.wait_for(lambda: self.gen != gen, wait)

    def _loop(self):
        while True:
            with self.cv:
                while not self.want:
                    gap = EVERY if self.listen < time.time() else AFTER_ERROR if self.error else LISTEN
                    left = self.last_try + gap - time.time()
                    if left <= 0:
                        break
                    self.cv.wait(left)
                self.want, self.busy = False, True
            error = ""
            try:
                self.gw.rows("DELETE FROM api_messages WHERE ts<?", (int((time.time() - self.keep) * 1000),))
                if self.panel and self.gw.setting("api_src"):
                    self.fetch()
                    self.last_ok = time.time()
            except Exception as e:
                error = str(e) if type(e).__name__ == "PanelError" else "پنل نواتل در دسترس نیست"
                log.warning("api fetch failed: %s", e)
            with self.cv:
                self.error, self.busy, self.last_try = error, False, time.time()
                self.gen += 1
                self.cv.notify_all()

    def fetch(self):
        now = int(time.time())
        src, since = self.gw.setting("api_src"), int(self.gw.setting("api_since") or 0)
        oldest = max(now * 1000 - self.keep * 1000, int(self.gw.setting("api_purged") or 0))
        offset, start = 0, max(now - FIRST_DAYS * 86400, since - 3600)
        found = []
        for _ in range(MAX_PAGES):
            raw = self.panel.inbounds(self.clean_body(json.dumps(
                {"limit": PAGE, "offset": offset, "from_timestamp": start, "to_timestamp": now}).encode()))
            j = json.loads(raw)
            if j.get("status") not in (None, 200):
                raise ValueError("panel status %s" % j.get("status"))
            data = j.get("data") or {}
            page = data.get("messages") or []
            for m in page:
                line, ts = str(m.get("phone") or "").translate(DIGITS), _ms(m.get("create_time"))
                if m.get("ulid") and m.get("src_phone") and (not line or line == src) and ts > oldest:
                    found.append((str(m["ulid"])[:64], "in", str(m["src_phone"])[:64], str(m.get("message") or ""), ts, "received"))
            offset += len(page)
            if not page or offset >= int(data.get("all_count") or 0):
                break
        new = sum(self._add(*m) for m in sorted(found, key=lambda m: m[4]))
        if src == self.gw.setting("api_src"):           # not changed in the panel meanwhile
            self.gw.set_setting("api_since", str(now))
        if new:
            log.info("api line: %d new messages", new)
