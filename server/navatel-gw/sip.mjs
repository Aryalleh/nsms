// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
// SIP messages: parse, build and the few header helpers both sides need.
import crypto from 'node:crypto';

const SHORT = { v: 'via', f: 'from', t: 'to', i: 'call-id', m: 'contact', l: 'content-length', c: 'content-type', k: 'supported' };
export const token = (n = 8) => crypto.randomBytes(n).toString('hex');
export const branch = () => 'z9hG4bK' + token(8);

export function parse(raw) {
  const cut = raw.indexOf('\r\n\r\n'), head = cut < 0 ? raw : raw.slice(0, cut), body = cut < 0 ? '' : raw.slice(cut + 4);
  const [start, ...lines] = head.replace(/\r\n[ \t]+/g, ' ').split('\r\n'), headers = {};
  for (const l of lines) {
    const i = l.indexOf(':');
    if (i < 1) continue;
    const n = l.slice(0, i).trim().toLowerCase(), k = SHORT[n] || n;
    (headers[k] ||= []).push(l.slice(i + 1).trim());
  }
  const m = { headers, body, h: (k) => (headers[k] || [''])[0], all: (k) => headers[k] || [] };
  const s = /^SIP\/2\.0 (\d{3}) ?(.*)$/.exec(start), r = /^([A-Z]+) (\S+) SIP\/2\.0$/.exec(start);
  if (s) Object.assign(m, { status: +s[1], reason: s[2] });
  else if (r) Object.assign(m, { method: r[1], uri: r[2] });
  else return null;
  m.callId = m.h('call-id');
  [m.cseq, m.cseqMethod] = m.h('cseq').split(/\s+/);
  return m;
}

export function build(start, headers, body = '') {
  const out = [start];
  for (const [k, v] of Object.entries(headers)) for (const x of Array.isArray(v) ? v : [v]) if (x) out.push(`${k}: ${x}`);
  out.push('Content-Length: ' + Buffer.byteLength(body), '', body);
  return out.join('\r\n');
}

/** A response to a request. extra: more headers */
export function reply(req, status, reason, tag, extra = {}, body = '') {
  const to = req.h('to');
  return build(`SIP/2.0 ${status} ${reason}`, {
    Via: req.all('via'), From: req.h('from'), To: status > 100 && !/;tag=/i.test(to) ? `${to};tag=${tag}` : to,
    'Call-ID': req.callId, CSeq: req.h('cseq'), 'Record-Route': status > 100 && status < 300 ? req.all('record-route') : [], ...extra,
  }, body);
}

export const uriOf = (v) => /<([^>]+)>/.exec(v)?.[1] || v.split(';')[0].trim();
export const routes = (m) => m.all('record-route').flatMap((v) => v.split(/,(?=\s*<)/)).map((v) => v.trim());

/** payload types of an SDP: {opus, dtmf: {pt: rate}} plus address and port of the first audio line */
export function media(sdp) {
  const r = { ip: null, port: null, opus: null, dtmf: {} };
  for (const l of sdp.split(/\r?\n/)) {
    let m;
    if ((m = /^c=IN IP4 ([\d.]+)/.exec(l))) r.ip ||= m[1];
    else if ((m = /^m=audio (\d+) /.exec(l))) r.port ||= +m[1];
    else if ((m = /^a=rtpmap:(\d+) opus\/48000/i.exec(l))) r.opus ??= +m[1];
    else if ((m = /^a=rtpmap:(\d+) telephone-event\/(\d+)/i.exec(l))) r.dtmf[m[1]] = +m[2];
  }
  return r;
}
