// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
/* nsms — دروازه GSM: پیامک و تماس سیم‌کارت‌ها، خط‌های SIP و خط API */
'use strict';

const $ = (s, el = document) => el.querySelector(s);
const $$ = (s, el = document) => [...el.querySelectorAll(s)];
const native = window.NsmsNative || null;

// ---------------------------------------------------------------- icons
const ICON = {
  info: '<svg viewBox="0 0 24 24"><path d="M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm1 15h-2v-6h2zm0-8h-2V7h2z"/></svg>',
  plus: '<svg viewBox="0 0 24 24"><path d="M11 5h2v6h6v2h-6v6h-2v-6H5v-2h6z"/></svg>',
  pause: '<svg viewBox="0 0 24 24"><path d="M7 5h3.500v14H7zm6.500 0H17v14h-3.500z"/></svg>',
  bt: '<svg viewBox="0 0 24 24"><path d="M12 2v8L7.400 5.400 6 6.800 11.200 12 6 17.200l1.400 1.400L12 14v8h1l5.500-5.500L14 12l4.500-4.500L13 2zm2 3.800 1.700 1.700L14 9.200zm0 9 1.700 1.700L14 18.200z"/></svg>',
  check: '<svg viewBox="0 0 24 24"><path d="M9 16.2 4.8 12l-1.4 1.4L9 19 21 7l-1.4-1.4z"/></svg>',
  error: '<svg viewBox="0 0 24 24"><path d="M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm1 15h-2v-2h2zm0-4h-2V7h2z"/></svg>',
  person: '<svg viewBox="0 0 24 24"><path d="M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zm0 2c-3.3 0-8 1.7-8 5v1h16v-1c0-3.3-4.7-5-8-5z"/></svg>',
  copy: '<svg viewBox="0 0 24 24"><path d="M16 1H4a2 2 0 0 0-2 2v14h2V3h12zm3 4H8a2 2 0 0 0-2 2v14c0 1.1.9 2 2 2h11a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2zm0 16H8V7h11z"/></svg>',
  paste: '<svg viewBox="0 0 24 24"><path d="M19 3h-4.200a3 3 0 0 0-5.600 0H5a2 2 0 0 0-2 2v15a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2zm-7 0a1 1 0 1 1 0 2 1 1 0 0 1 0-2zm7 17H5V5h2v3h10V5h2z"/></svg>',
  retry: '<svg viewBox="0 0 24 24"><path d="M17.7 6.3A8 8 0 1 0 19.7 14h-2.1a6 6 0 1 1-1.3-6.3L13 11h7V4z"/></svg>',
  trash: '<svg viewBox="0 0 24 24"><path d="M6 19a2 2 0 0 0 2 2h8a2 2 0 0 0 2-2V7H6zM19 4h-3.5l-1-1h-5l-1 1H5v2h14z"/></svg>',
  phone: '<svg viewBox="0 0 24 24"><path d="M6.6 10.8a15 15 0 0 0 6.6 6.6l2.2-2.2a1 1 0 0 1 1-.2 11.4 11.4 0 0 0 3.6.6 1 1 0 0 1 1 1V20a1 1 0 0 1-1 1A17 17 0 0 1 3 4a1 1 0 0 1 1-1h3.5a1 1 0 0 1 1 1c0 1.2.2 2.4.6 3.6a1 1 0 0 1-.3 1z"/></svg>',
  device: '<svg viewBox="0 0 24 24"><path d="M5 2h14a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zm0 3v12h14V5zm7 13.3a1.2 1.2 0 1 0 0 2.4 1.2 1.2 0 0 0 0-2.4z"/></svg>',
  mic: '<svg viewBox="0 0 24 24"><path d="M12 14a3 3 0 0 0 3-3V5a3 3 0 0 0-6 0v6a3 3 0 0 0 3 3zm5-3a5 5 0 0 1-10 0H5a7 7 0 0 0 6 6.900V21h2v-3.100A7 7 0 0 0 19 11z"/></svg>',
  transfer: '<svg viewBox="0 0 24 24"><path d="M14 4l7 6.500-7 6.500v-4c-5 0-8.500 1.600-11 5 1-5 4-9.500 11-10.500z"/></svg>',
  keypad: '<svg viewBox="0 0 24 24"><path d="M4 3h4v4H4zm6 0h4v4h-4zm6 0h4v4h-4zM4 9h4v4H4zm6 0h4v4h-4zm6 0h4v4h-4zM4 15h4v4H4zm6 0h4v4h-4zm6 0h4v4h-4z"/></svg>',
  speaker: '<svg viewBox="0 0 24 24"><path d="M3 9v6h4l5 5V4L7 9zm13.500 3A4.500 4.500 0 0 0 14 8v8a4.500 4.500 0 0 0 2.500-4zM14 3.200v2.100a7 7 0 0 1 0 13.400v2.100a9 9 0 0 0 0-17.600z"/></svg>',
  down: '<svg viewBox="0 0 24 24"><path d="m7 10 5 5 5-5z"/></svg>',
};

const SIM_CODES = {
  1: 'ارسال ناموفق بود (اعتبار سیم‌کارت یا خطای اپراتور)',
  2: 'رادیوی گوشی خاموش است (حالت هواپیما؟)',
  3: 'خطای داخلی در ساخت پیامک',
  4: 'سیم‌کارت آنتن ندارد',
  5: 'تعداد پیامک‌ها از سقف مجاز گوشی بیشتر شده',
  6: 'محدودیت شماره‌های مجاز (FDN) روی سیم‌کارت فعال است',
  7: 'ارسال به این سرشماره اجازه داده نشد',
  8: 'ارسال به این سرشماره در گوشی مسدود است',
  [-100]: 'پاسخی از شبکه دریافت نشد',
  [-101]: 'اجازه ارسال پیامک داده نشده',
  [-103]: 'گوشی دیگر آنلاین نیست؛ ارسال لغو شد',
  [-104]: 'گوشی دیگر در دسترس نیست',
  [-105]: 'نتیجه ارسال از گوشی دیگر مشخص نشد؛ قبل از ارسال دوباره بررسی کنید',
};

// ---------------------------------------------------------------- storage
const KEY = 'nsms.v2';
const state = (() => {
  let s = null;
  try { s = JSON.parse(localStorage.getItem(KEY)); } catch (e) { /* ignore */ }
  if (!s || !s.threads) s = { threads: {}, names: {} };
  s.intl = s.intl || {};       // کلیدهایی که شماره‌شان با + است
  // پیش‌فرض‌های نسخه شخصی (assets/config.js که build.sh از روی NSMS_SVC_KEY و ... می‌سازد؛ در مخزن نیست)
  const D = window.NSMS_DEFAULTS || {};
  s.settings = Object.assign({ defaultLine: '',
    svcUrl: D.svcUrl || '', svcKey: D.svcKey || '', bg: true }, s.settings);
  // نصب روی نسخه قبلی: فیلدهای خالی را از پیش‌فرض‌های ساخت پر کن؛ و اگر کلید ساخت عوض شده، کلید ساخت قبلی را جایگزین کن
  for (const k of ['svcUrl', 'svcKey']) if (D[k] && !s.settings[k]) s.settings[k] = D[k];
  if (D.svcKey && s.settings.svcKey === s.builtKey) s.settings.svcKey = D.svcKey;
  if (D.svcKey) s.builtKey = D.svcKey;
  // خط API کاملاً روی سرور است: ok = این گوشی اجازه دارد، ready = سرور برای ارسال تنظیم شده، after = آخرین تغییر خوانده‌شده
  s.api = Object.assign({ ok: false, ready: false, src: '', after: 0, at: '' }, s.api);
  delete s.settings.token; delete s.inboxSince;
  s.apiIn = s.apiIn || {};     // پیامک‌های خط API از سرور (دریافتی، و ارسالیِ گوشی‌های دیگر)، بر اساس شناسه
  s.apiHidden = s.apiHidden || {}; // شناسه پیامک‌هایی که کاربر حذف کرده
  s.names = s.names || {};
  s.lineOf = s.lineOf || {};   // خط انتخاب‌شده برای هر گفتگو
  s.gwDevices = s.gwDevices || []; // گوشی‌های دیگر: [{id, name, sims, online, via}]
  s.gwMsgs = s.gwMsgs || [];       // پیامک‌های گوشی‌های دیگر
  s.gwLast = s.gwLast || {};       // آخرین شناسه خوانده‌شده هر گوشی
  s.settings.link = Object.assign({ share: false, use: false, mode: 'auto', name: '', peerCode: '' }, s.settings.link);
  s.readAt = s.readAt || {};           // آخرین زمان دیده‌شدن هر گفتگو
  s.readBase = s.readBase || Date.now(); // پیامک‌های پیش از این نسخه خوانده‌شده حساب می‌شوند
  s.simOut = s.simOut || [];   // پیامک‌های سیم‌کارتی که هنوز در پایگاه پیامک گوشی دیده نشده‌اند
  for (const t of Object.values(s.threads)) for (const m of t.messages) { m.line = m.line || 'api'; m.dir = 'out'; }
  return s;
})();
let saveTimer = 0;
// صفحه تماس سیم‌کارت (CallActivity): فقط بخش تماس، بدون پیام‌ها و بدون نوشتن در حافظه مشترک
const CALL_PAGE = location.hash === '#call';
document.body.classList.toggle('call-page', CALL_PAGE);
function save(now) {
  if (CALL_PAGE) return;
  clearTimeout(saveTimer);
  const run = () => { try { localStorage.setItem(KEY, JSON.stringify(state)); } catch (e) { /* ignore */ } };
  now ? run() : (saveTimer = setTimeout(run, 150));
}
window.addEventListener('pagehide', () => save(true));

// ---------------------------------------------------------------- utils
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const toEnDigits = (s) => String(s || '')
  .replace(/[۰-۹]/g, (d) => '۰۱۲۳۴۵۶۷۸۹'.indexOf(d))
  .replace(/[٠-٩]/g, (d) => '٠١٢٣٤٥٦٧٨٩'.indexOf(d));
const toFaDigits = (s) => String(s).replace(/\d/g, (d) => '۰۱۲۳۴۵۶۷۸۹'[d]);
const LTR = (s) => '⁦' + s + '⁩';

/** شماره موبایل ایران به شکل 09xxxxxxxxx یا null */
function normPhone(raw) {
  let p = toEnDigits(raw).replace(/[\s\-()]/g, '');
  if (p.startsWith('+')) p = p.slice(1);
  if (p.startsWith('0098')) p = p.slice(2);
  if (/^98\d{10}$/.test(p)) p = '0' + p.slice(2);
  else if (/^9\d{9}$/.test(p)) p = '0' + p;
  return /^09\d{9}$/.test(p) ? p : null;
}
/** کلید + ندارد؛ این شکلِ قابل شماره‌گیری را برمی‌گرداند. کلیدهایی که با + دیده شده‌اند در state.intl می‌مانند */
function dialForm(n) {
  const k = String(n || '');
  if (!/^\d+$/.test(k) || isMobile(k)) return k;
  if (state.intl[k]) return '+' + k;
  return /^98\d{10}$/.test(k) ? '0' + k.slice(2) : k;
}
/** شماره‌ای که با + نوشته شده و موبایل ایران نیست */
function seePlus(addr) {
  const d = toEnDigits(addr).replace(/[\s\-()]/g, '');
  if (/^\+\d{7,15}$/.test(d) && !normPhone(d)) state.intl[d.slice(1)] = 1;
}
/** کلید گفتگو: موبایل استاندارد، یا رقم‌ها (سرشماره/ثابت)، یا نام فرستنده */
function keyOf(addr) {
  const p = normPhone(addr);
  if (p) return p;
  const d = toEnDigits(addr).replace(/[\s\-()]/g, '');
  if (/^\+?\d+$/.test(d)) return d.replace(/^\+/, '');
  return String(addr || '').trim();
}
const isMobile = (k) => /^09\d{9}$/.test(k);
const canReply = (k) => /^\d{3,15}$/.test(k);
function fmtPhone(k) {
  if (isMobile(k)) return LTR(toFaDigits(k.replace(/^(\d{4})(\d{3})(\d{4})$/, '$1 $2 $3')));
  if (/^\+?\d+$/.test(k)) return LTR(toFaDigits(k));
  return k;
}
const displayName = (k) => state.names[k] || fmtPhone(k);

const AVATAR_COLORS = ['#e8505b', '#f08a24', '#d4a20c', '#3fa34d', '#1e9e94', '#2f8fd8', '#5c6bc0', '#8e5bd6', '#c2439c', '#6d7b8a'];
function avatarHtml(k, cls = '') {
  let h = 0;
  for (const c of k) h = (h * 31 + c.charCodeAt(0)) >>> 0;
  const name = state.names[k] || (/^\d+$/.test(k) ? '' : k);
  const letter = name ? [...name.trim()][0] : '';
  return `<div class="avatar ${cls}" style="--c:${AVATAR_COLORS[h % AVATAR_COLORS.length]}">${letter ? esc(letter.toUpperCase()) : ICON.person}</div>`;
}

const fmtTime = new Intl.DateTimeFormat('fa-IR', { hour: '2-digit', minute: '2-digit', hour12: false });
const fmtWeekday = new Intl.DateTimeFormat('fa-IR', { weekday: 'long' });
const fmtShortDate = new Intl.DateTimeFormat('fa-IR', { day: 'numeric', month: 'short' });
const fmtFullDate = new Intl.DateTimeFormat('fa-IR', { day: 'numeric', month: 'long', year: 'numeric' });
const startOfDay = (t) => { const d = new Date(t); d.setHours(0, 0, 0, 0); return d.getTime(); };
const dayDiff = (ts) => Math.round((startOfDay(Date.now()) - startOfDay(ts)) / 864e5);
function relDay(ts) {
  const d = dayDiff(ts);
  if (d === 0) return 'امروز';
  if (d === 1) return 'دیروز';
  if (d < 7) return fmtWeekday.format(ts);
  return fmtFullDate.format(ts);
}
function listTime(ts) {
  const d = dayDiff(ts);
  if (d === 0) return fmtTime.format(ts);
  if (d === 1) return 'دیروز';
  if (d < 7) return fmtWeekday.format(ts);
  return fmtShortDate.format(ts);
}

function smsCount(text) {
  const len = [...text].length;
  if (!len) return { len: 0, parts: 0 };
  const unicode = /[^\x00-\x7F]/.test(text);
  const single = unicode ? 70 : 160, multi = unicode ? 67 : 153;
  return { len, parts: len <= single ? 1 : Math.ceil(len / multi) };
}

function apiConfigured() {
  return !!(state.api.ok && state.api.ready);
}

// ---------------------------------------------------------------- lines
// خط = 'api' یا 'sim:<subId>' یا 'gw:<deviceId>:<subId>' (سیم‌کارت گوشی دیگر)
let sims = [];                         // [{subId, slot, carrier}]
let perm = { sms: false, send: false, phone: false, contacts: false, call: false };
let simMsgs = {};                      // key -> پیام‌های پایگاه پیامک گوشی

const simOf = (line) => sims.find((s) => 'sim:' + s.subId === line);
const isGw = (line) => String(line || '').startsWith('gw:');
function gwOf(line) {
  const [, id, sub] = String(line).split(':');
  const d = state.gwDevices.find((x) => x.id === id);
  return { id, sub: Number(sub), device: d, sim: d && (d.sims || []).find((s) => s.subId === Number(sub)) };
}
const gwLines = () => (state.settings.link.use
  ? state.gwDevices.flatMap((d) => (d.sims || []).map((s) => `gw:${d.id}:${s.subId}`)) : []);
