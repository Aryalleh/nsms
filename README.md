# nsms: calls and SMS of all your phones, on one PBX

[فارسی](README.fa.md)

nsms manages the **calls and text messages of many phones in one place**. Ordinary Android phones hand their inbound and
outbound calls to a self-hosted **cloud PBX** built on [Asterisk](https://www.asterisk.org/), and every SIM card becomes a line of it:

- **Phones use each other's numbers.** Any phone or user can call out through the SIM of another phone, wherever that phone
  is. The person called sees the number of that SIM.
- **Each number is an inbound line.** A call to a SIM goes to whatever you choose for that number: one extension, several,
  a voice menu or voicemail.
- **SMS too.** Read and send the messages of every shared SIM from another phone or the web panel.

The phones need no root, and everything runs on your own server.

```
 Phone A (SIM 1, SIM 2) ──┐                               ┌── extensions: nsms app, softphones
 Phone B (SIM 1, SIM 2) ──┼── your server: Asterisk PBX ──┤
 SIP provider ────────────┘       + nsms web panel        └── voice menu, voicemail, group calls
      lines (numbers)                                             who calls and answers
```

A phone with a SIM is also an extension itself, so two phones are enough to use each other's numbers.

## How a call runs

| | |
|---|---|
| **Out** | You dial in the app and pick a line, or leave it on automatic. Asterisk checks which lines you may use and sends the call to the phone with that SIM. That phone dials, and its app joins the sound of both sides. If the line is offline or busy, the next one is tried. |
| **In** | Somebody calls a SIM. The app on that phone reports the call to Asterisk, which looks up the target of that SIM and rings it. The SIM call is answered only when an extension, menu or voicemail answers; until then its owner can still answer on the phone. |
| **Internal** | Extensions 201 to 299 call each other over the internet. No SIM is used. |

## What it does

**Calls**
- Free calls between extensions, encrypted with TLS and SRTP
- Calls out through SIM 1 or SIM 2 of any connected phone or your own SIP provider, with fallback to the next line
- Incoming SIM and SIP calls ring the extensions you choose
- Group calls: add up to 8 people, extensions or outside numbers
- Call transfer, also of a running SIM call to an extension

**PBX**
- A separate inbound target for each SIM and each SIP provider
- Voice menu (IVR), voicemail, opening hours, a target when nobody answers
- Lines and rights for each user, and a call history
- Everything is set in a web panel; a new user scans a QR code

**The Android app**
- Dial pad with a button per line, call log, contacts, and its own call screen as the phone's default phone app
- Hold, second call, merge, Bluetooth, blocking, reject with a message, call forwarding and call waiting per SIM
- Can update itself from your server

**SMS**
- Messages of both SIMs of a phone, and of the other phones it is linked to, in one list
- Send from any shared SIM; the server and panel do the same from anywhere
- Message texts pass through your own server or directly between the phones. Guide: [`docs/SMS.md`](docs/SMS.md)

## Before you start

- Call audio through a SIM is confirmed on a **Samsung Galaxy S25** only. Other models may not allow it; there is no list
  of supported phones yet. Calls between extensions and through a SIP provider do not depend on this.
- The app needs Android 5 or later. SIM call control and the audio helper need Android 12 or later.
- The audio helper has to be started again after each restart of the phone and each update of the app.
- A phone carries one shared SIM call at a time, and it has to be switched on and online.
- Asterisk is not part of this repository. You install it yourself; the dialplan for it is in
  [`server/nsms-inbox/asterisk/extensions.conf`](server/nsms-inbox/asterisk/extensions.conf).
- The app and panel are in Persian. The technical guides are in English.
- Calls through a SIM are charged by its operator. Check its terms and the law where you live before you share a SIM.

## Getting started

1. **Panel** (Linux with systemd, Python 3.8 or later):
   ```bash
   curl -fsSL https://raw.githubusercontent.com/aryalleh/nsms/main/install.sh | sudo bash -s -- --domain voip.example.com
   ```
   This installs the panel and shows how to read the keys. The provider login it asks for is optional: press Enter to skip. Running it again updates. It does **not** install Asterisk.
2. **Asterisk**: set it up with [`docs/SIP-GATEWAY.md`](docs/SIP-GATEWAY.md).
3. **App**: install [`dist/nsms.apk`](dist/nsms.apk) or build it (below). Make a user in the panel and scan its QR code in the app.
4. **SIM lines**: in the panel, add the phone with the SIM as «گوشی سیم‌کارت» (SIM phone). On that phone, switch on the gateway in the SIP settings and start the audio helper:
   ```bash
   android/tools/bridge.sh -s SERIAL
   ```
5. **Routes**: in the panel, choose who may call out through which line, and the target for calls coming in on each number.
   Until you choose one, incoming calls ring every VoIP user, but not the SIM phones.

### Build the app

No Gradle and no Android Studio:

```bash
sudo apt-get install -y openjdk-17-jdk aapt dalvik-exchange zipalign apksigner android-sdk-platform-23
./android/build.sh        # android/build/nsms.apk
```

The first build makes a signing key of your own. An app signed with it cannot be installed over the official one.

## What is in the repository

| | |
|---|---|
| `android/` | The app: SIP client, SIM bridge, dialer and call screen, in plain Java with a web interface |
| `server/nsms-inbox/` | The web panel and API (Python, no dependencies). Sets up Asterisk through its manager interface (AMI) |
| `server/nsms-inbox/asterisk/` | The Asterisk dialplan |
| `server/navatel-gw/` | Optional add-on for one outside number provider (Node.js) |
| `install.sh` | Installs and updates the panel |
| `server.js`, `public/` | Old web form, no longer part of the system |

## Documentation

| | |
|---|---|
| [`docs/SIP-GATEWAY.md`](docs/SIP-GATEWAY.md) | Calls: server, panel, routing, group calls, troubleshooting |
| [`docs/CALL-AUDIO.md`](docs/CALL-AUDIO.md) | How the audio of a SIM call is reached without root |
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
