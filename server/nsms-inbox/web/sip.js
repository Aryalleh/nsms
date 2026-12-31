// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
// SIP over WebSocket with WebRTC sound, for Asterisk. No DOM here: WebSocket, RTCPeerConnection and the microphone are given by the caller.
// Phone events (on): state(text), call(Call) for an incoming call, log(text). Call events: change(state), end(status), track(event)
// States of a call: calling, ringing, early, incoming, up, done

const rnd = (n = 8) => [...crypto.getRandomValues(new Uint8Array(n))].map((b) => b.toString(16).padStart(2, '0')).join('');
const branch = () => 'z9hG4bK' + rnd();
const bytes = (s) => new TextEncoder().encode(s);

export function md5(text) {
  const src = bytes(text), n = ((src.length + 8 >> 6) + 1) * 16, w = new Uint32Array(n), rol = (x, c) => x << c | x >>> 32 - c;
  src.forEach((b, i) => { w[i >> 2] |= b << i % 4 * 8; });
  w[src.length >> 2] |= 128 << src.length % 4 * 8; w[n - 2] = src.length * 8;
  const S = [[7, 12, 17, 22], [5, 9, 14, 20], [4, 11, 16, 23], [6, 10, 15, 21]], st = [0x67452301, 0xefcdab89, 0x98badcfe, 0x10325476];
  for (let o = 0; o < n; o += 16) {
    let [a, b, c, d] = st;
    for (let i = 0; i < 64; i++) {
      const r = i >> 4, f = [b & c | ~b & d, d & b | ~d & c, b ^ c ^ d, c ^ (b | ~d)][r], g = [i, 5 * i + 1, 3 * i + 5, 7 * i][r] % 16;
      const t = b + rol(a + f + Math.floor(Math.abs(Math.sin(i + 1)) * 2 ** 32) + w[o + g] | 0, S[r][i % 4]) | 0;
      a = d; d = c; c = b; b = t;
    }
    [a, b, c, d].forEach((x, i) => { st[i] = st[i] + x | 0; });
  }
  return st.map((x) => [0, 8, 16, 24].map((s) => (x >>> s & 255).toString(16).padStart(2, '0')).join('')).join('');
}

export function parse(raw) {
  const cut = raw.indexOf('\r\n\r\n'), body = cut < 0 ? '' : raw.slice(cut + 4), headers = {};
  const [start, ...lines] = (cut < 0 ? raw : raw.slice(0, cut)).replace(/\r\n[ \t]+/g, ' ').split('\r\n');
  const SHORT = { v: 'via', f: 'from', t: 'to', i: 'call-id', m: 'contact', l: 'content-length', c: 'content-type' };
  for (const l of lines) {
    const i = l.indexOf(':'), k = l.slice(0, i).trim().toLowerCase();
    if (i > 0) (headers[SHORT[k] || k] ||= []).push(l.slice(i + 1).trim());
  }
  const s = /^SIP\/2\.0 (\d{3}) ?(.*)$/.exec(start), r = /^([A-Z]+) (\S+) SIP\/2\.0$/.exec(start);
  if (!s && !r) return null;
  const m = { headers, body, h: (k) => (headers[k] || [''])[0], all: (k) => headers[k] || [], ...(s ? { status: +s[1], reason: s[2] } : { method: r[1], uri: r[2] }) };
  [m.cseq, m.cseqMethod] = m.h('cseq').split(/\s+/);
  return m;
}

function build(start, headers, body = '') {
  const out = [start];
  for (const [k, v] of Object.entries(headers)) for (const x of Array.isArray(v) ? v : [v]) if (x) out.push(`${k}: ${x}`);
  out.push('Content-Length: ' + bytes(body).length, '', body);
  return out.join('\r\n');
}
const uriOf = (v) => /<([^>]+)>/.exec(v)?.[1] || v.split(';')[0].trim();
const routes = (m) => m.all('record-route').flatMap((v) => v.split(/,(?=\s*<)/)).map((v) => v.trim());

export class Phone {
  constructor(o) { Object.assign(this, { on: () => {}, calls: new Map(), state: 'off', wait: 1, instance: rnd(16) }, o); }

  set(s) { if (this.state !== s) { this.state = s; this.on('state', s); } }
  log(...a) { this.on('log', a.join(' ')); }

