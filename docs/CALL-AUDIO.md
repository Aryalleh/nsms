# Call audio on a second device, without root

How to carry the voice of a SIM call from the SIM phone to another device, and how nsms could do it.

- Written: 2026-12-23, against nsms 4.6
- Status: **works in the app since 4.12**, confirmed on a real call on the S25 (2026-12-23). It was built over SIP, not as the
  direct link proposed in section 4; see [SIP-GATEWAY.md](SIP-GATEWAY.md) for what exists now. This file is the research behind it.
- Source: reading the decompiled code of iTell 1.9 (SIM phone) and iTell second 1.7 (answering device),
  plus itellapp.com. iTell itself was not tested on a live call.

Labels: **[seen]** = read in iTell's code or site. **[known]** = general Android knowledge, not checked on
our phones. **[plan]** = our proposal.

## 1. Short answer

Moving call audio to another device without root is impossible for a normal
app. It is not true for a process started through **ADB**, which runs as the `shell` user. `shell` has audio
permissions that apps cannot get. Whether it works in both directions depends on the phone.

| Runs as | Call audio |
|---|---|
| Normal app | Blocked |
| `shell` (ADB) | Often possible, depends on model and Android version |
| root | Widest access |

The two directions are not equally hard:

- **Downlink** (hear the caller): fairly standard.
- **Uplink** (caller hears us): the hard part, different per chipset.

## 2. How iTell does it

```
caller -> SIM phone -> shell helper records -> Opus -> AES-GCM -> second device speaker
caller <- SIM phone <- shell helper plays   <- Opus <- AES-GCM <- second device mic
```

### 2.1 Getting `shell` without a computer [seen]

1. The user enables Wireless debugging and pairs with a QR code or 6-digit code.
2. The app acts as its own ADB client and connects to the phone it runs on.
3. It starts a Java class from its own APK as `shell`:

   ```
   CLASSPATH=<path of the APK> app_process /system/bin --nice-name=itell_shell com.itellapp.android.shell.ShellMain
   ```

4. The helper presents itself as `com.android.shell` and returns a Binder to the app through a ContentProvider.
   It is started with a token and only accepts the app's UID.

The helper does not survive a restart. iTell starts it again through Wireless debugging.

Permissions the helper checks: `CAPTURE_AUDIO_OUTPUT`, `CALL_AUDIO_INTERCEPTION`, `MODIFY_PHONE_STATE`.

### 2.2 Downlink: recording the caller [seen]

`AudioRecord`, 16-bit PCM. The variants, in the order they are listed:

| Name | Source | Format |
|---|---|---|
| `down` | `VOICE_DOWNLINK` (3), caller only | call rate, mono |
| `down8` | `VOICE_DOWNLINK` | 8 kHz, mono |
| `call2` | `VOICE_CALL` (4), both sides | call rate, stereo |
| `call2_8` | `VOICE_CALL` | 8 kHz, stereo |

- If a capture gives exact zeros, it moves to the next one and remembers what worked on this phone.
- With `VOICE_CALL` it picks the channel that carries the caller.
- `MIC` is an extra fallback for some methods only.
- Another path is the hidden `AudioManager.getCallDownlinkExtractionAudioRecord(AudioFormat)`.

### 2.3 Uplink: putting our voice into the call [seen, partly]

- Hidden `AudioManager.getCallUplinkInjectionAudioTrack(AudioFormat)`, after checking the hidden
  `isPstnCallAudioInterceptable()`.
- An `AudioTrack` with a chosen usage, in some cases pinned to the telephony output device
  (`AudioDeviceInfo.TYPE_TELEPHONY`, 18).
- Vendor routes, with separate branches for Qualcomm, MediaTek and Samsung Exynos, including call-redirect
  audio modes and audio HAL parameters.

There are 31 method codes. **The exact steps per phone ("audio recipes") are downloaded, signed and encrypted,
from iTell's server. We do not have them**, so we have to find what works on our own phones.

#### Confirmed working on SM-S938B (Samsung + Snapdragon), 2026-12-23

