# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""
Routing table: which destinations leave the server with the address of the second server (admin panel, "مسیر اینترنت").

This file only keeps and checks the list. The service has no rights over the network: tunnel/wg-ir-check runs as root,
checks the list again, applies it and writes what it did to STATUS.
"""
import ipaddress
import json
import os
import re
import threading
import time

STATUS = "/run/nsms-routes.json"
MAX_ROUTES, MIN_PREFIX = 100, 8
EXITS = ("ir", "vpn", "direct")     # vpn: the WireGuard interface wg-vpn, if this server has one
DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩", "01234567890123456789")
RESERVED = [ipaddress.ip_network(n) for n in ("0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16",
                                              "172.16.0.0/12", "192.168.0.0/16", "224.0.0.0/3")]
HOST = re.compile(r"(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z][a-z0-9-]{0,61}[a-z0-9]")


def network(text, own=()):
    """A public IPv4 address or range; ValueError if it must not be routed. own: addresses of the two servers."""
    n = ipaddress.IPv4Network(text, strict=False)
    if n.prefixlen < MIN_PREFIX:
        raise ValueError("بازه خیلی بزرگ است؛ حداقل /%d" % MIN_PREFIX)
    if any(n.overlaps(r) for r in RESERVED):
        raise ValueError("این آدرس داخلی است و مسیر جدا نمی‌گیرد")
    if any(ipaddress.ip_address(a) in n for a in own):
        raise ValueError("آدرس خود سرورها را نمی‌شود مسیر داد")
    return n


def clean(dest, own=()):
    """'1.2.3.4', '1.2.3.0/24' or 'sip.example.com'"""
    d = str(dest or "").translate(DIGITS).strip().lower()
    if re.fullmatch(r"[0-9./]+", d):
        try:
            n = network(d, own)
        except (ipaddress.AddressValueError, ipaddress.NetmaskValueError):
            raise ValueError("آدرس IP معتبر نیست")
        return str(n.network_address) if n.prefixlen == 32 else str(n)
    if not HOST.fullmatch(d):
        raise ValueError("یک IP، بازه یا نام دامنه وارد کنید؛ بدون http و پورت")
    return d


class Routes:
    def __init__(self, path, status=STATUS):
        self.path, self.status_file, self.lock = path, status, threading.Lock()

    def load(self):
        try:
            with open(self.path, encoding="utf-8") as f:
                return json.load(f)
        except FileNotFoundError:
            return []

    def _store(self, rows):
        tmp = self.path + ".new"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(rows, f, ensure_ascii=False)
        os.replace(tmp, self.path)

    def status(self):
        try:
            with open(self.status_file, encoding="utf-8") as f:
                return json.load(f)
        except (FileNotFoundError, ValueError):
            return None

    def table(self):
        st = self.status()
        if not st:
            return {"configured": False}
        fresh, done, rows = time.time() - st["ts"] < 180, st["routes"], []
        for r in self.load():
            s = done.get(r["dest"]) or {}
            rows.append(dict(r, ips=s.get("ips", []), error=s.get("error", ""), applied=fresh and s.get("exit") == r["exit"]))
        return {"configured": True, "up": bool(fresh and st["up"]), "vpnUp": bool(fresh and st.get("vpnUp")), "exits": st["exits"], "routes": rows}

    def save(self, b):
        st = self.status()
        if not st:
            raise ValueError("تونل روی این سرور راه‌اندازی نشده")
        dest, out = clean(b.get("dest"), st["exits"].values()), b.get("exit")
        if out not in EXITS or out not in st["exits"]:
            raise ValueError("مسیر خروج معتبر نیست")
        with self.lock:
            rows = self.load()
            row = next((r for r in rows if r["dest"] == dest), None)
            if row and b.get("create"):
                raise ValueError("این مقصد قبلاً اضافه شده")
            if not row:
                if len(rows) >= MAX_ROUTES:
                    raise ValueError("جدول پر است")
                row = {"dest": dest}
                rows.append(row)
            row["exit"] = out
            if "label" in b:
                row["label"] = str(b["label"] or "").strip()[:60]
            row.setdefault("label", "")
            self._store(rows)

    def remove(self, dest):
        with self.lock:
            self._store([r for r in self.load() if r["dest"] != dest])
