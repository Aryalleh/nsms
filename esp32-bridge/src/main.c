/*
 * nsms-bridge — ESP32-S3 USB-audio SIM-call bridge
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * STAGE 1 — prove the premise.
 *
 * The S3 enumerates as a USB Audio Class headset (mic + speaker). When plugged
 * into the Galaxy S9 and a SIM call is up, Android should route the call audio
 * to this "headset" over USB — with no root and no Bluetooth Classic.
 *
 * This stage does NOT touch WiFi/SIP yet. It only answers two questions:
 *   1. Does the phone send us the caller's voice?  -> we log the RMS level of
 *      the speaker stream (output_cb). Non-zero while the caller talks = yes.
 *   2. Can we put audio into the call?             -> input_cb emits a quiet
 *      440 Hz tone. If the person on the other end of the SIM call hears it,
 *      our "mic" is injected into the call = yes.
 *
 * Once both are confirmed, Stage 2 replaces the tone/logging with a SIP/RTP
 * bridge to the nsms server (see README).
 */

#include <math.h>
#include <string.h>
#include <stdint.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "esp_log.h"
#include "usb_device_uac.h"

static const char *TAG = "nsms-bridge";

#define SAMPLE_RATE   16000
#define TONE_HZ       440
#define TONE_AMPL     4000      /* ~1/8 full scale: audible but not harsh */

/* ---- Stage-1 proof: a 440 Hz tone for the uplink (our voice into the call) ---- */
static float tone_phase = 0.0f;

static esp_err_t input_cb(uint8_t *buf, size_t len, size_t *bytes_read, void *arg)
{
    /* len is bytes; 16-bit mono => len/2 samples. Fill the whole buffer. */
    int16_t *out = (int16_t *)buf;
    size_t samples = len / sizeof(int16_t);
    const float step = 2.0f * (float)M_PI * TONE_HZ / SAMPLE_RATE;
    for (size_t i = 0; i < samples; i++) {
        out[i] = (int16_t)(TONE_AMPL * sinf(tone_phase));
        tone_phase += step;
        if (tone_phase > 2.0f * (float)M_PI) tone_phase -= 2.0f * (float)M_PI;
    }
    *bytes_read = samples * sizeof(int16_t);
    return ESP_OK;
}

/* ---- Stage-1 proof: measure the downlink (caller's voice from the phone) ---- */
static esp_err_t output_cb(uint8_t *buf, size_t len, void *arg)
{
    static uint32_t frames = 0;
    const int16_t *in = (const int16_t *)buf;
    size_t samples = len / sizeof(int16_t);
    uint64_t sumsq = 0;
    for (size_t i = 0; i < samples; i++) sumsq += (int32_t)in[i] * in[i];
    uint32_t rms = samples ? (uint32_t)sqrt((double)sumsq / samples) : 0;

    /* The host streams ~every 1 ms; log about once a second so the UART is readable. */
    if ((frames++ % 1000) == 0) {
        ESP_LOGI(TAG, "downlink from phone: %u samples, RMS=%u %s",
                 (unsigned)samples, (unsigned)rms,
                 rms > 200 ? "<-- audio present" : "(quiet)");
    }
    return ESP_OK;
}

void app_main(void)
{
    ESP_LOGI(TAG, "nsms-bridge stage 1: USB Audio Class headset, %d Hz mono", SAMPLE_RATE);

    uac_device_config_t cfg = {
        .skip_tinyusb_init = false,
        .output_cb = output_cb,       /* phone -> us (call downlink) */
        .input_cb = input_cb,         /* us -> phone (call uplink)   */
        /* mute/volume callbacks left NULL: not needed to prove the audio path */
        .cb_ctx = NULL,
    };
    ESP_ERROR_CHECK(uac_device_init(&cfg));

    ESP_LOGI(TAG, "USB device up. Plug into the S9, make a SIM call, watch this log.");
    for (;;) {
        vTaskDelay(pdMS_TO_TICKS(5000));
    }
}
