# nsms: your own VoIP phone service, with real SIM cards

[فارسی](README.fa.md)

nsms is a self-hosted **VoIP service**. Every user gets an extension and calls over the internet, and the SIM cards of
ordinary Android phones are the outside lines. The phones need no root, and everything runs on your own server.

```
 SIM card ── Android phone (nsms app) ──TLS/SRTP──┐
                                                  ├── your server: Asterisk + nsms panel
 nsms app, softphones, SIP provider ──────────────┘
```

## What it does

**Calls**
- Free calls between extensions, encrypted with TLS and SRTP
- Calls out through SIM 1 or SIM 2 of any connected phone or your own SIP provider, with fallback to the next line
- Incoming SIM and SIP calls ring the extensions you choose
- Group calls: add up to 8 people, extensions or outside numbers
- Call transfer, also of a running SIM call to an extension

**Phone system**
- Voice menu (IVR), voicemail, opening hours, a target when nobody answers
- Lines and rights for each user, and a call history
- Everything is set in a web panel; a new user scans a QR code

**The Android app**
- Dial pad with a button per line, call log, contacts, and its own call screen as the phone's default phone app
- Hold, second call, merge, Bluetooth, blocking, reject with a message, call forwarding and call waiting per SIM
- Can update itself from your server

The app and the server can also send and read the text messages of the SIM cards. See [`docs/SMS.md`](docs/SMS.md).

## Before you start

- Call audio through a SIM is confirmed on a **Samsung Galaxy S25** only. Other models may not allow it; there is no list
  of supported phones yet. Calls between extensions and through a SIP provider do not depend on this.
- The app needs Android 5 or later. SIM call control and the audio helper need Android 12 or later.
- The audio helper has to be started again after each restart of the phone.
- The app and panel are in Persian. The technical guides are in English.
- Calls through a SIM are charged by its operator. Check its terms and the law where you live before you share a SIM.

## Getting started

1. **Panel** (Linux with systemd, Python 3.8 or later):
   ```bash
   curl -fsSL https://raw.githubusercontent.com/aryalleh/nsms/main/install.sh | sudo bash -s -- --domain voip.example.com
   ```
   This installs the panel and prints the keys. Running it again updates. It does **not** install Asterisk.
2. **Asterisk**: set it up with [`docs/SIP-GATEWAY.md`](docs/SIP-GATEWAY.md).
3. **App**: install [`dist/nsms.apk`](dist/nsms.apk) or build it (below). Make a user in the panel and scan its QR code in the app.
4. **SIM lines**: on the phone with the SIM, switch on the gateway in the SIP settings and start the audio helper:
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
| [`docs/SIP-GATEWAY.md`](docs/SIP-GATEWAY.md) | Calls: server, panel, routing, group calls, troubleshooting |
| [`docs/CALL-AUDIO.md`](docs/CALL-AUDIO.md) | How the audio of a SIM call is reached without root |
| [`docs/NAVATEL-WEB.md`](docs/NAVATEL-WEB.md) | Navatel numbers as a line |
| [`docs/SMS.md`](docs/SMS.md) | Text messages (Persian) |
| [`README.fa.md`](README.fa.md) | This page in Persian, with more detail |
| [`CHANGELOG.md`](CHANGELOG.md) | Versions |

## Security

- Use HTTPS for the panel, and TLS with SRTP for calls. Never open plain SIP (5060) to the internet.
- Keep `ADMIN_PASSWORD` to yourself: the panel decides who may call through your SIM cards, and it shows messages.
- Give each device its own key, and give outside lines only to users who need them.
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
