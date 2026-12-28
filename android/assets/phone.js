// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
/* پیام‌ها — اپ پیامک شخصی: سیم‌کارت ۱، سیم‌کارت ۲ و خط API نواتل */
'use strict';
// گزارش تماس، مخاطبین و تنظیمات تماس. بعد از app.js بارگذاری می‌شود و از تابع‌های همان استفاده می‌کند.
const PI = {
  play: '<svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>',
  in: '<svg viewBox="0 0 24 24"><path d="M19 6.400 17.600 5 8 14.600V8H6v10h10v-2H9.400z"/></svg>',
  out: '<svg class="out" viewBox="0 0 24 24"><path d="M5 17.600 6.400 19 16 9.400V16h2V6H8v2h6.600z"/></svg>',
  miss: '<svg class="miss" viewBox="0 0 24 24"><path d="M19.600 6 12 13.600 7.400 9H11V7H4v7h2v-3.600l6 6L21 7.400z"/></svg>',
  no: '<svg class="miss" viewBox="0 0 24 24"><path d="M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zM4 12a8 8 0 0 1 12.900-6.300L5.700 16.900A8 8 0 0 1 4 12zm8 8a8 8 0 0 1-4.900-1.700L18.300 7.100A8 8 0 0 1 12 20z"/></svg>',
  msg: '<svg viewBox="0 0 24 24"><path d="M4 3h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H9l-5 4v-4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"/></svg>',
  star: '<svg viewBox="0 0 24 24"><path d="m12 2 3 6.500 7 .800-5.200 4.800L18.200 21 12 17.500 5.800 21l1.400-6.900L2 9.300l7-.800z"/></svg>',
};
const CT = { 1: ['in', 'ورودی'], 2: ['out', 'خروجی'], 3: ['miss', 'بی‌پاسخ'], 4: ['in', 'پیام صوتی'], 5: ['no', 'ردشده'], 6: ['no', 'مسدود'], 7: ['in', 'پاسخ روی دستگاه دیگر'] };
const PTYPE = { 1: 'خانه', 2: 'همراه', 3: 'محل کار', 4: 'فکس کار', 5: 'فکس خانه', 7: 'دیگر', 12: 'اصلی', 17: 'همراه کار' };
let people = [], calls = [], callsAt = 0, callsMode = 'all', personKey = '', blockedNums = [], ps = {}, codeSub = -1;
const book = (op, a) => (native && native.book ? callNative('book', op, JSON.stringify(a || {})) : Promise.resolve({}));
const openScreen = async (what, a) => { const r = await callNative('bookScreen', what, JSON.stringify(a || {})); if (!r.ok) snack('این گوشی چنین صفحه‌ای ندارد'); return r.ok; };
const personOf = (key) => people.find((p) => p.numbers.some((n) => n.key === key));
const whoIs = (key) => (key ? sipName(key) || state.names[key] || nf(key) : 'شماره پنهان');
// شماره خارجی با + دیده شود
const nf = (key) => (state.intl[key] ? LTR('+' + toFaDigits(key)) : fmtPhone(key));
const isExt = (key) => !!sipDir.find((x) => x.ext === key);

function askText({ title, text, value, placeholder, ok, ltr, tel }) {
  return new Promise((resolve) => {
    const el = $('#dialog');
    el.innerHTML = `<h3>${esc(title)}</h3>${text ? `<p>${esc(text)}</p>` : ''}
      <input id="ask-in" type="${tel ? 'tel' : 'text'}" ${ltr ? 'dir="ltr"' : ''} maxlength="160" autocomplete="off" placeholder="${esc(placeholder || '')}" value="${esc(value || '')}">
      <div class="dialog__actions"><button class="btn btn--text" data-r="0">انصراف</button><button class="btn btn--filled" data-r="1">${esc(ok)}</button></div>`;
    const done = (yes) => { const v = $('#ask-in') ? $('#ask-in').value.trim() : ''; closeOverlays(); resolve(yes ? v : null); };
    $$('[data-r]', el).forEach((b) => b.addEventListener('click', () => done(b.dataset.r === '1')));
    $('#ask-in').addEventListener('keydown', (e) => { if (e.key === 'Enter') done(true); });
    $('#scrim').hidden = false; el.hidden = false;
    $('#scrim').addEventListener('click', () => resolve(null), { once: true });
    $('#ask-in').focus();
  });
}

// ---------------------------------------------------------------- داده‌ها
async function loadCalls() {
  const r = await book('log');
  if (!r.list) return;
  calls = r.list.map((c) => { seePlus(c.n); return { ...c, key: keyOf(c.n), get line() { return simOf('sim:' + c.sub) ? 'sim:' + c.sub : ''; } }; })      // سیم‌ها ممکن است دیرتر خوانده شوند
    .concat((r.sip || []).map((c) => { seePlus(c.n); return { ...c, id: 0, key: keyOf(c.n), line: 'sip' }; }))
    .sort((a, b) => b.d - a.d);
  $('#calls-perm').hidden = !r.denied;
  if (!state.callsSeen) { state.callsSeen = Date.now(); save(); }
  if (topScreen() === 'calls') { markCallsSeen(); renderCalls(); }
  if (topScreen() === 'person') renderPerson();
  callsBadge();
}
function callsBadge() {
  const n = calls.filter((c) => c.t === 3 && c.d > (state.callsSeen || 0)).length;
  $('#calls-badge').hidden = !n;
  $('#calls-badge').textContent = n > 99 ? '۹۹+' : toFaDigits(n);
}
function markCallsSeen() {
  if (document.hidden) return;
  if (calls.some((c) => c.t === 3 && c.d > (state.callsSeen || 0))) book('logSeen');
  state.callsSeen = Date.now(); save(); callsBadge();
}
async function loadPeople() {
  const r = await book('people');
  $('#people-perm').hidden = !r.denied;
  if (!r.list) return;
  people = r.list.map((p) => {
    const seen = new Set(), numbers = [];
    for (const n of p.numbers) {
      seePlus(n.n);
      const key = keyOf(n.n);
      if (!/^\d{2,}$/.test(key) || seen.has(key)) continue;
      seen.add(key);
      numbers.push({ key, type: n.label || PTYPE[n.type] || 'شماره' });
      if (p.name) state.names[key] = p.name;
    }
    return { ...p, numbers, name: p.name || (numbers[0] ? nf(numbers[0].key) : '') };
  }).filter((p) => p.numbers.length).sort((a, b) => a.name.localeCompare(b.name, 'fa'));
  save();
  if (topScreen() === 'people') renderPeople();
  if (topScreen() === 'person') renderPerson();
  if (topScreen() === 'calls') renderCalls();
}
async function askBook() {
  const r = await callNative('requestBook');
  if (r.perm) Object.assign(perm, r.perm);
  await Promise.all([loadCalls(), loadPeople()]);
  if (!$('#calls-perm').hidden || !$('#people-perm').hidden) { snack('اجازه داده نشد؛ از تنظیمات گوشی روشن کنید'); native.openAppSettings(); }
}
$('#calls-perm').addEventListener('click', askBook);
$('#people-perm').addEventListener('click', askBook);
function phoneResumed() {
  if (CALL_PAGE) return;
  loadCalls();
  if (['people', 'person'].includes(topScreen())) loadPeople();
  if (topScreen() === 'callset') openCallSettings();
}

