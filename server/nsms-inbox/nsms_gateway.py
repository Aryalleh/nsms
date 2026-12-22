#!/usr/bin/env python3
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
"""
Phone gateway for nsms: lets one phone (or a script) send and receive SMS with the SIMs of another phone.

All calls are POST with "Authorization: Bearer <APP_KEY>" and a JSON body.

Clients (the nsms app, or any script):
    /gw/devices   {}                                         -> {"devices": [{id, name, sims, online, last_seen}]}
    /gw/send      {device, sub, dest, text, id?, wait?}      -> {id, state, code}
    /gw/status    {id, wait?}                                -> {id, state, code}
    /gw/cancel    {id}                                       -> {id, state, code}   (only a job no phone took yet)
    /gw/messages  {device, after?, limit?}                   -> {"messages": [...], "last": <cursor for after>}
Gateway phone:
    /gw/poll      {device, name, sims, wait}                 -> {"jobs": [{id, sub, dest, text}]}   (long poll)
    /gw/result    {device, id, code}                         code 0 = sent
    /gw/push      {device, messages: [{mid, addr, body, ts, type, sub}]}   type 1 = in, 2 = out, 5 = failed

Job states: queued -> taken -> sent | failed; or queued -> expired | canceled.
Message texts are stored in STATE_DIR/gateway.db and deleted after GW_KEEP_DAYS (default 7).
"""
import hashlib
import json
import re
import secrets
import sqlite3
import threading
import time
import uuid

MAX_WAIT = 20           # seconds a call may be held open
JOB_TTL = 600           # a job no phone picked up is dropped, never sent late
RETAKE = 120            # a taken job without a result is offered again; the phone ignores ids it already handled
ONLINE = 60
MAX_TEXT = 2000
FINAL = ("sent", "failed", "expired", "canceled")
ID_RE = re.compile(r"[A-Za-z0-9_-]{4,64}")
DEST_RE = re.compile(r"\+?[0-9]{3,15}")


def _ident(v, what):
    if not isinstance(v, str) or not ID_RE.fullmatch(v):
        raise ValueError("bad " + what)
    return v