  start() {
    if (this.ws) return;
    clearTimeout(this.retry); this.wanted = true; this.set('connecting');
    this.via = rnd(6) + '.invalid'; this.reg = { id: rnd(12), tag: rnd(6), seq: 0 }; this.auth = null;
    const ws = this.ws = new this.WebSocket(this.url, 'sip'), late = setTimeout(() => this.lost(ws, 'no answer'), 12000);
    ws.onopen = () => { this.log('socket open'); this.register(); };
    ws.onmessage = (e) => { if (ws === this.ws) this.receive(String(e.data)).catch((x) => this.log('message failed:', x.message)); };
    ws.onclose = (e) => this.lost(ws, 'closed ' + (e?.code || ''));
    ws.onerror = () => {};
    this.late = late;
  }

  lost(ws, why) {
    if (ws !== this.ws) return;
    clearTimeout(this.late); clearTimeout(this.again);
    this.ws = null; ws.onclose = null; ws.close();
    this.log('socket', why);
    for (const c of [...this.calls.values()]) if (c.state !== 'up') c.finish(503);
    if (!this.wanted) return this.set('off');
    this.set('offline');
    this.retry = setTimeout(() => this.start(), this.wait * 1000); this.wait = Math.min(this.wait * 2, 30);
  }

  /** sign off, so that the server sends a notification for the next call */
  stop() {
    this.wanted = false; clearTimeout(this.retry); clearTimeout(this.again); clearTimeout(this.late);
    const ws = this.ws;
    if (ws) { if (this.state === 'ready') this.register(0); this.ws = null; ws.onclose = null; setTimeout(() => ws.close(), 300); }
    this.set('off');
  }

  send(text) { if (this.ws?.readyState === 1) this.ws.send(text); }
  get contact() { return `<sip:${this.user}@${this.via};transport=ws>`; }
  get aor() { return `<sip:${this.user}@${this.host}>`; }

  digest(method, uri, m) {
    const v = m.h('www-authenticate') || m.h('proxy-authenticate'), get = (k) => new RegExp(`\\b${k}="?([^",]+)"?`, 'i').exec(v)?.[1] || '';
    const realm = get('realm'), nonce = get('nonce'), cn = rnd(), a1 = md5(`${this.user}:${realm}:${this.pass}`), a2 = md5(`${method}:${uri}`), qop = /auth/.test(get('qop'));
    const res = qop ? md5([a1, nonce, '00000001', cn, 'auth', a2].join(':')) : md5([a1, nonce, a2].join(':')), op = get('opaque');
    return { [m.status === 407 ? 'Proxy-Authorization' : 'Authorization']: `Digest username="${this.user}", realm="${realm}", nonce="${nonce}", uri="${uri}", response="${res}", algorithm=MD5${op ? `, opaque="${op}"` : ''}${qop ? `, qop=auth, nc=00000001, cnonce="${cn}"` : ''}` };
  }

  register(expires = 300, auth = {}) {
    this.expires = expires;
    this.send(build(`REGISTER sip:${this.host} SIP/2.0`, { Via: `SIP/2.0/WSS ${this.via};branch=${branch()}`, 'Max-Forwards': 70, To: this.aor, From: `${this.aor};tag=${this.reg.tag}`, 'Call-ID': this.reg.id,
      CSeq: `${this.reg.seq += 1} REGISTER`, Contact: this.contact, Expires: String(expires), ...auth, 'User-Agent': 'nsms-web' }));
  }

  reply(req, status, reason, tag = '', extra = {}, body = '') {
    const to = req.h('to');
    this.send(build(`SIP/2.0 ${status} ${reason}`, { Via: req.all('via'), From: req.h('from'), To: tag && !/;tag=/i.test(to) ? `${to};tag=${tag}` : to, 'Call-ID': req.h('call-id'), CSeq: req.h('cseq'),
      'Record-Route': status > 100 && status < 300 ? req.all('record-route') : [], ...extra }, body));
  }

  async receive(raw) {
    const m = parse(raw), id = m?.h('call-id');
    if (!m) return;
    if (m.status && id === this.reg.id) {
      if (m.status < 200) return;
      if (m.status === 401 || m.status === 407) {
        if (this.reg.tried === m.h('www-authenticate') || this.reg.fails > 2) { this.wanted = false; this.set('refused'); return this.lost(this.ws, 'login refused'); }
        this.reg.tried = m.h('www-authenticate'); this.reg.fails = (this.reg.fails || 0) + 1;
        return this.register(this.expires, this.digest('REGISTER', `sip:${this.host}`, m));
      }
      if (m.status >= 300) return this.lost(this.ws, 'registration ' + m.status);
      this.reg.fails = 0;
      if (!this.expires) return;
      clearTimeout(this.late); this.wait = 1; this.set('ready');
      clearTimeout(this.again); this.again = setTimeout(() => this.register(), 120000);
      return;
    }
    const c = this.calls.get(id);
    if (c) return c.receive(m);
    if (m.status || m.method === 'ACK') return;
    if (m.method === 'INVITE') {
      if ([...this.calls.values()].some((x) => x.state !== 'done')) return this.reply(m, 486, 'Busy Here', rnd(4));
      const n = new Call(this, id);
      this.calls.set(id, n); n.ring(m); this.on('call', n);
      return;
    }
    this.reply(m, ...(m.method === 'OPTIONS' || m.method === 'NOTIFY' ? [200, 'OK'] : m.method === 'BYE' || m.method === 'CANCEL' ? [481, 'No Such Call'] : [405, 'Method Not Allowed']), rnd(4));
  }