// ---------------------------------------------------------------- گزارش تماس
const hm = (d) => toFaDigits(new Date(d).toTimeString().slice(0, 5));
function dur(s) {
  const m = Math.floor(s / 60);
  return toFaDigits(s < 60 ? `${s} ثانیه` : m < 60 ? `${m} دقیقه` : `${Math.floor(m / 60)} ساعت و ${m % 60} دقیقه`);
}
function openCalls() { renderCalls(); markCallsSeen(); loadCalls(); if (!people.length) loadPeople(); }
function callRow(c, n) {
  const [ic, name] = CT[c.t] || CT[1];
  return `<div class="log__sub">${PI[ic]}<span>${name}${n > 1 ? ` (${toFaDigits(n)})` : ''} · ${hm(c.d)}${c.s > 0 ? ' · ' + dur(c.s) : ''}</span>${c.line ? `<span class="ltag ltag--${lineCls(c.line)}">${lineName(c.line)}</span>` : ''}</div>`;
}
let openRow = '';      // ردیف بازشده، مثل برنامه تلفن سامسونگ
const acts = (key, line, extra) => `<div class="acts">${[['call', ICON.phone, 'تماس'], ...(isExt(key) ? [] : [['msg', PI.msg, 'پیام']]), ['line', ICON.transfer, 'خط دیگر'], ['info', ICON.info, 'جزئیات']]
  .map(([a, ic, t]) => `<button type="button" data-act="${a}" data-key="${esc(key)}" data-l="${esc(line || '')}"><span class="${a}">${ic}</span>${t}</button>`).join('')}</div>${extra || ''}`;
function runAct(b) {
  const k = b.dataset.key;
  if (b.dataset.act === 'call') callBack(k, b.dataset.l);
  else if (b.dataset.act === 'msg') go('thread', { phone: k });
  else if (b.dataset.act === 'line') askCallLine(k, true);
  else go('person', { key: k });
}
const FILTERS = [['all', 'همه تماس‌ها'], ['miss', 'بی‌پاسخ'], ['in', 'ورودی'], ['out', 'خروجی']];
function renderCalls() {
  $('#calls-sub').textContent = callsMode === 'all' ? '' : FILTERS.find((f) => f[0] === callsMode)[1];
  $('#calls-filter').classList.toggle('is-on', callsMode !== 'all');
  const q = $('#calls-q').value.trim(), qn = toEnDigits(q).replace(/[\s+-]/g, '');
  const list = calls.filter((c) => (callsMode === 'all' || (callsMode === 'miss' ? [3, 5, 6].includes(c.t) : callsMode === 'in' ? [1, 7].includes(c.t) : c.t === 2))
    && (!q || whoIs(c.key).includes(q) || (/^\d+$/.test(qn) && c.key.includes(qn))));
  let day = null, out = '', g = null, rows = 0;
  const flush = () => {
    if (!g) return;
    const c = g[0], [ic, name] = CT[c.t] || CT[1], id = String(c.id || 's' + c.d), open = openRow === id && c.key;
    out += `<div class="rec ${c.t === 3 ? 'is-miss' : ''} ${open ? 'is-open' : ''}" data-id="${id}" data-k="${esc(c.key)}" data-l="${esc(c.line)}" data-ids="${g.map((x) => x.id || 's' + x.d).join(',')}">
      <button class="rec__top" type="button" aria-expanded="${!!open}">${PI[ic]}<span class="rec__main"><b>${esc(whoIs(c.key))}</b>${g.length > 1 ? ` <i>(${toFaDigits(g.length)})</i>` : ''}${c.line ? `<span class="ltag ltag--${lineCls(c.line)}">${lineName(c.line)}</span>` : ''}</span><time>${hm(c.d)}</time></button>
      ${open ? `<div class="rec__more"><p>${state.names[c.key] || isExt(c.key) ? nf(c.key) + ' · ' : ''}${name}${c.s > 0 ? ' · ' + dur(c.s) : ''}</p>${acts(c.key, c.line)}</div>` : ''}</div>`;
    g = null;
  };
  for (const c of list) {
    if (rows > 300) break;
    const d = startOfDay(c.d);
    if (g && (d !== day || g[0].key !== c.key || g[0].t !== c.t || g[0].line !== c.line)) flush();
    if (d !== day) { out += `${day === null ? '' : '</div>'}<h3 class="day">${relDay(c.d)}</h3><div class="ocard">`; day = d; }
    if (g) g.push(c); else { g = [c]; rows++; }
  }
  flush();
  $('#calls-list').innerHTML = out ? out + '</div>' : `<div class="empty"><p class="empty__title">${q || callsMode !== 'all' ? 'چیزی پیدا نشد' : 'هنوز تماسی نیست'}</p></div>`;
}
$('#calls-filter').addEventListener('click', () => sheet({ title: 'نمایش', actions: FILTERS.map(([k, label]) => ({ label, trail: `<span class="radio ${callsMode === k ? 'on' : ''}"></span>`, run: () => { callsMode = k; renderCalls(); } })) }));
$('#calls-q').addEventListener('input', renderCalls);
// از گزارش، با همان خط قبلی زنگ بزن؛ مگر کاربر خط ثابتی انتخاب کرده باشد
function callBack(key, line) {
  if (isExt(key) && sip.reg === 'registered') startCall(key, 'sip');
  else if (!state.settings.callLine && callLines().includes(line)) startCall(key, line);
  else askCallLine(key);
}
$('#calls-list').addEventListener('click', (e) => {
  const b = e.target.closest('[data-act]'), r = e.target.closest('.rec');
  if (b) runAct(b);
  else if (r && r.dataset.k && e.target.closest('.rec__top')) { openRow = openRow === r.dataset.id ? '' : r.dataset.id; renderCalls(); }
});
async function deleteCalls(ids) {
  const r = await book('logDelete', { ids: ids.filter((x) => x[0] !== 's').map(Number), sip: ids.filter((x) => x[0] === 's').map((x) => Number(x.slice(1))) });
  snack(r.ok ? 'حذف شد' : 'حذف نشد؛ اجازه گزارش تماس لازم است');
  loadCalls();
}
onLongPress($('#calls-list'), '[data-ids]', (li) => {
  const k = li.dataset.k, ids = li.dataset.ids.split(',');
  sheet({ title: whoIs(k), actions: [
    ...(k ? [{ label: 'تماس با خط دیگر', icon: ICON.phone, run: () => askCallLine(k, true) }, { label: 'پیام', icon: PI.msg, run: () => go('thread', { phone: k }) },
      { label: 'کپی شماره', icon: ICON.copy, run: () => copyText(dialForm(k)) }] : []),
    { label: ids.length > 1 ? `حذف این ${toFaDigits(ids.length)} تماس` : 'حذف از گزارش', icon: ICON.trash, danger: true, run: () => deleteCalls(ids) }] });
});
$('#calls-more').addEventListener('click', () => sheet({ actions: [
  ...(native && native.voicemail ? [{ label: 'پیام‌گیر صوتی', icon: ICON.mic, run: () => go('voicemail') }] : []),
  { label: 'تنظیمات تماس', icon: ICON.phone, run: () => go('callset') },
  { label: 'شماره‌های مسدود', icon: PI.no, run: async () => { blockedNums = ((await book('blocked')).list || []).map((n) => keyOf(n)); blockedSheet(); } },
  { label: 'حذف همه گزارش تماس', icon: ICON.trash, danger: true, run: async () => {
    if (!await confirmDialog({ title: 'حذف همه گزارش تماس؟', text: 'همه تماس‌های سیم‌کارت و SIP از گزارش این گوشی پاک می‌شود و برنمی‌گردد.', ok: 'حذف همه', danger: true })) return;
    const r = await book('logDelete', { all: true });
    snack(r.ok ? 'حذف شد' : 'حذف نشد؛ اجازه گزارش تماس لازم است');
    loadCalls();
  } }] }));