class Gateway:
    def __init__(self, path, keep_days=7):
        self.keep = keep_days * 86400
        self.cond = threading.Condition()
        self.last_prune = 0
        self.db = sqlite3.connect(path, check_same_thread=False, isolation_level=None)
        self.db.executescript("""
            PRAGMA journal_mode=WAL;
            PRAGMA secure_delete=ON;
            CREATE TABLE IF NOT EXISTS devices(id TEXT PRIMARY KEY, name TEXT, sims TEXT, seen REAL);
            CREATE TABLE IF NOT EXISTS jobs(id TEXT PRIMARY KEY, device TEXT, sub INTEGER, dest TEXT, text TEXT,
                state TEXT, code INTEGER, created REAL, taken REAL);
            CREATE INDEX IF NOT EXISTS jobs_dev ON jobs(device, state);
            CREATE TABLE IF NOT EXISTS messages(device TEXT, mid INTEGER, addr TEXT, body TEXT, ts INTEGER,
                type INTEGER, sub INTEGER, stored REAL, PRIMARY KEY(device, mid));
            CREATE TABLE IF NOT EXISTS keys(id INTEGER PRIMARY KEY, name TEXT, hash TEXT UNIQUE, created REAL, used REAL);
        """)

    # ---- extra app keys (made in the admin panel; only a hash is stored)

    def key_ok(self, key):
        h = hashlib.sha256(key).hexdigest()
        with self.cond:
            row = self.db.execute("SELECT id,used FROM keys WHERE hash=?", (h,)).fetchone()
            if row and time.time() - (row[1] or 0) > 60:
                self.db.execute("UPDATE keys SET used=? WHERE id=?", (time.time(), row[0]))
            return row is not None

    def key_create(self, name):
        key = secrets.token_urlsafe(32)
        with self.cond:
            self.db.execute("INSERT INTO keys(name,hash,created) VALUES(?,?,?)",
                            (name, hashlib.sha256(key.encode()).hexdigest(), time.time()))
        return key

    def handle(self, op, body):
        """Returns the reply dict, or None for an unknown op. Raises ValueError on bad input."""
        fn = {"devices": self.devices, "send": self.send, "status": self.status, "cancel": self.cancel,
              "messages": self.messages, "poll": self.poll, "result": self.result, "push": self.push}.get(op)
        if fn is None:
            return None
        if not isinstance(body, dict):
            raise ValueError("body must be an object")
        with self.cond:
            self._prune()
            return fn(body)

    # everything below runs with self.cond held; waiting releases it

    def _prune(self):
        now = time.time()
        self.db.execute("UPDATE jobs SET state='expired' WHERE state='queued' AND created<?", (now - JOB_TTL,))
        if now - self.last_prune > 600:
            self.last_prune = now
            self.db.execute("DELETE FROM jobs WHERE created<?", (now - self.keep,))
            self.db.execute("DELETE FROM messages WHERE stored<?", (now - self.keep,))

    @staticmethod
    def _deadline(b):
        return time.time() + max(0, min(float(b.get("wait") or 0), MAX_WAIT))

    def _wait(self, deadline):
        left = deadline - time.time()
        if left <= 0:
            return False
        self.cond.wait(left)
        return True

    def devices(self, b):
        now = time.time()
        return {"devices": [{"id": i, "name": n, "sims": json.loads(s), "online": now - t < ONLINE, "last_seen": int(t)}
                            for i, n, s, t in self.db.execute("SELECT id,name,sims,seen FROM devices ORDER BY name")]}

    def send(self, b):
        dev, jid = _ident(b.get("device"), "device"), _ident(b.get("id") or uuid.uuid4().hex, "id")
        dest, text = str(b.get("dest") or ""), b.get("text")
        if not DEST_RE.fullmatch(dest):
            raise ValueError("bad dest")
        if not isinstance(text, str) or not text or len(text) > MAX_TEXT:
            raise ValueError("bad text")
        if not self.db.execute("SELECT 1 FROM devices WHERE id=?", (dev,)).fetchone():
            raise ValueError("unknown device")
        self.db.execute("INSERT OR IGNORE INTO jobs VALUES(?,?,?,?,?,'queued',0,?,0)",
                        (jid, dev, int(b.get("sub", -1)), dest, text, time.time()))
        self.cond.notify_all()
        return self.status({"id": jid, "wait": b.get("wait")})

    def status(self, b):
        jid, deadline = _ident(b.get("id"), "id"), self._deadline(b)
        while True:
            row = self.db.execute("SELECT state,code FROM jobs WHERE id=?", (jid,)).fetchone()
            if not row:
                return {"id": jid, "state": "unknown", "code": 0}
            if row[0] in FINAL or not self._wait(deadline):
                return {"id": jid, "state": row[0], "code": row[1]}

    def cancel(self, b):
        jid = _ident(b.get("id"), "id")
        self.db.execute("UPDATE jobs SET state='canceled' WHERE id=? AND state='queued'", (jid,))
        self.cond.notify_all()
        return self.status({"id": jid})

    def messages(self, b):
        dev, after = _ident(b.get("device"), "device"), int(b.get("after") or 0)
        limit = max(1, min(int(b.get("limit") or 200), 500))
        rows = self.db.execute("SELECT mid,addr,body,ts,type,sub FROM messages WHERE device=? AND mid>? ORDER BY mid LIMIT ?",
                               (dev, after, limit)).fetchall()
        keys = ("mid", "addr", "body", "ts", "type", "sub")
        return {"messages": [dict(zip(keys, r)) for r in rows], "last": rows[-1][0] if rows else after}

    def poll(self, b):
        dev, deadline = _ident(b.get("device"), "device"), self._deadline(b)
        sims = [{"subId": int(s["subId"]), "slot": int(s["slot"]), "carrier": str(s.get("carrier") or "")[:60]}
                for s in (b.get("sims") or [])[:4]]
        name = str(b.get("name") or "phone")[:60]
        while True:
            now = time.time()
            self.db.execute("INSERT INTO devices VALUES(?,?,?,?) ON CONFLICT(id) DO UPDATE SET "
                            "name=excluded.name, sims=excluded.sims, seen=excluded.seen",
                            (dev, name, json.dumps(sims, ensure_ascii=False), now))
            rows = self.db.execute("SELECT id,sub,dest,text FROM jobs WHERE device=? AND ((state='queued' AND created>=?) "
                                   "OR (state='taken' AND taken<? AND created>=?)) ORDER BY created LIMIT 10",
                                   (dev, now - JOB_TTL, now - RETAKE, now - JOB_TTL)).fetchall()
            if rows:
                self.db.executemany("UPDATE jobs SET state='taken', taken=? WHERE id=?", [(now, r[0]) for r in rows])
                return {"jobs": [dict(zip(("id", "sub", "dest", "text"), r)) for r in rows]}
            if not self._wait(deadline):
                return {"jobs": []}

    def result(self, b):
        code = int(b.get("code") or 0)
        self.db.execute("UPDATE jobs SET state=?, code=? WHERE id=? AND device=? AND state!='sent'",
                        ("failed" if code else "sent", code, _ident(b.get("id"), "id"), _ident(b.get("device"), "device")))
        self.cond.notify_all()
        return {"ok": True}

    def push(self, b):
        dev, now = _ident(b.get("device"), "device"), time.time()
        rows = [(dev, int(m["mid"]), str(m["addr"])[:64], str(m.get("body") or ""), int(m["ts"]), int(m["type"]),
                 int(m.get("sub", -1)), now) for m in (b.get("messages") or [])[:200]]
        self.db.executemany("INSERT OR REPLACE INTO messages VALUES(?,?,?,?,?,?,?,?)", rows)
        return {"ok": True}
