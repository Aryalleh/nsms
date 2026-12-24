# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""
Personal Navatel numbers with login by SMS code. The work is done by the service navatel-gw on the same server; this is only
its client. Every number is a SIP line (trunk) on a loopback address: 127.0.1.<id>:5062.
"""
import json
import urllib.error
import urllib.request


class Navatel:
    def __init__(self, key, port=8092):
        self.key, self.url = key, "http://127.0.0.1:%d/" % port
        self.http = urllib.request.build_opener(urllib.request.ProxyHandler({}))

    def _call(self, op, body=None, timeout=60):
        req = urllib.request.Request(self.url + op, json.dumps(body or {}).encode(), {"authorization": "Bearer " + self.key, "content-type": "application/json"})
        try:
            with self.http.open(req, timeout=timeout) as r:
                return json.loads(r.read())
        except urllib.error.HTTPError as e:
            try:
                message = json.loads(e.read()).get("message")
            except ValueError:
                message = None
            raise ValueError(message or "خطای سرویس نواتل")
        except (OSError, ValueError):
            raise ValueError("سرویس نواتل پاسخ نداد")

    def start(self, phone):
        return self._call("start", {"phone": str(phone or "")[:30]})

    def finish(self, ref, otp):
        return self._call("finish", {"ref": str(ref or "")[:40], "otp": str(otp or "")[:10]})

    def remove(self, number):
        self._call("remove", {"id": number}, 10)

    def states(self):
        """{id: registered | connecting | login}"""
        return {a["id"]: a["state"] for a in self._call("status", timeout=4)["accounts"]}
