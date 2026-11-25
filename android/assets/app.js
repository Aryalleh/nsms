/* پیام‌ها — اپ پیامک شخصی متصل به وب‌سرویس نواتل */
'use strict';

const $ = (s, el = document) => el.querySelector(s);
const $$ = (s, el = document) => [...el.querySelectorAll(s)];
const native = window.NsmsNative || null;

// ---------------------------------------------------------------- icons
const ICON = {
  check: '<svg viewBox="0 0 24 24"><path d="M9 16.2 4.8 12l-1.4 1.4L9 19 21 7l-1.4-1.4z"/></svg>',
  error: '<svg viewBox="0 0 24 24"><path d="M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm1 15h-2v-2h2zm0-4h-2V7h2z"/></svg>',
  person: '<svg viewBox="0 0 24 24"><path d="M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zm0 2c-3.3 0-8 1.7-8 5v1h16v-1c0-3.3-4.7-5-8-5z"/></svg>',
  copy: '<svg viewBox="0 0 24 24"><path d="M16 1H4a2 2 0 0 0-2 2v14h2V3h12zm3 4H8a2 2 0 0 0-2 2v14c0 1.1.9 2 2 2h11a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2zm0 16H8V7h11z"/></svg>',
  retry: '<svg viewBox="0 0 24 24"><path d="M17.7 6.3A8 8 0 1 0 19.7 14h-2.1a6 6 0 1 1-1.3-6.3L13 11h7V4z"/></svg>',
  trash: '<svg viewBox="0 0 24 24"><path d="M6 19a2 2 0 0 0 2 2h8a2 2 0 0 0 2-2V7H6zM19 4h-3.5l-1-1h-5l-1 1H5v2h14z"/></svg>',
  info: '<svg viewBox="0 0 24 24"><path d="M11 7h2v2h-2zm0 4h2v6h-2zm1-9a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 18a8 8 0 1 1 0-16 8 8 0 0 1 0 16z"/></svg>',
  draft: '<svg viewBox="0 0 24 24"><path d="M4 20h4l10.5-10.5-4-4L4 16z"/></svg>',
};

const CODES = {
  200: 'موفق',
  1000: 'گیرنده‌ای وجود ندارد یا همه گیرنده‌ها مسدود شده‌اند',
  1001: 'موجودی پنل کافی نیست',
  1002: 'شماره مقصد معتبر نیست',
  1003: 'فرمت فایل اشتباه است',
  1005: 'تعداد پیامک‌ها به این شماره از سقف مجاز در ساعت بیشتر شده',
  1006: 'قبلاً برای این شماره کد یکبار مصرف ارسال شده',
  1007: 'قالب پیدا نشد؛ شناسه قالب را در تنظیمات بررسی کنید',
  500: 'خطای سرور نواتل',
  401: 'کلید API نامعتبر است',
  403: 'دسترسی رد شد؛ کلید API را بررسی کنید',
};

// ---------------------------------------------------------------- storage
const KEY = 'nsms.v2';
const state = (() => {
  try {
    const s = JSON.parse(localStorage.getItem(KEY));
    if (s && s.threads) return s;
  } catch (e) { /* ignore */ }
  return { settings: { apiKey: '', bearer: false, src: '', templateId: '', param: 'text' }, threads: {}, names: {} };
})();
let saveTimer = 0;
function save(now) {
  clearTimeout(saveTimer);
  const run = () => { try { localStorage.setItem(KEY, JSON.stringify(state)); } catch (e) { /* ignore */ } };
  now ? run() : (saveTimer = setTimeout(run, 150));
}
window.addEventListener('pagehide', () => save(true));
document.addEventListener('visibilitychange', () => document.hidden && save(true));

// ---------------------------------------------------------------- utils
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const toEnDigits = (s) => String(s || '')
  .replace(/[۰-۹]/g, (d) => '۰۱۲۳۴۵۶۷۸۹'.indexOf(d))
  .replace(/[٠-٩]/g, (d) => '٠١٢٣٤٥٦٧٨٩'.indexOf(d));
const toFaDigits = (s) => String(s).replace(/\d/g, (d) => '۰۱۲۳۴۵۶۷۸۹'[d]);

