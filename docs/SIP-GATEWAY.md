# nsms SIP gateway

Turn the SIM phone into a GSM↔VoIP gateway, with a SIP server on eu-1 and a SIP client inside nsms.

- Written: 2026-12-23, against nsms 4.6
- Status: **stages 1 to 3 work** (4.12, 2026-12-23): VoIP users and extensions from the admin panel, and calls out through a
  phone's SIM with sound. Starting the helper without a computer is built but not yet confirmed on a phone.
- Related: [call audio](CALL-AUDIO.md) (the audio bridge this depends on), memory note `call-audio-feasibility`.

## Architecture

```
Softphone ──SIP──▶ Asterisk (eu-1) ──SIP──▶ nsms (phone, SIP endpoint) ──▶ places call on the SIM
                                                     ▲ audio bridged via ShellAudio
Incoming SIM call ─▶ nsms ─SIP INVITE─▶ Asterisk ─▶ softphone   (downlink→RTP out, RTP in→uplink inject)
SMS: SIP MESSAGE ◀─▶ Asterisk ◀─▶ nsms ◀─▶ SIM;  API SMS send+receive fully server-side in nsms-inbox
```

- The phone is **one SIP endpoint** ("gateway"); softphones are other endpoints.
- Outbound: a softphone dials a number → Asterisk dialplan routes to the gateway endpoint → nsms dials the
  number on the SIM and bridges audio.
- Inbound: a cellular call rings the SIM → nsms sends an INVITE to Asterisk → Asterisk rings the softphone(s).
- nsms also works as a plain SIP client (app-to-app / softphone calls) with the phone's own mic and speaker.

## eu-1 facts (2026-12-23)

- Ubuntu 26.04, **1 CPU, ~0.8 GB RAM, ~2.3 GB free disk** — small. Keep Asterisk lean (no big sound packs),
  expect only a few concurrent calls.
- Already runs nsms-inbox (127.0.0.1:8091) behind Caddy (443). **Tailscale present: 100.91.61.81.** Public IP
  87.106.5.192.
- **Security:** do NOT expose 5060/UDP to the public internet (SIP brute-force). Prefer SIP over **Tailscale**
  (phone joins the tailnet) or **TLS 5061 + SRTP** with strong per-endpoint passwords and fail2ban. RTP range
  kept small (e.g. 10000–10100/UDP).

## Stages

1. **SIP server on eu-1** — Asterisk (PJSIP). A `gateway` endpoint for the phone and a `test` softphone
   endpoint; a dialplan that sends outbound numbers to the gateway; RTP range; bound to Tailscale/TLS. Managed
   from the nsms admin panel (simple SIP settings: add/remove endpoints, set the gateway password, see
   registration status).
2. **nsms SIP client** — a small pure-Java SIP+RTP stack in the app (no Gradle; Android's `android.net.sip`
   is gone on the S25). REGISTER, INVITE/200/ACK, BYE, SDP; **G.711 µ-law/A-law** media over RTP/UDP (trivial
   codec, no encoder dependency). App-to-app calls first, using the phone mic/speaker.
3. **SIP → SIM outbound** — Asterisk routes an outbound call to the gateway endpoint; nsms answers the SIP leg,
   places the number on the SIM, and bridges: SIM downlink (ShellAudio `VOICE_DOWNLINK`) → RTP out, RTP in →
   SIM uplink (ShellAudio `s6` inject). Mute the SIM mic while injecting; restore on hangup/failure.
4. **SIM → SIP inbound** — incoming cellular call → nsms sends INVITE to Asterisk → softphone rings → bridge.
5. **SMS over SIP + API SMS server-side** — SIP MESSAGE ↔ SMS; move the API SMS path so send and receive are
   both handled in nsms-inbox on eu-1 (today the phone sends, the server receives).

## Admin-panel SIP settings (stage 1 UI)

In `/nsms/admin`, a "SIP" section: gateway endpoint username + password, list of softphone endpoints
(add/remove, each with a password), the RTP/signalling transport in use, and a live registration-status chip
(is the phone registered?). Writes a config the server renders into Asterisk PJSIP (wizard/realtime or a small
templated reload), never editing Asterisk files by hand from the browser.

## How it fits together (4.9)

- Users and phones are `type=wizard` sections in `/etc/asterisk/pjsip_wizard.conf`, written over AMI by `nsms_sip.py`.
  The AOR must have the same name as the user, which the wizard guarantees.
- Routing lives in AstDB and is read by `server/nsms-inbox/asterisk/extensions.conf` (installed by hand to
  `/etc/asterisk/`): `nsms-user/<name>`, `nsms-out/<user>` (a phone, or `none`), `nsms/default-out`.
- The phone gets the number in the Request-URI. `SimBridge` dials it, waits for the far side to answer, then answers SIP.
- `ShellBridge` carries the call audio. It runs as the `shell` user from the installed APK, started with
  `android/tools/bridge.sh` over adb after each phone restart or app update. It listens on 127.0.0.1 only, and its random
  token reaches the app through a broadcast that only shell and the system may send.
- Since 4.10 the app connects over public TLS (`eu-1.mfadem.ir:5061`, certificate checked, audio only as SRTP with SDES keys)
  or over Tailscale UDP. Plain 5060 stays off the public internet.
- Since 4.11 every user has an internal extension, 201 to 299 (`nsms-ext/<ext>`, `nsms-extof/<name>`). 1xx is left alone because
  emergency numbers live there. An unknown 2xx is refused and never reaches a SIM. The app gets the list from
  `POST /nsms/sip/contacts` over HTTPS with its own SIP login.
- Since 4.11 the phone can start the helper itself (Android 12+): `SelfAdb` pairs once with Wireless debugging (code typed into a
  notification) and reconnects after each restart. It grants the app `WRITE_SECURE_SETTINGS`, used only to turn Wireless
  debugging back on. `AdbClient` and `Spake2` are our own code. Real pairing on a phone is **not tested yet**.
- One SIM call at a time per phone; a call is refused while the owner is on the phone.
- Confirmed on a real SIM call with 4.12 (S5e to S25 to a phone number, 2026-12-23). 4.11 connected without sound because
  `AudioRecord` was opened without the `com.android.shell` context. The phone's own microphone is muted during a bridged call and
  restored afterwards; the SIP page shows a sound report for the last call.

## New UI

The UX Pilot redesign (page hQWNOEShi3GO2UslmPC0) includes a **دروازه SIP** screen and a SIP card on
**دستگاه‌ها**; those drive the in-app SIP client config (server, username, password, port, transport, on/off,
registration status). Fold the redesign in screen by screen as each stage lands.
