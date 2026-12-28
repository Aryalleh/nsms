# nsms SIP gateway

nsms turns a SIM phone into a line for VoIP users. An Asterisk server on eu-1 connects the VoIP users, the SIM
phones and any outside SIP providers. Everything is managed from the web panel.

- Last updated: 2026-12-24, nsms 4.17
- Related: [call audio](CALL-AUDIO.md) (how the sound of a SIM call is reached), [changelog](../CHANGELOG.md)

## 1. Status

| Part | Status |
|---|---|
| VoIP users, extensions, contact list | Live |
| Calls out through a phone's SIM, with sound | Confirmed on a real call (4.12: S5e to S25 to a phone number) |
| App over public TLS + SRTP, or over Tailscale | Live |
| Several outbound lines with failover | Server live, tested with simulated phones |
| Incoming SIM calls to VoIP users | Server live, tested with simulated phones. **Not tested on a real phone; needs app 4.13** |
| Choosing SIM 1 or SIM 2 for a line | Same as above |
| SIP providers (trunks), UDP and TLS | Tested with the server calling itself. **No real provider tried yet** |
| Starting the audio helper without a computer | Built. **Pairing never confirmed on a phone** |
| Choosing the line in the app, voice menus, voicemail, business hours (4.17) | Tested on a separate Asterisk 18 with simulated phones. **Keys pressed on a real SIM call not tried yet** |
| SMS over SIP | Not started |