// «sip» یعنی سرور خودش خط را انتخاب کند؛ «sip:<خط>» یعنی همین خط: سیم یک گوشی یا یک ارائه‌دهنده
const isSip = (l) => /^sip(:|$)/.test(String(l || ''));
const sipOut = (l) => sipLines.find((x) => 'sip:' + x.id === l);
function lineCls(line) {
  if (isSip(line)) return 'gw';
  if (line === 'api') return 'api';
  if (isGw(line)) return 'gw';
  const s = simOf(line);
  return s && s.slot === 1 ? 'sim2' : 'sim1';
}
function lineShort(line) {
  if (isSip(line)) return 'SIP';
  if (line === 'api') return 'API';
  if (isGw(line)) { const g = gwOf(line); return '⇄' + (g.sim ? toFaDigits(g.sim.slot + 1) : ''); }
  const s = simOf(line);
  return s && sims.length > 1 ? toFaDigits(s.slot + 1) : (s ? toFaDigits(s.slot + 1) : '؟');
}
function lineName(line) {
  if (isSip(line)) { const o = sipOut(line); return o ? esc(o.label) + (o.sim ? '، سیم ' + toFaDigits(o.sim) : '') : sipLines.length ? 'خودکار' : 'خط SIP'; }
  if (line === 'api') return 'خط API';
  if (isGw(line)) {
    const g = gwOf(line);
    return `${esc(g.device ? g.device.name : 'گوشی دیگر')}${g.sim ? '، سیم ' + toFaDigits(g.sim.slot + 1) : ''}`;
  }
  const s = simOf(line);
  if (!s) return 'سیم‌کارت';
  return sims.length > 1 || s.slot >= 0 ? `سیم ${toFaDigits(s.slot + 1)}` : 'سیم‌کارت';
}
function lineDesc(line) {
  if (isSip(line)) { const o = sipOut(line); return !o ? (sipLines.length ? 'انتخاب با سرور' : 'تماس اینترنتی') : !o.online ? 'آفلاین' : o.sim ? 'سیم‌کارت، از راه سرور' : 'ارائه‌دهنده SIP'; }
  if (line === 'api') return apiConfigured() ? `نواتل، ${fmtPhone(state.api.src)}` : 'تنظیم نشده';
  if (isGw(line)) {
    const g = gwOf(line);
    if (!g.device) return 'در دسترس نیست';
    return `${(g.sim && g.sim.carrier) || 'سیم‌کارت'}، ${!g.device.online ? 'آفلاین' : g.device.via === 'direct' ? 'مستقیم' : 'از راه سرور'}`;
  }
  const s = simOf(line);
  return s ? (s.carrier || 'سیم‌کارت') : 'در دسترس نیست';
}
const lineBadge = (line) => `<span class="lb lb--${lineCls(line)}">${lineShort(line)}</span>`;
function allLines() {
  return sims.map((s) => 'sim:' + s.subId).concat(gwLines(), state.api.ok ? 'api' : []);
}
function linesFor(key) {
  return allLines().filter((l) => (l === 'api' ? isMobile(key) : (isGw(l) || perm.send) && canReply(key)));
}
function lineForThread(key) {
  // خط API تنظیم‌نشده فقط وقتی انتخاب می‌شود که هیچ سیم‌کارتی در دسترس نباشد
  const all = linesFor(key);
  const usable = all.filter((l) => l !== 'api' || apiConfigured());
  const ok = usable.length ? usable : all;
  const cands = [state.lineOf[key]];
  const msgs = messagesOf(key);
  for (let i = msgs.length - 1; i >= 0; i--) if (msgs[i].dir === 'in') { cands.push(msgs[i].line); break; }
  cands.push(state.settings.defaultLine);
  for (const c of cands) if (c && ok.includes(c)) return c;
  return ok[0] || null;
}

// ---------------------------------------------------------------- messages model
function getThread(key) {
  if (!state.threads[key]) state.threads[key] = { phone: key, messages: [], draft: '', updated: Date.now() };
  return state.threads[key];
}
const apiInOf = (key) => Object.values(state.apiIn).filter((m) => m.key === key);
function messagesOf(key) {
  const t = state.threads[key];
  return [].concat(t ? t.messages : [], simMsgs[key] || [], state.simOut.filter((m) => m.key === key), apiInOf(key), gwMsgsOf(key))
    .sort((a, b) => a.ts - b.ts);
}
const unreadIn = (key, msgs) => {
  const since = Math.max(state.readBase, state.readAt[key] || 0);
  return msgs.reduce((n, m) => n + (m.dir === 'in' && m.ts > since ? 1 : 0), 0);
};
function markRead(key) {
  const msgs = messagesOf(key);
  if (document.hidden || !unreadIn(key, msgs)) return;
  state.readAt[key] = Math.max(Date.now(), msgs[msgs.length - 1].ts);
  save();
}
function setBadge(n) {
  $('#nav-badge').hidden = !n;
  $('#nav-badge').textContent = n > 99 ? '+۹۹' : toFaDigits(n);
}
function allKeys() {
  const keys = new Set(Object.keys(simMsgs));
  for (const m of Object.values(state.apiIn)) keys.add(m.key);
  for (const t of Object.values(state.threads)) if (t.messages.length || t.draft) keys.add(t.phone);
  for (const m of state.simOut) keys.add(m.key);
  for (const m of state.gwMsgs) keys.add(m.key);
  return [...keys];
}
function threadUpdated(key) {
  const msgs = messagesOf(key);
  const t = state.threads[key];
  return Math.max(msgs.length ? msgs[msgs.length - 1].ts : 0, t && t.draft ? t.updated || 0 : 0);
}

// ---------------------------------------------------------------- native bridge
const pending = {};
let cbSeq = 0;
window.__nsms = {
  resolve(id, json) {
    const cb = pending[id];
    delete pending[id];
    if (cb) { try { cb(JSON.parse(json)); } catch (e) { cb({ error: String(e) }); } }
  },
  back() { return goBack() ? 'true' : 'false'; },
  smsChanged() { loadSms(); },
  callChanged() { callChanged(); },
  calls() { closeOverlays(); go('calls'); },
  dial(n) { closeOverlays(); go('dial'); dialBuf = n; renderDial(); },
  inboxNew() { fetchInbox(false); },
  resumed() { phoneResumed(); refreshLines(); fetchInbox(false); fetchLink(false); loadSip(); if (topScreen() === 'devices') loadLinkInfo(); },
  open(key) {
    if (key === 'voicemail') { if (topScreen() === key) openVoicemail(); else go(key); return; }
    closeOverlays();
    fetchInbox(false);
    const top = topScreen();
    if (top === 'thread' && current === key) return;
    if (top === 'thread') saveDraft();
    while (stack.length > 1) stack.pop();
    if (top !== 'list') show(stack[0], 'back');
    go('thread', { phone: key });
  },
};
function callNative(method, ...args) {
  return new Promise((resolve) => {
    const id = ++cbSeq;
    pending[id] = resolve;
    native[method](...args, id);
  });
}

async function refreshLines(info) {
  if (CALL_PAGE) return;
  if (!native) return;
  const r = info || await callNative('simInfo');
  perm = r.perm || perm;
  sims = (r.sims || []).sort((a, b) => a.slot - b.slot);
  // فقط وقتی نمی‌دانیم سیم‌کارتی هست یا نه؛ گوشی بدون سیم‌کارت نباید خط ساختگی داشته باشد
  if (perm.send && !perm.phone && !sims.length && !gwLines().length) sims = [{ subId: -1, slot: 0, carrier: '' }];
  if (!state.settings.defaultLine || (state.settings.defaultLine !== 'api' && !allLines().includes(state.settings.defaultLine))) {
    // تا وقتی سیم‌کارتی دیده نشده چیزی ذخیره نشود، وگرنه بعد از دادن اجازه هم روی API می‌ماند
    state.settings.defaultLine = sims.length ? 'sim:' + sims[0].subId : '';
  }
  if (perm.contacts) loadContacts(false, true);
  await loadSms();
  rerender();
  if (topScreen() === 'calls') renderCalls();
}

let loadingSms = false, loadAgain = false;
async function loadSms() {
  if (!native || !perm.sms) { simMsgs = {}; return; }
  if (loadingSms) { loadAgain = true; return; }
  loadingSms = true;
  const r = await callNative('loadSms', 4000);
  loadingSms = false;
  const map = {};
  const one = sims.length === 1 ? sims[0] : null;
  for (const m of r.list || []) {
    const key = keyOf(m.addr);
    seePlus(m.addr);
    if (!key) continue;
    let line = 'sim:' + m.sub;
    if (!simOf(line)) line = one ? 'sim:' + one.subId : (sims.find((s) => s.slot === m.slot) ? 'sim:' + sims.find((s) => s.slot === m.slot).subId : 'sim:' + m.sub);
    const dir = m.type === 1 ? 'in' : 'out';
    const status = m.type === 5 ? 'failed' : (m.type === 4 || m.type === 6) ? 'sending' : 'sent';
    (map[key] = map[key] || []).push({
      id: 's' + m.id, sys: true, text: m.body || '', ts: m.ts, dir, status, line,
      error: status === 'failed' ? 'ارسال نشد' : '',
    });
  }
  simMsgs = map;
  // پیامک‌های ارسالی خود اپ که اکنون در پایگاه گوشی ثبت شده‌اند را حذف کن
  const before = state.simOut.length;
  state.simOut = state.simOut.filter((p) => p.status === 'failed' ||
    !(map[p.key] || []).some((m) => m.dir === 'out' && m.text === p.text && Math.abs(m.ts - p.ts) < 180e3));
  if (state.simOut.length !== before) save();
  rerender();
  if (loadAgain) { loadAgain = false; loadSms(); }
}

async function requestPerms() {
  if (!native) return;
  const r = await callNative('requestPerms');
  await refreshLines(r);
  if (!perm.sms || !perm.send || !perm.phone) {
    const ok = await confirmDialog({
      title: 'دسترسی داده نشد',
      text: 'برای مدیریت سیم‌کارت‌ها، در تنظیمات اپ اجازه «پیامک» و «تلفن» را بدهید. اگر گزینه غیرفعال بود، در صفحه اطلاعات برنامه از منوی ⋮ گزینه «اجازه تنظیمات محدودشده» را بزنید.',
      ok: 'باز کردن تنظیمات',
    });
    if (ok) native.openAppSettings();
  } else snack('سیم‌کارت‌ها متصل شدند');
}

const newJid = () => 'a' + [...crypto.getRandomValues(new Uint8Array(12))].map((x) => x.toString(16).padStart(2, '0')).join('');
const svcReady = () => !!(state.settings.svcKey || '').trim() && /^https?:\/\//.test((state.settings.svcUrl || '').trim());
/** درخواست به خط API روی سرور؛ خروجی: {http, j} یا {error} */
async function apiCall(op, body) {
  const s = state.settings;
  const r = await callNative('api', s.svcUrl.trim(), s.svcKey.trim(), op, JSON.stringify(body));
  if (r.error) return { error: r.error };
  let j = {};
  try { j = JSON.parse(r.body) || {}; } catch (e) { /* ignore */ }
  return { http: r.http, j };
}
async function apiSend(phone, m) {
  if (!native) {
    await new Promise((r) => setTimeout(r, 700));
    return { ok: false, code: 0, message: 'ارسال واقعی فقط داخل اپ اندروید انجام می‌شود' };
  }
  m.jid = m.jid || newJid();
  save(true);
  // سرور هر شناسه را فقط یک بار ارسال می‌کند، پس تکرار بعد از قطع اینترنت امن است
  let r;
  for (let i = 0; i < 3; i++) {
    if (i) await new Promise((ok) => setTimeout(ok, 2000 * i));
    r = await apiCall('send', { id: m.jid, dest: phone, text: m.text });
    if (!r.error && r.http < 500 && !(r.http === 200 && r.j.state === 'sending')) break;
  }
  if (r.error || r.http >= 500 || r.j.state === 'sending') return { ok: false, code: 0, message: 'نتیجه ارسال مشخص نشد؛ قبل از ارسال دوباره بررسی کنید' };
  if (r.http === 403) { setApi({ ok: false }); return { ok: false, code: 403, message: 'این گوشی اجازه استفاده از خط API را ندارد' }; }
  if (r.http === 401) return { ok: false, code: 401, message: 'کلید سرویس نامعتبر است' };
  if (r.http !== 200) return { ok: false, code: r.http, message: r.http === 404 ? 'سرور باید به‌روزرسانی شود' : r.j.message || `خطای سرور (HTTP ${r.http})` };
  return { ok: r.j.state === 'sent', code: r.j.code || 0, message: r.j.error || 'ارسال نشد' };
}

async function simSend(line, dest, text) {
  const s = simOf(line);
  if (!native || !s) return { ok: false, code: 0, message: 'سیم‌کارت در دسترس نیست' };
  const r = await callNative('sendSim', s.subId, dialForm(dest), text);
  if (r.ok) return { ok: true };
  return { ok: false, code: r.code, message: SIM_CODES[r.code] || r.error || 'ارسال با سیم‌کارت ناموفق بود' };
}

// ---------------------------------------------------------------- گوشی دیگر
const GW_KEEP = 1500;
let gwIndex = null;
function gwMsgsOf(key) {
  if (!gwIndex) {
    gwIndex = {};
    for (const m of state.gwMsgs) (gwIndex[m.key] = gwIndex[m.key] || []).push(m);
  }
  return gwIndex[key] || [];
}
function setGwMsgs(list) { state.gwMsgs = list; gwIndex = null; }
/** پیامکی که این گوشی فرستاده و حالا نسخه‌اش از گوشی دیگر رسیده، دو بار نشان داده نشود */
function dropMirrored() {
  state.simOut = state.simOut.filter((p) => !(isGw(p.line) && p.status === 'sent' &&
    gwMsgsOf(p.key).some((m) => m.dir === 'out' && m.text === p.text && Math.abs(m.ts - p.ts) < 180e3)));
}

async function gwSend(m) {
  if (!native || !native.linkCall) return { ok: false, code: 0, message: 'گوشی دیگر در دسترس نیست' };
  const g = gwOf(m.line);
  // شناسه ثابت هر تلاش: میزبان شناسه تکراری را دوباره ارسال نمی‌کند
  if (!m.jid) { m.jid = 'j' + Date.now().toString(36) + Math.random().toString(36).slice(2, 12); save(true); }
  const r = await callNative('linkCall', 'send', JSON.stringify({ id: m.jid, device: g.id, sub: g.sub, dest: dialForm(m.key), text: m.text }));
  if (r.ok) return { ok: true };
  return { ok: false, code: r.code || 0, message: SIM_CODES[r.code] || 'ارسال با گوشی دیگر ناموفق بود' };
}

let linkBusy = false, linkTick = 0, linkState = '';
async function fetchLink(manual) {
  if (CALL_PAGE) return;
  if (!native || !native.linkCall || !state.settings.link.use || linkBusy) return;
  linkBusy = true;
  try {
    let changed = false;
    // فهرست گوشی‌ها کمتر از پیام‌ها تغییر می‌کند
    if (manual || linkTick++ % 4 === 0 || !state.gwDevices.length) {
      const r = await callNative('linkCall', 'devices', '{}');
      if (r.devices) {
        const old = JSON.stringify(state.gwDevices);
        const found = r.devices;
        // گوشی‌ای که الان پیدا نشد آفلاین می‌ماند تا گفتگوها خطشان را گم نکنند
        state.gwDevices = found.concat(state.gwDevices.filter((d) => !found.some((f) => f.id === d.id)).map((d) => ({ ...d, online: false })));
        changed = JSON.stringify(state.gwDevices) !== old;
        const on = found.filter((d) => d.online);
        linkState = on.length ? on.map((d) => `${d.name}: ${d.via === 'direct' ? 'متصل، مستقیم' : 'متصل، از راه سرور'}`).join(' / ')
          : r.server.startsWith('HTTP 401') ? 'کلید سرویس نامعتبر است' : 'گوشی دیگری پیدا نشد';
      } else linkState = 'اتصال برقرار نشد';
    }
    let added = 0;
    for (const d of state.gwDevices.filter((x) => x.online)) {
      for (let page = 0; page < 10; page++) {
        const after = state.gwLast[d.id] || 0;
        const r = await callNative('linkCall', 'messages', JSON.stringify({ device: d.id, after }));
        if (!r.messages) break;
        const have = new Set(state.gwMsgs.map((m) => m.id));
        const fresh = [];
        for (const m of r.messages) {
          const id = `g${d.id}_${m.mid}`, key = keyOf(m.addr);
          if (!key || have.has(id)) continue;
          seePlus(m.addr);
          const sub = (d.sims || []).some((s) => s.subId === m.sub) || !(d.sims || []).length ? m.sub : d.sims[0].subId;
          fresh.push({ id, gw: true, key, text: m.body || '', ts: m.ts, dir: m.type === 1 ? 'in' : 'out',
            line: `gw:${d.id}:${sub}`, status: m.type === 5 ? 'failed' : 'sent', error: m.type === 5 ? 'ارسال نشد' : '' });
          if (m.type === 1) added++;
        }
        if (fresh.length) {
          setGwMsgs(state.gwMsgs.concat(fresh).sort((a, b) => a.ts - b.ts).slice(-GW_KEEP));
          // نسخه محلی پیامکی که خود این گوشی فرستاده بود
          dropMirrored();
          changed = true;
        }
        state.gwLast[d.id] = Math.max(after, r.last || 0);
        native.linkSeen(d.id, String(state.gwLast[d.id]));
        if (!r.messages.length) break;
      }
    }
    save();
    if (added && topScreen() !== 'thread') snack(`${toFaDigits(added)} پیامک جدید از گوشی دیگر`);
    if (changed) await refreshLines();
  } finally {
    linkBusy = false;
    renderLink();
  }
}
setInterval(() => { if (!document.hidden) fetchLink(false); }, 8e3);