// کشیدن ردیف: به راست تماس، به چپ پیام
function swipeRows(root, sel, info) {
  let s = null;
  root.addEventListener('touchstart', (e) => { const el = e.target.closest(sel); s = el && el.dataset.k && e.touches.length === 1 ? { el, x: e.touches[0].clientX, y: e.touches[0].clientY, dx: 0, on: false } : null; }, { passive: true });
  root.addEventListener('touchmove', (e) => {
    if (!s) return;
    const dx = e.touches[0].clientX - s.x, dy = e.touches[0].clientY - s.y;
    if (!s.on) { if (Math.abs(dy) > 10) { s = null; return; } if (Math.abs(dx) < 18) return; s.on = true; }
    s.dx = Math.max(-150, Math.min(150, dx));
    if (s.dx < 0 && isExt(s.el.dataset.k)) s.dx = 0;
    s.el.classList.toggle('swipe-call', s.dx > 0); s.el.classList.toggle('swipe-msg', s.dx < 0); s.el.classList.toggle('swipe-go', Math.abs(s.dx) > 95);
    s.el.firstElementChild.style.transform = `translateX(${s.dx}px)`;
  }, { passive: true });
  const end = (e) => {
    if (!s) return;
    const { el, dx, on } = s; s = null;
    if (!on) return;
    el.firstElementChild.style.transform = ''; el.classList.remove('swipe-call', 'swipe-msg', 'swipe-go');
    if (e.cancelable) e.preventDefault();      // کشیدن نباید ردیف را هم باز کند
    if (e.type === 'touchend' && Math.abs(dx) > 95) { if (dx > 0) info(el); else go('thread', { phone: el.dataset.k }); }
  };
  root.addEventListener('touchend', end);
  root.addEventListener('touchcancel', end);
}
swipeRows($('#calls-list'), '.rec', (el) => callBack(el.dataset.k, el.dataset.l));
swipeRows($('#people-list'), '.rec', (el) => callBack(el.dataset.k, ''));

// عنوان بزرگ که با پیمایش کوچک می‌شود، و جستجو پشت ذره‌بین
$$('.one > .scroll').forEach((m) => m.addEventListener('scroll', () => m.parentElement.classList.toggle('is-scrolled', m.scrollTop > 70), { passive: true }));
$$('[data-find]').forEach((b) => b.addEventListener('click', () => {
  const i = $('#' + b.dataset.find), box = i.closest('.search'), sc = box.parentElement;
  box.hidden = !box.hidden; sc.classList.toggle('is-find', !box.hidden);
  if (box.hidden) { i.value = ''; i.dispatchEvent(new Event('input')); i.blur(); } else i.focus();
}));

