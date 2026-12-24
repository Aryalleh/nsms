# nsms: a GSM gateway on an Android phone

[فارسی](README.fa.md)

nsms turns an ordinary Android phone into a **GSM gateway**. VoIP users make and answer calls through the phone's SIM
cards, and the SIM's text messages can be sent and read from another phone, a web panel or an API. The phone needs no
root, and everything runs on your own server.

```
 SIM card ── Android phone (nsms app) ──TLS/SRTP──┐
                                                  ├── your server: Asterisk + nsms-inbox + web panel
 softphones, other phones, SIP provider ──────────┘
```

## What it does

**Calls**
- VoIP users call out through SIM 1 or SIM 2 of any connected phone, with fallback to the next line
- Incoming SIM calls ring the extensions you choose
- Extensions, voice menu (IVR), voicemail, opening hours, call transfer, your own SIP provider as a line
- Two-way call audio without root, through a small helper started with adb

**Messages**
- SMS of both SIMs, also from a second phone: directly on the same Wi-Fi (encrypted) or through your server
- Web panel to search and send, and a simple HTTP API
- Optional line of the SMS provider Navatel

**The Android app**
- Messages, dial pad, call log, contacts, and its own call screen as the phone's default phone app
- Blocking, reject with a message, call forwarding and call waiting per SIM
- Can update itself from your server

**Admin panel**: users, lines and routing, a separate key for each device, usage and status.

## Before you start

- Call audio through the SIM is confirmed on a **Samsung Galaxy S25**. Other models may not allow it; there is no list of
  supported phones yet. Everything else needs Android 5 or later (call control: Android 12 or later).
- The audio helper has to be started again after each restart of the phone.
- The app and panel are in Persian. The technical guides are in English.
- Calls and messages through a SIM are charged by its operator. Check its terms and the law where you live before you
  share a SIM, and ask before recording or forwarding other people's messages.

## Getting started

1. **Server** (Linux with systemd, Python 3.8 or later):
   ```bash
   curl -fsSL https://raw.githubusercontent.com/aryalleh/nsms/api-inbox/install.sh | sudo bash -s -- --domain sms.example.com
   ```
   This installs the panel and the message gateway and prints the keys. Running it again updates.
2. **App**: install [`dist/nsms.apk`](dist/nsms.apk) or build it (below), then enter your server's address and key in Settings.
3. **Calls**: set up Asterisk by hand with [`docs/SIP-GATEWAY.md`](docs/SIP-GATEWAY.md), then start the audio helper on the SIM phone:
   ```bash
   android/tools/bridge.sh -s SERIAL
   ```

### Build the app

No Gradle and no Android Studio:

```bash
sudo apt-get install -y openjdk-17-jdk aapt dalvik-exchange zipalign apksigner android-sdk-platform-23
./android/build.sh        # android/build/nsms.apk
```

The first build makes a signing key of your own. An app signed with it cannot be installed over the official one.

## Documentation

| | |
|---|---|
| [`docs/SIP-GATEWAY.md`](docs/SIP-GATEWAY.md) | Calls: server, panel, routing, troubleshooting |
| [`docs/CALL-AUDIO.md`](docs/CALL-AUDIO.md) | How the audio of a SIM call is reached without root |
| [`docs/API-SMS.md`](docs/API-SMS.md) | The Navatel SMS line |
| [`README.fa.md`](README.fa.md) | Detailed guide in Persian |
| [`CHANGELOG.md`](CHANGELOG.md) | Versions |

## Security

- Use HTTPS. The panel shows message texts, including one-time passwords; keep `ADMIN_PASSWORD` to yourself.
- Whoever has `APP_KEY` or a device key can send and read SMS through the shared SIMs. Give each device its own key.
- Never open plain SIP (5060) to the internet.
- **Versions up to 4.25 were signed with a test key that is in this repository's history.** Do not install APKs of those
  versions from other places. From 4.26 the app has a new, private key; on Android 9 or later it installs over the old version.

## License

This project is **source-available**, not open source.

Licensed under the [PolyForm Noncommercial License 1.0.0](./LICENSE).

### You may
- Read, study, and modify the code
- Use it for personal projects, learning, and hobby use
- Use it for non-commercial research and education

### You may NOT (without a commercial license)
- Use it in or for a business, company, startup, or any for-profit activity
- Use it in a product or service that is sold, subscribed to, or monetized
- Use it internally at a company, even if you don't sell it
- Offer it as a hosted service (SaaS) or resell/redistribute it commercially

This applies to companies, organizations, contractors, and universities
when the use is commercial or part of a paid or sponsored commercial project.

### Commercial licensing
Need to use this commercially? Contact me for a commercial license via my
GitHub profile: https://github.com/Aryalleh

Unlicensed commercial use is a copyright violation, and I reserve the right
to enforce my rights.

Copyright (c) 2026 Aryalleh. All rights reserved except as granted above.
