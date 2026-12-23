// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
//
// ShellAudio: call-audio probe for nsms. Runs as the `shell` user via app_process
// (started over ADB/Wireless debugging), which holds the audio permissions a normal
// app cannot. For the user's own phone and own calls. Research tool, not shipped.
//
//   CLASSPATH=/data/local/tmp/shellaudio.jar app_process /system/bin ir.nsms.shell.ShellAudio probe
//   ... ShellAudio rec 4 8 /data/local/tmp/down.wav      # record (src 1=MIC 3=VOICE_DOWNLINK 4=VOICE_CALL)
//   ... ShellAudio uplink 6                               # inject a 440Hz tone into the live call
package ir.nsms.shell;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class ShellAudio {
    static final int RATE = 16000;

    public static void main(String[] a) throws Exception {
        if (a.length == 0 || a[0].equals("probe")) { probe(); return; }
        if (a[0].equals("rec")) { record(Integer.parseInt(a[1]), Integer.parseInt(a[2]), a[3]); return; }
        if (a[0].equals("uplink")) { uplink(a.length > 1 ? Integer.parseInt(a[1]) : 6); return; }
        System.out.println("usage: probe | rec <src 1|3|4> <seconds> <out.wav> | uplink <seconds>");
    }

    static void probe() {
        System.out.println("uid=" + android.os.Process.myUid());
        int[] src = {1, 3, 4}; String[] nm = {"MIC", "VOICE_DOWNLINK", "VOICE_CALL"};
        for (int i = 0; i < src.length; i++) {
            try {
                int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                AudioRecord ar = new AudioRecord(src[i], RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE));
                System.out.println(nm[i] + " -> " + (ar.getState() == AudioRecord.STATE_INITIALIZED ? "INIT_OK" : "INIT_FAIL"));
                ar.release();
            } catch (Throwable t) { System.out.println(nm[i] + " -> error: " + t); }
        }
    }

    static void record(int src, int secs, String out) throws Exception {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord ar = new AudioRecord(src, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE * 2));
        if (ar.getState() != AudioRecord.STATE_INITIALIZED) { System.out.println("INIT_FAIL for src " + src); return; }
        byte[] buf = new byte[3200]; ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        ar.startRecording();
        long end = System.currentTimeMillis() + secs * 1000L, nz = 0, tot = 0;
        while (System.currentTimeMillis() < end) {
            int n = ar.read(buf, 0, buf.length);
            if (n > 0) { pcm.write(buf, 0, n); for (int i = 0; i + 1 < n; i += 2) { tot++; if ((short) ((buf[i] & 0xff) | (buf[i + 1] << 8)) != 0) nz++; } }
        }
        ar.stop(); ar.release();
        writeWav(out, pcm.toByteArray());
        System.out.println("wrote " + out + " samples=" + tot + " nonzero=" + nz + " (" + (tot > 0 ? 100 * nz / tot : 0) + "% audio)");
    }

    // Inject a 440Hz tone into the live call's uplink, so the far side hears it.
    static void uplink(int secs) throws Exception {
        Context ctx = systemContext();
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        try { am.setMode(AudioManager.MODE_IN_CALL); } catch (Throwable t) { System.out.println("setMode: " + t); }
        AudioFormat fmt = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();

        AudioTrack track = null; String how = "";
        // 1) Official call-audio-interception API (Android 13+), unlocked by CALL_AUDIO_INTERCEPTION
        try {
            Object ok = AudioManager.class.getMethod("isPstnCallAudioInterceptable").invoke(am);
            System.out.println("isPstnCallAudioInterceptable=" + ok);
            track = (AudioTrack) AudioManager.class.getMethod("getCallUplinkInjectionAudioTrack", AudioFormat.class).invoke(am, fmt);
            how = "official getCallUplinkInjectionAudioTrack";
        } catch (Throwable t) { System.out.println("official API unavailable: " + rootMsg(t)); }
        // 2) Fallback: a voice-communication track pinned to the telephony TX device
        if (track == null) {
            int buf = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack(
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                    fmt, Math.max(buf, RATE * 2), AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
            how = "fallback AudioTrack(USAGE_VOICE_COMMUNICATION)";
            try {
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
                    if (d.getType() == 18 /* TYPE_TELEPHONY */) { track.setPreferredDevice(d); System.out.println("pinned to TYPE_TELEPHONY"); }
            } catch (Throwable t) { System.out.println("route: " + rootMsg(t)); }
        }
        System.out.println("using: " + how + " state=" + (track.getState() == AudioTrack.STATE_INITIALIZED ? "INIT_OK" : "INIT_FAIL"));

        short[] tone = new short[RATE];
        for (int i = 0; i < tone.length; i++) tone[i] = (short) (Math.sin(2 * Math.PI * 440 * i / RATE) * 8000);
        track.play();
        long end = System.currentTimeMillis() + secs * 1000L;
        while (System.currentTimeMillis() < end) track.write(tone, 0, tone.length);
        track.stop(); track.release();
        System.out.println("injected a 440Hz tone for " + secs + "s -> ask the far side if they heard a beep");
    }

    static Context systemContext() throws Exception {
        if (Looper.myLooper() == null) Looper.prepareMainLooper();
        Object at = Class.forName("android.app.ActivityThread").getMethod("systemMain").invoke(null);
        return (Context) at.getClass().getMethod("getSystemContext").invoke(at);
    }
    static String rootMsg(Throwable t) { while (t.getCause() != null) t = t.getCause(); return t.toString(); }

    static void writeWav(String path, byte[] pcm) throws Exception {
        int dataLen = pcm.length, byteRate = RATE * 2;
        try (OutputStream o = new FileOutputStream(path)) {
            o.write(new byte[]{'R', 'I', 'F', 'F'}); le32(o, 36 + dataLen); o.write(new byte[]{'W', 'A', 'V', 'E'});
            o.write(new byte[]{'f', 'm', 't', ' '}); le32(o, 16); le16(o, 1); le16(o, 1);
            le32(o, RATE); le32(o, byteRate); le16(o, 2); le16(o, 16);
            o.write(new byte[]{'d', 'a', 't', 'a'}); le32(o, dataLen); o.write(pcm);
        }
    }
    static void le16(OutputStream o, int v) throws Exception { o.write(v & 0xff); o.write((v >> 8) & 0xff); }
    static void le32(OutputStream o, int v) throws Exception { o.write(v & 0xff); o.write((v >> 8) & 0xff); o.write((v >> 16) & 0xff); o.write((v >> 24) & 0xff); }
}