// ---------------------------------------------------------------- مخاطبین
function openPeople() { renderPeople(); loadPeople(); loadDir(); }
let openPersonRow = '';
function personRow(p, id, sub) {
  const k = p.numbers[0].key, open = openPersonRow === id;
  return `<div class="rec ${open ? 'is-open' : ''}" data-id="${esc(id)}" data-k="${esc(k)}"><button class="rec__top" type="button" aria-expanded="${open}">${avatarHtml(k, 'avatar--sm')}<span class="rec__main"><b>${esc(p.name)}</b></span></button>
    ${open ? `<div class="rec__more"><p>${sub || nf(k)}${p.numbers.length > 1 ? ` و ${toFaDigits(p.numbers.length - 1)} شماره دیگر` : ''}</p>${acts(k)}</div>` : ''}</div>`;
}
const letterOf = (p) => (/\p{L}/u.test(p.name[0] || '') ? p.name[0].toUpperCase().replace('ي', 'ی').replace('ك', 'ک').replace(/[أإآ]/, 'ا') : '#');
function renderPeople() {
  const q = $('#people-q').value.trim(), ql = q.toLowerCase(), qn = toEnDigits(q).replace(/[\s+-]/g, '').replace(/^98/, '0');
  const list = q ? people.filter((p) => p.name.toLowerCase().includes(ql) || (/^\d+$/.test(qn) && p.numbers.some((n) => n.key.includes(qn)))) : people;
  $('#people-count').textContent = people.length ? `${toFaDigits(people.length)} مخاطب` : '';
  const card = (title, rows) => `<h3 class="day" data-letter="${esc(title)}">${esc(title)}</h3><div class="ocard">${rows}</div>`;
  let out = '', letters = [];
  if (q) out = list.length ? card('نتایج', list.slice(0, 300).map((p) => personRow(p, 'q' + p.id)).join('')) : '';
  else {
    const fav = people.filter((p) => p.star), ext = sip.reg === 'registered' ? sipDir.filter((c) => !c.me) : [], by = new Map();
    if (fav.length) out += card('علاقه‌مندی‌ها', fav.map((p) => personRow(p, 'f' + p.id)).join(''));
    if (ext.length) out += card('داخلی‌ها', ext.map((c) => personRow({ name: c.label || c.name, numbers: [{ key: c.ext }] }, 'e' + c.ext, `داخلی ${toFaDigits(c.ext)} · ${c.online ? 'آنلاین' : 'آفلاین'}`)).join(''));
    for (const p of list.slice(0, 3000)) { const l = letterOf(p); if (!by.has(l)) by.set(l, []); by.get(l).push(personRow(p, 'p' + p.id)); }
    for (const [l, r] of by) out += card(l, r.join(''));
    letters = [...by.keys()];
  }
  $('#people-list').innerHTML = out || ($('#people-perm').hidden ? `<div class="empty"><p class="empty__title">${q ? 'مخاطبی پیدا نشد' : 'مخاطبی نیست'}</p></div>` : '');
  $('#people-rail').hidden = letters.length < 5;
  $('#people-rail').innerHTML = letters.map((l) => `<i>${esc(l)}</i>`).join('');
}
// نوار حروف کنار صفحه
for (const ev of ['touchstart', 'touchmove', 'click']) $('#people-rail').addEventListener(ev, (e) => {
  const t = e.touches ? e.touches[0] : e, r = $('#people-rail').getBoundingClientRect(), all = $$('#people-rail i');
  const l = all[Math.max(0, Math.min(all.length - 1, Math.floor((t.clientY - r.top) / r.height * all.length)))];
  const h = l && $$('#people-list [data-letter]').find((x) => x.dataset.letter === l.textContent);
  if (h) $('#people-scroll').scrollTop += h.getBoundingClientRect().top - $('#people-scroll').getBoundingClientRect().top;
}, { passive: true });
$('#people-q').addEventListener('input', renderPeople);
$('#people-add').addEventListener('click', () => openScreen('new', {}));
$('#people-list').addEventListener('click', (e) => {
  const b = e.target.closest('[data-act]'), r = e.target.closest('.rec');
  if (b) runAct(b);
  else if (r && e.target.closest('.rec__top')) { openPersonRow = openPersonRow === r.dataset.id ? '' : r.dataset.id; renderPeople(); }
});

