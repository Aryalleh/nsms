// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
// The Navatel side: SIP over WebSocket with the token of the account, calls with WebRTC sound (Opus).
// Events of a call: ringing, early, answered, ended(status), audio({kind, payload, marker, ts})
import crypto from 'node:crypto';
import { EventEmitter } from 'node:events';
import WebSocket from 'ws';
import { RTCPeerConnection, RTCRtpCodecParameters, MediaStreamTrack, RtpHeader } from 'werift';
import { parse, build, reply, media, routes, token, branch, uriOf } from './sip.mjs';
import * as auth from './auth.mjs';

const HOST = process.env.NAVATEL_HOST || 'voice.navaphone.com:6061', WSS = process.env.NAVATEL_WSS || 'wss://' + HOST;
const ORIGIN = 'https://app.navatel.ir';       // the server refuses other origins
const ICE_IP = (process.env.ASTERISK_ADDR || '').split(':')[0];
const EXPIRES = 600, RENEW = 3600;

const codecs = () => ({ audio: [
  new RTCRtpCodecParameters({ mimeType: 'audio/opus', clockRate: 48000, channels: 2, payloadType: 111, parameters: 'minptime=10;useinbandfec=1' }),
  new RTCRtpCodecParameters({ mimeType: 'audio/telephone-event', clockRate: 48000, payloadType: 110 }),
  new RTCRtpCodecParameters({ mimeType: 'audio/telephone-event', clockRate: 8000, payloadType: 126 }),
] });

class NavCall extends EventEmitter {
  constructor(acc, callId = token(12)) {
    super();
    Object.assign(this, { acc, callId, tag: token(6), state: 'new', cseq: 1, route: [], seq: Math.random() * 65536 | 0 });
    this.pc = new RTCPeerConnection({ codecs: codecs(), iceServers: [], iceUseDefaultStunServer: false, iceUseIpv6: false, ...(ICE_IP && !ICE_IP.startsWith('127.') ? { iceInterfaceAddresses: { udp4: ICE_IP } } : {}) });
    this.pc.onTrack.subscribe((t) => t.onReceiveRtp.subscribe((p) => {
      const pt = p.header.payloadType, rate = this.pts?.dtmf[pt];
      if (pt === this.pts?.opus) this.emit('audio', { kind: 'opus', payload: p.payload, marker: p.header.marker, ts: p.header.timestamp });
      else if (rate && p.payload.length >= 4) this.emit('audio', { kind: 'dtmf', payload: scale(p.payload, 8000 / rate), marker: p.header.marker, ts: p.header.timestamp });
    }));
    this.pc.connectionStateChange.subscribe((s) => { if (s === 'failed') { console.log(acc.name, 'sound connection failed'); this.hangup(); } });
  }

  get contact() { return `<sip:${this.acc.t.uuid}@${this.acc.via};transport=ws>`; }
  get via() { return `SIP/2.0/WSS ${this.acc.via};branch=`; }

  track() { this.sender = this.pc.addTransceiver(new MediaStreamTrack({ kind: 'audio' }), { direction: 'sendrecv' }).sender; }
  async local(d) {
    await this.pc.setLocalDescription(d);
    const host = () => /^a=candidate:\S+ 1 udp \d+ ([\d.]+) (\d+) typ host/im.exec(this.pc.localDescription.sdp);
    for (let i = 0; i < 40 && !host(); i++) await new Promise((r) => setTimeout(r, 25));
    return this.full();
  }
  /** our SDP as a browser sends it after gathering: with the real address in c= and m= */
  full() {
    const sdp = this.pc.localDescription?.sdp || '', h = /^a=candidate:\S+ 1 udp \d+ ([\d.]+) (\d+) typ host/im.exec(sdp);
    return h ? sdp.replace(/^m=audio 9 /m, `m=audio ${h[2]} `).replace(/^c=IN IP4 0\.0\.0\.0/m, 'c=IN IP4 ' + h[1]).replace(/^a=rtcp:9 IN IP4 0\.0\.0\.0/m, `a=rtcp:${h[2]} IN IP4 ${h[1]}`).replace(/^a=ice-options:trickle\r\n/m, '') : sdp;
  }
  async remote(type, sdp) { this.pts = media(sdp); await this.pc.setRemoteDescription({ type, sdp: withMid(sdp) }); }

