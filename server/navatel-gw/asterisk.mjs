// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
// The Asterisk side: plain SIP over UDP and RTP on a loopback address of its own for every number.
// Events of a call: ringing, early, answered, ended(status), audio({kind, payload, marker, ts})
import dgram from 'node:dgram';
import { EventEmitter } from 'node:events';
import { parse, build, reply, media, token, branch, uriOf } from './sip.mjs';

const [AST_IP, AST_PORT] = (process.env.ASTERISK_ADDR || '127.0.0.1:5060').split(':');
const ALLOW = 'INVITE, ACK, BYE, CANCEL, OPTIONS, UPDATE';

class AstCall extends EventEmitter {
  constructor(leg, callId) {
    super();
    Object.assign(this, { leg, callId, tag: token(6), state: 'new', cseq: 1, opus: 111, dtmf: 101, seq: Math.random() * 65536 | 0, ssrc: Math.random() * 2 ** 32 >>> 0, remote: null });
    this.rtp = dgram.createSocket('udp4');
    this.rtp.on('error', () => {});
    this.rtp.on('message', (b) => {
      if (b.length <= 12 || b[0] >> 6 !== 2) return;
      let at = 12 + (b[0] & 15) * 4, end = b.length - (b[0] & 32 ? b[b.length - 1] : 0);
      if (b[0] & 16) at += 4 + b.readUInt16BE(at + 2) * 4;
      const pt = b[1] & 127, kind = pt === this.opus ? 'opus' : pt === this.dtmf ? 'dtmf' : null;
      if (kind && end > at) this.emit('audio', { kind, payload: b.subarray(at, end), marker: b[1] > 127, ts: b.readUInt32BE(4) });
    });
  }

  bind() { return new Promise((ok) => this.rtp.bind(0, this.leg.ip, ok)); }

  sdp() {
    return ['v=0', `o=- ${this.ssrc} 1 IN IP4 ${this.leg.ip}`, 's=navatel-gw', `c=IN IP4 ${this.leg.ip}`, 't=0 0', `m=audio ${this.rtp.address().port} RTP/AVP ${this.opus}${this.dtmf ? ' ' + this.dtmf : ''}`,
      `a=rtpmap:${this.opus} opus/48000/2`, `a=fmtp:${this.opus} useinbandfec=1`, ...(this.dtmf ? [`a=rtpmap:${this.dtmf} telephone-event/8000`, `a=fmtp:${this.dtmf} 0-16`] : []), 'a=ptime:20', 'a=sendrecv', ''].join('\r\n');
  }

  apply(sdp) {
    const m = media(sdp);
    if (m.opus === null || !m.ip || !m.port) return false;
    this.opus = m.opus;
    this.dtmf = +(Object.keys(m.dtmf).find((k) => m.dtmf[k] === 8000) || 0);
    this.remote = m;
    return true;
  }

  sendAudio({ kind, payload, marker, ts }) {
    const pt = kind === 'dtmf' ? this.dtmf : this.opus;
    if (!this.remote || !pt || this.state === 'done') return;
    const h = Buffer.alloc(12);
    h[0] = 128; h[1] = pt | (marker ? 128 : 0);
    h.writeUInt16BE(this.seq = (this.seq + 1) & 65535, 2); h.writeUInt32BE(ts >>> 0, 4); h.writeUInt32BE(this.ssrc, 8);
    this.rtp.send(Buffer.concat([h, payload]), this.remote.port, this.remote.ip, () => {});
  }

  get contact() { return `<sip:navatel@${this.leg.ip}:${this.leg.port}>`; }
  get via() { return `SIP/2.0/UDP ${this.leg.ip}:${this.leg.port};rport;branch=`; }

  // ---- we call Asterisk
  async invite(number, name) {
    this.out = true;
    await this.bind();
    if (this.state === 'done') return;
    this.target = this.uri = `sip:in@${AST_IP}:${AST_PORT}`;
    this.local = `"${name.replace(/["\\]/g, '')}" <sip:${number}@${this.leg.ip}>;tag=${this.tag}`; this.peer = `<${this.uri}>`;
    this.branch = branch(); this.state = 'calling';
    const send = () => this.leg.send(build(`INVITE ${this.uri} SIP/2.0`, { Via: this.via + this.branch, 'Max-Forwards': 70, From: this.local, To: this.peer, 'Call-ID': this.callId,
      CSeq: '1 INVITE', Contact: this.contact, Allow: ALLOW, 'Content-Type': 'application/sdp' }, this.sdp()));
    send();
    this.timer = setInterval(() => { if (++this.tries > 5) this.finish(503); else send(); }, 1000); this.tries = 0;
  }

  request(method, cseq, br, to = this.peer) {
    this.leg.send(build(`${method} ${method === 'CANCEL' || this.state === 'refused' ? this.uri : this.target} SIP/2.0`, { Via: this.via + br, 'Max-Forwards': 70, From: this.local, To: to, 'Call-ID': this.callId, CSeq: `${cseq} ${method}` }));
  }

  // ---- Asterisk calls us
  async incoming(req) {
    this.req = req; this.state = 'incoming';
    this.local = `${req.h('to')};tag=${this.tag}`; this.peer = req.h('from'); this.target = uriOf(req.h('contact')); this.cseq = 0;
    this.say(100, 'Trying');
    if (!this.apply(req.body)) { this.say(488, 'Not Acceptable Here'); return this.finish(488); }
    await this.bind();
    return this.state === 'incoming';
  }

