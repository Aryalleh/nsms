# Changelog

Dates are 2026-12-23 unless noted. Versions 4.9 to 4.12 were committed together (`c2a107f`).

## 4.14 (2026-12-24; server live, not yet tested with a real SMS or on a phone)

- The Navatel API line runs completely on the server: sending, receiving, storing and the Navatel key
- Choose which phones may use the API line, per key, in the admin panel; sending from the panel too
- Messages of the line are the same on every allowed phone; a lost connection never sends an SMS twice
- Removed from the app: Navatel key, template and panel token

## 4.13 (server live; real incoming SIM calls and a real provider not yet tested)

- Incoming SIM calls ring VoIP users; the SIM call is answered only after one of them answers
- Several outbound lines in order, with failover; choose SIM 1 or SIM 2 per line
- Choose who rings, by default or per phone, SIM or provider
- Custom SIP providers (trunks) for calls in and out, over UDP or TLS
- Fixed before release: TLS providers failed because `;` was escaped twice

## 4.12

- Fixed: calls through the SIM had no sound (the recorder was not identified as `com.android.shell`)
- The phone's own microphone is muted during a bridged call
- Sound report for the last call on the SIP page
- Confirmed on a real SIM call

## 4.11

- Internal extensions 201 to 299 and a contact list in the dialer
- Start the audio helper without a computer (pairing not confirmed on a phone)
- Known fault: SIM calls connected without sound (fixed in 4.12)

## 4.10

- Connect over the public internet with TLS and SRTP, besides Tailscale

## 4.9

- VoIP users and SIM phones managed in the redesigned admin panel
- Calls out through a phone's SIM, using an audio helper started over adb

## 4.8 (`3059f86`)

- New design with bottom tabs and a full-screen call view; unread counts and filter

## 4.7 (`83bf88e`)

- SIP line in the app: register, call and answer over Asterisk; SIP tab in the admin panel (`c1ed796`)

## 4.6 (`182a5a9`)

- Dial pad, SIM chooser for calls, local call control

## 4.5 (`8337ace`)

- API inbox is used only when an API line is configured

## 4.4 (`e126e4c`)

- Change the admin password in the panel; notification categories

## 4.3 (`30c6a92`)

- Pairing by QR code; fixed gateway notifications

## 4.2 (`c6dd91f`)

- Remote calls: dial on a chosen SIM and choose the sound output

Older versions: see `git log`.