// ---------------------------------------------------------------- یک مخاطب
function openPerson(key) {
  personKey = key;
  $('#person-body').scrollTop = 0;
  renderPerson();
  if (!people.length) loadPeople();
  if (!calls.length) loadCalls();
  book('blocked').then((r) => { blockedNums = (r.list || []).map((n) => keyOf(n)); if (topScreen() === 'person') renderPerson(); });
}
function renderPerson() {
  const p = personOf(personKey), ext = isExt(personKey), nums = p ? p.numbers : [{ key: personKey, type: ext ? 'داخلی' : 'شماره' }];
  const keys = new Set(nums.map((n) => n.key)), hist = calls.filter((c) => keys.has(c.key)).slice(0, 30), blocked = nums.every((n) => blockedNums.includes(n.key));
  const name = p ? p.name : whoIs(personKey);
  $('#person-title').textContent = p ? 'مخاطب' : ext ? 'داخلی' : 'شماره ناشناس';
  $('#person-star').hidden = !p;
  $('#person-star').innerHTML = PI.star;
  $('#person-star').classList.toggle('is-on', !!(p && p.star));
  const row = (a, icon, title, danger) => `<button class="row ${danger ? 'row--danger' : ''}" type="button" data-pa="${a}">${icon}<div class="row__main"><div class="row__title">${title}</div></div></button>`;
  $('#person-body').innerHTML = `<div class="person">${avatarHtml(personKey)}<h1>${esc(name)}</h1>${p || ext ? '' : '<p>در مخاطبین نیست</p>'}
      <div class="person__acts"><button type="button" data-pa="call">${ICON.phone}تماس</button>${ext ? '' : `<button type="button" data-pa="msg">${PI.msg}پیام</button>`}<button type="button" data-pa="line">${ICON.transfer}خط دیگر</button></div></div>
    <div class="card">${nums.map((n) => `<div class="num"><div class="row__main"><div class="row__title">${nf(n.key)}</div><div class="row__sub">${esc(n.type)}${blockedNums.includes(n.key) ? ' · مسدود' : ''}</div></div>
      ${ext ? '' : `<button class="log__call" type="button" data-nmsg="${esc(n.key)}" aria-label="پیام">${PI.msg}</button>`}<button class="log__call" type="button" data-ncall="${esc(n.key)}" aria-label="تماس">${ICON.phone}</button></div>`).join('')}</div>
    <h2 class="group">تماس‌های اخیر</h2><div class="card">${hist.map((c) => `<div class="num"><div class="row__main"><div class="row__title">${relDay(c.d)}</div>${callRow(c, 1)}</div></div>`).join('') || '<p class="help">تماسی ثبت نشده است</p>'}</div>
    ${ext ? '' : `<div class="card card--rows">${p ? row('edit', ICON.person, 'ویرایش مخاطب') + row('share', ICON.transfer, 'فرستادن مخاطب') : row('new', ICON.person, 'ساخت مخاطب جدید') + row('append', ICON.person, 'افزودن به مخاطب موجود')}
      ${row('copy', ICON.copy, 'کپی شماره')}${row('block', PI.no, blocked ? 'رفع مسدودی' : 'مسدود کردن', !blocked)}${p ? row('remove', ICON.trash, 'حذف مخاطب', true) : ''}</div>`}`;
}
function pickNumber(title, run) {
  const p = personOf(personKey);
  if (!p || p.numbers.length < 2) run(p ? p.numbers[0].key : personKey);
  else sheet({ title, actions: p.numbers.map((n) => ({ html: nf(n.key), sub: esc(n.type), run: () => run(n.key) })) });
}
$('#person-body').addEventListener('click', async (e) => {
  const b = e.target.closest('[data-pa],[data-ncall],[data-nmsg]');
  if (!b) return;
  if (b.dataset.ncall) { callBack(b.dataset.ncall, ''); return; }
  if (b.dataset.nmsg) { go('thread', { phone: b.dataset.nmsg }); return; }
  const p = personOf(personKey), a = b.dataset.pa;
  if (a === 'call') pickNumber('تماس با کدام شماره؟', (k) => callBack(k, ''));
  else if (a === 'line') pickNumber('تماس با کدام شماره؟', (k) => askCallLine(k, true));
  else if (a === 'msg') pickNumber('پیام به کدام شماره؟', (k) => go('thread', { phone: k }));
  else if (a === 'copy') pickNumber('کپی کدام شماره؟', (k) => copyText(dialForm(k)));
  else if (a === 'edit' || a === 'share') openScreen(a, { id: p.id, key: p.key });
  else if (a === 'new' || a === 'append') openScreen(a, { number: dialForm(personKey) });
  else if (a === 'block') toggleBlock((p ? p.numbers.map((n) => n.key) : [personKey]));
  else if (a === 'remove') {
    if (!await confirmDialog({ title: `حذف «${p.name}»؟`, text: 'از مخاطبین گوشی و حساب گوگل همگام‌شده هم پاک می‌شود. پیام‌ها و گزارش تماس می‌مانند.', ok: 'حذف', danger: true })) return;
    const r = await book('remove', { id: p.id, key: p.key });
    if (!r.ok) { snack('حذف نشد؛ اجازه مخاطبین لازم است'); return; }
    for (const n of p.numbers) delete state.names[n.key];
    people = people.filter((x) => x !== p); save(); goBack(); snack('حذف شد');
  }
});
$('#person-star').addEventListener('click', async () => {
  const p = personOf(personKey); if (!p) return;
  const r = await book('star', { id: p.id, on: !p.star });
  if (r.ok) { p.star = !p.star; renderPerson(); } else snack('ذخیره نشد؛ اجازه مخاطبین لازم است');
});
async function toggleBlock(keys) {
  const on = !keys.every((k) => blockedNums.includes(k));
  if (!ps.phoneApp && !(ps = await book('prefs')).phoneApp) { snack('مسدود کردن فقط وقتی کار می‌کند که nsms برنامه تلفن پیش‌فرض باشد'); return; }
  if (on && !await confirmDialog({ title: 'این شماره مسدود شود؟', text: 'تماس و پیامک سیم‌کارت از این شماره دیگر به این گوشی نمی‌رسد. تماس‌های SIP و خط API مسدود نمی‌شوند.', ok: 'مسدود کردن', danger: true })) return;
  let ok = true;
  for (const k of keys) ok = (await book('block', { number: dialForm(k), on })).ok && ok;
  const r = await book('blocked');
  blockedNums = (r.list || []).map((n) => keyOf(n));
  snack(ok ? (on ? 'مسدود شد' : 'رفع مسدودی شد') : 'انجام نشد');
  if (topScreen() === 'person') renderPerson(); else if (topScreen() === 'callset') renderCallSettings();
}

