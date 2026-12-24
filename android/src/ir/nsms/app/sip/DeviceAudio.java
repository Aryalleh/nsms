// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.sip;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/** میکروفون و بلندگوی همین گوشی برای تماس SIP */
public final class DeviceAudio implements AudioIo {
    private static final int RATE = 8000;
    private final AudioManager am;
    private volatile AudioRecord rec;
    private volatile AudioTrack trk;

    public DeviceAudio(Context c) { am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE); }

    @SuppressWarnings("deprecation")
    @Override
    public void open() {
        try { am.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT); } catch (Exception ignored) { }
        try { am.setMode(AudioManager.MODE_IN_COMMUNICATION); } catch (Exception ignored) { }
        int out = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack t = new AudioTrack(
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                Math.max(out, 3200), AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE); // ۲۰۰ms
        if (t.getState() == AudioTrack.STATE_INITIALIZED) {
            t.play();
            t.write(new short[640], 0, 640);    // ۸۰ms پیش‌بافر در برابر نوسان شبکه
            trk = t;
        } else t.release();
        try {
            int in = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(in, 1280));
            if (r.getState() == AudioRecord.STATE_INITIALIZED) { r.startRecording(); rec = r; } else r.release();
        } catch (Exception ignored) { /* بدون اجازه میکروفون: فقط شنیدن */ }
    }

    @Override
    public int read(short[] pcm, int off, int len) {
        AudioRecord r = rec;
        return r == null ? -1 : r.read(pcm, off, len);
    }

    @Override
    public boolean key(char k) { return false; }

    @Override
    public void write(short[] pcm, int len) {
        AudioTrack t = trk;
        if (t == null) return;
        // وقتی بافر پر است اضافه‌اش دور ریخته می‌شود تا تأخیر انباشته نشود
        if (Build.VERSION.SDK_INT >= 23) t.write(pcm, 0, len, AudioTrack.WRITE_NON_BLOCKING);
        else t.write(pcm, 0, len);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void close() {
        AudioRecord r = rec; rec = null;
        AudioTrack t = trk; trk = null;
        if (r != null) { try { r.stop(); } catch (Exception ignored) { } r.release(); }
        if (t != null) { try { t.stop(); } catch (Exception ignored) { } t.release(); }
        try { if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice(); else { am.stopBluetoothSco(); am.setBluetoothScoOn(false); am.setSpeakerphoneOn(false); } } catch (Exception ignored) { }
        try { am.setMode(AudioManager.MODE_NORMAL); } catch (Exception ignored) { }
        try { am.abandonAudioFocus(null); } catch (Exception ignored) { }
    }

    // ---- مسیر صدا: earpiece | speaker | bluetooth | wired

    private static String kind(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE: return "earpiece";
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "speaker";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: case 26 /* TYPE_BLE_HEADSET */: return "bluetooth";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: case 22 /* TYPE_USB_HEADSET */: return "wired";
            default: return "";
        }
    }

    public static List<String> routes(AudioManager am) {
        List<String> l = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                String k = kind(d.getType());
                if (!k.isEmpty() && !l.contains(k)) l.add(k);
            }
        }
        if (l.isEmpty()) { l.add("earpiece"); l.add("speaker"); }
        return l;
    }

    @SuppressWarnings("deprecation")
    public static String route(AudioManager am) {
        if (Build.VERSION.SDK_INT >= 31) {
            AudioDeviceInfo d = am.getCommunicationDevice();
            if (d != null) return kind(d.getType());
        }
        return am.isSpeakerphoneOn() ? "speaker" : "earpiece";
    }

    @SuppressWarnings("deprecation")
    public static boolean setRoute(AudioManager am, String route) {
        if (Build.VERSION.SDK_INT >= 31) {
            for (AudioDeviceInfo d : am.getAvailableCommunicationDevices())
                if (kind(d.getType()).equals(route)) return am.setCommunicationDevice(d);
            return false;
        }
        if (!"speaker".equals(route) && !"earpiece".equals(route)) return false;
        am.setSpeakerphoneOn("speaker".equals(route));
        return true;
    }
}