  /** number, or number*line */
  call(number) { const c = new Call(this, rnd(12)); this.calls.set(c.id, c); c.dial(number); return c; }
}

export class Call {
  constructor(phone, id) { Object.assign(this, { phone, id, tag: rnd(6), state: 'new', cseq: 1, route: [], on: () => {} }); }

  set(s) { if (this.state !== s && this.state !== 'done') { this.state = s; this.on('change', s); } }
  get via() { return `SIP/2.0/WSS ${this.phone.via};branch=`; }

  async sound(stream) {
    this.stream = stream || await this.phone.getMedia();
    if (this.state === 'done') { this.stream.getTracks().forEach((t) => t.stop()); throw new Error('call is over'); }
    const pc = this.pc = this.phone.newPeer();
    pc.ontrack = (e) => this.on('track', e);
    pc.onconnectionstatechange = () => { this.phone.log('sound', pc.connectionState); if (pc.connectionState === 'failed') this.hangup(); };
    return pc;
  }
  tracks() { for (const t of this.stream.getTracks()) this.pc.addTrack(t, this.stream); }

  async local(d) {
    await this.pc.setLocalDescription(d);
    if (this.pc.iceGatheringState !== 'complete') await new Promise((ok) => {
      const t = setTimeout(ok, 1200);
      this.pc.onicegatheringstatechange = () => { if (this.pc.iceGatheringState === 'complete') { clearTimeout(t); ok(); } };
    });
    return this.pc.localDescription.sdp;
  }

  // ---- we call
  async dial(number) {
    this.number = number.split('*')[0]; this.uri = this.target = `sip:${number}@${this.phone.host}`; this.peer = `<${this.uri}>`; this.self = `${this.phone.aor};tag=${this.tag}`;
    this.set('calling');
    try {
      const pc = await this.sound(); this.tracks();
      this.sdp = await this.local(await pc.createOffer());
    } catch (e) { this.error = e; this.phone.log('cannot call:', e.name, e.message); return this.finish(0); }
    if (this.state === 'calling') this.invite();
  }
  invite(auth = {}) {
    this.branch = branch(); this.heard = false;
    this.phone.send(build(`INVITE ${this.uri} SIP/2.0`, { Via: this.via + this.branch, 'Max-Forwards': 70, To: this.peer, From: this.self, 'Call-ID': this.id, CSeq: `${this.icseq = this.cseq} INVITE`,
      Contact: this.phone.contact, Allow: 'INVITE, ACK, BYE, CANCEL, OPTIONS, UPDATE', ...auth, 'User-Agent': 'nsms-web', 'Content-Type': 'application/sdp' }, this.sdp));
  }
  request(method, cseq, br, to = this.peer, extra = {}, uri = this.target) {
    this.phone.send(build(`${method} ${uri} SIP/2.0`, { Via: this.via + br, Route: uri === this.uri ? [] : this.route, 'Max-Forwards': 70, To: to, From: this.self, 'Call-ID': this.id, CSeq: `${cseq} ${method}`, ...extra }));
  }