// ---------------------------------------------------------------- تنظیمات تماس
const QUICK = ['الان نمی‌توانم صحبت کنم، بعداً زنگ می‌زنم.', 'در جلسه‌ام، لطفاً پیام بدهید.', 'در راهم، چند دقیقه دیگر تماس می‌گیرم.', 'کاری داشتید پیام بدهید.'];
const quick = () => QUICK.map((q, i) => (state.settings.quick && state.settings.quick[i]) || q);
const FWD = [['21', 'همه تماس‌ها', 'گوشی اصلاً زنگ نمی‌خورد'], ['67', 'وقتی مشغولم', ''], ['61', 'وقتی جواب نمی‌دهم', ''], ['62', 'وقتی در دسترس نیستم', 'خاموش یا بدون آنتن']];
async function openCallSettings() {
  renderCallSettings();
  const [a, b] = await Promise.all([book('prefs'), book('blocked')]);
  ps = a; blockedNums = (b.list || []).map((n) => keyOf(n));
  if (ps.version) $('#app-version').textContent = toFaDigits(ps.version).replace(/\./g, '٫');
  if (topScreen() === 'callset') renderCallSettings();
}
function renderCallSettings() {
  if (!sims.some((s) => s.subId === codeSub)) codeSub = sims[0] ? sims[0].subId : -1;
  const row = (a, title, sub, end) => `<button class="row" type="button" data-cs="${a}"><div class="row__main"><div class="row__title">${title}</div>${sub ? `<div class="row__sub">${sub}</div>` : ''}</div>${end ? `<span class="row__end">${end}</span>` : ''}</button>`;
  const sw = (k, title, sub, on, off) => `<label class="switch-row"><span><b>${title}</b><small>${sub}</small></span><input type="checkbox" class="switch" data-sw="${k}" ${on ? 'checked' : ''} ${off ? 'disabled' : ''}></label>`;
  const no = ps.phoneApp === false, lines = callLines();
  $('#callset-body').innerHTML = `
    <div class="card card--rows">${row('app', 'برنامه تلفن پیش‌فرض', ps.phoneApp ? 'صفحه تماس، مسدودسازی و رد با پیام از nsms است' : 'برای صفحه تماس، مسدودسازی و رد با پیام لازم است', ps.phoneApp ? 'nsms' : 'انتخاب')}
      ${ps.fullScreen === false ? row('fullscreen', 'نمایش تماس روی قفل صفحه', 'اجازه داده نشده؛ لمس کنید', 'خاموش') : ''}</div>
    <h2 class="group">سیم و خط پیش‌فرض تماس</h2>
    <div class="card"><div class="field-label field-label--first">تماس از شماره‌گیر، مخاطبین و پیام‌ها با</div><div class="seg" id="cs-line">
      ${[['', 'هر بار بپرس'], ...lines.map((l) => [l, lineName(l)])].map(([l, t]) => `<button class="chip ${(lines.includes(state.settings.callLine) ? state.settings.callLine : '') === l ? 'is-on' : ''}" type="button" data-cl="${esc(l)}">${l ? lineBadge(l) + ' ' : ''}${esc(t)}</button>`).join('')}</div>
      <p class="help">با انتخاب یک خط، شماره‌گیر فقط یک دکمه تماس دارد. برای یک تماس با خط دیگر، دکمه تماس را نگه دارید.</p></div>
    <h2 class="group">زنگ و صدا</h2>
    <div class="card card--rows">${row('sound', 'زنگ، لرزش و بلندی صدا', 'در تنظیمات گوشی')}${row('notif', 'اعلان‌های nsms', 'زنگ تماس، تماس جاری و پیام‌ها')}</div>
    <div class="card">${sw('keyTone', 'صدای کلیدهای شماره‌گیر', 'در حالت بی‌صدا پخش نمی‌شود', state.settings.keyTone !== false)}</div>
    <h2 class="group">رد و مسدود کردن</h2>
    <div class="card">${sw('rejectHidden', 'رد شماره‌های پنهان', 'تماس بدون شماره زنگ نمی‌خورد', ps.rejectHidden, no)}
      ${sw('silenceUnknown', 'زنگ نخوردن شماره‌های ناشناس', 'هر شماره‌ای که در مخاطبین نیست، بی‌صدا می‌آید و در گزارش می‌ماند', ps.silenceUnknown, no)}</div>
    <div class="card card--rows">${row('blocked', 'شماره‌های مسدود', no ? 'فقط وقتی nsms برنامه تلفن پیش‌فرض است' : '', toFaDigits(blockedNums.length))}</div>
    <h2 class="group">پیام‌های آماده برای رد تماس</h2>
    <div class="card card--rows">${quick().map((q, i) => row('quick:' + i, esc(q))).join('')}</div>
    <h2 class="group">سرویس‌های اپراتور</h2>
    ${sims.length ? `<div class="card">${sims.length > 1 ? `<div class="seg" id="cs-sim">${sims.map((s) => `<button class="chip ${s.subId === codeSub ? 'is-on' : ''}" type="button" data-csim="${s.subId}">${lineBadge('sim:' + s.subId)} ${esc(s.carrier || lineName('sim:' + s.subId))}</button>`).join('')}</div>` : ''}
      <p class="help">این تنظیمات روی خود سیم‌کارت و نزد اپراتور ذخیره می‌شود. هر بار اندروید پاسخ اپراتور را نشان می‌دهد.</p></div>
    <div class="card card--rows">${FWD.map(([c, t, s]) => row('fwd:' + c, 'انتقال: ' + t, s)).join('')}${row('fwdoff', 'لغو همه انتقال‌ها')}</div>
    <div class="card card--rows">${row('wait', 'انتظار تماس', 'خبر دادن تماس دوم هنگام مکالمه')}${row('clir', 'نمایش شماره من', 'برای کسانی که به آن‌ها زنگ می‌زنید')}${row('operator', 'تنظیمات تماس خود گوشی')}${row('sims', 'سیم پیش‌فرض گوشی و حساب‌های تماس')}</div>` : '<div class="card"><p class="help">سیم‌کارتی در این گوشی پیدا نشد.</p></div>'}
    <h2 class="group">خط SIP</h2><div class="card card--rows"><button class="row" type="button" data-go="voicemail"><div class="row__main"><div class="row__title">پیام‌گیر صوتی</div><div class="row__sub">تماس‌های سیم‌کارت و SIP، روی همین گوشی</div></div></button><button class="row" type="button" data-go="sip"><div class="row__main"><div class="row__title">حساب SIP و پل به سیم‌کارت</div></div></button></div>`;
}
async function runCode(code, sub) {
  const r = await book('code', { code, sub: sub == null ? codeSub : sub });
  if (r.code !== 0) snack(r.code === -2 ? 'اجازه تماس داده نشده' : 'این کد اجرا نشد');
}
async function setLocalPref(k, v) { ps = { ...ps, ...await book('prefs', { [k]: v }) }; renderCallSettings(); }
function codeSheet(title, text, items) { sheet({ title, text, actions: items.map(([label, code]) => ({ label, run: typeof code === 'function' ? code : () => runCode(code) })) }); }
$('#callset-body').addEventListener('change', (e) => {
  const k = e.target.dataset.sw;
  if (k === 'keyTone') { state.settings.keyTone = e.target.checked; save(); } else if (k) setLocalPref(k, e.target.checked);
});
$('#callset-body').addEventListener('click', async (e) => {
  const l = e.target.closest('[data-cl]'), s = e.target.closest('[data-csim]'), b = e.target.closest('[data-cs]');
  if (l) { state.settings.callLine = l.dataset.cl; save(); renderCallSettings(); return; }
  if (s) { codeSub = Number(s.dataset.csim); renderCallSettings(); return; }
  if (!b) return;
  const [a, x] = b.dataset.cs.split(':');
  if (a === 'app') { if (ps.phoneApp) snack('برای تغییر: تنظیمات گوشی، برنامه‌ها، برنامه‌های پیش‌فرض، تلفن'); else native.requestPhoneApp(); }
  else if (['sound', 'notif', 'fullscreen', 'sims', 'operator'].includes(a)) openScreen(a);
  else if (a === 'blocked') blockedSheet();
  else if (a === 'quick') {
    const v = await askText({ title: 'پیام آماده', value: quick()[x], ok: 'ذخیره', text: 'خالی = متن اولیه' });
    if (v === null) return;
    state.settings.quick = quick(); state.settings.quick[x] = v; save(true); renderCallSettings();
  } else if (a === 'fwd') {
    const f = FWD.find((i) => i[0] === x);
    codeSheet('انتقال: ' + f[1], 'تماس‌های منتقل‌شده ممکن است هزینه داشته باشد.', [['روشن کردن…', async () => {
      const v = await askText({ title: 'انتقال به کدام شماره؟', ok: 'روشن کردن', placeholder: '09xxxxxxxxx', ltr: true, tel: true });
      if (v === null) return;
      const n = toEnDigits(v).replace(/[\s()-]/g, '');
      if (!/^\+?\d{3,15}$/.test(n)) { snack('شماره معتبر نیست'); return; }
      runCode(`**${x}*${n}#`);
    }], ['خاموش کردن', `##${x}#`], ['وضعیت فعلی', `*#${x}#`]]);
  } else if (a === 'fwdoff') { if (await confirmDialog({ title: 'لغو همه انتقال‌ها؟', text: 'همه انتقال تماس‌های این سیم خاموش می‌شود.', ok: 'لغو همه' })) runCode('##002#'); }
  else if (a === 'wait') codeSheet('انتظار تماس', '', [['روشن کردن', '*43#'], ['خاموش کردن', '#43#'], ['وضعیت فعلی', '*#43#']]);
  else if (a === 'clir') codeSheet('نمایش شماره من', 'بعضی اپراتورها اجازه پنهان کردن شماره را نمی‌دهند.', [['شماره‌ام دیده شود', '#31#'], ['شماره‌ام پنهان باشد', '*31#'], ['وضعیت فعلی', '*#31#']]);
});
function blockedSheet() {
  sheet({ title: 'شماره‌های مسدود', text: blockedNums.length ? 'برای رفع مسدودی لمس کنید' : 'شماره‌ای مسدود نیست', actions: [
    ...blockedNums.map((k) => ({ html: esc(whoIs(k)), sub: state.names[k] ? nf(k) : '', run: () => toggleBlock([k]) })),
    { label: 'افزودن شماره…', run: async () => {
      const v = await askText({ title: 'مسدود کردن شماره', ok: 'ادامه', placeholder: '09xxxxxxxxx', ltr: true, tel: true });
      if (v === null) return;
      seePlus(v);
      const k = keyOf(v);
      if (!/^\d{3,15}$/.test(k)) snack('شماره معتبر نیست'); else if (blockedNums.includes(k)) snack('از قبل مسدود است'); else toggleBlock([k]);
    } }] });
}
// ---------------------------------------------------------------- به‌روزرسانی
let upd = {}, updBusy = false;
function renderUpdate() {
  const v = upd.name ? LTR(toFaDigits(upd.name)) : '';
  $('#upd-sub').textContent = updBusy ? 'صبر کنید…' : { latest: 'آخرین نسخه نصب است', available: `نسخه ${v} آماده است؛ برای نصب لمس کنید`, busy: 'بعد از پایان تماس دوباره لمس کنید',
    installing: 'نصب شد؛ برنامه دوباره باز می‌شود', asking: 'در پنجره اندروید «نصب» را بزنید', failed: `نصب نشد${upd.why ? ': ' + upd.why : ''}`, none: 'نسخه‌ای روی سرور پیدا نشد' }[upd.state] || 'برای بررسی لمس کنید';
}
async function runUpdate(install) {
  if (updBusy) return;
  updBusy = true; renderUpdate();
  try { upd = await book('update', { install }); } finally { updBusy = false; renderUpdate(); }
}
async function openUpdate() {
  runUpdate(false);
  ps = { ...ps, ...await book('prefs') };
  $('#upd-auto').checked = ps.autoUpdate !== false;
  if (ps.version) $('#app-version').textContent = toFaDigits(ps.version).replace(/\./g, '٫');
}
$('#upd').addEventListener('click', () => runUpdate(['available', 'busy', 'failed'].includes(upd.state)));
$('#upd-auto').addEventListener('change', (e) => book('prefs', { autoUpdate: e.target.checked }));

