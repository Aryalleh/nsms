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

import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.os.Looper;
import android.os.Process;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;

public class ShellAudio {
    static final int RATE = 16000;

    public static void main(String[] a) throws Exception {
        if (a.length == 0 || a[0].equals("probe")) { probe(); return; }
        if (a[0].equals("rec")) { record(Integer.parseInt(a[1]), Integer.parseInt(a[2]), a[3]); return; }
        if (a[0].equals("uplink")) { uplink(a.length > 1 ? Integer.parseInt(a[1]) : 6, a.length > 2 ? a[2] : "s6"); return; }
        System.out.println("usage: probe | rec <src 1|3|4> <seconds> <out.wav> | uplink <seconds> [s6|k7|pin]");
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
    // Recipes reproduced from iTell's decompiled shell code:
    //   s6 = Samsung VOICE_TX tag + pin to TYPE_TELEPHONY (for Samsung + Qualcomm, e.g. Galaxy S25)
    //   k7 = AudioTrack.Builder.setCallRedirectionMode(CALL_REDIRECT_PSTN) + setSystemUsage(CALL_ASSISTANT)
    //   pin = plain VOICE_COMMUNICATION track pinned to TYPE_TELEPHONY
    static final int CHANNEL_OUT_MONO = AudioFormat.CHANNEL_OUT_MONO; // 4
    static final int TYPE_TELEPHONY = 18, USAGE_CALL_ASSISTANT = 17;

    static void uplink(int secs, String recipe) throws Exception {
        Context ctx = systemContext();                 // identifies as com.android.shell
        AudioManager am = shellAudio(ctx);
        int rate = 16000, buf = (rate / 50) * 8;
        AudioFormat fmt = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(CHANNEL_OUT_MONO).build();
        System.out.println("recipe=" + recipe + " rate=" + rate + " pkg=" + ctx.getOpPackageName());
        AudioTrack tr = null;
        if (recipe.equals("s6")) {
            // Samsung: tag a VOICE_COMMUNICATION track as VOICE_TX, pin to the telephony output.
            AudioAttributes.Builder ab = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH);
            try { AudioAttributes.Builder.class.getMethod("semAddAudioTag", String.class).invoke(ab, "VOICE_TX"); System.out.println("semAddAudioTag(VOICE_TX) ok"); }
            catch (Throwable t) { System.out.println("semAddAudioTag unavailable: " + rootMsg(t)); }
            AudioTrack.Builder tb = new AudioTrack.Builder().setAudioAttributes(ab.build()).setAudioFormat(fmt)
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(buf);
            setBuilderContext(tb, ctx);
            tr = tb.build();
        } else if (recipe.equals("k7")) {
            int mode; try { mode = AudioManager.class.getField("CALL_REDIRECT_PSTN").getInt(null); } catch (Throwable t) { mode = 1; }
            try { System.out.println("isPstnCallAudioInterceptable=" + AudioManager.class.getMethod("isPstnCallAudioInterceptable").invoke(am)); } catch (Throwable t) { System.out.println("intercept: " + rootMsg(t)); }
            AudioAttributes.Builder ab = new AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH);
            AudioAttributes.Builder.class.getMethod("setSystemUsage", int.class).invoke(ab, USAGE_CALL_ASSISTANT);
            AudioTrack.Builder tb = new AudioTrack.Builder().setAudioAttributes(ab.build()).setAudioFormat(fmt)
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(buf);
            AudioTrack.Builder.class.getMethod("setCallRedirectionMode", int.class).invoke(tb, mode);
            setBuilderContext(tb, ctx);
            tr = tb.build();
        } else { // pin
            AudioTrack.Builder tb = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(fmt).setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(buf);
            setBuilderContext(tb, ctx);
            tr = tb.build();
        }
        if (tr.getState() != AudioTrack.STATE_INITIALIZED) { System.out.println("INIT_FAIL (track state=" + tr.getState() + ")"); tr.release(); return; }
        // Pin to the telephony output device (except k7, which routes itself).
        if (!recipe.equals("k7")) {
            boolean pinned = false;
            try { for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) if (d.getType() == TYPE_TELEPHONY) pinned = tr.setPreferredDevice(d); }
            catch (Throwable t) { System.out.println("pin: " + rootMsg(t)); }
            System.out.println(pinned ? "pinned to TYPE_TELEPHONY" : "no TYPE_TELEPHONY output to pin to (system routes it)");
        }
        System.out.println("track INIT_OK -> injecting " + secs + "s 440Hz tone");
        playTone(tr, rate, secs);
        tr.release();
        System.out.println("INJECTED -> ask the far side if they heard a beep");
    }

    static void playTone(AudioTrack tr, int rate, int secs) {
        short[] tone = new short[rate];
        for (int i = 0; i < tone.length; i++) tone[i] = (short) (Math.sin(2 * Math.PI * 440 * i / rate) * 8000);
        tr.play();
        long end = System.currentTimeMillis() + secs * 1000L;
        while (System.currentTimeMillis() < end) tr.write(tone, 0, tone.length);
        tr.stop();
    }

    // A system context that identifies as com.android.shell, so AudioFlinger accepts the
    // uid-2000 attribution (as iTell's shell helper does).
    static Context systemContext() throws Exception {
        if (Looper.myLooper() == null) Looper.prepareMainLooper();
        Object at = Class.forName("android.app.ActivityThread").getMethod("systemMain").invoke(null);
        Context base = (Context) at.getClass().getMethod("getSystemContext").invoke(at);
        return new ShellContext(base);
    }

    static final class ShellContext extends ContextWrapper {
        private final AttributionSource src;
        ShellContext(Context base) { super(base); src = new AttributionSource.Builder(Process.myUid()).setPackageName("com.android.shell").build(); }
        @Override public Context getApplicationContext() { return this; }
        @Override public AttributionSource getAttributionSource() { return src; }
        @Override public int getDeviceId() { return 0; }
        @Override public String getOpPackageName() { return "com.android.shell"; }
        @Override public String getPackageName() { return "com.android.shell"; }
    }

    // AudioManager bound to the shell-identity context (its public getSystemService would carry the wrong package).
    static AudioManager shellAudio(Context ctx) throws Exception {
        Constructor<AudioManager> c = AudioManager.class.getDeclaredConstructor(Context.class);
        c.setAccessible(true);
        return c.newInstance(ctx);
    }

    static void setBuilderContext(Object builder, Context ctx) {
        try { builder.getClass().getMethod("setContext", Context.class).invoke(builder, ctx); }
        catch (Throwable t) { System.out.println("setContext unavailable: " + rootMsg(t)); }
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