/** شماره را به شکل استاندارد 09xxxxxxxxx برمی‌گرداند یا null */
function normPhone(raw) {
  let p = toEnDigits(raw).replace(/[\s\-()]/g, '');
  if (p.startsWith('+')) p = p.slice(1);
  if (p.startsWith('0098')) p = p.slice(2);
  if (/^98\d{10}$/.test(p)) p = '0' + p.slice(2);
  else if (/^9\d{9}$/.test(p)) p = '0' + p;
  return /^09\d{9}$/.test(p) ? p : null;
}
// \u2066…\u2069 = جهت چپ‌به‌راست تا ارقام جابه‌جا نشوند
const fmtPhone = (p) => '\u2066' + toFaDigits(p.replace(/^(\d{4})(\d{3})(\d{4})$/, '$1 $2 $3')) + '\u2069';

const AVATAR_COLORS = ['#e8505b', '#f08a24', '#d4a20c', '#3fa34d', '#1e9e94', '#2f8fd8', '#5c6bc0', '#8e5bd6', '#c2439c', '#6d7b8a'];
function avatarHtml(phone, cls = '') {
  let h = 0;
  for (const c of phone) h = (h * 31 + c.charCodeAt(0)) >>> 0;
  const name = state.names[phone];
  const letter = name ? [...name.trim()][0] : '';
  return `<div class="avatar ${cls}" style="--c:${AVATAR_COLORS[h % AVATAR_COLORS.length]}">${letter ? esc(letter) : ICON.person}</div>`;
}
const displayName = (p) => state.names[p] || fmtPhone(p);

const fmtTime = new Intl.DateTimeFormat('fa-IR', { hour: '2-digit', minute: '2-digit', hour12: false });
const fmtWeekday = new Intl.DateTimeFormat('fa-IR', { weekday: 'long' });
const fmtShortDate = new Intl.DateTimeFormat('fa-IR', { day: 'numeric', month: 'short' });
const fmtFullDate = new Intl.DateTimeFormat('fa-IR', { day: 'numeric', month: 'long', year: 'numeric' });
const startOfDay = (t) => { const d = new Date(t); d.setHours(0, 0, 0, 0); return d.getTime(); };
function relDay(ts) {
  const diff = Math.round((startOfDay(Date.now()) - startOfDay(ts)) / 864e5);
  if (diff === 0) return 'امروز';
  if (diff === 1) return 'دیروز';
  if (diff < 7) return fmtWeekday.format(ts);
  return fmtFullDate.format(ts);
}
function listTime(ts) {
  const diff = Math.round((startOfDay(Date.now()) - startOfDay(ts)) / 864e5);
  if (diff === 0) return fmtTime.format(ts);
  if (diff === 1) return 'دیروز';
  if (diff < 7) return fmtWeekday.format(ts);
  return fmtShortDate.format(ts);
}

/** شمارش تعداد پیامک (فارسی ۷۰ / چندبخشی ۶۷، لاتین ۱۶۰ / ۱۵۳) */
function smsCount(text) {
  const len = [...text].length;
  if (!len) return { len: 0, parts: 0 };
  const unicode = /[^\x00-\x7F]/.test(text);
  const single = unicode ? 70 : 160, multi = unicode ? 67 : 153;
  return { len, parts: len <= single ? 1 : Math.ceil(len / multi), single, multi };
}

function isConfigured() {
  const s = state.settings;
  return !!(s.apiKey && s.src && /^\d+$/.test(s.templateId) && s.param);
}

// ---------------------------------------------------------------- native bridge
const pending = {};
let cbSeq = 0;
window.__nsms = {
  resolve(id, json) {
    const cb = pending[id];
    delete pending[id];
    if (cb) { try { cb(JSON.parse(json)); } catch (e) { cb({ ok: false, error: String(e) }); } }
  },
  back() { return goBack() ? 'true' : 'false'; },
};
function callNative(method, ...args) {
  return new Promise((resolve) => {
    const id = ++cbSeq;
    pending[id] = resolve;
    native[method](...args, id);
  });
}