// ---------------------------------------------------------------- پیام‌گیر صوتی
let vm = { mode: '', seconds: 20, messages: [] }, vmBusy = '', vmPlay = { id: '', audio: null }, vmRec = 0;
const VM_MODES = [['', 'خاموش'], ['phone', 'روشن']];
const VM_HELP = { '': 'اگر جواب ندهید، تماس فقط در گزارش می‌ماند.',
  phone: 'گوشی خودش جواب می‌دهد و پیام فقط روی همین گوشی می‌ماند. گوشی باید روشن باشد و برای تماس SIP به خط وصل.' };
const vmCall = async (op, a) => { try { return await callNative('voicemail', op, JSON.stringify(a || {})) || {}; } catch (e) { return {}; } };
const vmKey = (m) => 'p:' + m.id;
async function openVoicemail() { renderVoicemail(); takeVm(await vmCall('list')); }
function takeVm(r) {
  if (r.ok) vm = r;
  if (topScreen() === 'voicemail') renderVoicemail();
  return !!r.ok;
}
function closeVoicemail() { stopVm(); if (vmRec) { vmRec = 0; vmCall('greetStop', { keep: false }); } }
function stopVm() { if (vmPlay.audio) vmPlay.audio.pause(); vmPlay = { id: '', audio: null }; }
function renderVoicemail() {
  const chip = (on, attr, t) => `<button class="chip ${on ? 'is-on' : ''}" type="button" aria-pressed="${on}" ${attr} ${vmBusy ? 'disabled' : ''}>${t}</button>`;
  const play = (id) => `data-vp="${esc(id)}" aria-label="${vmPlay.id === id ? 'توقف' : 'پخش'}">${vmPlay.id === id ? ICON.pause : PI.play}`;
  const sw = (k, title, sub, on) => `<label class="switch-row"><span><b>${title}</b><small>${sub}</small></span><input type="checkbox" class="switch" data-vsw="${k}" ${on ? 'checked' : ''} ${vmBusy ? 'disabled' : ''}></label>`;
  const list = [...(vm.messages || [])].sort((a, b) => b.ts - a.ts);
  $('#vm-body').innerHTML = `
    <div class="card"><div class="field-label field-label--first">وقتی جواب نمی‌دهم</div>
      <div class="seg" id="vm-mode">${VM_MODES.map(([k, t]) => chip(vm.mode === k, `data-vm="${k}"`, t)).join('')}</div><p class="help">${VM_HELP[vm.mode] || ''}</p>
      ${vm.mode ? `<div class="field-label">بعد از چند ثانیه زنگ</div><div class="seg">${[10, 15, 20, 30, 40].map((s) => chip(vm.seconds === s, `data-vs="${s}"`, toFaDigits(s))).join('')}</div>` : ''}
      ${vm.mode ? sw('sim', 'تماس‌های سیم‌کارت', vm.helper === false ? 'کمک‌برنامه صدا الان روشن نیست؛ تا روشن نشود فقط تماس‌های SIP پیام می‌گیرند' : 'خطش گرفته می‌شود و پیام همین‌جا می‌ماند', vm.sim) : ''}
      ${sw('share', 'سرور بتواند پیام‌ها را بخواند', 'فقط وقتی در پنل مدیریت خواسته شود، و وقتی «گوشی دیگر» روی این گوشی روشن است. چیزی روی سرور نمی‌ماند', vm.share)}</div>
    <h2 class="group">متن خوشامد</h2>
    <div class="card"><p class="help vm__note">${vmRec ? `در حال ضبط: <span id="vm-time">${toFaDigits(0)}</span> از ${toFaDigits(30)} ثانیه` : vm.greeting ? 'صدای خودتان پیش از بوق پخش می‌شود.' : 'ضبط نشده؛ فقط بوق پخش می‌شود.'}</p>
      <div class="seg">${vmRec ? chip(true, 'data-vg="stop"', 'پایان و ذخیره') + chip(false, 'data-vg="cancel"', 'لغو') : chip(false, 'data-vg="start"', vm.greeting ? 'ضبط دوباره' : 'ضبط') + (vm.greeting ? chip(vmPlay.id === 'p:greeting', 'data-vp="p:greeting"', vmPlay.id === 'p:greeting' ? 'توقف' : 'پخش') + chip(false, 'data-vg="remove"', 'حذف') : '')}</div></div>
    <h2 class="group">پیام‌ها</h2>
    ${list.length ? `<div class="card card--rows">${list.map((m) => { const k = keyOf(m.from), id = vmKey(m); return `<div class="vm" data-id="${esc(id)}"><button class="icon-btn vm__play" type="button" ${play(id)}</button>
      <div class="vm__main"><b>${esc(whoIs(k))}</b><small>${relDay(m.ts)} ${hm(m.ts)} · ${dur(m.seconds)}</small></div>
      ${k ? `<button class="icon-btn" type="button" data-vc="${esc(k)}" aria-label="تماس با ${esc(whoIs(k))}">${ICON.phone}</button>` : ''}<button class="icon-btn" type="button" data-vd="${esc(id)}" aria-label="حذف پیام">${ICON.trash}</button></div>`; }).join('')}</div>`
    : '<div class="empty"><p class="empty__title">پیامی نیست</p></div>'}`;
}
async function setVm(change) {
  if (vmBusy) return;
  vmBusy = 'set'; renderVoicemail();
  const r = await vmCall('set', change);
  vmBusy = '';
  if (!takeVm(r)) { renderVoicemail(); snack('ذخیره نشد'); }
}
async function playVm(id) {
  const same = vmPlay.id === id;
  stopVm();
  if (!same) {
    const me = vmPlay = { id, audio: null };
    renderVoicemail();
    const r = await vmCall('sound', { id: id.slice(2) });
    if (vmPlay !== me) return;
    if (!r.audio) { stopVm(); snack('صدا خوانده نشد'); } else {
      me.audio = new Audio('data:audio/wav;base64,' + r.audio);
      me.audio.onended = () => { if (vmPlay === me) { stopVm(); renderVoicemail(); } };
      me.audio.play().catch(() => { if (vmPlay === me) { stopVm(); renderVoicemail(); snack('پخش نشد'); } });
    }
  }
  renderVoicemail();
}
async function greetVm(op) {
  if (op === 'start') {
    stopVm();
    if (!(await callNative('requestMic')).granted) { snack('برای ضبط، اجازهٔ میکروفون لازم است'); return; }
    if (!(await vmCall('greetStart')).ok) { snack('ضبط شروع نشد؛ شاید تماسی در جریان است'); return; }
    vmRec = Date.now(); renderVoicemail();
    return;
  }
  if (op === 'remove') { if (!await confirmDialog({ title: 'متن خوشامد حذف شود؟', ok: 'حذف', danger: true })) return; stopVm(); takeVm(await vmCall('greetRemove')); return; }
  if (!vmRec) return;
  vmRec = 0;
  const r = await vmCall('greetStop', { keep: op === 'stop' });
  if (!takeVm(r)) { renderVoicemail(); if (op === 'stop') snack('ذخیره نشد؛ دست‌کم یک ثانیه صحبت کنید'); }
}
setInterval(() => {
  if (!vmRec) return;
  const s = Math.floor((Date.now() - vmRec) / 1000), el = $('#vm-time');
  if (el) el.textContent = toFaDigits(Math.min(30, s));
  if (s >= 30) greetVm('stop');
}, 500);
$('#vm-body').addEventListener('change', (e) => { const k = e.target.dataset.vsw; if (k) setVm({ [k]: e.target.checked }); });
$('#vm-body').addEventListener('click', async (e) => {
  const b = e.target.closest('button');
  if (!b) return;
  const d = b.dataset;
  if (d.vm != null) { if (d.vm !== vm.mode) setVm({ mode: d.vm }); }
  else if (d.vs) setVm({ seconds: Number(d.vs) });
  else if (d.vg) greetVm(d.vg);
  else if (d.vp) playVm(d.vp);
  else if (d.vc) callBack(d.vc, '');
  else if (d.vd && await confirmDialog({ title: 'این پیام حذف شود؟', text: 'برنمی‌گردد.', ok: 'حذف', danger: true })) {
    if (vmPlay.id === d.vd) stopVm();
    if (!takeVm(await vmCall('remove', { id: d.vd.slice(2) }))) snack('حذف نشد');
  }
});

// صفحه تماس: رد با پیام آماده
function askQuick() {
  sheet({ title: 'رد با پیام', actions: quick().map((q) => ({ label: q, run: async () => {
    const r = await callNative('callControl', 'rejectWith:' + q);
    if (!r.ok) snack('انجام نشد');
  } })) });
}

if (!CALL_PAGE) {
  const onSip = window.__nsms.sip;
  let talking = false;
  window.__nsms.sip = (o) => {
    onSip(o);
    const now = !!(call && call.sip);
    if (talking && !now) setTimeout(loadCalls, 400);      // تماس SIP تمام شد و در گزارش نشست
    talking = now;
  };
  loadCalls();
  setTimeout(loadPeople, 600);
}