  /** the header is written here and not by the library, which knows only one payload type and would send key presses as sound */
  sendAudio({ kind, payload, marker, ts }) {
    if (!this.pts || !this.sender || this.state === 'done') return;
    let pt = this.pts.opus;
    if (kind === 'dtmf') {
      pt = Object.keys(this.pts.dtmf).find((k) => this.pts.dtmf[k] === 48000) || Object.keys(this.pts.dtmf)[0];
      if (!pt) return;
      if (ts !== this.eventIn) { this.eventIn = ts; this.eventTs = this.lastTs || 0; }
      payload = scale(payload, this.pts.dtmf[pt] / 8000); ts = this.eventTs;
    } else this.lastTs = ts;
    const dtls = this.sender.dtlsTransport;
    if (dtls?.state !== 'connected') return;
    dtls.sendRtp(payload, new RtpHeader({ version: 2, payloadType: +pt, marker, sequenceNumber: this.seq = (this.seq + 1) & 65535, timestamp: ts >>> 0, ssrc: this.sender.ssrc })).catch(() => {});
  }

  // ---- we call out
  async invite(number) {
    this.uri = this.target = `sip:${number}@${HOST}`; this.peer = `<${this.uri}>`; this.self = `<${this.acc.aor}>;tag=${this.tag}`; this.branch = branch(); this.state = 'calling';
    this.track();
    const sdp = await this.local(await this.pc.createOffer());
    if (this.state !== 'calling') return this.finish(487);
    this.sent = true;
    this.acc.send(build(`INVITE ${this.uri} SIP/2.0`, { Via: this.via + this.branch, 'Max-Forwards': 69, To: this.peer, From: this.self, 'Call-ID': this.callId, CSeq: '1 INVITE', Contact: this.contact,
      'X-Token': this.acc.t.jwt, 'X-callType': 'nava_out', Supported: 'replaces, outbound', 'User-Agent': 'navatel-gw', 'Content-Type': 'application/sdp' }, sdp));
  }

  request(method, cseq, br, to = this.peer) {
    const first = method === 'CANCEL' || this.state === 'refused';      // these two go the way of the INVITE
    this.acc.send(build(`${method} ${first ? this.uri : this.target} SIP/2.0`, { Via: this.via + br, Route: first ? [] : this.route, 'Max-Forwards': 69, To: to, From: this.self, 'Call-ID': this.callId,
      CSeq: `${cseq} ${method}`, ...(method === 'ACK' ? {} : { 'X-Token': this.acc.t.jwt }), 'User-Agent': 'navatel-gw' }));
  }

  // ---- Navatel calls us
  async incoming(req) {
    this.req = req; this.state = 'incoming'; this.cseq = 0;
    this.self = `${req.h('to')};tag=${this.tag}`; this.peer = req.h('from'); this.target = uriOf(req.h('contact')); this.route = routes(req);
    this.say(100, 'Trying');
    try {
      if (media(req.body).opus === null) throw new Error('no opus');
      await this.remote('offer', req.body);
      this.sender = this.pc.addTrack(new MediaStreamTrack({ kind: 'audio' }));      // joins the line of the offer; addTransceiver would open a second one
      this.sdp = await this.local(await this.pc.createAnswer());
    } catch (e) { console.log(this.acc.name, 'offer refused:', e.message); this.say(488, 'Not Acceptable Here'); this.finish(488); return false; }
    return this.state === 'incoming';
  }

  say(status, reason, sdp) {
    this.acc.send(reply(this.req, status, reason, this.tag, status > 100 && status < 300 ? { Contact: this.contact, ...(sdp ? { 'Content-Type': 'application/sdp' } : {}) } : {}, sdp));
  }
  ring() { if (this.state === 'incoming') this.say(180, 'Ringing'); }
  answer() { if (this.state === 'incoming') { this.state = 'up'; this.say(200, 'OK', this.sdp); } }

