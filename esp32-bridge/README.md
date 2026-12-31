# nsms-bridge — ESP32-S3 USB-audio SIM-call bridge

Lets a phone's SIM be used for VoIP **calls** through nsms, **without root**, by
moving the SIM call audio off the phone over **USB** instead of Bluetooth.

## Why USB (and why an ESP32-S3 can do this)

Putting a phone's call audio onto VoIP normally needs either root (to capture
call audio) or Bluetooth **HFP**, which is a **Bluetooth Classic** profile. The
ESP32-S3 has **only BLE — no Bluetooth Classic — so HFP is impossible on it.**

This design sidesteps both: the S3 presents itself as a **USB Audio Class
headset**. Android routes in-call audio to a USB headset at the system level, so:

- phone **earpiece audio** (the caller) → USB → S3 → VoIP
- VoIP audio (the far party) → S3 → USB → phone **mic input** → into the call

No root, no Classic Bluetooth. The S3's missing radio simply isn't used.

## Roles

| Job | Who |
|---|---|
| Carry call audio | **ESP32-S3** as a USB sound card (this firmware) |
| Answer / end a SIM call | the **bridge** itself over USB HID — **no phone app needed** |
| VoIP routing, SIP registrar | the nsms **server** (Asterisk), as for the other lines |

Each device does what it is good at; the ESP32 never needs the call-audio
capture permission that would require root.

## Hardware

- **ESP32-S3** dev board (native USB on the OTG port).
- USB data link **S3 ↔ S9**. The phone becomes USB host, so use a **powered
  OTG / Y-cable** so both stay powered (the phone can't charge while host).
- Optional SPI TFT (ILI9341 + XPT2046 touch + SD) for a later on-device dialer
  screen. Wiring the user has:

  | Display | S3 GPIO | | Display | S3 GPIO |
  |---|---|---|---|---|
  | CS | 15 | | SDI/MOSI | 18 |
  | RESET | 16 | | SCK | 3 |
  | DC | 17 | | LED | 46 |
  | SDO/MISO | 9 | | T_CS | 5 |
  | T_IRQ | 6 | | SD_CS | 7 |

## Stages

1. **Prove the premise** *(this firmware)* — USB headset; log the downlink
   level, emit a tone on the uplink. Confirms the S9 routes call audio over USB.
2. **SIP bridge** — WiFi + a SIP client registered to the nsms server; USB PCM ⇄ RTP
   (G.711, 16 k↔8 k resample). The bridge is a `phone` endpoint in the panel.
3. **Security** — WireGuard tunnel to the server so SIP/RTP run over the tunnel
   instead of in the clear (the server already runs WireGuard).
4. **Standalone control** — the bridge answers/ends SIM calls itself over USB
   HID, so the **nsms app is not required** on the phone (best UX: just plug in,
   nothing to pair or configure). Outbound calls go through the panel's other
   gateway lines (e.g. the S25). Optional TFT dialer/status screen.

## Build & flash

Board connected to the dev computer over USB:

```
~/.local/bin/pio run -t upload        # first run downloads the ESP-IDF framework
~/.local/bin/pio device monitor       # watch the stage-1 log
```

## Stage-1 test

1. Flash, then connect the S3 to the S9 (powered OTG cable).
2. In the phone's USB/sound settings, confirm a USB audio device is detected.
3. Call the S9 from another phone and answer.
4. Watch the UART log: `downlink from phone ... RMS=...` should rise when the
   caller speaks → **downlink works**.
5. Ask the caller if they hear a steady tone → **uplink works**.

Both confirmed ⇒ Stage 2.