function syncLinkConfig() {
  if (!native || !native.setLinkConfig) return;
  const s = state.settings;
  native.setLinkConfig(JSON.stringify({ ...s.link, svcUrl: (s.svcUrl || '').trim(), svcKey: (s.svcKey || '').trim() }));
}

let linkInfo = {};
async function loadLinkInfo(renew) {
  if (!native || !native.linkInfo) return;
  linkInfo = await callNative('linkInfo', !!renew);
  renderLink();
}
function renderLink() {
  const l = state.settings.link;
  $('#link-share-box').hidden = $('#pair-mine').hidden = !l.share;
  $('#link-use-box').hidden = !l.use;
  $('#link-code').textContent = linkInfo.code || '…';
  $('#link-code-row').hidden = l.mode === 'server';
  $('#link-peer-row').hidden = l.mode === 'server';
  $('#link-battery').hidden = !l.share || linkInfo.battery !== false;
  $('#link-need-key').hidden = l.mode === 'direct' || !(l.share || l.use) || !!(state.settings.svcKey || '').trim();
  $('#link-mode').innerHTML = [['auto', 'خودکار'], ['direct', 'فقط مستقیم'], ['server', 'فقط سرور']].map(([k, t]) =>
    `<button class="chip ${l.mode === k ? 'is-on' : ''}" data-lm="${k}" type="button">${t}</button>`).join('');
  const st = Object.fromEntries((linkInfo.status || '').split(';').map((x) => x.split('=')));
  const word = (v) => (v === 'ok' ? 'آماده' : v ? `خطا (${v})` : '…');
  $('#link-share-status').textContent = [l.mode !== 'direct' && `سرور: ${word(st.server)}`, l.mode !== 'server' && `مستقیم: ${word(st.direct)}`].filter(Boolean).join('، ');
  $('#link-use-status').textContent = linkState || 'برای بررسی لمس کنید';
  renderPairQr();
}
function renderPairQr() {
  const img = $('#link-qr'), l = state.settings.link, code = linkInfo.code || '';
  if (!img) return;
  if (!(l.share && code && window.qrcode)) { img.hidden = true; return; }
  let pl = 'nsms://p?c=' + encodeURIComponent(code) + '&n=' + encodeURIComponent((l.name || '').slice(0, 40));
  const u = (state.settings.svcUrl || '').trim(), k = (state.settings.svcKey || '').trim();
  if (u && k && l.mode !== 'direct') pl += '&u=' + encodeURIComponent(u) + '&k=' + encodeURIComponent(k);
  try {
    const q = qrcode(0, 'M'); q.addData(pl); q.make();
    img.src = q.createDataURL(5, 2); img.hidden = false;
  } catch (e) {
    try { const q = qrcode(0, 'M'); q.addData('nsms://p?c=' + encodeURIComponent(code)); q.make(); img.src = q.createDataURL(5, 2); img.hidden = false; }
    catch (x) { img.hidden = true; }
  }
}

// یک اسکن، تنظیم کامل: کد اتصال مستقیم و/یا آدرس و کلید سرور
function applyPairPayload(text) {
  if (typeof text === 'string' && text.indexOf('nsms://s?') === 0) return applySipPayload(text);
  if (typeof text !== 'string' || text.indexOf('nsms://p?') !== 0) return false;
  let p;
  try { p = new URLSearchParams(text.slice(9)); } catch (e) { return false; }
  const c = (p.get('c') || '').toUpperCase().replace(/[^A-Z0-9-]/g, ''), u = (p.get('u') || '').trim(), k = (p.get('k') || '').trim();
  if (!c && !(u && /^https?:\/\//.test(u) && k)) return false;
  state.settings.link.use = true;
  const uc = $('#link-use'); if (uc) uc.checked = true;
  if (c) { state.settings.link.peerCode = c; const pe = $('#link-peer'); if (pe) pe.value = c; }
  if (u && /^https?:\/\//.test(u) && k) {
    state.settings.svcUrl = u; state.settings.svcKey = k;
    state.settings.link.mode = c ? 'auto' : 'server';
    const uu = $('#set-svc-url'), kk = $('#set-svc-key'); if (uu) uu.value = u; if (kk) kk.value = k;
  }
  save(true); syncInboxConfig(); linkChanged(); askNotifPerm();
  setTimeout(() => fetchLink(true), 600);
  return true;
}

let scanStream = null, scanRAF = 0;
async function openScanner() {
  if (!native || !native.requestCamera) { snack('اسکن فقط در اپ اندروید کار می‌کند'); return; }
  const ok = await callNative('requestCamera');
  if (!ok || !ok.granted) { snack('اجازه دوربین داده نشد'); return; }
  try { scanStream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } }); }
  catch (e) { snack('دوربین باز نشد'); return; }
  const v = $('#scan-video'); v.srcObject = scanStream;
  try { await v.play(); } catch (e) { /* ignore */ }
  $('#scanner').hidden = false;
  const cv = document.createElement('canvas'), ctx = cv.getContext('2d', { willReadFrequently: true });
  const tick = () => {
    if (!scanStream) return;
    if (v.readyState >= 2 && v.videoWidth) {
      cv.width = v.videoWidth; cv.height = v.videoHeight;
      ctx.drawImage(v, 0, 0, cv.width, cv.height);
      try {
        const d = ctx.getImageData(0, 0, cv.width, cv.height);
        const res = window.jsQR && jsQR(d.data, cv.width, cv.height, { inversionAttempts: 'dontInvert' });
        if (res && applyPairPayload(res.data)) { stopScanner(); snack('اتصال از روی QR تنظیم شد'); return; }
      } catch (e) { /* ignore frame */ }
    }
    scanRAF = requestAnimationFrame(tick);
  };
  scanRAF = requestAnimationFrame(tick);
}
function stopScanner() {
  if (scanRAF) cancelAnimationFrame(scanRAF);
  scanRAF = 0;
  if (scanStream) { scanStream.getTracks().forEach((t) => t.stop()); scanStream = null; }
  const v = $('#scan-video'); if (v) v.srcObject = null;
  $('#scanner').hidden = true;
}
function openLinkSettings() {
  const l = state.settings.link;
  $('#link-share').checked = l.share;
  $('#link-use').checked = l.use;
  $('#link-name').value = l.name;
  $('#link-peer').value = l.peerCode;
  renderLink();
  loadLinkInfo();
}
function linkChanged() {
  save(true);
  syncLinkConfig();
  linkTick = 0;
  renderLink();
  renderLinesSettings();
  setTimeout(loadLinkInfo, 2500);
}
$('#link-share').addEventListener('change', async (e) => {
  if (e.target.checked && native && !(perm.sms && perm.send && perm.phone)) {
    await requestPerms();
    if (!(perm.sms && perm.send && perm.phone)) { e.target.checked = false; return; }
  }
  state.settings.link.share = e.target.checked;
  if (e.target.checked) await askNotifPerm();
  linkChanged();
  if (e.target.checked && native && native.askBattery) native.askBattery();
});
$('#link-use').addEventListener('change', async (e) => {
  state.settings.link.use = e.target.checked;
  linkChanged();
  if (e.target.checked) { await askNotifPerm(); setTimeout(() => fetchLink(true), 800); }
});
$('#link-mode').addEventListener('click', (e) => {
  const b = e.target.closest('[data-lm]');
  if (!b) return;
  state.settings.link.mode = b.dataset.lm;
  linkChanged();
});
for (const [sel, k] of [['#link-name', 'name'], ['#link-peer', 'peerCode']]) {
  $(sel).addEventListener('input', (e) => {
    state.settings.link[k] = e.target.value.trim();
    save();
    clearTimeout(linkChanged._t);
    linkChanged._t = setTimeout(linkChanged, 900);
  });
}
$('#link-code-row').addEventListener('click', () => copyText(linkInfo.code || ''));
$('#link-renew').addEventListener('click', async () => {
  const ok = await confirmDialog({ title: 'ساخت کد تازه؟', text: 'گوشی متصل باید کد جدید را دوباره وارد کند.', ok: 'ساخت کد' });
  if (ok) loadLinkInfo(true);
});
$('#link-battery').addEventListener('click', () => native && native.askBattery());
$('#link-check').addEventListener('click', () => { linkState = 'در حال بررسی…'; renderLink(); fetchLink(true); });

// ---------------------------------------------------------------- خط API روی سرور
// ارسال، دریافت و کلید نواتل روی سرور است؛ گوشی فقط پیام‌ها را از nsms-inbox می‌گیرد، اگر کلیدش اجازه داشته باشد.
let inboxBusy = false;
let inboxStatus = '', inboxBad = false;

function setApi(o) {
  const was = state.api.ok;
  Object.assign(state.api, o);
  // کلید قدیمی نواتل روی گوشی لازم نیست وقتی سرور خودش تنظیم شده
  if (state.api.ok && state.api.ready) for (const k of ['apiKey', 'bearer', 'src', 'templateId', 'param']) delete state.settings[k];
  if (was !== state.api.ok) { save(); rerender(); }
  if (['api', 'settings'].includes(topScreen())) { renderApi(); renderLinesSettings(); }
}
function renderApi() {
  const a = state.api, s = state.settings, set = svcReady();
  $('#api-state').textContent = !set ? 'سرور وصل نیست' : !a.ok ? 'این گوشی اجازه ندارد' : !a.ready ? 'سرور هنوز تنظیم نشده' : 'فعال';
  $('#api-state').className = 'line-row__state ' + (set && a.ok && a.ready ? 'on' : 'off');
  $('#api-src').textContent = a.ok && a.src ? fmtPhone(a.src) : 'شماره‌ای تنظیم نشده';
  $('#api-help').textContent = !set ? 'آدرس و کلید سرویس را در تنظیمات، بخش «اتصال و سرور» وارد کنید یا در «دستگاه‌ها» QR را اسکن کنید.'
    : !a.ok ? 'اجازه هر گوشی در پنل مدیریت سرور، بخش «خط API نواتل»، داده می‌شود.'
      : !a.ready ? 'کلید نواتل، شماره فرستنده و قالب را در پنل مدیریت سرور، بخش «خط API نواتل»، وارد کنید.'
        : 'ارسال و دریافت روی سرور انجام می‌شود. پیام‌های این خط در همه گوشی‌های مجاز دیده می‌شود.';
  $('#notif-fix').hidden = !(s.bg && native && native.notifAllowed && native.notifAllowed() === false);
  $('#api-old').hidden = !s.apiKey;
  $('#api-old-info').textContent = `شماره فرستنده: ${s.src || '-'}، شناسه قالب: ${s.templateId || '-'}، متغیر: ${s.param || 'text'}`;
  setInboxStatus(inboxStatus || (set ? 'برای دریافت لمس کنید' : 'سرور وصل نیست'), inboxBad);
}

/** تنظیمات دریافت پس‌زمینه برای InboxJob (اندروید) */
function syncInboxConfig() {
  if (!native || !native.setInboxConfig) return;
  const s = state.settings;
  native.setInboxConfig(JSON.stringify({
    enabled: !!(s.bg && svcReady() && state.api.ok), svcUrl: (s.svcUrl || '').trim(), svcKey: (s.svcKey || '').trim(), after: state.api.after,
  }));
}
async function askNotifPerm() {
  if (!native || !native.requestNotifPerm) return true;
  const r = await callNative('requestNotifPerm');
  if (!r.granted) snack('اجازه اعلان داده نشد؛ از تنظیمات اپ فعالش کنید');
  return r.granted;
}

function applyApiMessage(m) {
  const key = keyOf(m.addr);
  if (!key || state.apiHidden[m.id]) return 0;
  const failed = m.state === 'failed' || m.state === 'unknown';
  if (m.dir === 'out') {
    const t = state.threads[key], mine = t && t.messages.find((x) => x.jid === m.id);
    if (mine) {
      if (m.state !== 'sending') { mine.status = failed ? 'failed' : 'sent'; mine.error = failed ? m.error : ''; mine.code = failed ? m.code : 0; }
      return 0;
    }
  }
  const isNew = !state.apiIn[m.id];
  state.apiIn[m.id] = { id: 'i' + m.id, ulid: m.id, key, text: m.text || '', ts: m.ts, dir: m.dir, line: 'api',
    status: failed ? 'failed' : m.state === 'sending' ? 'sending' : 'sent', error: failed ? m.error : '', code: failed ? m.code : 0 };
  return isNew && m.dir === 'in' ? 1 : 0;
}

async function fetchInbox(manual) {
  if (CALL_PAGE) return;
  if (!native || !svcReady() || inboxBusy) {
    if (manual && !svcReady()) snack('ابتدا آدرس و کلید سرویس را وارد کنید');
    return;
  }
  inboxBusy = true;
  if (manual) setInboxStatus('در حال دریافت…');
  const at = state.settings.svcUrl.trim() + ' ' + state.settings.svcKey.trim();
  if (state.api.at !== at) Object.assign(state.api, { at, after: 0, ok: false, ready: false });
  let added = 0, changed = false, error = '';
  try {
    for (;;) {
      const r = await apiCall('messages', { after: state.api.after, limit: 200 });
      if (state.settings.svcUrl.trim() + ' ' + state.settings.svcKey.trim() !== at) break;   // وسط کار عوض شد
      if (r.error) { error = 'اتصال برقرار نشد'; break; }
      if (r.http === 403) { error = 'این گوشی اجازه خط API را ندارد'; setApi({ ok: false }); break; }
      if (r.http !== 200 || !Array.isArray(r.j.messages)) {
        error = r.http === 401 ? 'کلید سرویس نامعتبر است' : r.http === 404 ? 'سرور باید به‌روزرسانی شود' : `خطای سرور (HTTP ${r.http})`;
        if (r.http === 401) setApi({ ok: false });
        break;
      }
      for (const m of r.j.messages) { added += applyApiMessage(m); changed = true; }
      const i = r.j.info || {};
      setApi({ after: r.j.last || 0, ok: true, ready: !!i.ready, src: i.src || '' });
      if (!r.j.more) { if (i.receive && i.error) error = i.error; break; }
    }
  } finally {
    inboxBusy = false;
  }
  save();
  syncInboxConfig();
  setInboxStatus(error || `آخرین دریافت: ${fmtTime.format(Date.now())}`, !!error);
  if (manual) snack(error || (added ? `${toFaDigits(added)} پیامک جدید` : 'پیامک جدیدی نیست'));
  else if (added && topScreen() !== 'thread') snack(`${toFaDigits(added)} پیامک جدید در خط API`);
  if (changed) rerender();
}

function setInboxStatus(text, isError) {
  inboxStatus = text; inboxBad = !!isError;
  const el = $('#inbox-status');
  if (el) { el.textContent = text; el.style.color = isError ? 'var(--danger, #d33)' : ''; }
}

const INBOX_EVERY = 20e3;
setInterval(() => { if (!document.hidden) fetchInbox(false); }, INBOX_EVERY);