async function apiSend(phone, text) {
  const s = state.settings;
  const body = {
    src_phone: toEnDigits(s.src),
    template_id: Number(toEnDigits(s.templateId)),
    phone,
    parameters: [{ name: s.param.replace(/^#|#$/g, ''), value: text }],
  };
  const auth = (s.bearer ? 'Bearer ' : '') + s.apiKey.trim();
  if (!native) {
    // اجرا در مرورگر (پیش‌نمایش): ارسال واقعی فقط داخل اپ اندروید ممکن است
    await new Promise((r) => setTimeout(r, 700));
    return { ok: false, code: 0, message: 'ارسال واقعی فقط داخل اپ اندروید انجام می‌شود' };
  }
  const r = await callNative('send', JSON.stringify(body), auth);
  if (r.error) return { ok: false, code: 0, message: 'اتصال برقرار نشد. اینترنت را بررسی کنید.' };
  let code = r.http, message = '';
  try {
    const j = JSON.parse(r.body);
    if (j.status != null) code = Number(j.status);
    else if (j.code != null) code = Number(j.code);
    message = j.message || '';
  } catch (e) { message = ''; }
  const ok = code === 200 && r.http < 400;
  return { ok, code, message: ok ? '' : (CODES[code] || message || `خطای ناشناخته (HTTP ${r.http})`), detail: message };
}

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
let current = null; // phone of open thread

function show(route, dir) {
  const target = $('#scr-' + route.name);
  const prev = $$('.screen').find((s) => !s.hidden && s !== target);
  target.hidden = false;
  target.classList.remove('enter', 'leave');
  if (prev) {
    if (dir === 'back') {
      prev.classList.add('leave');
      prev.addEventListener('animationend', () => { prev.hidden = true; prev.classList.remove('leave'); }, { once: true });
      setTimeout(() => { prev.hidden = true; prev.classList.remove('leave'); }, 300);
    } else {
      void target.offsetWidth;
      target.classList.add('enter');
      target.style.zIndex = stack.length;
      setTimeout(() => { prev.hidden = true; }, 290);
    }
  }
  if (route.name === 'list') { current = null; renderList(); }
  if (route.name === 'thread') openThread(route.phone);
  if (route.name === 'new') openNew();
  if (route.name === 'settings') openSettings();
}
function go(name, extra) {
  closeOverlays();
  const route = { name, ...extra };
  stack.push(route);
  show(route, 'fwd');
}
function goBack() {
  if (closeOverlays()) return true;
  if (stack.length <= 1) return false;
  document.activeElement && document.activeElement.blur();
  const leaving = stack.pop();
  if (leaving.name === 'thread') saveDraft();
  show(stack[stack.length - 1], 'back');
  return true;
}
/** جایگزینی صفحه فعلی (مثلاً از «گفتگوی جدید» به خود گفتگو) */
function replace(name, extra) {
  stack.pop();
  go(name, extra);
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
    ${actions.map((a, i) => `<button class="row ${a.danger ? 'row--danger' : ''}" data-i="${i}">${a.icon || ''}<div class="row__main"><div class="row__title">${esc(a.label)}</div></div></button>`).join('')}`;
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
  else navigator.clipboard && navigator.clipboard.writeText(text);
  snack('کپی شد');
}

/** لمس طولانی */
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
  const cancel = () => { clearTimeout(timer); target && target.classList.remove('pressed'); };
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
function sortedThreads() {
  return Object.values(state.threads)
    .filter((t) => t.messages.length || t.draft)
    .sort((a, b) => (b.updated || 0) - (a.updated || 0));
}

function highlight(text, q) {
  if (!q) return esc(text);
  const i = text.toLowerCase().indexOf(q.toLowerCase());
  if (i < 0) return esc(text);
  return esc(text.slice(0, i)) + '<mark>' + esc(text.slice(i, i + q.length)) + '</mark>' + esc(text.slice(i + q.length));
}

function renderList() {
  $('#setup-banner').hidden = isConfigured();
  const q = $('#search').value.trim();
  const qn = toEnDigits(q).replace(/\s/g, '');
  let items = sortedThreads();
  if (q) {
    items = items.filter((t) => (state.names[t.phone] || '').includes(q) ||
      (qn && t.phone.includes(qn)) || t.messages.some((m) => m.text.includes(q)));
  }
  $('#threads').innerHTML = items.map((t) => {
    const last = t.messages[t.messages.length - 1];
    let snippet, cls = '';
    if (t.draft && t.phone !== current) {
      snippet = `<b>پیش‌نویس:</b> <span>${esc(t.draft)}</span>`; cls = 'is-draft';
    } else if (last) {
      const hit = q && !last.text.includes(q) ? t.messages.slice().reverse().find((m) => m.text.includes(q)) : null;
      const m = hit || last;
      if (m.status === 'failed') { cls = 'is-failed'; snippet = `${ICON.error}<span>ارسال نشد: ${highlight(m.text, q)}</span>`; }
      else snippet = `<span>شما: ${highlight(m.text, q)}</span>`;
    } else snippet = '';
    return `<li class="thread" data-phone="${t.phone}">
      ${avatarHtml(t.phone)}
      <div class="thread__main">
        <div class="thread__top"><div class="thread__name">${highlight(displayName(t.phone), q)}</div>
        <div class="thread__time">${listTime(t.updated)}</div></div>
        <div class="thread__snippet ${cls}">${snippet}</div>
      </div></li>`;
  }).join('');
  $('#threads-empty').hidden = items.length > 0 || !!q;
}

$('#threads').addEventListener('click', (e) => {
  const li = e.target.closest('.thread');
  if (li) go('thread', { phone: li.dataset.phone });
});
onLongPress($('#threads'), '.thread', (li) => {
  const phone = li.dataset.phone;
  sheet({
    title: displayName(phone),
    actions: [
      { label: 'کپی شماره', icon: ICON.copy, run: () => copyText(phone) },
      { label: 'حذف گفتگو', icon: ICON.trash, danger: true, run: () => deleteThread(phone) },
    ],
  });
});
$('#search').addEventListener('input', renderList);

// FAB جمع می‌شود وقتی اسکرول می‌کنید
let lastY = 0;
$('#list-scroll').addEventListener('scroll', (e) => {
  const y = e.target.scrollTop;
  $('#fab').classList.toggle('is-compact', y > 24 && y >= lastY);
  lastY = y;
}, { passive: true });

async function deleteThread(phone) {
  const ok = await confirmDialog({ title: 'حذف گفتگو؟', text: `همه پیام‌های ${displayName(phone)} از این گوشی پاک می‌شود.`, ok: 'حذف', danger: true });
  if (!ok) return;
  delete state.threads[phone];
  save();
  if (current === phone) goBack();
  renderList();
  snack('گفتگو حذف شد');
}

// ---------------------------------------------------------------- thread screen
function getThread(phone) {
  if (!state.threads[phone]) state.threads[phone] = { phone, messages: [], draft: '', updated: Date.now() };
  return state.threads[phone];
}

function openThread(phone) {
  current = phone;
  const t = getThread(phone);
  $('#th-avatar').outerHTML = avatarHtml(phone, 'avatar--sm').replace('class="avatar', 'id="th-avatar" class="avatar');
  $('#th-name').textContent = displayName(phone);
  $('#th-sub').textContent = state.names[phone] ? fmtPhone(phone) : '';
  const box = $('#composer');
  box.value = t.draft || '';
  autoGrow();
  updateComposer();
  renderMessages();
  if (!t.messages.length) setTimeout(() => box.focus(), 320);
}

function renderMessages(popId) {
  const t = state.threads[current];
  const el = $('#messages');
  if (!t || !t.messages.length) {
    el.innerHTML = `<div class="thread-empty">${avatarHtml(current)}<b>${esc(displayName(current))}</b>
      ${state.names[current] ? `<bdi dir="ltr">${fmtPhone(current)}</bdi>` : ''}<br>اولین پیامک را بنویسید</div>`;
    return;
  }
  let html = '', prevDay = null;
  t.messages.forEach((m, i) => {
    const day = startOfDay(m.ts);
    const prev = t.messages[i - 1], next = t.messages[i + 1];
    if (day !== prevDay) { html += `<div class="day-chip">${relDay(m.ts)}</div>`; prevDay = day; }
    const near = (a, b) => a && b && startOfDay(a.ts) === startOfDay(b.ts) && Math.abs(a.ts - b.ts) < 5 * 60e3;
    const first = !near(prev, m), last = !near(m, next);
    let meta;
    if (m.status === 'sending') meta = '<span class="spinner"></span> در حال ارسال';
    else if (m.status === 'failed') meta = `${ICON.error} ارسال نشد، برای تلاش دوباره لمس کنید`;
    else meta = `${fmtTime.format(m.ts)} <span class="ok">${ICON.check}</span>`;
    html += `<div class="msg ${first ? 'first new-group' : ''} ${last ? 'last' : ''} is-${m.status} ${m.id === popId ? 'pop' : ''}" data-id="${m.id}">
      <div class="bubble">${esc(m.text)}</div><div class="msg__meta">${meta}</div></div>`;
  });
  el.innerHTML = html;
  el.scrollTop = el.scrollHeight;
}

function findMsg(id) {
  const t = state.threads[current];
  return t && t.messages.find((m) => m.id === id);
}

$('#messages').addEventListener('click', (e) => {
  const el = e.target.closest('.msg.is-failed');
  if (el) failedSheet(findMsg(el.dataset.id));
});
onLongPress($('#messages'), '.msg', (el) => {
  const m = findMsg(el.dataset.id);
  if (!m) return;
  const actions = [{ label: 'کپی متن', icon: ICON.copy, run: () => copyText(m.text) }];
  if (m.status === 'failed') actions.push({ label: 'ارسال دوباره', icon: ICON.retry, run: () => resend(m) });
  actions.push({ label: 'حذف پیام', icon: ICON.trash, danger: true, run: () => deleteMsg(m) });
  const c = smsCount(m.text);
  sheet({
    text: `${fmtFullDate.format(m.ts)}، ساعت ${fmtTime.format(m.ts)}، ${toFaDigits(c.parts)} پیامک`,
    actions,
  });
});

function failedSheet(m) {
  if (!m) return;
  sheet({
    title: 'پیام ارسال نشد',
    text: m.error + (m.code ? ` (کد ${toFaDigits(m.code)})` : ''),
    actions: [
      { label: 'ارسال دوباره', icon: ICON.retry, run: () => resend(m) },
      { label: 'کپی متن', icon: ICON.copy, run: () => copyText(m.text) },
      { label: 'حذف پیام', icon: ICON.trash, danger: true, run: () => deleteMsg(m) },
    ],
  });
}

function deleteMsg(m) {
  const t = state.threads[current];
  t.messages = t.messages.filter((x) => x !== m);
  save();
  renderMessages();
}

$('#th-menu').addEventListener('click', () => {
  const phone = current;
  sheet({
    title: displayName(phone),
    text: state.names[phone] ? fmtPhone(phone) : '',
    actions: [
      { label: 'کپی شماره', icon: ICON.copy, run: () => copyText(phone) },
      { label: 'حذف گفتگو', icon: ICON.trash, danger: true, run: () => deleteThread(phone) },
    ],
  });
});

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
  $('#counter').textContent = c.len > 30 || c.parts > 1
    ? `${toFaDigits(c.len)} نویسه، ${toFaDigits(c.parts)} پیامک`
    : '';
}
function saveDraft() {
  if (!current || !state.threads[current]) return;
  const t = state.threads[current];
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
  if (!isConfigured()) {
    snack('ابتدا اتصال به پنل را تنظیم کنید');
    return go('settings');
  }
  const t = getThread(current);
  const m = { id: Date.now().toString(36) + Math.random().toString(36).slice(2, 6), text, ts: Date.now(), status: 'sending' };
  t.messages.push(m);
  t.draft = '';
  t.updated = m.ts;
  box.value = '';
  autoGrow();
  updateComposer();
  box.focus();
  save();
  renderMessages(m.id);
  deliver(current, m);
});

async function deliver(phone, m) {
  const r = await apiSend(phone, m.text);
  m.status = r.ok ? 'sent' : 'failed';
  m.error = r.ok ? '' : r.message;
  m.code = r.ok ? 0 : r.code;
  save();
  if (current === phone) renderMessages();
  else if (stack[stack.length - 1].name === 'list') renderList();
  if (!r.ok && current !== phone) snack(`پیام به ${displayName(phone)} ارسال نشد`);
}

function resend(m) {
  m.status = 'sending';
  m.ts = Date.now();
  const t = state.threads[current];
  t.messages = t.messages.filter((x) => x !== m).concat(m);
  t.updated = m.ts;
  save();
  renderMessages();
  deliver(current, m);
}

// ---------------------------------------------------------------- new conversation
let contacts = null; // [{name, phone}]

function openNew() {
  const to = $('#to');
  to.value = '';
  updateNew();
  setTimeout(() => to.focus(), 320);
  loadContacts(false);
}

async function loadContacts(ask) {
  if (!native) { contacts = contacts || []; renderContacts(); return; }
  const r = await callNative('contacts', ask);
  if (r.denied) {
    contacts = null;
    $('#contacts-perm').hidden = false;
    renderContacts();
    return;
  }
  $('#contacts-perm').hidden = true;
  const seen = new Set();
  contacts = [];
  for (const c of r.list || []) {
    const p = normPhone(c.phone);
    if (!p || seen.has(p)) continue;
    seen.add(p);
    contacts.push({ name: (c.name || '').trim() || fmtPhone(p), phone: p });
    if (c.name && !state.names[p]) state.names[p] = c.name.trim();
  }
  contacts.sort((a, b) => a.name.localeCompare(b.name, 'fa'));
  save();
  renderContacts();
}
$('#contacts-allow').addEventListener('click', () => loadContacts(true));

function renderContacts() {
  const q = $('#to').value.trim();
  const qn = toEnDigits(q).replace(/[\s\-]/g, '');
  // ابتدا گفتگوهای اخیر، سپس مخاطبین
  const recent = sortedThreads().map((t) => ({ name: displayName(t.phone), phone: t.phone, recent: true }));
  const seen = new Set(recent.map((r) => r.phone));
  let list = recent.concat((contacts || []).filter((c) => !seen.has(c.phone)));
  const qn2 = qn.replace(/^(\+98|0098|98)/, '0');
  if (q) list = list.filter((c) => c.name.includes(q) || (/^\+?\d+$/.test(qn) && (c.phone.includes(qn) || c.phone.includes(qn2))));
  $('#contacts-label').textContent = q ? 'نتایج' : (recent.length ? 'اخیر و مخاطبین' : 'مخاطبین');
  $('#contacts-label').hidden = !list.length;
  $('#contacts').innerHTML = list.slice(0, 300).map((c) => `
    <li><button class="row" data-phone="${c.phone}">${avatarHtml(c.phone)}
      <div class="row__main"><div class="row__title">${highlight(c.name, q)}</div>
      <div class="row__sub"><bdi dir="ltr">${fmtPhone(c.phone)}</bdi>${c.recent ? '، گفتگوی اخیر' : ''}</div></div></button></li>`).join('');
}
$('#contacts').addEventListener('click', (e) => {
  const b = e.target.closest('[data-phone]');
  if (b) replace('thread', { phone: b.dataset.phone });
});

function updateNew() {
  const raw = $('#to').value.trim();
  const p = normPhone(raw);
  const digits = toEnDigits(raw).replace(/[\s\-+()]/g, '');
  $('#to-direct').hidden = !p;
  if (p) $('#to-direct-num').textContent = fmtPhone(p);
  const err = $('#to-error');
  err.hidden = !(digits.length >= 10 && /^\d+$/.test(digits) && !p);
  err.textContent = 'شماره موبایل معتبر نیست (مثال: ۰۹۱۲۱۲۳۴۵۶۷)';
  renderContacts();
}
$('#to').addEventListener('input', updateNew);
$('#to').addEventListener('keydown', (e) => {
  if (e.key === 'Enter') { const p = normPhone($('#to').value); if (p) replace('thread', { phone: p }); }
});
$('#to-direct').addEventListener('click', () => {
  const p = normPhone($('#to').value);
  if (p) replace('thread', { phone: p });
});

// ---------------------------------------------------------------- settings
const SET_FIELDS = { '#set-key': 'apiKey', '#set-src': 'src', '#set-template': 'templateId', '#set-param': 'param' };
function openSettings() {
  for (const [sel, k] of Object.entries(SET_FIELDS)) $(sel).value = state.settings[k] || '';
  $('#set-bearer').checked = !!state.settings.bearer;
  $('#set-key').type = 'password';
}
for (const [sel, k] of Object.entries(SET_FIELDS)) {
  $(sel).addEventListener('input', (e) => {
    let v = e.target.value;
    if (k === 'src' || k === 'templateId') v = toEnDigits(v).replace(/\D/g, '');
    if (k === 'param') v = v.replace(/#/g, '').trim();
    if (k === 'apiKey') v = v.trim();
    state.settings[k] = v;
    save();
  });
}
$('#set-bearer').addEventListener('change', (e) => { state.settings.bearer = e.target.checked; save(); });
$('#toggle-key').addEventListener('click', () => {
  const i = $('#set-key');
  i.type = i.type === 'password' ? 'text' : 'password';
});
$('#clear-all').addEventListener('click', async () => {
  const ok = await confirmDialog({ title: 'حذف همه گفتگوها؟', text: 'تمام پیام‌های ذخیره‌شده روی این گوشی پاک می‌شود. این کار برگشت‌پذیر نیست.', ok: 'حذف همه', danger: true });
  if (!ok) return;
  state.threads = {};
  save(true);
  snack('همه گفتگوها حذف شد');
});

// ---------------------------------------------------------------- start
// پیام‌هایی که هنگام بسته‌شدن اپ در حال ارسال بودند، ناموفق علامت می‌خورند
for (const t of Object.values(state.threads)) {
  for (const m of t.messages) if (m.status === 'sending') { m.status = 'failed'; m.error = 'ارسال قطع شد'; }
}
renderList();
if (!isConfigured() && !Object.keys(state.threads).length) setTimeout(() => go('settings'), 350);
