// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
// navatel-gw: personal Navatel numbers as lines for Asterisk. Based on the navatel-gw prototype of the same author.
// Every number has its own loopback address 127.0.1.<id>:5062; the sound (Opus) is passed on without converting it.
// The nsms admin panel controls it over HTTP on 127.0.0.1 with the key NAVATEL_KEY:
//   POST /start {phone} -> {ref}      POST /finish {ref, otp} -> {id, phone}      POST /status -> {accounts}      POST /remove {id}
import fs from 'node:fs';
import http from 'node:http';
import { timingSafeEqual } from 'node:crypto';
import * as auth from './auth.mjs';
import { Account } from './navatel.mjs';
import { AstLeg } from './asterisk.mjs';
import { token } from './sip.mjs';

const KEY = process.env.NAVATEL_KEY || '', PORT = +(process.env.NAVATEL_PORT || 8092), FILE = (process.env.STATE_DIRECTORY || '.') + '/accounts.json';
const MAX_NUMBERS = 20, SIP_PORT = 5062;
if (KEY.length < 24) throw new Error('NAVATEL_KEY is missing or too short');

const lines = new Map();        // id -> {id, phone, acc, leg}
function save() {
  fs.writeFileSync(FILE + '.new', JSON.stringify([...lines.values()].map((l) => ({ id: l.id, phone: l.phone, tokens: l.acc.t }))), { mode: 0o600 });
  fs.renameSync(FILE + '.new', FILE);
}

function join(line, a, b) {
  a.on('audio', (p) => b.sendAudio(p)); b.on('audio', (p) => a.sendAudio(p));
  // a status of the other side is passed on if the call was not answered; 4xx/5xx/6xx only
  a.on('ended', (s) => b.hangup(s >= 400 ? s : 480, 'Call Ended')); b.on('ended', (s) => a.hangup(s >= 400 ? s : 480, 'Call Ended'));
}

async function open(id, phone, tokens) {
  const name = 'nava' + id, acc = new Account(name, tokens), leg = new AstLeg('127.0.1.' + id, SIP_PORT, () => acc.state === 'registered');
  await leg.open();
  lines.set(id, { id, phone, acc, leg });
  acc.on('tokens', save);
  leg.on('call', (ast, number) => {
    if (acc.state !== 'registered') return ast.hangup(503, 'Service Unavailable');
    const nav = acc.call(), dest = number.replace(/^\+|^00/, '').replace(/^0/, '98');
    if (!/^\d{3,15}$/.test(dest)) { nav.finish(404); return ast.hangup(404, 'Not Found'); }
    join(name, ast, nav);
    nav.on('ringing', () => ast.ring()); nav.on('early', () => ast.early()); nav.on('answered', () => ast.answer());
    nav.invite(dest).catch((e) => { console.log(name, 'call failed:', e.message); nav.finish(500); });
  });
  acc.on('call', (nav, from) => {
    const ast = leg.call();
    join(name, nav, ast);
    ast.on('ringing', () => nav.ring()); ast.on('answered', () => nav.answer());
    ast.invite(from, from);
  });
  acc.start();
}

// ---- login
const flows = new Map(), sent = [];
const fail = (message, code = 400) => { throw Object.assign(new Error(message), { code }); };
const ops = {
  async start({ phone }) {
    phone = String(phone || '').replace(/[\s()+-]/g, '').replace(/^00/, '').replace(/^0/, '98');
    if (!/^989\d{9}$/.test(phone)) fail('شماره موبایل معتبر نیست');
    const now = Date.now();
    while (sent.length && sent[0].at < now - 3600000) sent.shift();
    if (sent.some((s) => s.phone === phone && s.at > now - 60000)) fail('تازه کد فرستاده شده؛ یک دقیقه صبر کنید');
    if (sent.length >= 10) fail('تعداد پیامک‌ها زیاد شد؛ یک ساعت دیگر امتحان کنید');
    sent.push({ phone, at: now });
    const flow = await auth.start(phone).catch((e) => { console.log('code not sent:', e.message); fail(e.status === 429 ? 'نواتل فعلاً کد نمی‌فرستد؛ کمی بعد امتحان کنید' : 'نواتل کد را نفرستاد'); });
    const ref = token(12);
    for (const [k, f] of flows) if (f.at < now - 600000 || f.phone === phone) flows.delete(k);
    flows.set(ref, { phone, flow, at: now, tries: 0 });
    return { ref, phone };
  },
  async finish({ ref, otp }) {
    const f = flows.get(ref);
    if (!f || f.at < Date.now() - 600000 || f.busy) fail('این کد دیگر معتبر نیست؛ دوباره کد بگیرید');
    otp = String(otp || '').trim();
    if (!/^\d{3,8}$/.test(otp)) fail('کد باید عدد باشد');
    if (++f.tries >= 5) flows.delete(ref);
    f.busy = true;
    const tokens = await auth.finish(f.phone, f.flow, otp).catch((e) => { console.log('login refused:', e.message); fail(e.status ? 'کد درست نیست یا وقتش گذشته' : 'نواتل پاسخ نداد'); }).finally(() => { f.busy = false; });
    flows.delete(ref);
    let line = [...lines.values()].find((l) => l.phone === f.phone);
    if (line) { Object.assign(line.acc, { t: tokens, state: 'connecting', wait: 5, forced: false }); line.acc.start(); }
    else {
      let id = 1;
      while (lines.has(id)) id++;
      if (id > MAX_NUMBERS) fail('شماره‌های نواتل زیاد شد');
      await open(id, f.phone, tokens); line = lines.get(id);
    }
    save();
    for (let i = 0; i < 50 && line.acc.state === 'connecting'; i++) await new Promise((r) => setTimeout(r, 100));
    return { id: line.id, phone: line.phone, state: line.acc.state };
  },
  status: () => ({ accounts: [...lines.values()].map((l) => ({ id: l.id, phone: l.phone, state: l.acc.state })) }),
  remove({ id }) {
    const l = lines.get(+id);
    if (l) { lines.delete(l.id); l.acc.leave(); l.leg.close(); save(); }
    return { ok: true };
  },
};

http.createServer(async (req, res) => {
  const send = (code, o) => { res.writeHead(code, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(o)); };
  try {
    if (!timingSafeEqual(auth.digest(req.headers.authorization), auth.digest('Bearer ' + KEY))) return send(401, {});
    const op = Object.hasOwn(ops, req.url.slice(1)) && req.method === 'POST' && ops[req.url.slice(1)];
    if (!op) return send(404, {});
    let raw = '';
    for await (const c of req) if ((raw += c).length > 4096) fail('too large');
    send(200, await op(JSON.parse(raw || '{}')));
  } catch (e) { if (e.code !== 400) console.log('control:', e.message); send(e.code === 400 ? 400 : 500, { message: e.code === 400 ? e.message : 'خطای سرویس نواتل' }); }
}).listen(PORT, '127.0.0.1');

let saved = [];
try { saved = JSON.parse(fs.readFileSync(FILE, 'utf8')); } catch (e) { if (e.code !== 'ENOENT') throw e; }
for (const s of saved) await open(s.id, s.phone, s.tokens);
console.log('navatel-gw ready,', saved.length, 'numbers');
for (const s of ['SIGINT', 'SIGTERM']) process.on(s, () => { for (const l of lines.values()) { l.acc.leave(); l.leg.close(); } setTimeout(() => process.exit(0), 500); });