// ---------------------------------------------------------------- voice calls (remote host)
let call = null;
// کد اپراتور (*140# یا **21*…#) از شماره بلندتر است
const isCode = (n) => /^[*#][0-9*#+]{1,60}$/.test(String(n || ''));
const isDialable = (n) => /^[0-9*#+]{2,20}$/.test(String(n || '')) || isCode(n);
function lineCanCall(l) {
  return !!(l && l !== 'api' && (isGw(l)
    ? (gwOf(l).device && (!gwOf(l).device.caps || gwOf(l).device.caps.call !== false))
    : perm.call));
}
// خط SIP فقط برای تماس است، پس در allLines (پیامک) نیست
const callLines = () => allLines().filter(lineCanCall).concat(sip.reg === 'registered' ? ['sip', ...sipLines.map((l) => 'sip:' + l.id)] : []);
function callableLine(key) {
  const cur = lineForThread(key);
  return lineCanCall(cur) ? cur : (callLines()[0] || null);
}
const canCall = (key) => !!(native && native.placeCall && canReply(key) && callableLine(key));

// وقتی بیش از یک خط می‌تواند تماس بگیرد، اول می‌پرسد با کدام سیم/گوشی
function askCallLine(number, ask) {
  const lines = callLines();
  if (!ask && lines.includes(state.settings.callLine)) { startCall(number, state.settings.callLine); return; }
  if (!lines.length) { snack('خطی برای تماس در دسترس نیست'); return; }
  if (lines.length === 1) { startCall(number, lines[0]); return; }
  sheet({ title: 'تماس با کدام خط؟', actions: lines.map((l) => ({
    html: `${lineBadge(l)} ${lineName(l)}`, sub: lineDesc(l), run: () => startCall(number, l),
  })) });
}

async function startCall(number, line) {
  number = toEnDigits(String(number || ''));
  line = line || callableLine(number);
  number = dialForm(number);
  if (!line || !isDialable(number)) { snack('شمارهٔ معتبر یا خطی برای تماس نیست'); return; }
  if (isSip(line)) {
    if (line !== 'sip' && !sipOut(line)) line = 'sip';
    const m = await callNative('requestMic');
    if (!m.granted) { snack('برای تماس SIP اجازهٔ میکروفون لازم است'); return; }
    const r = await callNative('sipCall', number, line === 'sip' || /^2\d\d$/.test(number) ? '' : line.slice(4));
    if (!r.ok) snack('خط SIP آماده نیست');
    return;   // وضعیت تماس را __nsms.sip می‌فرستد
  }
  if (isGw(line)) {
    const g = gwOf(line);
    call = { gw: true, line, dev: g.id, rev: -1, name: g.device.name, state: { active: true, state: 'dialing', number, routes: ['earpiece', 'speaker'] } };
    renderCall();
    try {
      const r = await callNative('linkCall', 'call', JSON.stringify({ device: g.id, sub: g.sub, dest: number }));
      if (r.error || (r.code != null && r.code < 0)) throw 0;
    } catch (e) { snack('تماس برقرار نشد'); }
    pollCall();
  } else {
    if (isCode(number)) { runCode(number, simOf(line).subId); return; }
    const r = await callNative('placeCall', simOf(line).subId, number);
    if (r.code < 0) { snack(r.code === -2 ? 'اجازه تماس داده نشده' : 'تماس برقرار نشد'); return; }
    if (perm.phoneApp) return;      // صفحه تماس جداگانه باز می‌شود
    call = { local: true, line, name: displayName(number), state: { active: true, state: 'dialing', number, routes: ['earpiece', 'speaker'] } };
    renderCall();
    pollCall();
  }
}
// صفحه تماس جداگانه: هر تماس سیم‌کارت یا SIP، ورودی یا خروجی، تا وقتی هست
async function callChanged() {
  if (!CALL_PAGE) return;
  clearTimeout(callChanged.timer);
  let r = {};
  try { r = await callNative('callState'); } catch (e) {}
  if (r.active) {
    if (!call || call.num !== r.number) call = { local: true, name: '', num: r.number };
    if (r.since > 0) call.since = r.since;
    call.state = r;
    renderCall();
  } else {
    if (call && !call.sip) { call = null; renderCall(); }
    try { await loadSip(); } catch (e) {}
  }
  clearTimeout(callChanged.timer);
  callChanged.timer = setTimeout(callChanged, 1500);
}
async function pollCall() {
  if (CALL_PAGE) { callChanged(); return; }
  if (!call) return;
  clearTimeout(call.timer);
  let r;
  try {
    r = call.sip ? (await callNative('sipInfo')).call
      : call.local ? await callNative('callState')
      : await callNative('linkCall', 'call_state', JSON.stringify({ device: call.dev, rev: call.rev }));
  } catch (e) { r = {}; }
  if (!call) return;
  if (call.local || call.sip) { call.state = r && r.active ? r : null; }
  else { if (r.rev != null) call.rev = r.rev; call.state = r.state && r.state.active ? r.state : null; }
  renderCall();
  if (call.state) call.timer = setTimeout(pollCall, 1500);
  else call = null;
}
// کلید وسط تماس (منوی صوتی)؛ یکی‌یکی فرستاده می‌شود تا ترتیب به هم نخورد
let keyQueue = Promise.resolve();
function sendKey(k) {
  const c = call;
  if (!c) return;
  c.keys = ((c.keys || '') + k).slice(-40);
  const el = $('#call-keys');
  if (el) el.textContent = toFaDigits(c.keys.slice(-16));
  keyQueue = keyQueue.then(async () => {
    if (call !== c) return;
    let r = {};
    try { r = await callCtl(c, 'dtmf:' + k); } catch (e) {}
    if (r && (r.ok === false || r.error)) snack(c.state && c.state.control === false ? 'برای زدن کلید، «کنترل تماس» باید روی گوشی سیم‌کارت‌دار روشن باشد' : 'کلید فرستاده نشد');
  });
}
const callCtl = (c, action) => (c.sip ? callNative('sipControl', action) : c.local ? callNative('callControl', action)
  : callNative('linkCall', 'call_ctl', JSON.stringify({ device: c.dev, action })));
async function sendCallCtl(action) {
  if (!call) return;
  const c = call;
  if (c.sip && action === 'answer') {
    const m = await callNative('requestMic');
    if (!m.granted) snack('بدون اجازهٔ میکروفون، طرف مقابل صدای شما را نمی‌شنود');
  }
  const send = () => callCtl(c, action);
  if (action === 'hangup' && !CALL_PAGE) { call = null; renderCall(); try { await send(); } catch (e) {} return; }
  try { await send(); } catch (e) {}
  setTimeout(pollCall, 250);
}

// دادن تماس جاری به یکی از داخلی‌ها
// «افزودن تماس»: نفر سوم از راه SIP به همین گفتگوی سیم، یا تماس دوم با سیم‌کارت
// سرور تازه: صاحب گوشی به اتاق خودش روی سرور وصل می‌شود و هر چند نفر (تا ۸) به آن اتاق صدا زده می‌شوند
const inRoom = (c) => !!(c && c.state && c.sip ? c.state.room : c && c.state && c.state.xfer && c.state.xfer.conf && c.state.xfer.to === 'room');
let roomBusy = false;
function setGuests(c, list) {
  const left = (c.guests || []).filter((g) => !list.some((x) => x.id === g.id));
  if (left.length && list.length) snack(left[0].active ? `${guestName(left[0].to)} رفت` : `${guestName(left[0].to)} جواب نداد`);
  c.guests = list;
  if (call === c) renderCall();
  if (left.length && !list.length && !roomBusy && !c.sip && inRoom(c)) callCtl(c, 'transfer:back').catch(() => {});      // دیگر کسی نیست (تماس SIP را خود سرور تمام می‌کند)
}
async function pollRoom() {
  const c = call;
  if (!inRoom(c) || roomBusy) return;
  let r = {};
  try { r = await callNative('sipRoom', 'list', ''); } catch (e) {}
  if (call === c && inRoom(c) && !roomBusy && r && r.guests) setGuests(c, r.guests);
}
setInterval(pollRoom, 2500);
async function roomOp(c, op, arg) {
  if (roomBusy) return;
  roomBusy = true;
  let r = {};
  try {
    if (!c.sip && !inRoom(c)) {
      const o = await callCtl(c, 'conf:room*');
      if (!o || !o.ok) throw 0;
      c.guests = [];
    }
    for (let i = 0; !c.sip && i < 40 && call === c && !(inRoom(c) && c.state.xfer.state === 'active'); i++) { if (i % 3 === 2) pollCall(); await new Promise((d) => setTimeout(d, 200)); }
    if (call !== c || (!c.sip && !inRoom(c))) throw 0;
    r = await callNative('sipRoom', op, arg) || {};
  } catch (e) {}
  roomBusy = false;
  if (call !== c) return;
  if (r.guests) { if (c.sip) c.state = { ...c.state, room: true }; setGuests(c, r.guests); }
  else {
    snack(r.message && r.http === 409 ? r.message : 'افزودن به گفتگو انجام نشد');
    if (!c.sip && inRoom(c) && !(c.guests || []).length) callCtl(c, 'transfer:back').catch(() => {});
  }
}
async function askAdd() {
  const c = call;
  if (!c) return;
  const second = () => native.addCall(), room = inRoom(c);
  if (c.sip ? !sipRoom2 || c.state.state !== 'active' : !room && (!c.state.canXfer || c.gw)) { if (!c.sip) second(); return; }
  await Promise.race([loadDir(), new Promise((r) => setTimeout(r, 1500))]);
  if (call !== c || !c.state) return;
  const add = async (to) => {
    if (call !== c) return;
    if (sipRoom || room) { roomOp(c, 'add', to); return; }
    let r = {};
    try { r = await callCtl(c, 'conf:' + to); } catch (e) {}
    if (!r || !r.ok) snack('افزودن به گفتگو انجام نشد');
    setTimeout(pollCall, 300);
  };
  const number = async () => {
    const v = await askText({ title: 'افزودن شماره با SIP', ok: 'تماس', placeholder: '09xxxxxxxxx', ltr: true, tel: true });
    if (v == null || call !== c) return;
    const n = toEnDigits(v).replace(/[\s()-]/g, '');
    if (!/^\+?\d{3,20}$/.test(n)) { snack('شماره معتبر نیست'); return; }
    const to = dialForm(n);
    if (isExt(to) || !sipLines.length) { add(to); return; }
    if (sipLines.length === 1) { add(to + '*' + sipLines[0].id); return; }
    sheet({ title: 'تماس با کدام خط؟', actions: sipLines.map((l) => ({ html: esc(lineName('sip:' + l.id)), run: () => add(to + '*' + l.id) })) });
  };
  sheet({ title: 'افزودن به گفتگو', text: sipRoom || room ? 'همه صدای هم را می‌شنوند. می‌توانید چند نفر اضافه کنید.' : 'نفر سوم صدای هر دو نفر را می‌شنود.', actions: [
    ...sipDir.filter((x) => !x.me && !(c.guests || []).some((g) => room && g.to === x.ext) && !(c.sip && x.ext === c.state.number)).sort((a, b) => b.online - a.online).map((x) => ({ html: esc(x.label || x.name), sub: `داخلی ${toFaDigits(x.ext)} · ${x.online ? 'وصل' : 'آفلاین'}`, disabled: !x.online, run: () => add(x.ext) })),
    { label: 'شماره دیگر با خط SIP', icon: ICON.keypad, run: number },
    ...(CALL_PAGE && !room && !c.sip ? [{ label: 'تماس دوم با سیم‌کارت', icon: ICON.phone, run: second }] : [])] });
}
async function askTransfer() {
  const c = call;
  if (!c) return;
  await Promise.race([loadDir(), new Promise((r) => setTimeout(r, 1500))]);
  if (call !== c || !c.state) return;
  const l = sipDir.filter((x) => !x.me && x.ext !== c.state.number).sort((a, b) => b.online - a.online);
  if (!l.length) { snack('داخلی دیگری نیست'); return; }
  sheet({ title: 'انتقال تماس به…', text: c.sip ? 'تماس همین حالا داده می‌شود و اگر کسی جواب ندهد برمی‌گردد.' : 'تا جواب ندهد تماس پیش شما می‌ماند.',
    actions: l.map((x) => ({ html: esc(x.label || x.name), sub: `داخلی ${toFaDigits(x.ext)} · ${x.online ? 'وصل' : 'آفلاین'}`, disabled: !x.online, run: async () => {
      if (call !== c) return;
      let r = {};
      try { r = await callCtl(c, 'transfer:' + x.ext); } catch (e) {}
      if (!r || !r.ok) snack('انتقال انجام نشد');
      setTimeout(pollCall, 300);
    } })) });
}

// ---------------------------------------------------------------- SIP
let sip = { reg: 'off', call: {} }, sipDir = [], sipLines = [], sipRoom = false, sipRoom2 = false;       // دومی: تماس SIP هم می‌تواند گروهی شود
// QR پنل مدیریت: حساب SIP، و با g=1 این گوشی خروجی سیم‌کارت می‌شود
function applySipPayload(text) {
  let p;
  try { p = new URLSearchParams(text.slice(9)); } catch (e) { return false; }
  const host = p.get('h') || '', user = p.get('u') || '', pass = p.get('w') || '', port = Number(p.get('p')) || 5060;
  if (!native || !native.sipConfig || !/^[A-Za-z0-9.-]{1,100}$/.test(host) || !/^[a-z0-9_-]{2,30}$/.test(user) || !pass || port > 65535) return false;
  const tls = p.get('t') === 'tls';
  (async () => {
    await callNative('requestMic'); await askNotifPerm();
    window.__nsms.sip(await callNative('sipConfig', JSON.stringify({ enabled: true, host, port, tls, user, pass, gateway: p.get('g') === '1' })));
    go('sip');
    if (native.askBattery) native.askBattery();
  })();
  return true;
}
function renderGw() {
  $('#gw-on').checked = !!sip.gateway;
  $('#gw-box').hidden = !sip.gateway;
  $('#gw-in').checked = sip.gwIn !== false;
  const cur = sims.some((s) => s.subId === sip.gwSub) ? sip.gwSub : -1;
  $('#gw-sims').innerHTML = [{ subId: -1 }, ...sims].map((s) => `<button class="chip ${s.subId === cur ? 'is-on' : ''}" data-sub="${s.subId}" type="button">${s.subId < 0 ? 'پیش‌فرض گوشی' : `سیم ${toFaDigits(s.slot + 1)}${s.carrier ? ' ' + esc(s.carrier) : ''}`}</button>`).join('');
  const st = { work: 'در حال راه‌اندازی…', code: 'کد ۶ رقمی را در اعلان nsms وارد کنید.', badcode: 'کد درست نبود؛ کد تازه بگیرید.', nodialog: 'صفحهٔ «جفت کردن با کد» پیدا نشد؛ آن را باز نگه دارید.', nowifi: 'اشکال‌زدایی بی‌سیم پیدا نشد؛ وای‌فای و خود آن را روشن کنید.', unpaired: 'گوشی این اپ را نمی‌شناسد؛ یک بار دیگر راه‌اندازی کنید.', error: 'راه‌اندازی انجام نشد؛ دوباره امتحان کنید.' }[sip.adbStatus];
  $('#gw-help').textContent = sip.helper ? 'کمک‌کننده صدا روشن است؛ پل آماده است.' + (sip.adb && !sip.adbPaired ? ' برای اینکه بعد از خاموش شدن گوشی هم خودش روشن شود، یک بار «راه‌اندازی بدون رایانه» را بزنید.' : '')
    : st || (sip.adb ? 'کمک‌کننده صدا روشن نیست، پس تماس رد می‌شود. یک بار راه‌اندازی کنید: وای‌فای وصل باشد، «اشکال‌زدایی بی‌سیم» را روشن کنید، «جفت کردن با کد» را بزنید و کد را در اعلان nsms بنویسید.' : 'این گوشی اندروید ۱۲ یا بالاتر ندارد؛ کمک‌کننده را با رایانه و tools/bridge.sh روشن کنید.');
  const rp = sip.bridgeReport || '', m = rp.match(/^down=(\d+) up=(\d+) mute=(\w+)/);
  $('#gw-report').hidden = !rp;
  $('#gw-report').textContent = 'آخرین تماس از سیم: ' + (m ? `صدای مخاطب ${m[1] > 50 ? 'رسید' : 'نرسید'}، صدای کاربر ${m[2] > 50 ? 'رسید' : 'نرسید'}، میکروفون گوشی ${m[3] === 'true' ? 'بسته بود' : 'بسته نشد'}` : 'صدا برقرار نشد: ' + rp.replace('err=', ''));
  $('#gw-setup').hidden = !sip.adb || (sip.helper && sip.adbPaired);
}
async function saveGw(o) {
  window.__nsms.sip(await callNative('sipConfig', JSON.stringify({ enabled: !!sip.enabled, host: sip.host, port: sip.port, tls: !!sip.tls, user: sip.user, pass: '', ...o })));
}
const SIP_ERR = { auth: 'نام کاربری یا رمز اشتباه است', timeout: 'سرور پاسخ نداد', network: 'اتصال به سرور برقرار نشد؛ اینترنت، نشانی و پورت را ببینید', cert: 'گواهی سرور پذیرفته نشد؛ نام دامنه را وارد کنید، نه IP', service: 'اندروید اجازهٔ اجرا در پس‌زمینه نداد' };
const SIP_END = { 403: 'این کاربر اجازه تماس بیرونی ندارد', 502: 'گوشی خروجی وصل نیست', 503: 'گوشی خروجی نتوانست تماس بگیرد', 404: 'این شماره در دسترس نیست', 486: 'طرف مقابل مشغول است یا تماس را رد کرد', 603: 'تماس رد شد', 480: 'پاسخ نداد', 408: 'پاسخ نداد', timeout: 'سرور پاسخ نداد', offline: 'خط SIP وصل نیست', transfer: 'انتقال انجام نشد' };
function sipStatus() {
  if (!sip.enabled) return 'خاموش';
  if (!sip.host || !sip.user || !sip.hasPass) return 'آدرس، نام کاربری و رمز را وارد کنید';
  if (sip.reg === 'registered') return sip.mic ? 'وصل است' : 'وصل است؛ اجازهٔ میکروفون داده نشده';
  if (sip.reg === 'error') return SIP_ERR[sip.regInfo] || `وصل نشد (خطای ${toFaDigits(sip.regInfo)})`;
  return 'در حال اتصال…';
}
window.__nsms.sip = (info) => {
  const old = sip;
  sip = info;
  renderGw();
  const c = sip.call || {};
  if (c.active && !c.bridge && (!call || call.sip)) {
    if (!call) call = { sip: true, line: 'sip', name: displayName(c.number) };
    call.state = c;
    renderCall();
    clearTimeout(call.timer);
    if (!CALL_PAGE) call.timer = setTimeout(pollCall, 1500);
  } else if ((!c.active || c.bridge) && call && call.sip) { clearTimeout(call.timer); call = null; renderCall(); }
  if (old.call && old.call.endSeq != null && c.endSeq > old.call.endSeq && !['local', 'remote', 'missed'].includes(c.end)) {
    snack(SIP_END[c.end] || `تماس برقرار نشد (${toFaDigits(c.end)})`);
  }
  if (old.reg !== sip.reg && topScreen() === 'dial') renderDialLines();
  if (old.reg !== sip.reg) { renderListStatus(); loadDir(); }
  $$('.sip-status').forEach((x) => { x.textContent = sipStatus(); });
  const pill = $('#sip-pill'), cls = !sip.enabled ? 'off' : sip.reg === 'registered' ? 'on' : sip.reg === 'error' ? 'bad' : 'wait';
  pill.className = 'pill pill--' + cls;
  pill.textContent = { off: 'خاموش', on: 'وصل', bad: 'خطا', wait: 'در حال اتصال' }[cls];
};
async function loadSip() { if (native && native.sipInfo) window.__nsms.sip(await callNative('sipInfo')); }
// پیش‌فرض TLS: همان سرور nsms
const sipDef = (tls) => (tls ? [((state.settings.svcUrl || '').match(/^https?:\/\/([^/:]+)/) || ['', ''])[1], 5061] : ['', 5060]);
let sipTls = true;
function renderSipTr() {
  $$('#sip-tr [data-tls]').forEach((b) => b.classList.toggle('is-on', (b.dataset.tls === '1') === sipTls));
  $('#sip-tr-help').textContent = sipTls ? 'از هر اینترنتی کار می‌کند و تماس رمزنگاری می‌شود.' : 'تیل‌اسکیل باید روی این گوشی روشن باشد.';
}
async function openSipSettings() {
  if (!native || !native.sipInfo) return;
  await loadSip();
  $('#sip-on').checked = !!sip.enabled;
  sipTls = sip.host ? !!sip.tls : true;
  $('#sip-host').value = sip.host || sipDef(sipTls)[0];
  $('#sip-port').value = sip.host && sip.port ? sip.port : sipDef(sipTls)[1];
  renderSipTr();
  $('#sip-user').value = sip.user || '';
  $('#sip-pass').value = '';
  $('#sip-pass').placeholder = sip.hasPass ? 'ذخیره شده؛ برای تغییر بنویسید' : '';
}
async function saveSip() {
  const on = $('#sip-on').checked, port = Number(toEnDigits($('#sip-port').value)) || (sipTls ? 5061 : 5060);
  if (port > 65535) { snack('پورت معتبر نیست'); return; }
  if (on) { await callNative('requestMic'); await askNotifPerm(); }
  window.__nsms.sip(await callNative('sipConfig', JSON.stringify({ enabled: on, port, tls: sipTls,
    host: $('#sip-host').value.trim(), user: $('#sip-user').value.trim(), pass: $('#sip-pass').value })));
  if (sip.hasPass) { $('#sip-pass').value = ''; $('#sip-pass').placeholder = 'ذخیره شده؛ برای تغییر بنویسید'; }
  if (on && native.askBattery) native.askBattery();
}
$('#sip-save').addEventListener('click', saveSip);
$('#sip-tr').addEventListener('click', (e) => {
  const b = e.target.closest('[data-tls]'); if (!b) return;
  const was = sipDef(sipTls); sipTls = b.dataset.tls === '1';
  const now = sipDef(sipTls), h = $('#sip-host'), p = $('#sip-port');
  // نشانی دلخواه کاربر دست نمی‌خورد
  if (!h.value.trim() || h.value.trim() === was[0]) h.value = now[0];
  if (!p.value || Number(toEnDigits(p.value)) === was[1]) p.value = now[1];
  renderSipTr();
});
$('#gw-setup').addEventListener('click', async () => { await askNotifPerm(); native.bridgeSetup(); });
$('#gw-in').addEventListener('change', () => saveGw({ gwIn: $('#gw-in').checked }));
$('#gw-on').addEventListener('change', () => saveGw({ gateway: $('#gw-on').checked }));
$('#gw-sims').addEventListener('click', (e) => { const b = e.target.closest('[data-sub]'); if (b) saveGw({ gwSub: Number(b.dataset.sub) }); });
$('#sip-on').addEventListener('change', saveSip);

// ---- شماره‌گیر ----
let sipDirAt = 0;
const sipName = (n) => { const c = n && sipDir.find((x) => x.ext === n || x.name === n); return c ? c.label || c.name : ''; };
async function loadDir() {
  if (!native || !native.sipContacts || sip.reg !== 'registered' || Date.now() - sipDirAt < 10000) return;
  sipDirAt = Date.now();
  const r = await callNative('sipContacts');
  sipDir = Array.isArray(r) ? r : r.contacts || [];
  sipRoom = !!(r.room && native.sipRoom); sipRoom2 = sipRoom && !!r.roomSip;
  sipLines = (r.lines || []).filter((l) => /^[a-z0-9_.-]{2,40}$/.test(l.id));
  renderDir(); renderCall();
  if (topScreen() === 'dial') renderDialLines();
}
function renderDir() {
  const l = sip.reg === 'registered' ? sipDir.filter((c) => !c.me) : [];
  $('#dial-dir').hidden = !l.length;
  $('#dial-dir').innerHTML = l.map((c) => `<button type="button" class="dc ${c.online ? 'is-on' : ''}" data-ext="${esc(c.ext)}"><i></i><b>${esc(c.label || c.name)}</b><small>${toFaDigits(c.ext)}</small></button>`).join('');
}
$('#dial-dir').addEventListener('click', (e) => { const b = e.target.closest('[data-ext]'); if (b) startCall(b.dataset.ext, 'sip'); });
let dialBuf = '';
let dialLine = '';
// نام با کلیدها هم پیدا می‌شود (T9)؛ حروف فارسی مثل استاندارد صفحه‌کلید تلفن
const T9 = {};
for (const [d, l] of Object.entries({ 2: 'abcبپتثة', 3: 'defاآأإء', 4: 'ghiسشصض', 5: 'jklدذرزژ', 6: 'mnoجچحخ', 7: 'pqrsنوهیيئؤ', 8: 'tuvفقکكگلم', 9: 'wxyzطظعغ' })) for (const c of l) T9[c] = d;
const t9 = (w) => [...w.toLowerCase()].map((c) => T9[c] || (/\d/.test(c) ? c : '')).join('');
function dialMatches() {
  const k = keyOf(dialBuf), d = dialBuf.replace(/^\+/, '');
  if (!/^\d+$/.test(d) || d.length < 2) return [];
  const out = [];
  for (const [x, name] of Object.entries(state.names)) {
    const w = String(name).split(/[\s‌]+/).map(t9);
    const r = x === k ? 0 : w.some((y, i) => w.slice(i).join('').startsWith(d)) ? 1 : x.startsWith(d) ? 2 : d.length > 2 && x.includes(d) ? 3 : 9;
    if (r < 9) out.push([r, name, x]);
  }
  return out.sort((p, q) => p[0] - q[0] || p[1].localeCompare(q[1], 'fa')).map((x) => x[2]);
}
// شماره از متن کپی‌شده: ممکن است رقم فارسی، فاصله، خط تیره یا متن دور شماره داشته باشد؛ بلندترین شماره برداشته می‌شود
function numberIn(text) {
  const s = toEnDigits(text).replace(/[\u200b-\u200f\u202a-\u202e\u2060-\u2069\ufeff]/g, '').replace(/(\+\d{1,3}[ \t\u00a0]*)\(0\)/g, '$1');
  return (s.match(/[+*#]*[0-9(][0-9*#+() \t\u00a0.\-\/]*/g) || []).map((x) => x.replace(/[^0-9*#+]/g, ''))
    .filter((x) => isDialable(x) && x.length <= 40 && /^[+]?[^+]*$/.test(x)).sort((a, b) => b.length - a.length)[0] || '';
}
function pasteDial() {
  const n = native && native.paste ? numberIn(native.paste()) : '';
  if (!n) { snack('شماره‌ای برای چسباندن کپی نشده'); return; }
  dialBuf = n; renderDial();
}
function dialNumMenu() {
  const actions = [];
  if (dialBuf) actions.push({ label: 'کپی شماره', icon: ICON.copy, run: () => copyText(dialBuf) });
  if (native && native.paste) actions.push({ label: 'چسباندن شماره', icon: ICON.paste, run: pasteDial });
  if (actions.length) sheet({ title: dialBuf ? fmtPhone(dialBuf) : '', actions });
}
const SAVE_ICON = $('#dial-save').innerHTML;
function renderDial() {
  $('#dial-num').textContent = dialBuf ? fmtPhone(dialBuf) : '';
  $('#dial-num').classList.toggle('is-long', dialBuf.length > 15);
  const ext = sipName(dialBuf), m = ext ? [] : dialMatches();
  $('#dial-who').innerHTML = ext ? esc(ext) : m.length ? `<button type="button" data-k="${esc(m[0])}"><b>${esc(state.names[m[0]])}</b> <span>${fmtPhone(m[0])}</span></button>${m.length > 1 ? `<button type="button" class="more" data-more>${toFaDigits(m.length)}</button>` : ''}` : '';
  const known = ext || state.names[keyOf(dialBuf)];
  const side = $('#dial-save'), paste = !dialBuf && !!(native && native.paste);   // خانه خالی: دکمه چسباندن
  side.style.visibility = paste || (dialBuf && !known && /^\+?\d{3,}$/.test(dialBuf)) ? '' : 'hidden';
  side.innerHTML = paste ? ICON.paste : SAVE_ICON;
  side.setAttribute('aria-label', paste ? 'چسباندن شماره' : 'افزودن به مخاطبین');
  $('#dial-del').style.visibility = dialBuf ? '' : 'hidden';
  $$('#dial-lines button').forEach((b) => { b.disabled = !!dialBuf && !isDialable(dialBuf); });
}
// با خط پیش‌فرض تماس فقط یک دکمه سبز هست؛ بدون آن برای هر خط یک دکمه؛ اگر خط‌ها بیشتر از سه‌تاست، سومی فهرست بقیه را باز می‌کند
function renderDialLines() {
  const all = callLines(), first = state.settings.callLine || state.settings.defaultLine;
  const lines = all.slice().sort((x, y) => (y === first) - (x === first)), one = lines.includes(state.settings.callLine),
    show = one ? [state.settings.callLine] : lines.length > 3 ? lines.slice(0, 2) : lines;
  dialLine = lines[0] || '';
  $('#dial-lines').innerHTML = show.map((l) => `<button class="dial-call dial-call--${lineCls(l)}" type="button" data-l="${esc(l)}" aria-label="تماس با ${esc(lineName(l))}">${ICON.phone}${lines.length > 1 ? `<small>${esc(lineName(l))}</small>` : ''}</button>`).join('')
    + (!one && lines.length > 3 ? `<button class="dial-call dial-call--more" type="button" data-l="" aria-label="خط دیگر">${ICON.phone}<small>خط دیگر</small></button>` : '');
  $('#dial-noline').hidden = lines.length > 0;
  $('#dial-pad-wrap').hidden = lines.length === 0;
  renderDial();
}
// نگه داشتن دکمه تماس: یک بار با خط دیگر، یا عوض کردن خط پیش‌فرض
function dialLineMenu() {
  const n = dialBuf, lines = callLines();
  if (lines.length < 2) return;
  if (!isDialable(n)) { callLineSheet(); return; }
  sheet({ title: 'تماس با کدام خط؟', actions: [...lines.map((l) => ({ html: `${lineBadge(l)} ${lineName(l)}`, sub: lineDesc(l), run: () => startCall(n, l) })),
    { label: 'خط پیش‌فرض تماس…', icon: ICON.phone, run: callLineSheet }] });
}
function callLineSheet() {
  const lines = callLines(), cur = lines.includes(state.settings.callLine) ? state.settings.callLine : '';
  sheet({ title: 'خط پیش‌فرض تماس', text: 'با انتخاب یک خط، شماره‌گیر فقط یک دکمه تماس دارد.', actions: ['', ...lines].map((l) => ({
    html: `${l ? lineBadge(l) + ' ' : ''}${l ? lineName(l) : 'هر بار بپرس'}${l === cur ? ' ✓' : ''}`, sub: l ? lineDesc(l) : '',
    run: () => { state.settings.callLine = l; save(); renderDialLines(); } })) });
}
function openDial() {
  $('#dial-setdefault').hidden = !(native && native.requestPhoneApp && sims.length && perm.phoneApp === false);
  dialBuf = ''; renderDial(); renderDialLines(); renderDir(); loadDir(); }
const CALL_STATE = { select: 'با کدام سیم؟', dialing: 'در حال تماس…', ringing: 'زنگ می‌خورد…', active: 'در حال مکالمه', held: 'در انتظار', ended: 'پایان یافت' };
let callSig = '', callBars = false;
function callTime() {
  if (!call || !call.since) return '';
  const t = Math.floor((Date.now() - call.since) / 1000), p = (n) => String(n).padStart(2, '0');
  return toFaDigits((t >= 3600 ? Math.floor(t / 3600) + ':' : '') + p(Math.floor(t / 60) % 60) + ':' + p(t % 60));
}
setInterval(() => { const el = $('#call-time'); if (el && call && call.since) el.textContent = callTime(); }, 1000);
function callStatusBar(full) {
  if (full === callBars) return;
  callBars = full;
  if (full && native) native.setBars('#0f172a', false); else applyTheme();
}
const guestName = (to) => to === '0' ? 'شماره پنهان' : sipName(to) || (isExt(to) ? `داخلی ${toFaDigits(to)}` : state.names[keyOf(to)] || fmtPhone(to));
function renderCall() {
  const el = $('#call-bar');
  if (!call || !call.state) { el.hidden = true; el.innerHTML = ''; callSig = ''; callStatusBar(false); return; }
  const s = call.state, routes = s.routes || ['earpiece', 'speaker'];
  // بدون «کنترل تماس»، اندروید شروع مکالمه را نمی‌گوید؛ پس زمان‌سنج گمراه‌کننده نشان نمی‌دهیم
  if (s.state === 'active' && s.control !== false && !call.since) call.since = Date.now();
  el.hidden = false;
  callStatusBar(!call.min);
  const sig = JSON.stringify([call.name, call.min, call.pad, s, call.guests]);
  if (sig === callSig) return;   // فقط وقتی چیزی عوض شد دوباره بساز تا دکمه زیر انگشت ناپدید نشود
  callSig = sig;
  const num = normPhone(s.number || '') || s.number || '', key = keyOf(num), name = sipName(num) || state.names[key] || (call.gw ? '' : call.name) || fmtPhone(num) || 'شماره پنهان';
  const status = s.mailbox ? 'پیام‌گیر در حال ضبط است' : call.since && s.state === 'active' ? `<span id="call-time">${callTime()}</span>` : CALL_STATE[s.state] || '';
  const hang = `<button class="cbtn cbtn--end" data-a="hangup" type="button" aria-label="قطع">${ICON.phone}</button>`;
  // sipXfer: «transfer:» در راه، با کد یعنی سرور نپذیرفت
  const x = s.xfer || (s.sipXfer === 'transfer:' ? {} : null), conf = !!(x && x.conf), room = inRoom(call), guests = room ? call.guests || [] : [];
  const xName = x && x.to ? sipName(x.to) || (conf && !isExt(x.to) ? state.names[keyOf(x.to)] || fmtPhone(x.to) : `داخلی ${toFaDigits(x.to)}`) : '';
  if (call.conf && !conf && s.state) snack(call.guests ? 'گفتگوی گروهی تمام شد' : 'نفر سوم در گفتگو نیست');
  if (!conf && !room) call.guests = null;
  call.conf = conf;
  if (/^transfer:\d/.test(s.sipXfer || '') && call.xferErr !== s.sipXfer) snack('انتقال انجام نشد');
  call.xferErr = s.sipXfer;
  const pad = !!call.pad && !s.incoming && !x && !room;
  el.className = call.min ? 'call call--min' : pad ? 'call call--pad' : 'call';
  if (call.min) {
    el.innerHTML = `<button class="call__open" data-min="0" type="button"><b>${esc(name)}</b><small>${status}</small></button>
      ${s.incoming ? `<button class="cbtn cbtn--ok" data-a="answer" type="button" aria-label="پاسخ">${ICON.phone}</button>` : ''}${hang}`;
    return;
  }
  const spk = s.route === 'speaker', bt = s.route === 'bluetooth', ear = routes.includes('wired') ? 'wired' : 'earpiece', local = CALL_PAGE && !call.sip && !call.gw && s.control !== false, canConf = call.sip ? sipRoom2 && s.state === 'active' : (CALL_PAGE || call.local) && !call.gw && s.canXfer && !x;
  const B = (attr, icon, label, on, off) => `<button class="cact ${on ? 'on' : ''}" ${attr} type="button" ${off ? 'disabled' : ''}><span class="cbtn ${on ? 'on' : ''}">${icon}</span>${label}</button>`;
  const talk = s.state === 'active', held = s.state === 'held';
  const grid = s.incoming || s.accounts || (x && !conf && (!x.to || x.state === 'active')) ? '' : `<div class="call__ctl">
      ${local || canConf ? B('data-add', ICON.plus, 'افزودن تماس', false, (room ? guests.length >= 8 || (x && x.state !== 'active') : !!x) || (!talk && !held)) : ''}
      ${local ? B(`data-a="${held ? 'unhold' : 'hold'}"`, ICON.pause, held ? 'ادامه تماس' : 'نگه داشتن', held, conf || (!held && !(talk && s.canHold))) : ''}
      ${routes.includes('bluetooth') ? B(`data-r="${bt ? ear : 'bluetooth'}"`, ICON.bt, 'بلوتوث', bt) : ''}
      ${s.canXfer && !x && !room && sipDir.some((d) => !d.me) ? B('data-xfer', ICON.transfer, 'انتقال') : ''}
      ${B(`data-r="${spk ? ear : 'speaker'}"`, ICON.speaker, 'بلندگو', spk)}
      ${B(`data-a="${s.muted ? 'unmute' : 'mute'}"`, ICON.mic, 'بی‌صدا', s.muted)}
      ${B(`data-pad aria-pressed="${pad}"`, ICON.keypad, pad ? 'بستن کلیدها' : 'کلیدها', pad, !talk || conf || room)}</div>`;
  el.innerHTML = `<div class="call__top"><button class="call__min" data-min="1" type="button" aria-label="کوچک کردن">${ICON.down}</button>
      ${call.line ? `<span class="call__line">${lineName(call.line)}</span>` : ''}<span></span></div>
    <div class="call__who"><div class="call__state">${s.incoming ? 'تماس ورودی' : status}</div><h1>${s.conference ? 'تماس کنفرانسی' : room && call.sip ? 'تماس گروهی' : esc(name)}</h1>
      <p>${s.conference ? `${toFaDigits(s.conference)} نفر` : name === fmtPhone(num) || (room && call.sip) ? '' : esc(fmtPhone(num))}</p>${pad || s.other || x || room ? '' : avatarHtml(key)}</div>
    ${pad ? `<div class="call__keys" id="call-keys" dir="ltr" aria-live="polite">${toFaDigits((call.keys || '').slice(-16))}</div>
      <div class="dial-pad" dir="ltr">${$('#dial-pad').innerHTML.replace(/data-d=/g, 'data-k=')}</div>` : ''}
    ${call.gw ? `<div class="call__note">صدا و میکروفون این تماس روی «${esc(call.name)}» است</div>` : ''}
    ${s.control === false ? '<div class="call__note">برای کلیدها، بلوتوث و قطع مطمئن، «کنترل تماس» را روی گوشی سیم‌کارت‌دار روشن کنید (صفحهٔ شماره‌گیر)</div>' : ''}
    ${room ? `<div class="call__xfer call__room"><b>${guests.some((g) => g.active) ? `گفتگوی گروهی، ${toFaDigits(guests.filter((g) => g.active).length + (call.sip ? 1 : 2))} نفر` : 'در حال زنگ زدن…'}</b>
      ${guests.map((g) => `<div class="guest ${g.active ? 'is-on' : ''}"><i></i><span><b>${esc(guestName(g.to))}</b><small>${g.active ? 'در گفتگو' : 'در حال زنگ…'}</small></span><button type="button" data-drop="${esc(g.id)}" aria-label="حذف ${esc(guestName(g.to))}">${ICON.phone}</button></div>`).join('')}
      ${call.sip ? '' : `<button type="button" data-a="transfer:back">${guests.length > 1 ? 'قطع همه مهمان‌ها' : guests.length ? 'برگشت به تماس دونفره' : 'لغو'}</button>`}</div>` : conf ? `<div class="call__xfer"><b>${x.state === 'active' ? `گفتگوی سه‌نفره با ${esc(xName)}` : `در حال زنگ زدن به ${esc(xName)}…`}</b>
      <p>${x.state === 'active' ? 'هر سه نفر صدای هم را می‌شنوند.' : 'تا جواب ندهد، خودتان صحبت کنید.'}</p><button type="button" data-a="transfer:back">${x.state === 'active' ? `قطع ${esc(xName)}` : 'لغو'}</button></div>` : x ? `<div class="call__xfer"><b>${!x.to ? 'در حال انتقال…' : x.state === 'active' ? `تماس با ${esc(xName)} است` : `در حال زنگ زدن به ${esc(xName)}…`}</b>
      ${x.to ? `<p>${x.state === 'active' ? 'میکروفون این گوشی بسته است.' : 'تا جواب ندهد، خودتان صحبت کنید.'}</p><button type="button" data-a="transfer:back">${x.state === 'active' ? 'برگرداندن به این گوشی' : 'لغو انتقال'}</button>` : ''}</div>` : ''}
    ${s.accounts ? `<div class="call__xfer">${s.accounts.map((a, i) => `<button type="button" data-a="account:${i}">${esc(a || 'سیم ' + toFaDigits(i + 1))}</button>`).join(' ')}</div>` : ''}
    ${s.other ? `<div class="call__xfer"><b>${esc(state.names[keyOf(s.other.number)] || fmtPhone(keyOf(s.other.number)) || 'شماره پنهان')}</b>
      <p>${s.other.ringing ? 'هم‌زمان زنگ می‌زند. با پاسخ دادن، تماس فعلی منتظر می‌ماند.' : 'منتظر است'}</p>
      ${s.other.ringing ? '<button type="button" data-a="answerRinging">پاسخ</button> <button type="button" class="no" data-a="rejectRinging">رد</button>' : `<button type="button" data-a="swap">جابه‌جایی</button>${s.other.merge ? ' <button type="button" data-a="merge">ادغام</button>' : ''}`}</div>` : ''}
    <div class="call__foot">${grid}${s.incoming ? `<div class="call__ring" dir="ltr"><button class="cbtn cbtn--ok" data-a="answer" data-drag type="button" aria-label="پاسخ">${ICON.phone}</button>
        <span>برای پاسخ یا رد، دکمه را بکشید یا لمس کنید</span><button class="cbtn cbtn--end" data-a="hangup" data-drag type="button" aria-label="رد">${ICON.phone}</button></div>
        ${CALL_PAGE && num && !call.sip ? '<button class="call__msg" type="button" data-quick>ارسال پیام و رد تماس</button>' : ''}` : `<div class="call__end">${hang}</div>`}</div>`;
}
// کشیدن دکمه پاسخ/رد؛ لمس ساده هم کار می‌کند تا هیچ‌وقت پاسخ دادن گیر نکند
let drag = null;
$('#call-bar').addEventListener('pointerdown', (e) => { const b = e.target.closest('[data-drag]'); drag = b ? { b, x: e.clientX, y: e.clientY, d: 0 } : null; if (b) try { b.setPointerCapture(e.pointerId); } catch (x) {} });
$('#call-bar').addEventListener('pointermove', (e) => {
  if (!drag) return;
  const dx = e.clientX - drag.x, dy = e.clientY - drag.y;
  drag.d = Math.max(drag.d, Math.hypot(dx, dy));
  drag.now = Math.hypot(dx, dy);
  drag.b.style.transform = `translate(${dx}px, ${dy}px) scale(1.15)`;
});
const dragEnd = (e) => {
  if (!drag) return;
  const g = drag; drag = null; g.b.style.transform = '';
  if (g.d > 12) { dragEnd.at = Date.now(); if (e.type === 'pointerup' && g.now > 70) sendCallCtl(g.b.dataset.a); }
};
$('#call-bar').addEventListener('pointerup', dragEnd);
$('#call-bar').addEventListener('pointercancel', dragEnd);
$('#call-bar').addEventListener('click', (e) => {
  if (Date.now() - (dragEnd.at || 0) < 400) return;      // کلیک بعد از کشیدن
  const r = e.target.closest('[data-r]'), a = e.target.closest('[data-a]');
  const m = e.target.closest('[data-min]');
  const k = e.target.closest('[data-k]');
  if (k) sendKey(k.dataset.k);
  else if (e.target.closest('[data-xfer]')) askTransfer();
  else if (e.target.closest('[data-quick]')) askQuick();
  else if (e.target.closest('[data-add]')) askAdd();
  else if (e.target.closest('[data-drop]')) roomOp(call, 'drop', e.target.closest('[data-drop]').dataset.drop);
  else if (e.target.closest('[data-pad]')) { if (call) { call.pad = !call.pad; renderCall(); } }
  else if (r) sendCallCtl(r.dataset.r); else if (a) sendCallCtl(a.dataset.a);
  else if (m && CALL_PAGE) native.hideCall();
  else if (m && call) { call.min = m.dataset.min === '1'; renderCall(); }
});
$('#th-call').addEventListener('click', () => askCallLine(current));

// ---------------------------------------------------------------- theme
function applyTheme() {
  const dark = native ? native.isDark() : matchMedia('(prefers-color-scheme: dark)').matches;
  document.documentElement.classList.toggle('dark', dark);
  if (native) native.setBars(getComputedStyle(document.documentElement).getPropertyValue('--bg').trim(), !dark);
}
window.__nsms.theme = applyTheme;
applyTheme();
if (!native) matchMedia('(prefers-color-scheme: dark)').addEventListener('change', applyTheme);

// ---------------------------------------------------------------- navigation
const stack = [{ name: 'list' }];
let current = null;

const TABS = ['list', 'calls', 'dial', 'people', 'settings'];
function show(route, dir) {
  $('#nav').hidden = !TABS.includes(route.name);
  $$('#nav [data-tab]').forEach((b) => b.classList.toggle('is-on', b.dataset.tab === route.name));
  const target = $('#scr-' + route.name);
  const prev = $$('.screen').find((s) => !s.hidden && s !== target);
  target.hidden = false;
  target.classList.remove('enter', 'leave');
  if (prev) {
    const hide = () => { if (prev.id !== 'scr-' + topScreen()) prev.hidden = true; prev.classList.remove('leave'); };
    if (dir === 'tab') { target.style.zIndex = ''; hide(); }
    else if (dir === 'back') {
      prev.classList.add('leave');
      setTimeout(hide, 230);
    } else {
      void target.offsetWidth;
      target.classList.add('enter');
      target.style.zIndex = stack.length;
      setTimeout(hide, 290);
    }
  }
  if (route.name === 'list') { current = null; renderList(); }
  if (route.name === 'thread') openThread(route.phone);
  if (route.name === 'new') openNew();
  if (route.name === 'dial') openDial();
  if (['settings', 'api', 'devices'].includes(route.name)) openSettings();
  if (route.name === 'sip') openSipSettings();
  if (route.name === 'calls') openCalls();
  if (route.name === 'people') openPeople();
  if (route.name === 'person') openPerson(route.key);
  if (route.name === 'callset') openCallSettings();
  if (route.name === 'voicemail') openVoicemail();
  if (route.name === 'settings') openUpdate();
}
function go(name, extra) {
  closeOverlays();
  if (TABS.includes(name)) {
    if (topScreen() === name) return;
    stack.length = 1;
    if (name !== 'list') stack.push({ name });
    show(stack[stack.length - 1], 'tab');
    return;
  }
  const route = { name, ...extra };
  stack.push(route);
  show(route, 'fwd');
}
function goBack() {
  if (!$('#scanner').hidden) { stopScanner(); return true; }
  if (closeOverlays()) return true;
  if (call && call.state && !call.min) { call.min = true; renderCall(); return true; }
  if (stack.length <= 1) return false;
  if (document.activeElement) document.activeElement.blur();
  const leaving = stack.pop();
  if (leaving.name === 'voicemail') closeVoicemail();
  if (leaving.name === 'thread') saveDraft();
  show(stack[stack.length - 1], TABS.includes(leaving.name) ? 'tab' : 'back');
  return true;
}
function replace(name, extra) { stack.pop(); go(name, extra); }
const topScreen = () => stack[stack.length - 1].name;
function rerender() {
  if (topScreen() === 'thread' && current) { renderMessages(); renderLineChip(); }
  if (topScreen() === 'list') renderList();
  else setBadge(allKeys().filter((k) => unreadIn(k, messagesOf(k))).length);
  if (['settings', 'devices'].includes(topScreen())) renderLinesSettings();
}
document.addEventListener('click', (e) => {
  const g = e.target.closest('[data-go]');
  if (g) return go(g.dataset.go);
  if (e.target.closest('[data-back]')) goBack();
});

// ---------------------------------------------------------------- overlays
function closeOverlays() {
  const open = !$('#sheet').hidden || !$('#dialog').hidden;
  $('#sheet').hidden = $('#dialog').hidden = $('#scrim').hidden = true;
  return open;
}
$('#scrim').addEventListener('click', closeOverlays);

function sheet({ title, text, actions }) {
  const el = $('#sheet');
  el.innerHTML = `<div class="sheet__handle"></div>
    ${title || text ? `<div class="sheet__head">${title ? `<b>${esc(title)}</b>` : ''}${text ? `<p>${esc(text)}</p>` : ''}</div>` : ''}
    ${actions.map((a, i) => `<button class="row ${a.danger ? 'row--danger' : ''} ${a.disabled ? 'is-disabled' : ''}" data-i="${i}">${a.icon || ''}<div class="row__main"><div class="row__title">${a.html || esc(a.label)}</div>${a.sub ? `<div class="row__sub">${a.sub}</div>` : ''}</div>${a.trail || ''}</button>`).join('')}`;
  $$('[data-i]', el).forEach((b) => b.addEventListener('click', () => { closeOverlays(); actions[b.dataset.i].run(); }));
  $('#scrim').hidden = false;
  el.hidden = false;
}

function confirmDialog({ title, text, ok, danger }) {
  return new Promise((resolve) => {
    const el = $('#dialog');
    el.innerHTML = `<h3>${esc(title)}</h3><p>${esc(text)}</p>
      <div class="dialog__actions"><button class="btn btn--text" data-r="0">انصراف</button>
      <button class="btn ${danger ? 'btn--danger' : 'btn--filled'}" data-r="1">${esc(ok)}</button></div>`;
    $$('[data-r]', el).forEach((b) => b.addEventListener('click', () => { closeOverlays(); resolve(b.dataset.r === '1'); }));
    $('#scrim').hidden = false;
    el.hidden = false;
    $('#scrim').addEventListener('click', () => resolve(false), { once: true });
  });
}

let snackTimer = 0;
function snack(text) {
  const el = $('#snackbar');
  el.textContent = text;
  el.hidden = false;
  el.style.animation = 'none'; void el.offsetWidth; el.style.animation = '';
  clearTimeout(snackTimer);
  snackTimer = setTimeout(() => { el.hidden = true; }, 2600);
}

function copyText(text) {
  if (native) native.copy(text);
  else if (navigator.clipboard) navigator.clipboard.writeText(text);
  snack('کپی شد');
}

function onLongPress(root, selector, handler) {
  let timer = 0, target = null, sx = 0, sy = 0, fired = false;
  root.addEventListener('touchstart', (e) => {
    target = e.target.closest(selector);
    if (!target) return;
    fired = false;
    sx = e.touches[0].clientX; sy = e.touches[0].clientY;
    target.classList.add('pressed');
    timer = setTimeout(() => {
      fired = true;
      target.classList.remove('pressed');
      if (native) native.vibrate();
      handler(target);
    }, 450);
  }, { passive: true });
  const cancel = () => { clearTimeout(timer); if (target) target.classList.remove('pressed'); };
  root.addEventListener('touchmove', (e) => {
    if (Math.hypot(e.touches[0].clientX - sx, e.touches[0].clientY - sy) > 10) cancel();
  }, { passive: true });
  root.addEventListener('touchend', (e) => { cancel(); if (fired) e.preventDefault(); });
  root.addEventListener('touchcancel', cancel);
  root.addEventListener('contextmenu', (e) => {
    e.preventDefault();
    const t = e.target.closest(selector);
    if (t && !('ontouchstart' in window)) handler(t);
  });
}

// ---------------------------------------------------------------- list screen
let filter = 'all';

function highlight(text, q) {
  if (!q) return esc(text);
  const i = text.toLowerCase().indexOf(q.toLowerCase());
  if (i < 0) return esc(text);
  return esc(text.slice(0, i)) + '<mark>' + esc(text.slice(i, i + q.length)) + '</mark>' + esc(text.slice(i + q.length));
}

function renderFilter(unread) {
  const lines = allLines().filter((l) => l !== 'api' || apiConfigured() || Object.values(state.threads).some((t) => t.messages.length) ||
    Object.keys(state.apiIn).length > 0);
  const el = $('#line-filter');
  el.hidden = lines.length < 2 && !unread && filter !== 'unread';
  if (filter !== 'all' && filter !== 'unread' && !lines.includes(filter)) filter = 'all';
  el.innerHTML = [`<button class="chip ${filter === 'all' ? 'is-on' : ''}" data-f="all">همه</button>`]
    .concat(unread || filter === 'unread' ? `<button class="chip ${filter === 'unread' ? 'is-on' : ''}" data-f="unread">خوانده‌نشده · ${toFaDigits(unread)}</button>` : [])
    .concat((lines.length < 2 ? [] : lines).map((l) => `<button class="chip ${filter === l ? 'is-on' : ''}" data-f="${l}">${lineBadge(l)} ${lineName(l)}</button>`)).join('');
}
$('#line-filter').addEventListener('click', (e) => {
  const b = e.target.closest('[data-f]');
  if (b) { filter = b.dataset.f; renderList(); }
});

function renderList() {
  $('#perm-banner').hidden = !native || gwLines().length > 0 || (perm.sms && perm.send && perm.phone);
  const q = $('#search').value.trim();
  const qn = toEnDigits(q).replace(/\s/g, '');
  let items = allKeys().map((k) => ({ key: k, msgs: messagesOf(k), updated: threadUpdated(k) }));
  for (const t of items) t.unread = unreadIn(t.key, t.msgs);
  const unread = items.filter((t) => t.unread).length;
  setBadge(unread);
  renderFilter(unread);
  renderListStatus();
  if (filter === 'unread') items = items.filter((t) => t.unread);
  else if (filter !== 'all') items = items.filter((t) => t.msgs.some((m) => m.line === filter));
  if (q) {
    items = items.filter((t) => (state.names[t.key] || '').includes(q) || t.key.toLowerCase().includes(q.toLowerCase()) ||
      (qn && t.key.includes(qn)) || t.msgs.some((m) => m.text.includes(q)));
  }
  items.sort((a, b) => b.updated - a.updated);
  $('#threads').innerHTML = items.slice(0, 400).map(({ key, msgs, updated, unread: n }) => {
    const t = state.threads[key];
    const shown = filter === 'all' || filter === 'unread' ? msgs : msgs.filter((m) => m.line === filter);
    const last = shown[shown.length - 1];
    const used = [...new Set(msgs.map((m) => m.line))].sort();
    let snippet = '', cls = '';
    if (t && t.draft && key !== current) {
      snippet = `<b>پیش‌نویس:</b> <span>${esc(t.draft)}</span>`; cls = 'is-draft';
    } else if (last) {
      const hit = q && !last.text.includes(q) ? shown.slice().reverse().find((m) => m.text.includes(q)) : null;
      const m = hit || last;
      if (m.status === 'failed') { cls = 'is-failed'; snippet = `${ICON.error}<span>ارسال نشد: ${highlight(m.text, q)}</span>`; }
      else snippet = `<span>${m.dir === 'out' ? 'شما: ' : ''}${highlight(m.text, q)}</span>`;
    }
    return `<li class="thread ${n ? 'is-unread' : ''}" data-phone="${esc(key)}">
      ${avatarHtml(key)}
      <div class="thread__main">
        <div class="thread__top"><div class="thread__name"><span>${highlight(displayName(key), q)}</span></div>
        <div class="thread__time">${updated ? listTime(updated) : ''}</div></div>
        <div class="thread__row"><div class="thread__snippet ${cls}">${snippet}</div>${n ? `<span class="count">${toFaDigits(n)}</span>` : ''}</div>
        <div class="thread__lines">${used.map((l) => `<span class="ltag ltag--${lineCls(l)}">${lineName(l)}</span>`).join('')}</div>
      </div></li>`;
  }).join('');
  $('#threads-empty').hidden = items.length > 0 || !!q || filter !== 'all';
}
function renderListStatus() {
  const on = state.settings.link.use ? state.gwDevices.filter((d) => d.online).length : 0;
  const parts = [on && `${toFaDigits(on)} دستگاه متصل`, sip.reg === 'registered' && 'خط SIP وصل است'].filter(Boolean);
  $('#list-status').hidden = !parts.length;
  $('#list-status').innerHTML = parts.length ? `<i class="dot"></i>${parts.join(' · ')}` : '';
}

$('#threads').addEventListener('click', (e) => {
  const li = e.target.closest('.thread');
  if (li) go('thread', { phone: li.dataset.phone });
});
onLongPress($('#threads'), '.thread', (li) => threadMenu(li.dataset.phone));
$('#search').addEventListener('input', renderList);
$('#perm-banner').addEventListener('click', requestPerms);

let lastY = 0;
$('#list-scroll').addEventListener('scroll', (e) => {
  const y = e.target.scrollTop;
  $('#fab').classList.toggle('is-compact', y > 24 && y >= lastY);
  lastY = y;
}, { passive: true });

function threadMenu(key) {
  const actions = [{ label: 'کپی شماره', icon: ICON.copy, run: () => copyText(key) }];
  actions.push({ label: 'حذف گفتگو', icon: ICON.trash, danger: true, run: () => deleteThread(key) });
  sheet({ title: displayName(key), actions });
}

/** ارسالی‌های خودمان که روی سرور هم هستند، بعد از حذف دوباره از سرور برنگردند */
function hideApiOut(t) { for (const m of (t && t.messages) || []) if (m.jid) state.apiHidden[m.jid] = 1; }
async function deleteThread(key) {
  const hasSys = (simMsgs[key] || []).length > 0;
  const ok = await confirmDialog({
    title: 'حذف گفتگو؟',
    text: hasSys
      ? 'پیام‌های خط API و پیش‌نویس پاک می‌شود. پیامک‌های سیم‌کارت فقط از اپ پیامک اصلی گوشی قابل حذف هستند.'
      : `همه پیام‌های ${displayName(key)} از این گوشی پاک می‌شود.`,
    ok: 'حذف', danger: true,
  });
  if (!ok) return;
  hideApiOut(state.threads[key]);
  delete state.threads[key];
  delete state.lineOf[key];
  state.simOut = state.simOut.filter((m) => m.key !== key);
  setGwMsgs(state.gwMsgs.filter((m) => m.key !== key));
  for (const m of apiInOf(key)) { state.apiHidden[m.ulid] = 1; delete state.apiIn[m.ulid]; }
  save();
  if (current === key && !hasSys) goBack();
  rerender();
  snack('حذف شد');
}

// ---------------------------------------------------------------- thread screen
function openThread(key) {
  current = key;
  $('#th-avatar').outerHTML = avatarHtml(key, 'avatar--sm').replace('class="avatar', 'id="th-avatar" class="avatar');
  $('#th-name').textContent = displayName(key);
  $('#th-sub').textContent = state.names[key] ? fmtPhone(key) : '';
  const t = state.threads[key];
  const box = $('#composer');
  box.value = (t && t.draft) || '';
  const reply = canReply(key);
  $('#composer-bar').hidden = !reply;
  $('#no-reply').hidden = reply;
  autoGrow();
  updateComposer();
  renderLineChip();
  $('#th-call').hidden = !canCall(key);
  renderMessages();
  if (reply && !messagesOf(key).length) setTimeout(() => box.focus(), 320);
}

function renderLineChip() {
  const line = lineForThread(current);
  $('#line-chip').innerHTML = line ? `${lineBadge(line)}${ICON.down}` : `<span class="lb">!</span>`;
  $('#line-chip').dataset.line = line || '';
  $('#th-line').innerHTML = line ? `<span class="ltag ltag--${lineCls(line)}">${lineName(line)}</span>` : '';
}

$('#line-chip').addEventListener('click', () => {
  const key = current;
  const cur = lineForThread(key);
  const ok = linesFor(key);
  const actions = allLines().map((l) => ({
    html: `${lineName(l)}`,
    sub: lineDesc(l),
    icon: lineBadge(l).replace('class="lb', 'style="height:30px;min-width:30px;font-size:13px;border-radius:9px" class="lb'),
    trail: `<span class="radio ${l === cur ? 'on' : ''}"></span>`,
    disabled: !ok.includes(l),
    run: () => {
      if (!ok.includes(l)) {
        snack(l === 'api' ? 'خط API فقط به شماره موبایل ارسال می‌کند' : 'سیم‌کارت در دسترس نیست');
        return;
      }
      state.lineOf[key] = l;
      save();
      renderLineChip();
      if (l === 'api' && !apiConfigured()) { snack('خط API روی سرور تنظیم نشده است'); go('api'); }
    },
  }));
  if (native && !perm.send) {
    actions.unshift({ label: 'اتصال سیم‌کارت‌ها', sub: 'اجازه دسترسی به پیامک و تلفن', icon: ICON.retry, run: requestPerms });
  }
  sheet({ title: 'ارسال از', actions });
});

function renderMessages(popId) {
  const key = current;
  markRead(key);
  const msgs = messagesOf(key);
  const el = $('#messages');
  const atBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 80;
  if (!msgs.length) {
    el.innerHTML = `<div class="thread-empty">${avatarHtml(key)}<b>${esc(displayName(key))}</b>
      ${state.names[key] ? fmtPhone(key) : ''}<br>اولین پیامک را بنویسید</div>`;
    return;
  }
  const multiLine = new Set(msgs.map((m) => m.line)).size > 1 || sims.length > 1;
  let html = '', prevDay = null;
  const near = (a, b) => a && b && a.dir === b.dir && a.line === b.line &&
    startOfDay(a.ts) === startOfDay(b.ts) && Math.abs(a.ts - b.ts) < 5 * 60e3;
  msgs.forEach((m, i) => {
    const day = startOfDay(m.ts);
    if (day !== prevDay) { html += `<div class="day-chip">${relDay(m.ts)}</div>`; prevDay = day; }
    const first = !near(msgs[i - 1], m) || day !== startOfDay(msgs[i - 1].ts);
    const last = !near(m, msgs[i + 1]);
    const badge = multiLine ? lineBadge(m.line) : '';
    let meta;
    if (m.status === 'sending') meta = `<span class="spinner"></span> در حال ارسال ${badge}`;
    else if (m.status === 'failed') meta = `${ICON.error} ارسال نشد، برای تلاش دوباره لمس کنید ${badge}`;
    else if (m.dir === 'in') meta = `${badge} ${fmtTime.format(m.ts)}`;
    else meta = `${fmtTime.format(m.ts)} <span class="ok">${ICON.check}</span> ${badge}`;
    html += `<div class="msg ${m.dir} line-${lineCls(m.line)} ${first ? 'first new-group' : ''} ${last ? 'last' : ''} is-${m.status} ${m.id === popId ? 'pop' : ''}" data-id="${m.id}">
      <div class="bubble">${esc(m.text)}</div><div class="msg__meta">${meta}</div></div>`;
  });
  el.innerHTML = html;
  if (atBottom || popId || !el._seen || el._seen !== key) el.scrollTop = el.scrollHeight;
  el._seen = key;
}

function findMsg(id) { return messagesOf(current).find((m) => m.id === id); }

$('#messages').addEventListener('click', (e) => {
  const el = e.target.closest('.msg.is-failed');
  if (el) msgMenu(findMsg(el.dataset.id), true);
});
onLongPress($('#messages'), '.msg', (el) => msgMenu(findMsg(el.dataset.id), false));

function msgMenu(m, failedTap) {
  if (!m) return;
  const actions = [];
  if (m.status === 'failed') actions.push({ label: 'ارسال دوباره', icon: ICON.retry, run: () => resend(m) });
  actions.push({ label: 'کپی متن', icon: ICON.copy, run: () => copyText(m.text) });
  if (!m.sys) actions.push({ label: 'حذف پیام', icon: ICON.trash, danger: true, run: () => deleteMsg(m) });
  const c = smsCount(m.text);
  const info = `${m.dir === 'in' ? 'دریافت' : 'ارسال'} با ${lineName(m.line)}، ${fmtFullDate.format(m.ts)} ساعت ${fmtTime.format(m.ts)}، ${toFaDigits(c.parts)} پیامک`;
  sheet({
    title: failedTap ? 'پیام ارسال نشد' : '',
    text: failedTap ? `${m.error || 'ارسال نشد'}${m.code ? ` (کد ${toFaDigits(m.code)})` : ''}\n${info}` : info,
    actions,
  });
}

function deleteMsg(m) {
  if (m.ulid) {
    state.apiHidden[m.ulid] = 1;
    delete state.apiIn[m.ulid];
  } else if (m.gw) {
    setGwMsgs(state.gwMsgs.filter((x) => x.id !== m.id));
  } else if (m.line === 'api') {
    const t = state.threads[current];
    if (m.jid) state.apiHidden[m.jid] = 1;
    if (t) t.messages = t.messages.filter((x) => x !== m);
  } else state.simOut = state.simOut.filter((x) => x !== m);
  save();
  renderMessages();
}

$('#th-menu').addEventListener('click', () => threadMenu(current));

// ---------- composer
const box = $('#composer');
function autoGrow() {
  box.style.height = 'auto';
  box.style.height = Math.min(box.scrollHeight, 150) + 'px';
}
function updateComposer() {
  const text = box.value;
  $('#send').disabled = !text.trim();
  const c = smsCount(text);
  $('#counter').textContent = c.len > 30 || c.parts > 1 ? `${toFaDigits(c.len)} نویسه، ${toFaDigits(c.parts)} پیامک` : '';
}
function saveDraft() {
  if (!current) return;
  const t = getThread(current);
  const was = t.draft || '';
  t.draft = box.value;
  if (t.draft && t.draft !== was) t.updated = Date.now();
  if (!t.messages.length && !t.draft) delete state.threads[current];
  save();
}
box.addEventListener('input', () => { autoGrow(); updateComposer(); clearTimeout(box._t); box._t = setTimeout(saveDraft, 600); });
box.addEventListener('focus', () => setTimeout(() => { const m = $('#messages'); m.scrollTop = m.scrollHeight; }, 300));
window.addEventListener('resize', () => { if (current) { const m = $('#messages'); m.scrollTop = m.scrollHeight; } });

$('#send').addEventListener('click', () => {
  const text = box.value.trim();
  if (!text) return;
  const key = current;
  const line = lineForThread(key);
  if (!line) {
    if (native && !perm.send) { requestPerms(); return; }
    snack(isMobile(key) ? 'هیچ خطی برای ارسال در دسترس نیست' : 'برای این شماره سیم‌کارت لازم است');
    return;
  }
  if (line === 'api' && !apiConfigured()) { snack('خط API روی سرور تنظیم نشده است'); go('api'); return; }
  const m = { id: Date.now().toString(36) + Math.random().toString(36).slice(2, 6), text, ts: Date.now(), status: 'sending', dir: 'out', line, key };
  const t = getThread(key);
  if (line === 'api') t.messages.push(m); else state.simOut.push(m);
  t.draft = '';
  t.updated = m.ts;
  if (!t.messages.length) delete state.threads[key];
  state.lineOf[key] = line;
  box.value = '';
  autoGrow();
  updateComposer();
  box.focus();
  save();
  renderMessages(m.id);
  deliver(key, m);
});

async function deliver(key, m) {
  const r = m.line === 'api' ? await apiSend(key, m) : isGw(m.line) ? await gwSend(m) : await simSend(m.line, key, m.text);
  if (m.line === 'api' && m.status === 'sent') r.ok = true;   // نتیجه زودتر از راه همگام‌سازی رسیده
  m.status = r.ok ? 'sent' : 'failed';
  m.error = r.ok ? '' : r.message;
  m.code = r.ok ? 0 : r.code;
  if (r.ok && isGw(m.line)) dropMirrored();
  save();
  rerender();
  if (!r.ok && current !== key) snack(`پیام به ${displayName(key)} ارسال نشد`);
  if (r.ok && m.line !== 'api') setTimeout(isGw(m.line) ? fetchLink : loadSms, 1500);
}

function resend(m) {
  if (m.sys || m.gw) {
    // پیام ناموفق ثبت‌شده در گوشی: یک نسخه جدید با همان خط ارسال می‌شود
    const copy = { id: Date.now().toString(36), text: m.text, ts: Date.now(), status: 'sending', dir: 'out', line: m.line, key: current };
    if (!allLines().includes(copy.line)) copy.line = lineForThread(current);
    if (!copy.line) return snack('خطی برای ارسال در دسترس نیست');
    if (copy.line === 'api') getThread(current).messages.push(copy); else state.simOut.push(copy);
    save();
    renderMessages(copy.id);
    return deliver(current, copy);
  }
  m.status = 'sending';
  delete m.jid; // تلاش تازه
  m.ts = Date.now();
  save();
  renderMessages();
  deliver(current, m);
}

// ---------------------------------------------------------------- new conversation
let contacts = null;

function openNew() {
  const to = $('#to');
  to.value = '';
  updateNew();
  setTimeout(() => to.focus(), 320);
  loadContacts(false);
}

async function loadContacts(ask, silent) {
  if (!native) { contacts = contacts || []; if (!silent) renderContacts(); return; }
  const r = await callNative('contacts', ask);
  if (r.denied) {
    contacts = null;
    if (!silent) { $('#contacts-perm').hidden = false; renderContacts(); }
    return;
  }
  perm.contacts = true;
  $('#contacts-perm').hidden = true;
  const seen = new Set();
  contacts = [];
  for (const c of r.list || []) {
    const k = keyOf(c.phone);
    seePlus(c.phone);
    if (!k || !/^\d+$/.test(k) || seen.has(k)) continue;
    seen.add(k);
    const name = (c.name || '').trim();
    contacts.push({ name: name || fmtPhone(k), phone: k });
    if (name) state.names[k] = name;
  }
  contacts.sort((a, b) => a.name.localeCompare(b.name, 'fa'));
  save();
  if (silent) rerender(); else renderContacts();
}
$('#contacts-allow').addEventListener('click', () => loadContacts(true));

function renderContacts() {
  const q = $('#to').value.trim();
  const qn = toEnDigits(q).replace(/[\s\-]/g, '');
  const qn2 = qn.replace(/^(\+98|0098|98)/, '0');
  const recent = allKeys().filter((k) => /^\d+$/.test(k)).sort((a, b) => threadUpdated(b) - threadUpdated(a)).slice(0, 8)
    .map((k) => ({ name: state.names[k] || fmtPhone(k), phone: k, recent: true }));
  const seen = new Set(recent.map((r) => r.phone));
  let list = recent.concat((contacts || []).filter((c) => !seen.has(c.phone)));
  if (q) list = list.filter((c) => c.name.includes(q) || (/^\+?\d+$/.test(qn) && (c.phone.includes(qn) || c.phone.includes(qn2))));
  $('#contacts-label').textContent = q ? 'نتایج' : (recent.length ? 'اخیر و مخاطبین' : 'مخاطبین');
  $('#contacts-label').hidden = !list.length;
  $('#contacts').innerHTML = list.slice(0, 300).map((c) => `
    <li><button class="row" data-phone="${esc(c.phone)}">${avatarHtml(c.phone)}
      <div class="row__main"><div class="row__title">${highlight(c.name, q)}</div>
      <div class="row__sub">${fmtPhone(c.phone)}${c.recent ? '، گفتگوی اخیر' : ''}</div></div></button></li>`).join('');
}
$('#contacts').addEventListener('click', (e) => {
  const b = e.target.closest('[data-phone]');
  if (b) replace('thread', { phone: b.dataset.phone });
});

function newTarget() {
  const raw = $('#to').value.trim();
  const p = normPhone(raw);
  if (p) return p;
  const d = toEnDigits(raw).replace(/[\s\-()+]/g, '');
  return /^\d{3,15}$/.test(d) && (perm.send || gwLines().length) ? d : null;
}
function updateNew() {
  const raw = $('#to').value.trim();
  const p = newTarget();
  const digits = toEnDigits(raw).replace(/[\s\-+()]/g, '');
  $('#to-direct').hidden = !p;
  if (p) $('#to-direct-num').textContent = fmtPhone(p);
  const err = $('#to-error');
  err.hidden = !!p || !(digits.length >= 10 && /^\d+$/.test(digits));
  err.textContent = 'شماره موبایل معتبر نیست (مثال: ۰۹۱۲۱۲۳۴۵۶۷)';
  renderContacts();
}
$('#to').addEventListener('input', updateNew);
$('#to').addEventListener('keydown', (e) => {
  if (e.key === 'Enter') { const p = newTarget(); seePlus($('#to').value); if (p) replace('thread', { phone: p }); }
});
$('#to-direct').addEventListener('click', () => {
  const p = newTarget();
  seePlus($('#to').value);
  if (p) replace('thread', { phone: p });
});

// ---------------------------------------------------------------- settings
const SET_FIELDS = { '#set-svc-url': 'svcUrl', '#set-svc-key': 'svcKey' };
function openSettings() {
  for (const [sel, k] of Object.entries(SET_FIELDS)) $(sel).value = state.settings[k] || '';
  $('#set-svc-key').type = 'password';
  $('#set-bg').checked = !!state.settings.bg;
  renderApi();
  renderLinesSettings();
  openLinkSettings();
  loadSip();
}
function renderDevices() {
  const ds = state.settings.link.use ? state.gwDevices : [];
  $('#devices-title').hidden = !ds.length;
  $('#devices-title').textContent = `گوشی‌هایی که از سیمشان استفاده می‌کنید · ${toFaDigits(ds.length)}`;
  $('#devices-list').innerHTML = ds.map((d) => `<div class="card dev"><span class="tile ${d.online ? '' : 'tile--grey'}">${ICON.device}</span>
    <div class="row__main"><b>${esc(d.name || 'گوشی دیگر')}</b>
      <span class="dev__state ${!d.online ? 'off' : d.via === 'direct' ? 'on' : 'relay'}"><i class="dot"></i>${!d.online ? 'آفلاین' : d.via === 'direct' ? 'مستقیم روی وای‌فای' : 'از راه سرور'}</span>
      <div class="thread__lines">${(d.sims || []).map((s) => `<span class="ltag ltag--gw">سیم ${toFaDigits(s.slot + 1)}${s.carrier ? ' · ' + esc(s.carrier) : ''}</span>`).join('')}</div></div></div>`).join('');
}
function renderLinesSettings() {
  const rows = sims.map((s) => {
    const l = 'sim:' + s.subId;
    return `<div class="line-row">${lineBadge(l)}<div class="line-row__main"><div class="line-row__title">${lineName(l)}</div>
      <div class="line-row__sub">${esc(s.carrier || 'سیم‌کارت')}</div></div><span class="line-row__state on">فعال</span></div>`;
  });
  for (const l of gwLines()) {
    const g = gwOf(l);
    rows.push(`<div class="line-row">${lineBadge(l)}<div class="line-row__main"><div class="line-row__title">${lineName(l)}</div>
      <div class="line-row__sub">${esc(lineDesc(l))}</div></div><span class="line-row__state ${g.device.online ? 'on' : 'off'}">${g.device.online ? 'فعال' : 'آفلاین'}</span></div>`);
  }
  if (native && !perm.send) {
    rows.push(`<div class="line-row"><span class="lb lb--sim1">۱</span><div class="line-row__main"><div class="line-row__title">سیم‌کارت‌ها</div>
      <div class="line-row__sub">دسترسی داده نشده</div></div><span class="line-row__state off">غیرفعال</span></div>`);
  }
  if (state.api.ok) rows.push(`<div class="line-row">${lineBadge('api')}<div class="line-row__main"><div class="line-row__title">خط API نواتل</div>
    <div class="line-row__sub">${apiConfigured() ? fmtPhone(state.api.src) : 'باید در پنل مدیریت سرور تنظیم شود'}</div></div>
    <span class="line-row__state ${apiConfigured() ? 'on' : 'off'}">${apiConfigured() ? 'فعال' : 'تنظیم نشده'}</span></div>`);
  $('#lines-list').innerHTML = rows.join('');
  renderDevices();
  $('#perm-box').hidden = !native || (perm.sms && perm.send && perm.phone);
  $('#default-line').innerHTML = allLines().map((l) =>
    `<button class="chip ${state.settings.defaultLine === l ? 'is-on' : ''}" data-dl="${l}" type="button">${lineBadge(l)} ${lineName(l)}</button>`).join('');
}
$('#default-line').addEventListener('click', (e) => {
  const b = e.target.closest('[data-dl]');
  if (!b) return;
  state.settings.defaultLine = b.dataset.dl;
  save();
  renderLinesSettings();
});
$('#perm-btn').addEventListener('click', requestPerms);
for (const [sel, k] of Object.entries(SET_FIELDS)) {
  $(sel).addEventListener('input', (e) => {
    let v = e.target.value;
    v = v.trim();
    clearTimeout(syncInboxConfig._t);
    syncInboxConfig._t = setTimeout(() => { syncInboxConfig(); syncLinkConfig(); renderLink(); fetchInbox(false); }, 800);
    state.settings[k] = v;
    save();
    clearTimeout(renderLinesSettings._t);
    renderLinesSettings._t = setTimeout(renderLinesSettings, 400);
  });
}
$('#set-bg').addEventListener('change', async (e) => {
  state.settings.bg = e.target.checked;
  save();
  if (e.target.checked) await askNotifPerm();
  syncInboxConfig();
});
$('#toggle-svc-key').addEventListener('click', () => {
  const i = $('#set-svc-key');
  i.type = i.type === 'password' ? 'text' : 'password';
});
$('#notif-fix').addEventListener('click', async () => { if (!await askNotifPerm()) native.openAppSettings(); renderApi(); });
$('#inbox-now').addEventListener('click', () => fetchInbox(true));
$('#api-old-copy').addEventListener('click', () => copyText(state.settings.apiKey));
$('#open-app-settings').addEventListener('click', () => native && native.openAppSettings());
$('#clear-all').addEventListener('click', async () => {
  const ok = await confirmDialog({
    title: 'حذف همه گفتگوهای اپ؟',
    text: 'پیام‌های خط API و پیش‌نویس‌ها پاک می‌شود. پیامک‌های سیم‌کارت در گوشی باقی می‌مانند.',
    ok: 'حذف همه', danger: true,
  });
  if (!ok) return;
  for (const t of Object.values(state.threads)) hideApiOut(t);
  state.threads = {};
  setGwMsgs([]);
  state.simOut = state.simOut.filter((m) => m.status === 'sending');
  for (const u of Object.keys(state.apiIn)) state.apiHidden[u] = 1;
  state.apiIn = {};
  save(true);
  snack('حذف شد');
});

// ---------------------------------------------------------------- start
for (const t of Object.values(state.threads)) {
  for (const m of t.messages) if (m.status === 'sending') { m.status = 'failed'; m.error = 'ارسال قطع شد'; }
}
for (const m of state.simOut) if (m.status === 'sending' && !isGw(m.line)) m.status = 'sent'; // نتیجه نهایی با بارگذاری پایگاه گوشی مشخص می‌شود
document.addEventListener('visibilitychange', () => {
  if (document.hidden) save(true);
  else { refreshLines(); fetchInbox(false); fetchLink(false); }
});
function startApp() {
renderList();
loadSip();
fetchInbox(false);
syncInboxConfig();
syncLinkConfig();
setTimeout(() => {
  fetchLink(false);
  // ارسال‌های نیمه‌کاره گوشی دیگر: با همان شناسه، پس دوباره ارسال نمی‌شود
  for (const m of state.simOut) if (m.status === 'sending' && isGw(m.line)) {
    if (m.jid) deliver(m.key, m); else { m.status = 'failed'; m.error = 'ارسال قطع شد'; }
  }
}, 1200);
if (native && native.notifAllowed && ((state.settings.bg && state.api.ok) || state.settings.link.use) && !native.notifAllowed() && !localStorage.getItem('nsms.notifAsked')) {
  try { localStorage.setItem('nsms.notifAsked', '1'); } catch (e) { /* ignore */ }
  askNotifPerm();
}
refreshLines().then(() => {
  if (native && !perm.sms && !localStorage.getItem('nsms.asked')) {
    try { localStorage.setItem('nsms.asked', '1'); } catch (e) { /* ignore */ }
    requestPerms();
  }
});
}
if (CALL_PAGE) { loadSip(); callChanged(); } else startApp();

$('#link-scan').addEventListener('click', openScanner);
$('#scan-close').addEventListener('click', stopScanner);
window.addEventListener('pagehide', stopScanner);

$('#dial-pad').addEventListener('click', (e) => {
  const b = e.target.closest('[data-d]'); if (!b) return;
  if (dialBuf.length < (isCode(dialBuf) ? 40 : 20)) dialBuf += b.dataset.d;
  if (native && native.keyTone && state.settings.keyTone !== false) native.keyTone(b.dataset.d);
  renderDial();
});
$('#dial-del').addEventListener('click', () => { dialBuf = dialBuf.slice(0, -1); renderDial(); });
$('#dial-del').addEventListener('contextmenu', (e) => { e.preventDefault(); dialBuf = ''; renderDial(); });
$('#dial-lines').addEventListener('click', (e) => {
  const b = e.target.closest('[data-l]'); if (!b) return;
  if (!dialBuf) {       // مثل بیشتر گوشی‌ها: دکمه تماس با شماره خالی، آخرین شماره گرفته‌شده را می‌آورد
    const last = calls.find((c) => c.t === 2 && c.key);
    if (last) { dialBuf = dialForm(last.key); renderDial(); }
    return;
  }
  if (!isDialable(dialBuf)) return;
  // با یک دکمه، داخلی‌ها همچنان باید از خط SIP بروند
  if (b.dataset.l && b.dataset.l === state.settings.callLine && sip.reg === 'registered' && isExt(dialBuf)) startCall(dialBuf, 'sip');
  else if (b.dataset.l) startCall(dialBuf, b.dataset.l); else askCallLine(dialBuf, true);
});
$('#dial-who').addEventListener('click', (e) => {
  const k = e.target.closest('[data-k]');
  const pick = (x) => { dialBuf = dialForm(x); renderDial(); };
  if (k) pick(k.dataset.k);
  else if (e.target.closest('[data-more]')) sheet({ title: 'مخاطبین پیداشده', actions: dialMatches().slice(0, 30).map((x) => ({ label: state.names[x], sub: fmtPhone(x), run: () => pick(x) })) });
});
$('#dial-num').addEventListener('click', dialNumMenu);
onLongPress($('#dial-num').parentNode, '#dial-num', dialNumMenu);
onLongPress($('#dial-lines'), '[data-l]', dialLineMenu);
$('#dial-save').addEventListener('click', () => !dialBuf ? pasteDial() : sheet({ title: fmtPhone(dialBuf), actions: [{ label: 'مخاطب جدید', icon: ICON.person, run: () => openScreen('new', { number: dialBuf }) }, { label: 'افزودن به مخاطب موجود', icon: ICON.person, run: () => openScreen('append', { number: dialBuf }) }] }));
onLongPress($('#dial-pad'), '[data-d="0"]', () => { if (dialBuf.length < 20) { dialBuf += '+'; renderDial(); } });
$('#dial-setdefault').addEventListener('click', () => native.requestPhoneApp());

// با باز شدن صفحه‌کلید نوار پایین کنار برود
let fullH = innerHeight;
window.addEventListener('resize', () => {
  fullH = Math.max(fullH, innerHeight);
  document.body.classList.toggle('kb', innerHeight < fullH * 0.75);
});
