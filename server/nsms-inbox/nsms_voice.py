# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""
Voice menus (IVR), business hours, voicemail and call history for the admin panel.

Asterisk does the work (asterisk/extensions.conf); this file writes its settings to AstDB:
    nsms-menu/<menu>.<0-9>   target of a key        nsms-menu/<menu>.none   target when nothing valid is pressed
    nsms-menu/<menu>.ext     1 = callers may dial an extension (201-299), so key 2 is taken
    nsms/noanswer, nsms/ring-time, nsms/hours-time, nsms/hours-days, nsms/hours-tz, nsms/closed
A target is: all, none, vm (voicemail), @<menu>, or a list of users and phones.

Sound files are in VOICE_DIR, which both Asterisk and this service can write: <menu>.wav, vm-greeting.wav and
msg-<time>-<line>-<number>.wav. Call history is read from Asterisk's own CDR file.
"""
import base64
import binascii
import csv
import io
import os
import re
import threading
import time
import wave

from nsms_sip import SipError

MAX_SECONDS = 120
KEEP_DAYS, KEEP_MAX = 30, 200
DAYS = ("sat", "sun", "mon", "tue", "wed", "thu", "fri")
ZONES = ("Asia/Tehran", "Europe/Berlin", "UTC")
MENU_RE = re.compile(r"m[0-9]{1,4}")
MSG_RE = re.compile(r"msg-([0-9]{9,11})-([a-z0-9_.-]{1,40})-([+0-9]{0,20})\.wav")
TIME_RE = re.compile(r"(?:[01][0-9]|2[0-3]):[0-5][0-9]")
MIN_BYTES = 44 + 16000              # shorter than a second: the caller hung up


class Voice:
    def __init__(self, sip, folder="/var/lib/nsms-voice", cdr="/var/log/asterisk/cdr-csv/Master.csv"):
        self.sip, self.dir, self.cdr = sip, folder, cdr
        sip.rows("CREATE TABLE IF NOT EXISTS sip_menus(name TEXT PRIMARY KEY, label TEXT)")
        threading.Thread(target=self._clean_loop, name="voicemail-clean", daemon=True).start()

    # ------------------------------------------------------------ sound files

    def _path(self, name):
        return os.path.join(self.dir, name + ".wav")

    def _store(self, name, audio):
        """The browser sends 8 kHz mono 16-bit WAV; it is written again from its samples, nothing else is kept."""
        try:
            with wave.open(io.BytesIO(base64.b64decode(str(audio), validate=True))) as w:
                fmt, n = (w.getnchannels(), w.getsampwidth(), w.getframerate()), w.getnframes()
                pcm = w.readframes(min(n, MAX_SECONDS * 8000 + 1))
        except (binascii.Error, wave.Error, EOFError, ValueError):
            raise SipError("فایل صدا خوانده نشد")
        if fmt != (1, 2, 8000):
            raise SipError("قالب صدا نادرست است")
        if not 4000 <= len(pcm) // 2 <= MAX_SECONDS * 8000:
            raise SipError("صدا باید بین نیم ثانیه و %d ثانیه باشد" % MAX_SECONDS)
        tmp = self._path("." + name + ".new")
        try:
            with wave.open(tmp, "wb") as w:
                w.setnchannels(1)
                w.setsampwidth(2)
                w.setframerate(8000)
                w.writeframes(pcm)
            os.chmod(tmp, 0o640)
            os.replace(tmp, self._path(name))
        except OSError:
            raise SipError("ذخیره صدا روی سرور ممکن نشد")

    def sound(self, name):
        name = str(name or "")
        if not (MENU_RE.fullmatch(name) or name == "vm-greeting" or MSG_RE.fullmatch(name + ".wav")):
            raise SipError("صدا پیدا نشد")
        try:
            with open(self._path(name), "rb") as f:
                return base64.b64encode(f.read(4 * 1024 * 1024)).decode()
        except OSError:
            raise SipError("صدا پیدا نشد")

    # ------------------------------------------------------------ menus

    def menus(self):
        db = self.sip._db("nsms-menu")
        res = []
        for r in self.sip.rows("SELECT name,label FROM sip_menus ORDER BY label,name"):
            g = lambda k: db.get("%s.%s" % (r["name"], k), "")
            res.append({"name": r["name"], "label": r["label"], "keys": {d: g(d) for d in "0123456789" if g(d)}, "none": g("none"),
                        "ext": g("ext") == "1", "prompt": os.path.exists(self._path(r["name"]))})
        return res

    def menu_save(self, b):
        label = " ".join(str(b.get("label") or "").split())[:40]
        if not label:
            raise SipError("نام منو را وارد کنید")
        with self.sip.lock:
            have = {m["name"]: m for m in self.menus()}
            name = str(b.get("name") or "")
            if name and name not in have:
                raise SipError("این منو پیدا نشد")
            if not name:
                if len(have) >= 30:
                    raise SipError("حداکثر ۳۰ منو")
                name = next("m%d" % i for i in range(1, 9999) if "m%d" % i not in have)
            eps, names = self.sip.endpoints(), set(have) | {name}
            ext, src = bool(b.get("ext")), b.get("keys") if isinstance(b.get("keys"), dict) else {}
            keys = {d: self.sip._targets(src.get(d), eps, names) for d in "0123456789"}
            none = self.sip._targets(b.get("none"), eps, names)
            if ext and keys["2"]:
                raise SipError("وقتی گرفتن مستقیم داخلی روشن است، کلید ۲ آزاد نیست")
            if not ext and not any(keys.values()):
                raise SipError("دست‌کم برای یک کلید مقصد انتخاب کنید")
            if none == "@" + name:
                raise SipError("منو نمی‌تواند به خودش برگردد؛ خودش سه بار تکرار می‌شود")
            if b.get("audio"):
                self._store(name, b["audio"])
            elif not os.path.exists(self._path(name)):
                raise SipError("صدای منو را ضبط یا انتخاب کنید")
            for k, v in dict(keys, none=none, ext="1" if ext else "").items():
                self.sip._set("nsms-menu", name + "." + k, v)
            self.sip.rows("INSERT INTO sip_menus VALUES(?,?) ON CONFLICT(name) DO UPDATE SET label=excluded.label", (name, label))
        return {"name": name}

    def menu_remove(self, name):
        name = str(name or "")
        if not MENU_RE.fullmatch(name):
            raise SipError("این منو پیدا نشد")
        with self.sip.lock:
            if any(v == "@" + name and not k.startswith(name + ".") for _, k, v in self.sip._target_keys()):
                raise SipError("این منو جایی استفاده شده است؛ اول مقصد آن خط یا کلید را عوض کنید")
            for k in list("0123456789") + ["none", "ext"]:
                self.sip._drop("nsms-menu", name + "." + k)
            self.sip.rows("DELETE FROM sip_menus WHERE name=?", (name,))
            self._unlink(name)

    # ------------------------------------------------------------ rules for every incoming call

    def rules(self):
        g = self.sip._db("nsms").get
        start, _, end = g("hours-time", "").partition("-")
        return {"noanswer": g("noanswer", ""), "ring": int(g("ring-time", "60")), "hours": bool(start), "from": start or "09:00", "to": end or "17:00",
                "days": g("hours-days", "sat&sun&mon&tue&wed").split("&"), "tz": g("hours-tz", ZONES[0]), "zones": ZONES, "closed": g("closed", "vm")}

    def rules_save(self, b):
        ring = int(b.get("ring") or 60)
        if not 10 <= ring <= 90:
            raise SipError("مدت زنگ باید ۱۰ تا ۹۰ ثانیه باشد")
        with self.sip.lock:
            eps, names = self.sip.endpoints(), {m["name"] for m in self.menus()}
            noanswer = self.sip._targets(b.get("noanswer"), eps, names)
            put = {"noanswer": "" if noanswer == "none" else noanswer, "ring-time": str(ring), "hours-time": ""}
            if b.get("hours"):
                days, start, end = [d for d in DAYS if d in (b.get("days") or [])], str(b.get("from")), str(b.get("to"))
                closed = self.sip._targets(b.get("closed"), eps, names)
                if not days or not closed or b.get("tz") not in ZONES or not TIME_RE.fullmatch(start) or not TIME_RE.fullmatch(end) or start == end:
                    raise SipError("روزها، ساعت‌ها و مقصد بیرون از ساعت کاری را کامل کنید")
                put.update({"hours-days": "&".join(days), "hours-tz": b["tz"], "closed": closed, "hours-time": start + "-" + end})
            for k, v in put.items():
                self.sip._set("nsms", k, v)

    # ------------------------------------------------------------ voicemail

    def _unlink(self, name):
        try:
            os.unlink(self._path(name))
        except FileNotFoundError:
            pass
        except OSError:
            raise SipError("پاک کردن فایل ممکن نشد")

    def _messages(self):
        res = []
        try:
            with os.scandir(self.dir) as it:
                for f in it:
                    m = MSG_RE.fullmatch(f.name)
                    if m:
                        st = f.stat()
                        res.append((int(m.group(1)), f.name[:-4], m.group(2), m.group(3), st.st_size, st.st_mtime))
        except OSError:
            pass
        return sorted(res, reverse=True)

    def voicemail(self):
        now = time.time()
        return [{"id": i, "ts": t * 1000, "line": line, "from": num, "seconds": max(1, (size - 44) // 16000)}
                for t, i, line, num, size, mtime in self._messages() if size >= MIN_BYTES and now - mtime > 2]

    def voicemail_remove(self, i):
        if not MSG_RE.fullmatch(str(i) + ".wav"):
            raise SipError("پیام پیدا نشد")
        self._unlink(str(i))

    def greeting(self, audio):
        if audio:
            self._store("vm-greeting", audio)
        else:
            self._unlink("vm-greeting")

    def _clean_loop(self):
        while True:
            now = time.time()
            for n, (t, i, _, _, size, mtime) in enumerate(self._messages()):
                if now - mtime > 600 and (n >= KEEP_MAX or now - mtime > KEEP_DAYS * 86400 or size < MIN_BYTES):
                    try:
                        os.unlink(self._path(i))
                    except OSError:
                        pass
            time.sleep(1800)

    # ------------------------------------------------------------ call history

    def calls(self, limit=100):
        try:
            with open(self.cdr, "rb") as f:
                f.seek(0, 2)
                size = f.tell()
                f.seek(max(0, size - 400000))
                text = f.read().decode("utf-8", "replace")
            if size > 400000:
                text = text.split("\n", 1)[1]
        except OSError:
            return []
        name = lambda ch: ch.split("/", 1)[1].rsplit("-", 1)[0] if ch.startswith("PJSIP/") and "-" in ch else ""
        calls = {}
        for r in csv.reader(io.StringIO(text)):
            if len(r) < 17:
                continue
            acct, src, dst, ctx, _, chan, dchan, app, data, start, _, _, dur, bill, disp, _, uid = r[:17]
            kind, _, line = acct.partition(":")
            if kind not in ("in", "out", "int"):
                kind = {"nsms-user": "int", "nsms-outbound": "out", "nsms-inbound": "in"}.get(ctx)
            if not kind:
                continue
            try:
                ts, dur, bill = int(time.mktime(time.strptime(start, "%Y-%m-%d %H:%M:%S"))) * 1000, int(dur), int(bill)
            except ValueError:
                continue
            room = ctx in ("nsms-room", "nsms-guest")       # گفتگوی گروهی: dst این‌جا شماره داخلی اتاق است، نه مقصد تماس
            if room and app != "Dial":
                if not chan.startswith("PJSIP/") or (ctx == "nsms-guest" and uid not in calls):      # پای مهمان؛ تماسش ردیف خودش را دارد
                    continue
                dst = dchan = ""
            elif room:
                m = re.match(r"PJSIP/(?:sim[12]_)?([+0-9]+)@", data)
                dst = m.group(1) if m else ""
            what = "group" if room else "vm" if ctx == "nsms-vm" else "menu" if ctx == "nsms-menu" else ""
            c = {"ts": ts, "kind": kind, "line": line, "from": name(chan) or src if kind != "in" else src, "answered": disp == "ANSWERED",
                 "to": dst.split("*")[0] if kind == "out" else name(dchan) or ("" if kind == "in" else dst), "what": what,
                 "seconds": bill if disp == "ANSWERED" else 0}
            old = calls.get(uid)            # one call can have several rows: a group that rings, a second line, a menu
            if old:
                best = c if (c["answered"], bool(c["to"])) >= (old["answered"], bool(old["to"])) else old
                c = dict(best, ts=min(old["ts"], ts), seconds=max(old["seconds"], c["seconds"]), what=c["what"] or old["what"])
            calls[uid] = c
        return sorted(calls.values(), key=lambda c: -c["ts"])[:limit]