Open problems are in [section 10](#10-known-problems-and-open-work).

## 2. How it fits together

```
VoIP user (nsms app or any softphone) ──SIP──▶ Asterisk (eu-1) ──SIP──▶ nsms on the SIM phone ──▶ SIM call
SIM call comes in ──▶ nsms on the SIM phone ──SIP──▶ Asterisk ──▶ chosen VoIP users ring
SIP provider ◀──SIP──▶ Asterisk
nsms panel ──AMI──▶ Asterisk (writes users, lines and routes)
```

There are three kinds of endpoint:

| Kind | In the panel | What it may do |
|---|---|---|
| `user` | «کاربر VoIP» | Call extensions and outside numbers; receive calls. Up to 3 devices at once |
| `phone` | «گوشی سیم‌کارت» | The same, and its SIMs serve as lines. One device |
| `trunk` | «ارائه‌دهنده SIP دلخواه (ترانک)» | A line only. Its incoming calls can ring users but never dial out |

`gateway` and `test` are base endpoints defined by hand in `pjsip.conf`. The panel cannot change their password or delete them.

## 3. Using the panel

Open `https://gw.example.com/nsms/admin`, tab «دروازه SIP».

**Add a VoIP user or SIM phone**

1. «افزودن», choose the type, enter a name and a username (a lowercase letter first, then lowercase letters, digits, `-` or `_`).
2. Leave the password empty to have a strong one made. It is **shown only once**.
3. Leave the extension empty to get the next free one from 201 to 299.
4. In the nsms app: «دستگاه‌ها», «اسکن QR». In another softphone, enter the shown details by hand.

**Add a SIP provider**

1. «افزودن», type «ارائه‌دهنده SIP دلخواه (ترانک)».
2. Enter the provider's server, UDP, TCP or TLS, port (default 5060, or 5061 for TLS), username and password.
3. «شماره‌ای که مخاطب می‌بیند» is the caller number to send. Empty means the username.
4. Turn on «ثبت‌نام نزد ارائه‌دهنده» unless the provider sends calls to a fixed address. Its list entry then shows whether registration worked.

**Choose the routes**

- «تماس ورودی پیش‌فرض» sets who rings for incoming calls. The default outbound lines are the first row of «هر نفر با کدام خط زنگ می‌زند».
- Editing a user can give that user their own lines, or no outside calls at all.
- Editing a phone can set who rings for the whole phone, SIM 1 or SIM 2. Editing a provider sets who rings for it.
- Until someone is chosen, **every VoIP user rings**.
- A line that is in use as a route cannot be deleted until the route is changed.

**Choose where each incoming call goes** (4.17)

Page «تماس ورودی و منوی صوتی», first card. There is one row for each SIM of each phone and for each provider. The target can be
everyone, one extension, several extensions, a voice menu, voicemail or nobody. It is saved at once.

**Make a voice menu (IVR)**

1. Same page, «منوی تازه». Give it a name.
2. Record the greeting with the microphone, or choose a sound file (up to 2 minutes). The browser converts it to 8 kHz.
3. Choose a target for each key. A target can be another menu.
4. «گرفتن مستقیم شماره داخلی» lets the caller dial 201 to 299. Key 2 is then taken.
5. Choose what happens after three empty or wrong tries, and save.
6. In the first card, set the menu as the target of a line.

**Rules for all lines:** ring time (10 to 90 seconds), where to go when nobody answers, and business hours with a target for the other
hours. A line set to nobody ignores these rules.

**Voicemail of one user** (4.34) lives on the phone only, for SIP and SIM calls, and is switched on in the app. Asterisk adds the header
`X-Nsms-Direct: 1` to a call that rings for one person alone, and only then may the app answer it. SIM calls are answered through the
sound helper; without it they are left alone. If the user allows it in the app, the admin panel («کلیدها و دستگاه‌ها», «پیام‌های صوتی»)
asks the phone for the list or one message at that moment (`vm:list`, `vm:sound:<id>` in the call queue, answered with `/gw/vm_put`).
Nothing is stored on the server, and app keys cannot ask.

**Voicemail** is played and deleted on the same page. Messages are kept 30 days, at most 200, up to 2 minutes each. There is no
notification in the app yet.

**Choose who may use which line** (4.19): «دروازه SIP», «هر نفر با کدام خط زنگ می‌زند». Tap a line to switch it on or off; the number
is the order, and a line switched on goes to the end. «پیش‌فرض» follows the default row, «فقط داخلی» allows no calls out.

**Choose the line in the app** (4.17): the dialer shows «خودکار» and every line this user may use. To offer a provider, add
it to the user's own routes, or to the default routes if the user has none.

## 4. Call rules

**Internal.** Dial 201 to 299. An unknown extension is refused and never reaches a SIM. 1xx is not used because emergency
numbers such as 110 and 112 are there.

**Outbound.** The user's own list is used, otherwise the default list. Up to 5 lines, tried in order.
The next line is tried only if the current one could not take the call: the phone is offline, already busy with
another call, or the line failed. A line chosen in the app is used alone, without a second try. It is not tried when the person called is busy on a provider line, or does not answer.

**Incoming.** Who rings is looked up in this order: the SIM (`s25.1`), the phone or provider (`s25`), the default,
then everyone. All chosen users who are online ring at once, for up to 60 seconds unless the panel says otherwise. Then
the "no answer" target is used, once.

**Menus and voicemail answer the call.** On a SIM call the SIM is answered as well, so the caller pays from that moment and the
phone's owner can no longer take it on the phone. Keys on a SIM call are heard as tones in the call's sound.

**A SIM call coming in.** The SIM call is answered only after a VoIP user answers. Until then the phone rings as
usual and its owner can answer on the phone itself. «تماس‌های ورودی سیم» in the app turns this off; it is on by default.

**One SIM call at a time per phone.** A bridged call is refused while the owner is on the phone.

## 5. The SIM phone

In the app, open «خط SIP», connect the account and turn on the gateway. Pick the outgoing SIM there; a route
such as `s25.2` overrides it.

The sound of a SIM call needs the **audio helper** (`ShellBridge`), which runs as Android's `shell` user.
**It must be started again after every phone restart and every app update.** Without it, calls through the SIM do not work.

- With a computer: `android/tools/bridge.sh -s SERIAL` (USB debugging on; `adb devices` lists serials).
- Without a computer, Android 12 or later: «راه‌اندازی بدون رایانه». Turn on Wireless debugging, choose pairing with a code and
  type the code into the nsms notification. This is needed once; later starts are meant to be automatic. Not confirmed yet.

During a bridged call the phone's own microphone is muted, and restored afterwards. The SIP page shows a sound
report for the last call.

How the helper works:

- It is started from the installed APK with `app_process` and listens on 127.0.0.1 only. The app gets its random token through a
  broadcast that only `shell` and the system may send.
- Commands: `state`, `ring`, `answer`, `hangup`, `report`, `audio`. There is no general command execution.
- Recording and playback must both use a context named `com.android.shell`. Without it Android refuses the
  recorder. That was why 4.11 connected without sound.
- `SelfAdb` pairs with the phone's own Wireless debugging and grants the app `WRITE_SECURE_SETTINGS`, used only to turn
  Wireless debugging back on. `AdbClient` and `Spake2` are our own code.

## 6. Server (eu-1)

Ubuntu 26.04, 1 CPU, 0.8 GB RAM, about 2 GB free disk. Expect only a few calls at once.

| Port | Reachable from | Use |
|---|---|---|
| 443/tcp | Internet | Caddy: panel, contact list, SMS API |
| 5061/tcp | Internet | SIP over TLS, certificate for `gw.example.com` |
| 10000–10100/udp | Internet | Call audio (RTP; SRTP for the nsms app) |
| 5070/udp and 5070/tcp on <public IP> | Internet | UDP and TCP SIP providers |
| 5060/udp on <Tailscale IP> | Tailscale only | SIP without TLS |
| 5038/tcp, 8091/tcp | 127.0.0.1 only | AMI, nsms-inbox |
| 4569/udp | Listening, unused | IAX2; should be turned off |

**Never open plain 5060 to the internet**; it attracts password guessing. fail2ban watches Asterisk. The provider's cloud
firewall must also allow the public ports.

| File | Content | Changed by |
|---|---|---|
| `/opt/nsms-inbox/` | Panel and API | Deploy |
| `/etc/nsms-inbox.env` | `APP_KEY`, `ADMIN_PASSWORD`, `AMI_*`, `SIP_*` | By hand |
| `/etc/asterisk/pjsip.conf` | Transports, base endpoints | By hand |
| `/etc/asterisk/pjsip_wizard.conf` | Users, phones, trunks | **Panel only** |
| `/etc/asterisk/extensions.conf` | Copy of `server/nsms-inbox/asterisk/extensions.conf` | Deploy |
| `/etc/asterisk/nsms-sip.env` | Passwords of the base endpoints (root only) | By hand |
| `/var/lib/nsms-voice/` | Menu greetings and voicemail, shared by Asterisk and the panel | **Panel only** |
| `/etc/systemd/system/nsms-inbox.service.d/voice.conf` | Copy of `asterisk/nsms-inbox-voice.conf`; lets the panel write that folder | By hand |

`install.sh` installs nsms-inbox only. It does **not** set up Asterisk; on a new server these parts are done by hand:

1. Install Asterisk with PJSIP and set the RTP range in `rtp.conf`.
2. Define `transport-tls`, `transport-trunk-udp` and `transport-trunk-tcp` in `pjsip.conf`; the panel uses these exact names for trunks:
   ```
   [transport-trunk-udp]
   type=transport
   protocol=udp
   bind=<public IP>:5070
   [transport-trunk-tcp]
   type=transport
   protocol=tcp
   bind=<public IP>:5070
   ```
   A new transport needs an Asterisk **restart**; a reload is not enough.
3. Add an AMI user in `manager.conf`, bound and permitted to 127.0.0.1, with `system,call,command,reporting,config` for read and write.
4. Copy `extensions.conf`. Make the sound folder with `install -d -m 2770 -o asterisk -g asterisk /var/lib/nsms-voice`, and copy
   `nsms-inbox-voice.conf` to `/etc/systemd/system/nsms-inbox.service.d/voice.conf`.
5. Set in `/etc/nsms-inbox.env`: `AMI_HOST`, `AMI_PORT`, `AMI_USER`, `AMI_PASS`, `SIP_TS_HOST`, `SIP_PUB_HOST`, `SIP_PORT`, `SIP_PORT_TLS`, `SIP_RTP`.
   Without `AMI_PASS` the SIP part stays off.

### Second address (routing table)

eu-1 can reach chosen destinations with the address <second server>. Panel: «مسیر اینترنت».

- The exit is a WireGuard tunnel with NAT: `wg-quick@wg-ir` on eu-1 (10.77.0.2), `wg-quick@wg-eu` on <second server> (10.77.0.1). Everything that is not in the table goes out directly.
- The panel only writes `routes.json` in its own state folder. `/usr/local/sbin/wg-ir-check` (root; started by `wg-ir-check.path` on a change and by `wg-ir-check.timer` every minute) checks the list again, fills routing table 178 and reports in `/run/nsms-routes.json`.
- The smallest range wins. «مستقیم» is for an exception inside a range that uses the tunnel. Names are looked up again every minute.
- Connections opened from outside are marked and answered directly, also when the other side is in the table.
- The network between the servers drops a UDP connection that begins with a WireGuard handshake; the script sends a few random packets first. So <second server> must not have an `Endpoint` for eu-1.
- Outgoing only. For a SIP provider, signalling goes through the tunnel, but Asterisk still announces <public IP> for the sound; test the sound both ways.
- Tunnel off (`systemctl stop wg-quick@wg-ir`): the destinations go out directly again. Tunnel broken but on: they are unreachable until it reconnects, normally within a minute.

### Personal Navatel numbers (navatel-gw)

`server/navatel-gw/` lets somebody use their own Navatel number as a line, with a login by SMS code as in the Navatel app. In the panel: SIP page, "تازه", kind "نواتل با کد پیامکی". The panel shows this kind only if the service is set up.

- Navatel side: SIP over WebSocket and WebRTC sound. Asterisk side: plain SIP and RTP on this server only; every number has its own address `127.0.1.<id>:5062` and is a normal trunk (`nava1`, ...), so outgoing lines, incoming targets and menus work as for any provider. Sound is Opus on both sides and is not converted in between.
- The tokens are as good as a password: they are only in `/var/lib/private/navatel-gw/accounts.json` (mode 600), never in the panel, the log or a backup of the panel. The service renews them itself. If Navatel refuses the renewal, the panel says so and "ورود دوباره با پیامک" logs in again on the same line.
- The panel talks to the service on `127.0.0.1:8092` with `NAVATEL_KEY`. One SMS per number and minute, ten per hour in total.
- Navatel's chat messages are refused by this service, so that the Navatel app still gets them.
- The address `voice.navaphone.com` has to go through the Iranian address (routing table).

Setup, as root, with the repo's `server/navatel-gw` in the current directory:

```sh
apt-get install --no-install-recommends nodejs npm     # Node.js 20 or newer; npm is only needed for the next step
install -d /opt/navatel-gw && cp *.mjs package.json package-lock.json /opt/navatel-gw/ && (cd /opt/navatel-gw && npm ci --omit=dev)
umask 077; printf 'NAVATEL_KEY=%s\nASTERISK_ADDR=<public IP>:5070\n' "$(openssl rand -hex 24)" > /etc/navatel-gw.env
install -m 644 navatel-gw.service /etc/systemd/system/
install -D -m 644 nsms-inbox-navatel.conf /etc/systemd/system/nsms-inbox.service.d/navatel.conf
systemctl daemon-reload && systemctl enable --now navatel-gw && systemctl restart nsms-inbox
```

`ASTERISK_ADDR` is the address of `transport-trunk-udp`. Asterisk needs an Opus codec module. Log: `journalctl -u navatel-gw`.

## 7. Updating the server

1. Back up `/opt/nsms-inbox`, `extensions.conf`, `pjsip.conf`, `pjsip_wizard.conf` and `gateway.db`.
2. Copy the files from `server/nsms-inbox/`, and `asterisk/extensions.conf` to `/etc/asterisk/`.
3. `systemctl restart nsms-inbox`, then `asterisk -rx "dialplan reload"`.
4. Check that both services are active and the devices registered. If not, restore the backup.

Caddy on this server also serves an unrelated site. Do not touch its block.

## 8. Technical notes

**Routing data (AstDB)**, written by `nsms_sip.py` and read by `extensions.conf`:

| Key | Value |
|---|---|
| `nsms-user/<name>` | `user`, `phone` or `trunk` |
| `nsms-ext/<201-299>`, `nsms-extof/<name>` | Extension to name, and back |
| `nsms-out/<name>` | `none`, or lines in order: `s25`, `s25.2`, `mytrunk` |
| `nsms-in/<line>` | A target: `all`, `none`, `vm`, `@<menu>`, or users and phones |
| `nsms-menu/<menu>.<0-9>`, `.none`, `.ext` | Target of a key, the fallback target, and 1 when extensions may be dialed |
| `nsms/noanswer`, `nsms/closed` | Targets |
| `nsms/ring-time`, `nsms/hours-time`, `-days`, `-tz` | Ring time and business hours; no `hours-time` means always open |
| `nsms/default-out`, `nsms/default-in` | The defaults. `default-in` unset means everyone |
| `nsms/all-users` | Every `user`, kept up to date by the panel |

AstDB values are kept under 240 characters, which limits very long user lists.

**Dialplan contexts:** `from-internal` (users), `from-gateway` (phones), `from-trunk` (providers, can only ring users), `nsms-ext`,
`nsms-user`, `nsms-outbound` (failover), `nsms-inbound`, `nsms-menu`, `nsms-vm`, `nsms-answer`.

**Special numbers between server and phone:** `sim2_09121234567` asks the phone to use SIM 2. `in1_09121234567` tells the server
that SIM 1 is ringing with that caller. `09121234567*s25.2` is a user choosing a line; the server refuses it with 403 unless the
user may use that line.

**Recent calls** come from Asterisk's `Master.csv`. The dialplan sets the account code to `in:<line>`, `out:<line>` or `int`.

**Things that already cost time**

- The AOR must have the same name as the user, or registration is refused. `type=wizard` guarantees this.
- AMI `UpdateConfig` escapes `;` itself. Escaping it beforehand broke TLS providers.
- Extensions, usernames and phone numbers must not overlap: usernames start with a letter.

**App:** pure-Java SIP and RTP in `android/src/ir/nsms/app/sip/`, G.711 only, SRTP with SDES keys over TLS. `SipService` keeps the
registration, `SimBridge` joins a SIP call to a SIM call, `SimCallReceiver` notices a ringing SIM.

**Contact list:** `POST /nsms/sip/contacts` with the app's own SIP username and password. It also returns the user's lines. 10 wrong tries block an address for 10 minutes.

### Keys during a call

The app offers `telephone-event` next to G.711. A key lasts 160 ms, followed by an 80 ms gap; if the other side has no `telephone-event`, the tone goes into the sound. A gateway phone that receives a key plays it through the mobile network if nsms may control calls (`MANAGE_ONGOING_CALLS`, granted by the sound helper), else as a tone in the sound of the SIM call.

### Three-way call (SIM call + owner + SIP)

"Add call" on the SIM phone sends `conf:<extension>` or `conf:<number>*<line>`. The phone places a normal SIP call and, once it is answered, opens the helper with `audio conf`:

- the SIP side gets `VOICE_CALL` (the caller and the owner's microphone); the microphone is not muted
- the SIP person is played into the SIM call and on the phone's own earpiece or speaker
- `transfer:back`, or the third person hanging up, ends only the SIP side; the end of the SIM call ends both
- `conf:` is accepted only from the phone's own call screen, not from linked phones
- it needs the helper, a registered SIP account and the gateway switch, like a transfer

### Group call

With a server from 4.29 the phone sends `conf:room*` instead: it dials `room*` and sits in a ConfBridge room of its own (`nsms-<user>`). `POST /nsms/sip/room` (`user`, `pass`, `op` = `list`, `add` with `to`, `drop` with `id`) rings the others into it, at most 8, with the lines and rights of that user. `add` works only while the user is in the room. A running SIP call can become a group: `add` then also carries `call` (the SIP Call-ID on the phone) and `peer`, and the server moves both sides into the room with an AMI `Redirect`; `contacts` announces this with `roomSip`. When the user leaves, everybody is put out and calls that still ring are ended. The modules `app_confbridge` and `bridge_softmix` have to be loaded.

### Transfer

- **Running SIM call of a gateway phone:** the app calls `to<extension>_<number>` (only allowed in `from-gateway`), shows that number to the extension, and starts the sound bridge when the extension answers. Needs the gateway switch, the sound helper and a registered SIP account on that phone; without them the button is hidden. When either side hangs up the SIM call ends too, except with "برگرداندن به این گوشی".
- **VoIP call:** the app sends a REFER. If the new extension does not answer in 45 seconds, declines or is offline, `nsms-user` rings the first user again (`BLINDTRANSFER`).
- **Through another linked phone:** the actions `transfer:<extension>` and `transfer:back` go to the SIM phone like mute and hang up.

## 9. Troubleshooting

| Problem | Check |
|---|---|
| Call through the SIM fails or has no sound | Is the helper running? Start it again, then read the sound report on the SIP page |
| Incoming SIM calls do not ring VoIP users | App 4.13, helper running, gateway and «تماس‌های ورودی سیم» on, line not set to nobody |
| App does not connect | Server name, TLS or Tailscale choice, password; ports 5061/tcp and 10000–10100/udp |
| Connected, but silent on a softphone | 10000–10100/udp blocked |
| Keys do nothing in a menu | On a SIM call: is the helper running? For a provider added before 4.17, open it in the panel and save it again |
| Provider not registered | `pjsip show registrations`; username, port, UDP, TCP or TLS |
| Provider registered, but every call out ends at once | Look at its answer: `asterisk -rx "pjsip set history on"`, call, `pjsip show history`. Navatel (`voice.navaphone.com`): `480` with cause 63 = the call came from a foreign address, route it through <second server>; `403` or `404` = number not in the form 98... |

Useful on the server:

```bash
asterisk -rx "pjsip show contacts"          # who is connected
asterisk -rx "pjsip show registrations"     # providers
asterisk -rx "core show channels"           # calls now
asterisk -rx "database show"                # routes
journalctl -u nsms-inbox -n 50
```

SIP answers from this dialplan: 403 = outside calls or incoming calls are set to nobody; 480 = no answer, or nobody to ring is online.

## 10. Known problems and open work

- **TLS certificate copy is not scheduled.** `/usr/local/sbin/nsms-sip-certsync` copies Caddy's renewed certificate to Asterisk, but no cron
  job or timer runs it. Asterisk's copy ends on **2027-02-11**; after that the app cannot connect over TLS. Until it is
  scheduled, run it by hand after Caddy renews.
- **A call can stay open if a device vanishes without hanging up.** `rtp_timeout` is 0, so Asterisk never notices. Two test calls stayed open
  for 2.5 hours on 2026-12-23. To clear one: `asterisk -rx "channel request hangup <channel>"`.
- Real incoming SIM call on the S25, including whether the caller number is visible and whether the helper can answer.
- SIM 1 / SIM 2 choice on a real phone, and the «تماس‌های ورودی سیم» switch.
- A real SIP provider.
- Voice menu keys on a real SIM call: whether the tones survive the way through the phone.
- Pairing without a computer on the S25.
- Turn off unused IAX2 (4569/udp).
- SMS over SIP. (API SMS moved to the server in 4.14, see [API-SMS.md](API-SMS.md).)

### Test for the S25 with 4.13

1. Install 4.13 and start the helper again.
2. Call the S25 from another phone. The VoIP users should ring with the caller's number.
3. Answer on the S5e; check sound both ways, then hang up from each side in turn.
4. Repeat, answering on the S25 itself. The VoIP users should stop ringing.
5. Call out from the S5e with the route set to `s25.1`, then `s25.2`.

### What was tested for 4.13

On eu-1 with temporary users and simulated devices, since deleted:

| Case | Result |
|---|---|
| SIM 1 rings, user answers | Sound both ways, correct caller number |
| SIM 2 set to nobody | Refused (403) |
| First line refuses, provider is next | Call goes through the provider, sound both ways |
| Person called does not answer | Ends (480), no second line tried |
| Call in from a provider | Chosen user rings, sound both ways |
| Provider registration over UDP and TLS | Registered |