  async receive(m) {
    if (m.status) {
      if (m.cseqMethod !== 'INVITE' || m.status === 100) { if (m.status === 100) this.heard = true; if (m.status === 100 && this.state === 'cancel') this.cancel(); return; }
      this.heard = true;
      if (m.status < 200) {
        if (this.state === 'cancel') return this.cancel();
        if (this.state !== 'calling') return;
        if (m.body && !this.pts) { await this.remote('answer', m.body); this.emit('early'); } else if (m.status === 180) this.emit('ringing');
        return;
      }
      if (m.status < 300) {
        this.peer = m.h('to'); this.target = uriOf(m.h('contact')) || this.target; this.route = routes(m).reverse();
        const was = this.state;
        this.state = 'up'; this.request('ACK', 1, branch());
        if (was === 'up') return;
        if (was !== 'calling') return this.hangup();
        try { if (!this.pts) await this.remote('answer', m.body); } catch (e) { console.log(this.acc.name, 'answer refused:', e.message); return this.hangup(); }
        return void this.emit('answered');
      }
      this.state = 'refused';
      this.request('ACK', 1, this.branch, m.h('to'));
      console.log(this.acc.name, 'call refused:', m.status, m.reason, m.h('reason'));
      return this.finish(m.status);
    }
    if (m.method === 'ACK') return;
    if (m.method === 'INVITE') {
      if (m.h('cseq') === this.req?.h('cseq')) return;                  // sent again
      return this.acc.send(reply(m, 200, 'OK', this.tag, { Contact: this.contact, 'Content-Type': 'application/sdp' }, this.full()));
    }
    this.acc.send(reply(m, 200, 'OK', this.tag));
    if (m.method === 'CANCEL' && this.state === 'incoming') { this.say(487, 'Request Terminated'); this.finish(487); }
    if (m.method === 'BYE') this.finish(200);
  }

  cancel() { if (!this.cancelled) { this.cancelled = true; this.request('CANCEL', 1, this.branch, `<${this.uri}>`); } }

  hangup(status = 480, reason = 'Temporarily Unavailable') {
    if (this.state === 'incoming') this.say(status, reason);
    else if (this.state === 'up') this.request('BYE', this.cseq += 1, branch());
    else if (this.state === 'calling') {
      this.state = 'cancel';
      if (this.heard) this.cancel();
      setTimeout(() => this.finish(487), 5000).unref();
      return;
    }
    this.finish(status);
  }

  finish(status) {
    if (this.state === 'done') return;
    this.state = 'done';
    this.pc.close().catch(() => {});
    setTimeout(() => this.acc.calls.delete(this.callId), 5000).unref();
    this.emit('ended', status);
  }
}

/** Navatel's offers may come without a=mid, and the library refuses a line that has none */
function withMid(sdp) {
  let n = 0;
  return sdp.split(/^(?=m=)/m).map((part) => !part.startsWith('m=') ? part : (n++, /^a=mid:/m.test(part) ? part : part.replace(/\r?\n?$/, `\r\na=mid:${n - 1}\r\n`))).join('');
}

/** duration of a key press (RFC 4733) in another clock */
function scale(p, f) {
  const b = Buffer.from(p.subarray(0, 4));
  b.writeUInt16BE(Math.min(65535, Math.round(b.readUInt16BE(2) * f)), 2);
  return b;
}

/** One Navatel number: keeps the token fresh and the registration up. Emits 'call' (NavCall, number) and 'tokens' */
export class Account extends EventEmitter {
  constructor(name, tokens) {
    super();
    Object.assign(this, { name, t: tokens, state: 'connecting', calls: new Map(), wait: 5, instance: crypto.randomUUID() });
  }

  get aor() { return `sip:${this.t.uuid}@${HOST}`; }
  send(text) { if (this.ws?.readyState === 1) this.ws.send(text); }

  async fresh(force) {
    if (!force && auth.secondsLeft(this.t.jwt) > RENEW) return;
    try { this.t = await auth.refresh(this.t); this.emit('tokens'); console.log(this.name, 'token renewed'); }
    catch (e) {
      console.log(this.name, 'token not renewed:', e.message);
      if (force || auth.secondsLeft(this.t.jwt) < 30) { if (e.status >= 400 && e.status < 500 && e.status !== 429) this.state = 'login'; throw e; }
    }
  }