The caller heard an injected tone. The recipe that worked (iTell's `s6`):

1. Run as a context that reports `getPackageName`/`getOpPackageName`/`getAttributionSource` =
   `com.android.shell` (uid 2000). Without this, `AudioFlinger` rejects the track with
   `EX_SECURITY: invalid attr ... packageName: android`. This was the real blocker, not the format.
2. Build `AudioManager` via its private `AudioManager(Context)` constructor with that context.
3. Uplink `AudioTrack`: `AudioAttributes(USAGE_VOICE_COMMUNICATION + CONTENT_TYPE_SPEECH)` with
   `AudioAttributes.Builder.semAddAudioTag("VOICE_TX")` (Samsung), PCM16 16 kHz mono, `MODE_STREAM`,
   `AudioTrack.Builder.setContext(shellCtx)`, then `setPreferredDevice(TYPE_TELEPHONY, 18)`.

The plain `getCallUplinkInjectionAudioTrack` path (our first try) fails for the same identity reason.

#### Injection format [seen]

Opus is only used between the two devices. It is decoded before injection; the call gets raw PCM.

| Property | Value |
|---|---|
| Encoding | `ENCODING_PCM_16BIT`, signed, little-endian |
| Sample rate | 16 000 Hz by default, 8 000 Hz as a setting |
| Channels | Mono (`CHANNEL_OUT_MONO`) |
| Chunk | 20 ms = 320 samples = 640 bytes at 16 kHz |
| Track | `AudioTrack`, `MODE_STREAM` |

One method reads which formats the telephony output device supports. It can then use a multiple of the base
rate (for example 48 kHz) and stereo.

The format is the easy part. Where the `AudioTrack` is routed decides whether the caller hears anything.

#### Why the SIM phone's microphone is muted [seen]

The user talks through the second device, so iTell mutes the SIM phone's own microphone on purpose:

- **Room noise:** the caller would hear the bag, pocket or room around the SIM phone.
- **Double voice:** if both devices are near the user, the caller hears them twice, slightly delayed.
- **Privacy:** people near the SIM phone could be heard without knowing it.

It uses the normal microphone mute, and on Android 13+ can also set the audio mode to `MODE_CALL_REDIRECT`.

**Muting can also cut the injected voice on some phones.** iTell's root-only mic option checks for this: if our
voice disappears after the mic is closed, it opens the mic again and remembers it for that Android build.

### 2.4 Codec and playback [seen]

| Item | Value |
|---|---|
| Codec | Opus through `MediaCodec`, 16 kHz mono |
| Bit rate | 24 / 16 / 12 / 10 kbit/s for 1 / 2 / 3 / 4 frames per packet |
| Fallback | µ-law |
| Second device mic | `VOICE_COMMUNICATION` with AEC, NS and AGC when available |
| Second device output | `USAGE_VOICE_COMMUNICATION`, written in 10 ms blocks |
| Jitter buffer | starts at 60 ms, adapts; plays 3 % faster or slower to get back to target |

### 2.5 Transport [seen]

| Situation | Path |
|---|---|
| Nearby | Bluetooth LE (GATT) |
| Same Wi-Fi or hotspot | UDP, DSCP EF (traffic class 184) |
| Far apart | Relay server: `wss://` plus a UDP voice channel |

AES-256-GCM, with a packet counter in the nonce and a 64-packet replay window for voice.

## 3. What nsms already has

| Need | Today | Where |
|---|---|---|
| Place a call on a chosen SIM | Yes | `Telephony.placeCall` |
| Answer, hang up, mute, route | Yes, with `MANAGE_ONGOING_CALLS` (Android 12+) | `CallService.control` |
| Call state on the other phone | Yes | ops `call_state`, `call_set` |
| Pairing | Yes, QR or 16-character code | `Direct`, `Link` |
| Encrypted LAN link | Yes, AES-256-GCM, port 47821 | `Direct` |
| Remote link | Yes, long polling, fine for control but **not for voice** | `server/nsms-inbox` |
| `shell` helper | Test probe only, not shipped | `android/tools/shell/ShellAudio.java` |
| Audio capture and injection | **No** | |
| Opus, jitter buffer, voice transport | **No** | |

nsms has `minSdkVersion 21`, so the answering side can run on the **Galaxy Tab S5e (SM-T725, Android 11)**,
where iTell second cannot be installed (it needs API 31).

## 4. Proposed design [plan]

```
SIM phone                                             Second device (e.g. Tab S5e)
CallService     control, state  <--- Direct (TCP) --->  call bar
GatewayService  <--- UDP voice, AES-GCM ------------->  VoiceClient (mic, speaker, jitter buffer)
     |
     | 127.0.0.1 + token
ShellAudio (app_process, uid shell): AudioRecord / AudioTrack, PCM only
```

### New classes

| Class | Runs in | Job |
|---|---|---|
| `ShellAudio` | `shell` process | Capture and inject PCM. No network, no keys. |
| `VoiceCodec` | both | Opus encode and decode |
| `VoiceLink` | both | UDP packets, encryption, replay window |
| `VoiceClient` | second device | Mic, speaker, jitter buffer |

### Rules

- **Helper access:** a new random token per start, bound to 127.0.0.1 only, one client at a time. Any app on
  the phone can reach a loopback port, so the token check is required.
- **Keys:** do not encrypt voice directly with the `Direct` key. Derive one key per call and per direction:
  `HMAC-SHA256(directKey, "nsms-voice-v1" | nonceHost | nonceClient | direction)`.
  Exchange the two random nonces over the existing `Direct` link.
- **Packets:** `counter (8 bytes) | ciphertext + tag`. The GCM nonce comes from the counter and must never
  repeat for a key. Drop packets that fail the tag or the 64-packet replay window.
- **Start:** 20 ms Opus frames, 24 kbit/s, 60 ms jitter buffer.
- **Injection format:** start with 16 kHz, 16-bit, mono, 640-byte chunks. If there is silence or a wrong pitch,
  try 48 kHz, then stereo, then 8 kHz.
- **Mic mute:** mute the SIM phone's mic only after injected voice is confirmed to work. Remember the mute state
  from before the call and restore it when the call ends, the link drops, or the user takes the call back on the
  SIM phone.
- **Failure:** if the helper dies or no voice arrives for a few seconds, unmute the SIM phone's microphone and
  show it in the call bar. A call must never be left silently muted.

### Build and Android notes

- `build.sh` compiles against `android-23`. Anything newer needs reflection or a newer `android.jar`.
- The platform Opus **decoder** exists from Android 5, the **encoder** from Android 10 [known]. The S5e is fine.
- `setCommunicationDevice` needs Android 12. On the S5e use `MODE_IN_COMMUNICATION` with `setSpeakerphoneOn`.
- The second device needs `RECORD_AUDIO` and `MODIFY_AUDIO_SETTINGS`. With `targetSdkVersion 33`, a call that
  goes on in the background also needs a foreground service with type `microphone`.

### Starting the helper

| Way | Effort | Note |
|---|---|---|
| `adb shell` from a computer | Low | Best for testing. Again after each restart. |
| Shizuku | Medium | The user installs one more app; it handles Wireless debugging. |
| Own ADB client, like iTell | High | Best for users; needs ADB pairing and TLS in the app. |

## 5. Steps

Stop at the first step that fails on the SIM phone.

1. **Check permissions** (read-only):

   ```bash
   adb shell getprop ro.product.model
   adb shell getprop ro.board.platform
   adb shell getprop ro.build.version.release
   adb shell dumpsys package com.android.shell | grep -E "CAPTURE_AUDIO_OUTPUT|CALL_AUDIO_INTERCEPTION|MODIFY_PHONE_STATE"
   ```

2. **Test downlink without writing code.** During a test call, with a recent scrcpy:

   ```bash
   scrcpy --no-video --audio-source=voice-call-downlink --record=downlink.mka
   ```

   Pass: the caller is heard in the file, not silence.

3. **Test uplink** with `ShellAudio uplink`, which plays a tone into the call. Try the hidden API first, then an
   `AudioTrack` pinned to the telephony device. A failure of the hidden API alone does not prove that injection
   is impossible on the phone. Pass: the **other side** hears the tone. This decides the project.
   Test with the SIM phone's mic both unmuted and muted, and note if muting also silences the tone.
4. **One-way audio** to the second device over Wi-Fi.
5. **Two-way audio**, with the SIM phone's own mic muted. Check echo, delay and a 10-minute call.
6. **Start without a computer** (Shizuku or own ADB client), and recovery after a restart.
7. **Remote audio.** Needs a UDP relay on the server; `nsms-inbox` is not suited to it. Only after 1-6 work.

If step 3 fails but step 2 passes, listen-only is still possible, or use a Bluetooth headset with the SIM phone.

### Results per phone

| Phone | Android | Chipset | Downlink | Uplink | Method and format | Uplink works with mic muted |
|---|---|---|---|---|---|---|
| Galaxy S25 (SM-S938B) | 17 | Snapdragon | Yes | Yes | `com.android.shell` context, `VOICE_TX` tag, telephony device; 16 kHz mono PCM16 | Yes (4.12) |

## 6. Risks

- Hidden APIs and vendor audio routes can break with any Android update.
- `shell` access is powerful. Keep the helper small: audio only, no general command execution.
- Leaving Wireless debugging on increases the phone's exposure. Tell the user.
- Do not store call audio. Recording or listening in on calls has legal consent rules in many countries.
- Write our own code. Do not copy iTell's code, assets or recipes into this repository.
