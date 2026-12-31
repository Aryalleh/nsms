# Changelog

Dates are 2026-12-23 unless noted. Versions 4.9 to 4.12 were committed together (`c2a107f`).

## 4.35 (2026-12-29, app only; not yet tried on a phone)

SIP and extension calls, from a test user's report. SIM calls are handled by Android and did not change.

- Music of other apps stops as soon as a call is dialled or rings, not only after the answer, and continues after the call
- A connected Bluetooth headset is used from the start of an outgoing call, so the ringing tone is heard there too, and when an incoming call is answered. A headset connected during a call takes over. A choice made by hand stays; a wired headset goes first; watches are ignored
- The ringing tone no longer depends on Android's tone generator, which does not count as a running call and could lose the route after a few seconds
- Android 6 to 11: Bluetooth can be chosen in SIP calls

## Navatel service (2026-12-29, server only)

- Incoming calls to a number with SMS login were refused before any phone rang, because Navatel's offer has no `a=mid` line. The service now adds it
- A call to the number of one of our own provider lines stays on the server and goes to that line's target (`nsms-own/<number>` in AstDB). Navatel ends an answered call between two numbers of ours after about 15 seconds and never tells the caller it was answered
- Panel: every provider line has a field for its own numbers, which fills that list

## 4.34 (2026-12-28, app and server; confirmed on the phone)

- Voicemail is only on the phone, for SIP and now also for SIM calls. The voicemail of one user on the server (4.32) is removed. SIM calls need the sound helper
- The admin panel can ask a phone for its voice messages, only if the user switched that on in the app; nothing is stored on the server

## 4.33 (2026-12-28, app only)

- Default SIM or line for calls (Calls, menu, call settings) now also applies to the dial pad: one green button instead of one per line. Hold the button to call once with another line or to change the default. Extensions still go over SIP
- Dial pad: copy and paste. A paste button while the number is empty, and tapping or holding the number shows both. Spaces, dashes, Persian digits and text around the number are removed

## 4.32 (2026-12-26, app and server; not yet tried on a phone)

- Voicemail for each user, chosen in the app (Calls, menu, "پیام‌گیر صوتی"): off, on this phone, or on the server, after 10 to 40 seconds. On the phone the app answers by itself and the message stays there. On the server it also works while the phone is off or busy, and only that user sees the message
- Own greeting, recorded in the app; messages are played, deleted and called back there, with a notification for a new one
- It takes calls that ring for this person alone. Calls to several people still follow the panel's "no answer" rule, and a voicemail never joins a group call. Update the server first; an older server does not mark such calls, so the phone does not answer them by itself

## 4.31 (2026-12-26, app and server; the app part not yet tried on a phone)

- An incoming SIP or extension call opens the full call screen, also over the lock screen, like SIM calls. While another app is in use Android shows it as a banner at the top
- Ringing tone while a SIP call waits for an answer. The server only reports that the other phone rings; the app played nothing
- Panel, routing table: a VPN (WireGuard interface `wg-vpn`) as a third way out. IPv6 addresses of the names in the table are blocked, because the tunnels carry only IPv4

## 4.30 (2026-12-24, app and server)

- A group call can also start from a SIP call, whether you called or were called: "add call" moves the running call into the room without hanging up. When only the owner is left, the call ends
- Panel: the call history shows group calls with the right people
- Trunks keep trying to register. Asterisk gave up after 10 attempts by default, so a trunk stayed offline after a long network outage

## 4.29 (2026-12-24, app and server)

- Group call: up to 8 people over SIP can join a SIM call, extensions and outside numbers. Each one is shown with their state and can be removed alone. The sound is mixed on the server (Asterisk ConfBridge), so the server has to be updated first; with an older server one person can be added, as in 4.28

## 4.28 (2026-12-24, app only)

- Three-way call between a SIM call, the owner of the phone and somebody on SIP: "add call" in the call screen offers the extensions and any number over a SIP line. When the third person leaves, the SIM call goes on

## 4.27 (2026-12-24, app only)

- The phone pages work like the phone app of Samsung phones: large titles that shrink while scrolling, rounded cards, tapping a call or contact opens its buttons in place, swiping right calls and swiping left writes a message, and letters at the side of the contacts
- Dial pad: a green button for each line, names found with the keys (T9, Persian and Latin), saving an unknown number, and the last number with an empty call
- Call screen: slide or tap to answer or reject, hold, add a call, merge calls, Bluetooth button

## 4.26 and 4.26.1 (2026-12-24, app and server)