  async start() {
    this.stop();
    const run = this.run = {}, again = () => {
      if (this.run !== run) return;
      this.stop(); if (this.state !== 'login') this.state = 'connecting';
      // a refused login is tried again too, but rarely: it may have been a fault at Navatel
      this.retry = setTimeout(() => this.start(), (this.state === 'login' ? 1800 : this.wait) * 1000); this.wait = Math.min(this.wait * 2, 60);
    };
    try { await this.fresh(this.forced); this.forced = false; } catch { this.forced = false; return again(); }
    if (this.run !== run) return;
    this.via = token(6) + '.invalid'; this.regId = token(12); this.regTag = token(6); this.regSeq = 0;
    const ws = this.ws = new WebSocket(WSS, ['sip'], { origin: ORIGIN, handshakeTimeout: 15000 });
    ws.on('open', () => { this.register(); this.ping = setInterval(() => { if (this.quiet) return ws.terminate(); this.quiet = true; ws.ping(); }, 25000); this.quiet = false; });
    ws.on('pong', () => { this.quiet = false; });
    ws.on('message', (d) => { this.quiet = false; const m = parse(d.toString()); if (m) this.receive(m).catch((e) => console.log(this.name, 'message failed:', e.message)); });
    ws.on('error', (e) => console.log(this.name, 'connection:', e.message));
    ws.on('close', again);
  }

  register(expires = EXPIRES) {
    this.send(build(`REGISTER sip:${HOST} SIP/2.0`, { Via: `SIP/2.0/WSS ${this.via};branch=${branch()}`, 'Max-Forwards': 69, To: `<${this.aor}>`, From: `<${this.aor}>;tag=${this.regTag}`, 'Call-ID': this.regId,
      CSeq: `${this.regSeq += 1} REGISTER`, Contact: `<sip:${this.t.uuid}@${this.via};transport=ws>;reg-id=1;+sip.instance="<urn:uuid:${this.instance}>"`, Expires: String(expires), Supported: 'outbound, replaces', 'X-Token': this.t.jwt, 'User-Agent': 'navatel-gw' }));
    clearTimeout(this.regTimer);
    if (expires) this.regTimer = setTimeout(() => this.ws?.terminate(), 15000);
  }

  async receive(m) {
    if (m.status && m.callId === this.regId) {
      if (m.status < 200) return;
      clearTimeout(this.regTimer);
      if (m.status >= 300) {
        console.log(this.name, 'registration refused:', m.status, m.reason);
        if (m.status < 404) this.forced = true;             // the token: get a new one before the next try
        return this.ws?.terminate();
      }
      const exp = +(/expires=(\d+)/i.exec(m.all('contact').find((c) => c.includes(this.via)) || '')?.[1] || m.h('expires') || EXPIRES);
      if (this.state !== 'registered') console.log(this.name, 'registered');
      this.state = 'registered'; this.wait = 5;
      this.regTimer = setTimeout(() => this.fresh().then(() => this.register(), () => this.ws?.terminate()), Math.max(20, exp - 60) * 1000);
      return;
    }
    const c = this.calls.get(m.callId);
    if (c) return c.receive(m);
    if (m.status || m.method === 'ACK') return;
    if (m.method === 'INVITE') {
      const n = new NavCall(this, m.callId), from = m.h('from'), user = /sip:([^@;>]+)/.exec(from)?.[1] || '', shown = /^"?\+?(\d{3,15})"?\s*</.exec(from)?.[1];
      this.calls.set(m.callId, n);
      if (await n.incoming(m)) this.emit('call', n, (/^\+?\d{3,15}$/.test(user) ? user : shown) || 'anonymous');
      return;
    }
    // chat messages are refused on purpose, so that they stay for the Navatel app
    this.send(m.method === 'OPTIONS' || m.method === 'NOTIFY' ? reply(m, 200, 'OK', token(4)) : m.method === 'BYE' || m.method === 'CANCEL' ? reply(m, 481, 'No Such Call', token(4)) : reply(m, 405, 'Method Not Allowed', token(4)));
  }

  call() { const c = new NavCall(this); this.calls.set(c.callId, c); return c; }

  stop() {
    this.run = null;
    clearTimeout(this.retry); clearTimeout(this.regTimer); clearInterval(this.ping);
    for (const c of this.calls.values()) c.finish(503);
    const ws = this.ws; this.ws = null;
    if (ws) { ws.removeAllListeners(); ws.on('error', () => {}); ws.terminate(); }
  }

  /** the number was removed: sign off first */
  leave() { this.register(0); const ws = this.ws; if (ws) setTimeout(() => ws.terminate(), 1000); this.ws = null; this.stop(); }
}
