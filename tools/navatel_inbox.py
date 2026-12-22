#!/usr/bin/env python3
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""
Fetch received SMS (inbound messages) from the Navatel control panel (cp.navatel.ir).

Navatel has no official "receive" API yet, so this uses the same internal endpoint
the panel's "گزارش دریافت" page calls:

    POST https://cp.navatel.ir/api/v2/job/inbounds
    body: {"limit": N, "offset": N, "from_timestamp": <unix>, "to_timestamp": <unix>}

Auth is the panel's `accessToken` cookie. Copy it from your browser
(DevTools > Application > Cookies > cp.navatel.ir > accessToken) and put it in
the NAVATEL_ACCESS_TOKEN environment variable (or a .env file next to this script).

Usage:
    python3 navatel_inbox.py                 # print last 30 days of received SMS as JSON
    python3 navatel_inbox.py --days 365
    python3 navatel_inbox.py --watch 15      # poll every 15s, print only new messages
    python3 navatel_inbox.py --serve 8080    # tiny local HTTP API: GET /inbox?days=30
"""
import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

BASE_URL = "https://cp.navatel.ir"
INBOUNDS_PATH = "/api/v2/job/inbounds"
PAGE_SIZE = 100


def _load_dotenv():
    env = Path(__file__).with_name(".env")
    if env.exists():
        for line in env.read_text().splitlines():
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                os.environ.setdefault(k.strip(), v.strip().strip('"').strip("'"))


class NavatelError(RuntimeError):
    pass


class NavatelClient:
    def __init__(self, access_token: str, admin_number: str | None = None):
        if not access_token:
            raise NavatelError("NAVATEL_ACCESS_TOKEN is not set")
        cookie = f"accessToken={access_token}"
        if admin_number:
            cookie += f"; adminNumber={admin_number}"
        self.headers = {
            "accept": "application/json",
            "content-type": "application/json",
            # headers the panel's Nuxt proxy expects
            "x-api-method": "POST",
            "x-api-service": "sms",
            "x-api-timeout": "0",
            "x-api-url": "job/inbounds",
            "x-api-with": "true",
            "cookie": cookie,
            "origin": BASE_URL,
            "referer": BASE_URL + "/send/report-receive",
            "user-agent": "Mozilla/5.0 (X11; Linux x86_64) nsms-client",
        }

    def _post(self, body: dict) -> dict:
        req = urllib.request.Request(
            BASE_URL + INBOUNDS_PATH,
            data=json.dumps(body).encode(),
            headers=self.headers,
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                payload = json.loads(r.read().decode())
        except urllib.error.HTTPError as e:
            if e.code in (401, 403):
                raise NavatelError(f"HTTP {e.code}: access token expired or invalid, copy a fresh one") from e
            raise NavatelError(f"HTTP {e.code}: {e.read()[:300]!r}") from e
        if payload.get("status") not in (200, None):
            raise NavatelError(f"API error: {payload}")
        return payload.get("data") or {}

    def inbox(self, from_ts: int, to_ts: int | None = None) -> list[dict]:
        """All received messages between two unix timestamps, newest first."""
        to_ts = to_ts or int(time.time())
        messages, offset = [], 0
        while True:
            data = self._post({"limit": PAGE_SIZE, "offset": offset,
                               "from_timestamp": int(from_ts), "to_timestamp": int(to_ts)})
            page = data.get("messages") or []
            messages.extend(page)
            offset += len(page)
            if not page or offset >= data.get("all_count", 0):
                return messages

    def inbox_days(self, days: float = 30) -> list[dict]:
        now = int(time.time())
        return self.inbox(now - int(days * 86400), now)


def _client() -> NavatelClient:
    _load_dotenv()
    return NavatelClient(os.environ.get("NAVATEL_ACCESS_TOKEN", ""),
                         os.environ.get("NAVATEL_ADMIN_NUMBER"))


def watch(client: NavatelClient, interval: int):
    seen = {m["ulid"] for m in client.inbox_days(30)}
    print(f"watching, {len(seen)} existing messages skipped", file=sys.stderr)
    while True:
        time.sleep(interval)
        try:
            for m in reversed(client.inbox_days(1)):
                if m["ulid"] not in seen:
                    seen.add(m["ulid"])
                    print(json.dumps(m, ensure_ascii=False), flush=True)
        except NavatelError as e:
            print(f"error: {e}", file=sys.stderr)


def serve(client: NavatelClient, port: int):
    class H(BaseHTTPRequestHandler):
        def do_GET(self):
            u = urlparse(self.path)
            if u.path != "/inbox":
                self.send_error(404)
                return
            days = float(parse_qs(u.query).get("days", ["30"])[0])
            try:
                body, code = {"messages": client.inbox_days(days)}, 200
            except NavatelError as e:
                body, code = {"error": str(e)}, 502
            raw = json.dumps(body, ensure_ascii=False).encode()
            self.send_response(code)
            self.send_header("content-type", "application/json; charset=utf-8")
            self.send_header("content-length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

    print(f"serving on http://127.0.0.1:{port}/inbox?days=30", file=sys.stderr)
    HTTPServer(("127.0.0.1", port), H).serve_forever()


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--days", type=float, default=30)
    p.add_argument("--watch", type=int, metavar="SECONDS")
    p.add_argument("--serve", type=int, metavar="PORT")
    a = p.parse_args()
    try:
        c = _client()
        if a.watch:
            watch(c, a.watch)
        elif a.serve:
            serve(c, a.serve)
        else:
            print(json.dumps(c.inbox_days(a.days), ensure_ascii=False, indent=2))
    except NavatelError as e:
        sys.exit(f"error: {e}")


if __name__ == "__main__":
    main()