- New "Calls" page: SIM and SIP calls together, by day, with filters, search, calling back on the same line and deleting. Missed calls are counted on the tab
- New "Contacts" page: favourites, extensions, search, and a page for each contact or number with its calls, blocking, editing, sharing and deleting
- New "Call settings" page: fixed line for calls, blocked numbers, rejecting hidden numbers, silencing unknown numbers, ready-made replies, key tones, and the operator's services (call forwarding, call waiting, own number) for each SIM
- Incoming calls can be rejected with a text message
- Operator codes such as `*140#` can be dialled. This only works from the phone itself, not for VoIP users or other phones
- Automatic update: `server/publish-app.sh` puts an APK on the server. The sound helper installs it without asking when there is no call; without the helper Android asks. Only an APK with the same signing key is accepted
- Devices moved from the tabs to Settings
- New private signing key. It installs over older versions on Android 9 and later; the old key was a public test key
- The app is now called nsms, and no server address is built in: enter your own in Settings

## 4.25 (2026-12-24, app only)

- nsms can be the default phone app. It then shows its own call screen instead of the phone's, also over the lock screen, with an incoming-call notification, call waiting, holding, choice of the SIM and the proximity sensor. The phone still does the ringing
- The call screen (`CallActivity`) contains only the call, so no messages can be seen on a locked phone
- Tapping a phone number in another app opens it in the dial pad

## 4.24 (2026-12-24, app only)

- Control of SIM calls (hang up, mute, sound output, keypad) now uses the permission `MANAGE_ONGOING_CALLS`, which the sound helper or adb grants. The phone keeps its own phone app and call screen
- Without being the default phone app nsms still controls the call, and the phone's own call screen stays

## 4.23 (2026-12-24, app and server; transfer not yet tried on a real SIM call)

- Transfer: a running SIM call can be handed to an extension, on the SIM phone itself, from another linked phone, or from the VoIP user who took it. The extension sees the number of the outside caller
- On the SIM phone the owner keeps talking until the extension answers, and can take the call back
- A VoIP call that is handed on and not answered rings the first user again
- Fixed: calls and SMS to contacts and conversations lost the "+" of foreign numbers and of +98 landlines; SIP calls keep the "+" instead of "00"
- Messages and lists now show above the call screen

## 4.22 (2026-12-24, app and server; not yet tried on a phone)

- App: keypad during a call, for voice menus. Works in VoIP calls, in SIM calls on this phone and in SIM calls through another phone. For SIM calls, nsms must be the default phone app of the phone with the SIM
- VoIP calls send keys as telephone-event (RFC 4733), or as tones if the other side does not support that
- A gateway phone passes the keys of a VoIP user on to the SIM call
- Server: the relay accepts key presses for calls through another phone

## 4.21 (2026-12-24, server only; not yet tried with a real Navatel login)

- Panel: a personal Navatel number can be a SIP line. Enter the number and the code from the SMS; no SIP password is needed. New kind "نواتل با کد پیامکی"
- New optional service `server/navatel-gw/` (Node.js) that keeps these numbers logged in and passes calls on to Asterisk in both directions, with key presses

## 4.20 (2026-12-24, server only)

- SIP providers: number format (as dialed, 98..., +98...). Navatel only accepts 98..., and only from an Iranian address
- Routing table: open connections to a changed destination are closed, so they move to the new way at once

## 4.19 (2026-12-24, admin panel only)

- SIP page: choose each person's outgoing lines by tapping them; the number on a line is its order, and every tap is saved at once

## 4.18 (2026-12-24, server only)

- Panel page "مسیر اینترنت": a routing table that says which IP, range or domain name is reached with the address of a second server and which directly
- `tunnel/`: the root script that keeps the WireGuard tunnel up and applies the table; the panel itself gets no network rights
- Connections that others open to the server are always answered directly, so a wrong entry locks nobody out

## 4.17.1 (2026-12-24, admin panel only)

- The Navatel page can send an SMS directly and shows the line's last messages; before, sending was only behind "پیام جدید" on the messages page
- After sending with the API line from the messages page, the list switches to that line, so the result is visible

## 4.17 (2026-12-24, server and app; menu keys on a real SIM call and a real provider not yet tested)

- App: choose the outgoing line of a VoIP call (automatic, SIM 1 or 2 of a gateway phone, or a SIP provider). Only the lines the user is allowed to use are offered, and the server checks this again
- Panel: new page "تماس ورودی و منوی صوتی" with one target per incoming line: everyone, one extension, several extensions, a voice menu, voicemail or nobody
- Voice menus (IVR): recorded or uploaded greeting, keys 0-9, direct dialing of extensions, a fallback, menus inside menus
- Ring time, a "no answer" target, business hours, voicemail with an optional greeting, and recent calls
- Phones with an extension can be rung too, not only VoIP users

## 4.16 (2026-12-24, app only)

- Notifications for messages and calls show the contact name instead of the number

## 4.15 (2026-12-24)

- Fixed: no notification for received API SMS. The phone checked only every 15 minutes; now it hears within about 30 seconds
- SIP providers over TCP, besides UDP and TLS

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
