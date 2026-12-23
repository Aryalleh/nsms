# nsms SIP gateway

Turn the SIM phone into a GSM↔VoIP gateway, with a SIP server on eu-1 and a SIP client inside nsms.

- Written: 2026-12-23, against nsms 4.6
- Status: **in progress.** Stage 1 (server) live. Stage 2 (in-app client) built in 4.7 and tested against a local SIP proxy;
  not yet tried on a phone. Calls through eu-1 need `transport-udp-local` removed from `pjsip.conf`: Asterisk sends its own
  requests from 127.0.0.1 and cannot reach Tailscale phones.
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

## New UI

The UX Pilot redesign (page hQWNOEShi3GO2UslmPC0) includes a **دروازه SIP** screen and a SIP card on
**دستگاه‌ها**; those drive the in-app SIP client config (server, username, password, port, transport, on/off,
registration status). Fold the redesign in screen by screen as each stage lands.
