# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""مدیریت دروازه SIP (Asterisk) از پنل nsms، از راه AMI روی ۱۲۷.۰.۰.۱.

سرویس nsms-inbox با کاربر محدود اجرا می‌شود و به /etc/asterisk دسترسی ندارد؛ پس
تنظیم‌ها از راه Asterisk Manager Interface انجام می‌شود (خود Asterisk فایل‌ها را
می‌نویسد). نقطه‌های softphone در pjsip-nsms.conf مدیریت می‌شوند؛ gateway/test پایه‌اند.
"""
import re
import select
import socket
import threading
import time

BASE = {"gateway", "test"}          # نقطه‌های پایه در pjsip.conf (این‌جا مدیریت نمی‌شوند)
MANAGED_FILE = "pjsip-nsms.conf"
NAME_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{1,29}$")


class SipError(Exception):
    pass


class Ami:
    """کلاینت کمینهٔ AMI: برای هر درخواست یک اتصال تازه (کم‌ترافیک)."""

    def __init__(self, host, port, user, secret):
        self.host, self.port, self.user, self.secret = host, int(port), user, secret
        self.lock = threading.Lock()

    def _send(self, s, d):
        s.sendall(("".join("%s: %s\r\n" % (k, v) for k, v in d.items()) + "\r\n").encode())

    def _drain(self, s, wait):
        data, end = b"", time.time() + wait
        while time.time() < end:
            r, _, _ = select.select([s], [], [], max(0, end - time.time()))
            if not r:
                break
            try:
                b = s.recv(65536)
            except socket.timeout:
                break
            if not b:
                break
            data += b
        return data.decode("utf-8", "replace")

    def _session(self):
        s = socket.create_connection((self.host, self.port), 5)
        s.settimeout(4)
        s.recv(1024)  # banner
        self._send(s, {"Action": "Login", "Username": self.user, "Secret": self.secret})
        if "Authentication accepted" not in self._drain(s, 1.0):
            s.close()
            raise SipError("AMI login failed")
        return s

    def command(self, cli):
        with self.lock:
            s = self._session()
            try:
                self._send(s, {"Action": "Command", "Command": cli})
                out = self._drain(s, 1.5)
                try:
                    self._send(s, {"Action": "Logoff"})
                except OSError:
                    pass
            finally:
                s.close()
        return "\n".join(ln[8:] if ln.startswith("Output: ") else ln for ln in out.splitlines())

    def update_config(self, filename, actions, reload="yes"):
        d = {"Action": "UpdateConfig", "SrcFilename": filename, "DstFilename": filename, "Reload": reload}
        for i, (act, cat, var, val) in enumerate(actions):
            k = "%06d" % i
            d["Action-" + k] = act
            d["Cat-" + k] = cat
            if var is not None:
                d["Var-" + k] = var
            if val is not None:
                d["Value-" + k] = val
        with self.lock:
            s = self._session()
            try:
                self._send(s, d)
                resp = self._drain(s, 2.5)
                try:
                    self._send(s, {"Action": "Logoff"})
                except OSError:
                    pass
            finally:
                s.close()
        if "Response: Success" not in resp:
            raise SipError("UpdateConfig failed: " + resp.replace("\r\n", " ")[:200])
        return True


class Sip:
    def __init__(self, ami, info):
        self.ami = ami
        self.info = info  # {sip_ts_host, sip_pub_host, port_udp, port_tls, rtp, gateway_user}

    def endpoints(self):
        txt = self.ami.command("pjsip show endpoints")
        eps = []
        for ln in txt.splitlines():
            if "Endpoint:" not in ln or "<Endpoint" in ln:
                continue
            m = re.search(r"Endpoint:\s+(\S+?)(?:/\S+)?\s{2,}(\S.*?)(?:\s{2,}|$)", ln)
            if not m:
                continue
            name, state = m.group(1), m.group(2).strip()
            eps.append({
                "name": name,
                "state": state,
                "registered": "Unavailable" not in state and "Invalid" not in state,
                "base": name in BASE,
            })
        return eps

    def add_endpoint(self, name, password):
        name = name.strip().lower()
        if not NAME_RE.match(name) or name in BASE:
            raise SipError("نام نامعتبر است (حروف کوچک/عدد، ۲ تا ۳۰ نویسه، و نه gateway/test)")
        if not (8 <= len(password) <= 64) or any(c in password for c in "\"'\n\r \t;"):
            raise SipError("رمز باید ۸ تا ۶۴ نویسه و بدون فاصله یا گیومه باشد")
        self._del(name)  # overwrite if it already exists
        auth, aor = name + "-auth", name + "-aor"
        acts = [
            ("NewCat", name, None, None),
            ("Append", name, "type", "endpoint"),
            ("Append", name, "context", "from-internal"),
            ("Append", name, "disallow", "all"),
            ("Append", name, "allow", "ulaw"),
            ("Append", name, "allow", "alaw"),
            ("Append", name, "direct_media", "no"),
            ("Append", name, "media_encryption_optimistic", "yes"),
            ("Append", name, "rtp_symmetric", "yes"),
            ("Append", name, "force_rport", "yes"),
            ("Append", name, "rewrite_contact", "yes"),
            ("Append", name, "auth", auth),
            ("Append", name, "aors", aor),
            ("NewCat", auth, None, None),
            ("Append", auth, "type", "auth"),
            ("Append", auth, "auth_type", "userpass"),
            ("Append", auth, "username", name),
            ("Append", auth, "password", password),
            ("NewCat", aor, None, None),
            ("Append", aor, "type", "aor"),
            ("Append", aor, "max_contacts", "2"),
        ]
        self.ami.update_config(MANAGED_FILE, acts)
        return True

    def remove_endpoint(self, name):
        name = name.strip().lower()
        if name in BASE:
            raise SipError("نقطه‌های پایه را نمی‌توان حذف کرد")
        if not NAME_RE.match(name):
            raise SipError("نام نامعتبر است")
        self._del(name)
        return True

    def _del(self, name):
        acts = [("DelCat", name, None, None),
                ("DelCat", name + "-auth", None, None),
                ("DelCat", name + "-aor", None, None)]
        try:
            self.ami.update_config(MANAGED_FILE, acts)
        except SipError:
            pass  # نبودنِ نقطه خطا نیست
