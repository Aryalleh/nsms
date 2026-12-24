// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
// Login with an SMS code and renewal of the token. The protocol is the one of the Navatel web app.
import { createHash } from 'node:crypto';

const BASE = process.env.NAVATEL_AUTH || 'https://navaphone.com/uaa-dragon/api/v1';

async function api(path, body = {}, tokens) {
  const url = new URL(BASE + path), headers = { 'Content-Type': 'application/json', Accept: 'application/json' };
  if (tokens) { url.searchParams.set('t', tokens.session_token); headers.Authorization = 'Bearer ' + tokens.jwt; }
  const res = await fetch(url, { method: 'POST', headers, body: JSON.stringify(body), signal: AbortSignal.timeout(15000) });
  const json = await res.json().catch(() => ({}));
  if (!res.ok) throw Object.assign(new Error(`${path}: HTTP ${res.status}`), { status: res.status });
  return json;
}

/** -> flow for finish(); Navatel sends the SMS */
export async function start(phone) {
  const { flow_id } = await api('/init-reg');
  await api('/register', { phone_number: phone, flow_id });
  return (await api('/init-login-otp', { type: 'sms', to: phone })).flow_id;
}

export async function finish(phone, flow, otp) {
  const d = await api('/login-otp', { otp, identifier: phone, flow_id: flow });
  if (!d.jwt || !d.uuid) throw Object.assign(new Error('no token in the reply'), { status: 400 });
  return { uuid: d.uuid, jwt: d.jwt, session_token: d.session_token };
}

export function secondsLeft(jwt) {
  try { return JSON.parse(Buffer.from(jwt.split('.')[1], 'base64url')).exp - Date.now() / 1000; } catch { return 0; }
}

export async function refresh(t) {
  const { flow_id } = await api('/init-refresh', {}, t);
  const d = await api('/refresh', { flow_id, session_token: t.session_token, uuid: t.uuid }, t);
  if (!d.jwt) throw Object.assign(new Error('no token in the reply'), { status: 400 });
  return { ...t, jwt: d.jwt, session_token: d.session_token || t.session_token };
}

export const digest = (s) => createHash('sha256').update(String(s)).digest();