  say(status, reason, sdp) {
    this.last = reply(this.req, status, reason, this.tag, status > 100 && status < 300 ? { Contact: this.contact, Allow: ALLOW, ...(sdp ? { 'Content-Type': 'application/sdp' } : {}) } : {}, sdp);
    this.leg.send(this.last);
  }

  ring() { if (this.state === 'incoming' && !this.earlySent) this.say(180, 'Ringing'); }
  early() { if (this.state === 'incoming' && !this.earlySent) { this.earlySent = true; this.say(183, 'Session Progress', this.sdp()); } }
  answer() {
    if (this.state !== 'incoming') return;
    this.state = 'up'; this.say(200, 'OK', this.sdp());
    let n = 0;
    this.timer = setInterval(() => { if (++n > 8) this.hangup(); else this.leg.send(this.last); }, 700);
  }

  receive(m) {
    if (m.status) {
      if (m.cseqMethod !== 'INVITE' || !this.out) return;
      clearInterval(this.timer);
      if (m.status < 200) {
        if (this.state === 'cancel') return this.request('CANCEL', 1, this.branch, `<${this.uri}>`);
        if (m.body && this.apply(m.body)) this.emit('early'); else if (m.status === 180) this.emit('ringing');
        return;
      }
      if (m.status < 300) {
        this.peer = m.h('to'); this.target = uriOf(m.h('contact')) || this.target;
        this.request('ACK', 1, branch());
        if (this.state === 'up') return;
        const bad = this.state === 'cancel' || !this.apply(m.body);
        this.state = 'up';
        return bad ? this.hangup() : void this.emit('answered');
      }
      this.state = 'refused';
      this.request('ACK', 1, this.branch, m.h('to'));
      return this.finish(m.status);
    }
    if (m.method === 'ACK') return clearInterval(this.timer);
    if (m.method === 'INVITE' && m.h('cseq') === this.req?.h('cseq')) return this.leg.send(this.last);          // sent again
    if (m.method === 'INVITE' || m.method === 'UPDATE') {
      if (m.body) this.apply(m.body);
      return this.leg.send(reply(m, 200, 'OK', this.tag, { Contact: this.contact, ...(m.body || m.method === 'INVITE' ? { 'Content-Type': 'application/sdp' } : {}) }, m.body || m.method === 'INVITE' ? this.sdp() : ''));
    }
    this.leg.send(reply(m, 200, 'OK', this.tag));
    if (m.method === 'CANCEL' && this.state === 'incoming') { this.say(487, 'Request Terminated'); this.finish(487); }
    if (m.method === 'BYE') this.finish(200);
  }

  /** end the call; status is used if it was not answered yet */
  hangup(status = 480, reason = 'Temporarily Unavailable') {
    if (this.state === 'incoming') this.say(status, reason);
    else if (this.state === 'up') this.request('BYE', this.cseq += 1, branch());
    else if (this.state === 'calling') { this.state = 'cancel'; this.request('CANCEL', 1, this.branch, `<${this.uri}>`); setTimeout(() => this.finish(487), 5000); return; }
    this.finish(status);
  }

  finish(status) {
    if (this.state === 'done') return;
    this.state = 'done'; clearInterval(this.timer);
    try { this.rtp.close(); } catch { /* not open yet */ }
    setTimeout(() => this.leg.calls.delete(this.callId), 5000).unref();     // late copies of a message still find their call
    this.emit('ended', status);
  }
}

/** One loopback address = one line in Asterisk. Emits 'call' (AstCall, number). alive(): answer OPTIONS, so Asterisk shows the line as online */
export class AstLeg extends EventEmitter {
  constructor(ip, port, alive) {
    super();
    Object.assign(this, { ip, port, calls: new Map(), sock: dgram.createSocket('udp4') });
    this.sock.on('message', (b, from) => {
      const m = from.address === AST_IP && from.port === +AST_PORT && parse(b.toString());
      if (!m) return;
      let c = this.calls.get(m.callId);
      if (c) return c.receive(m);
      if (m.method === 'OPTIONS') return void (alive() && this.send(reply(m, 200, 'OK', token(4))));
      if (m.method !== 'INVITE') return void (m.method && m.method !== 'ACK' && this.send(reply(m, 481, 'No Such Call', token(4))));
      this.calls.set(m.callId, c = new AstCall(this, m.callId));
      c.incoming(m).then((ok) => ok && this.emit('call', c, /^sip:([^@;]+)@/.exec(m.uri)?.[1] || ''));
    });
  }

  open() { return new Promise((ok, no) => { this.sock.once('error', no); this.sock.bind(this.port, this.ip, () => { this.sock.off('error', no); this.sock.on('error', () => {}); ok(); }); }); }
  send(text) { this.sock.send(text, +AST_PORT, AST_IP, () => {}); }
  call() { const c = new AstCall(this, token(12)); this.calls.set(c.callId, c); return c; }
  close() { for (const c of this.calls.values()) c.hangup(); setTimeout(() => this.sock.close(), 200); }
}