  // ---- we are called
  ring(req) {
    this.req = req; this.cseq = 0;
    const from = req.h('from');
    this.number = /sip:([^@;>]+)@/.exec(from)?.[1] || ''; this.name = /^"([^"]*)"/.exec(from)?.[1] || '';
    this.self = `${req.h('to')};tag=${this.tag}`; this.peer = from; this.target = uriOf(req.h('contact')); this.route = routes(req);
    this.phone.reply(req, 180, 'Ringing', this.tag, { Contact: this.phone.contact });
    this.set('incoming');
  }
  async answer() {
    if (this.state !== 'incoming' || this.busy) return;
    this.busy = true;
    try {
      const pc = await this.sound();
      await pc.setRemoteDescription({ type: 'offer', sdp: this.req.body });
      this.tracks();
      this.sdp = await this.local(await pc.createAnswer());
    } catch (e) {
      if (this.state === 'done') return;
      this.error = e; this.phone.log('cannot answer:', e.name, e.message); this.phone.reply(this.req, 480, 'Temporarily Unavailable', this.tag); return this.finish(0);
    }
    if (this.state !== 'incoming') return;
    this.phone.reply(this.req, 200, 'OK', this.tag, { Contact: this.phone.contact, 'Content-Type': 'application/sdp' }, this.sdp);
    this.set('up');
  }

  async receive(m) {
    if (m.status) {
      if (m.cseqMethod === 'BYE' && (m.status === 401 || m.status === 407) && !this.byeAuth) {
        this.byeAuth = true;
        return this.request('BYE', this.cseq += 1, branch(), this.peer, this.phone.digest('BYE', this.target, m));
      }
      if (m.cseqMethod !== 'INVITE' || +m.cseq !== this.icseq) return;
      if (m.status < 200) {
        this.heard = true;
        if (this.state === 'cancel') return this.cancel();
        if (this.state === 'done') return;
        if (m.body) { await this.remote(m.body); this.set('early'); } else if (m.status === 180 && this.state === 'calling') this.set('ringing');
        return;
      }
      if (m.status < 300) {
        this.peer = m.h('to'); this.target = uriOf(m.h('contact')) || this.target; this.route = routes(m).reverse();
        this.request('ACK', this.icseq, branch());
        if (this.state === 'up') return;
        if (this.state === 'cancel' || this.state === 'done') { this.request('BYE', this.cseq += 1, branch()); return this.finish(487); }
        try { await this.remote(m.body); } catch (e) { this.phone.log('answer refused:', e.message); this.request('BYE', this.cseq += 1, branch()); return this.finish(488); }
        return this.set('up');
      }
      this.request('ACK', this.icseq, this.branch, m.h('to'), {}, this.uri);
      if ((m.status === 401 || m.status === 407) && !this.authed && this.state === 'calling') { this.authed = true; this.cseq += 1; return this.invite(this.phone.digest('INVITE', this.uri, m)); }
      return this.finish(m.status);
    }
    if (m.method === 'ACK') return;
    if (m.method === 'CANCEL') {
      this.phone.reply(m, 200, 'OK', this.tag);
      if (this.state === 'incoming') { this.phone.reply(this.req, 487, 'Request Terminated', this.tag); this.finish(487); }
      return;
    }
    if (m.method === 'BYE') { this.phone.reply(m, 200, 'OK', this.tag); return this.finish(200); }
    if ((m.method === 'INVITE' || m.method === 'UPDATE') && m.body && this.state === 'up') {
      await this.pc.setRemoteDescription({ type: 'offer', sdp: m.body });
      return this.phone.reply(m, 200, 'OK', this.tag, { Contact: this.phone.contact, 'Content-Type': 'application/sdp' }, await this.local(await this.pc.createAnswer()));
    }
    if (m.method === 'INVITE') return m.h('cseq') === this.req?.h('cseq') ? undefined : this.phone.reply(m, 488, 'Not Acceptable Here', this.tag);
    this.phone.reply(m, 200, 'OK', this.tag, m.method === 'UPDATE' ? { Contact: this.phone.contact } : {});
  }
  async remote(sdp) { if (!this.gotSdp) { this.gotSdp = true; await this.pc.setRemoteDescription({ type: 'answer', sdp }); } }

  cancel() { if (!this.cancelled) { this.cancelled = true; this.request('CANCEL', this.icseq, this.branch, `<${this.uri}>`, {}, this.uri); } }

  hangup() {
    if (this.state === 'incoming') this.phone.reply(this.req, 486, 'Busy Here', this.tag);
    else if (this.state === 'up') this.request('BYE', this.cseq += 1, branch());
    else if (['calling', 'ringing', 'early'].includes(this.state)) {
      const sent = !!this.icseq;
      this.state = 'cancel'; if (this.heard) this.cancel();
      setTimeout(() => this.finish(487), sent ? 1500 : 0);
      this.quiet(); return;
    }
    this.finish(200);
  }

  quiet() { this.stream?.getTracks().forEach((t) => t.stop()); }
  finish(status) {
    if (this.state === 'done') return;
    this.state = 'done'; this.status = status;
    this.quiet(); try { this.pc?.close(); } catch { /* already closed */ }
    setTimeout(() => this.phone.calls.delete(this.id), 5000);
    this.on('end', status);
  }
}
