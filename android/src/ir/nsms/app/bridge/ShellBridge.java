// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.bridge;

import android.annotation.TargetApi;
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

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * کمک‌کننده پل سیم‌کارت. با کاربر shell (از راه adb، نگاه کنید به tools/bridge.sh) اجرا می‌شود، چون صدای تماس سیم‌کارت
 * به اپ معمولی داده نمی‌شود. فقط روی 127.0.0.1 گوش می‌دهد و توکن تصادفی‌اش را با broadcast محافظت‌شده به خود اپ می‌دهد.
 *
 * هر اتصال: «توکن\n» و بعد یکی از: state (بیشترین حالت تماس)، ring (سیم و شماره تماس ورودی)، answer، hangup، report، audio (سپس PCM16LE مونو ۸kHz در دو جهت)،
 * audio conf (همان، ولی گفتگوی سه‌نفره: میکروفون صاحب گوشی باز می‌ماند و صدای نفر سوم برای خودش هم پخش می‌شود).
 */
@TargetApi(31)
public final class ShellBridge {
    private static final int RATE = 16000, TYPE_TELEPHONY = 18, VOICE_DOWNLINK = 3, VOICE_CALL = 4;
    private static byte[] token;
    private static Context ctx;
    private static volatile Socket audio;
    /** گزارش آخرین تماس برای اپ: err=…، یا اوج صدای دو سو و وضعیت بستن میکروفون */
    private static volatile String report = "";

    public static void main(String[] a) throws Exception {
        if (Process.myUid() != 2000) { System.out.println("run this from adb shell"); return; }
        byte[] r = new byte[24];
        new SecureRandom().nextBytes(r);
        StringBuilder t = new StringBuilder();
        for (byte b : r) t.append(String.format("%02x", b & 0xFF));
        token = t.toString().getBytes("US-ASCII");
        Looper.prepareMainLooper();
        Object at = Class.forName("android.app.ActivityThread").getMethod("systemMain").invoke(null);
        ctx = new ShellContext((Context) at.getClass().getMethod("getSystemContext").invoke(at));
        am = audioManager();
        // کنترل تماس سیم (قطع، بی‌صدا، کلیدها) بدون عوض کردن برنامه تلفن گوشی
        try { exec("appops", "set", "ir.nsms.app", "MANAGE_ONGOING_CALLS", "allow"); } catch (Exception e) { System.out.println("no call control: " + root(e)); }
        ServerSocket srv = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        exec("am", "broadcast", "-n", "ir.nsms.app/.BridgeReceiver", "--es", "token", t.toString(), "--ei", "port", String.valueOf(srv.getLocalPort()));
        System.out.println("nsms bridge ready on port " + srv.getLocalPort());
        while (true) {
            final Socket s = srv.accept();
            Thread th = new Thread(new Runnable() {
                @Override
                public void run() {
                    try { serve(s); } catch (Throwable e) { System.out.println("client: " + root(e)); }
                    finally { try { s.close(); } catch (Exception ignored) { } }
                }
            });
            th.setDaemon(true);
            th.start();
        }
    }

    private static String line(InputStream in) throws Exception {
        StringBuilder b = new StringBuilder();
        for (int c; (c = in.read()) >= 0 && c != '\n'; ) if (b.append((char) c).length() > 100) return "";
        return b.toString();
    }

    private static void serve(Socket s) throws Exception {
        s.setSoTimeout(5000);
        s.setTcpNoDelay(true);
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        if (!MessageDigest.isEqual(line(in).getBytes("US-ASCII"), token)) return;
        String cmd = line(in);
        if ("state".equals(cmd)) out.write((callState() + "\n").getBytes());
        else if ("ring".equals(cmd)) out.write((ringing() + "\n").getBytes("UTF-8"));
        else if ("answer".equals(cmd)) {
            if ("5".equals(callState())) exec("input", "keyevent", "KEYCODE_CALL");
            out.write("ok\n".getBytes());
        } else if ("hangup".equals(cmd)) {
            // فقط وقتی تماسی هست؛ بدون تماس این کلید صفحه را خاموش می‌کند
            if (!"0".equals(callState())) exec("input", "keyevent", "KEYCODE_ENDCALL");
            out.write("ok\n".getBytes());
        } else if ("report".equals(cmd)) out.write((report.replace('\n', ' ') + "\n").getBytes("UTF-8"));
        else if (cmd.matches("install [0-9]{4,8}")) install(s, in, out, Integer.parseInt(cmd.substring(8)));
        else if ("audio".equals(cmd) || "audio conf".equals(cmd)) {
            try { audio(s, in, out, cmd.endsWith("conf")); }
            catch (Throwable e) { if (!report.startsWith("down=")) report = "err=" + root(e); throw new Exception(root(e)); }
        }
    }

    /** 0 بی‌تماس، 1 مکالمه، 2 نگه‌داشته، 3 شماره‌گیری، 4 زنگ در آن سو، 5 ورودی، 7 در حال قطع */
    private static String callState() throws Exception {
        java.lang.Process p = new ProcessBuilder("dumpsys", "telephony.registry").redirectErrorStream(true).start();
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
        String fg = "0", ring = "0", bg = "0";
        for (String l; (l = r.readLine()) != null; ) {
            l = l.trim();
            String v = l.substring(l.indexOf('=') + 1);
            if (l.startsWith("mForegroundCallState=") && v.matches("[1-9]")) fg = v;
            else if (l.startsWith("mRingingCallState=") && v.matches("[1-9]")) ring = "5";
            else if (l.startsWith("mBackgroundCallState=") && v.matches("[1-9]")) bg = "2";
        }
        p.waitFor();
        return !"0".equals(fg) ? fg : !"0".equals(ring) ? ring : bg;
    }

    /** «سیم شماره» برای تماس در حال زنگ، شماره پنهان = «سیم -»، بی‌زنگ = «-» */
    private static String ringing() throws Exception {
        java.lang.Process p = new ProcessBuilder("dumpsys", "telephony.registry").redirectErrorStream(true).start();
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
        int phone = 0;
        String[] num = new String[4];
        boolean[] ring = new boolean[4];
        for (String l; (l = r.readLine()) != null; ) {
            l = l.trim();
            if (l.matches("Phone Id=[0-3]")) phone = l.charAt(9) - '0';
            else if (l.matches("mCallState=1")) ring[phone] = true;
            else if (l.startsWith("mCallIncomingNumber=")) num[phone] = l.substring(20).replaceAll("[^+0-9]", "");
        }
        p.waitFor();
        for (int i = 0; i < 4; i++) if (ring[i]) return (i + 1) + " " + (num[i] == null || num[i].isEmpty() ? "-" : num[i]);
        return "-";
    }

    /** فقط نسخه تازه‌تر خود nsms، و نه وسط تماس. امضا را pm با نسخه نصب‌شده مقایسه می‌کند. */
    private static synchronized void install(Socket s, InputStream in, OutputStream out, int size) throws Exception {
        java.io.File f = new java.io.File("/data/local/tmp/nsms-update.apk");
        try {
            s.setSoTimeout(30000);
            java.io.FileOutputStream w = new java.io.FileOutputStream(f);
            try {
                byte[] b = new byte[65536];
                for (int left = size, n; left > 0; left -= n) { if ((n = in.read(b, 0, Math.min(b.length, left))) < 0) return; w.write(b, 0, n); }
            } finally { w.close(); }
            android.content.pm.PackageInfo pi = ctx.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
            if (pi == null || !"ir.nsms.app".equals(pi.packageName)) { out.write("not nsms\n".getBytes()); return; }
            Socket a = audio;
            if (!"0".equals(callState()) || (a != null && !a.isClosed())) { out.write("in a call\n".getBytes()); return; }
            java.lang.Process p = new ProcessBuilder("pm", "install", "-r", f.getPath()).redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String last = "", l;
            while ((l = r.readLine()) != null) if (!l.trim().isEmpty()) last = l.trim();
            p.waitFor();
            boolean ok = last.startsWith("Success");
            System.out.println("update: " + last);
            try { out.write((ok ? "ok\n" : last.substring(0, Math.min(90, last.length())) + "\n").getBytes("UTF-8")); } catch (Exception ignored) { }      // برنامه با نصب بسته می‌شود
            if (!ok) return;
        } finally { f.delete(); }
        // کمک‌برنامه از داخل همان APK اجرا می‌شود، پس با نسخه تازه از نو شروع شود
        new ProcessBuilder("sh", "-c", "(sleep 3; CLASSPATH=$(pm path ir.nsms.app | head -1 | cut -d: -f2) exec setsid app_process /system/bin --nice-name=nsms_bridge ir.nsms.app.bridge.ShellBridge) </dev/null >/data/local/tmp/nsms-bridge.log 2>&1 &").start().waitFor();
        System.exit(0);
    }

    private static void exec(String... c) throws Exception {
        java.lang.Process p = new ProcessBuilder(c).redirectErrorStream(true).start();
        InputStream in = p.getInputStream();
        byte[] b = new byte[1024];
        while (in.read(b) >= 0) { }
        p.waitFor();
    }

    // ---------------------------------------------------------------- audio

    private static void audio(final Socket s, InputStream in, final OutputStream out, boolean conf) throws Exception {
        Socket prev = audio;
        audio = s;
        if (prev != null) prev.close();
        s.setSoTimeout(0);
        s.setSendBufferSize(4096);
        AudioTrack trk = null, own = null;
        AudioRecord rec = null;
        Thread th = null;
        boolean muted = false;
        final int[] peak = new int[2];
        report = "err=starting";
        try {
            trk = track(true);
            if (conf) own = track(false);
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            // هویت com.android.shell برای ضبط هم لازم است؛ وگرنه «android» با uid 2000 رد می‌شود
            AudioRecord.Builder rb = new AudioRecord.Builder().setAudioSource(conf ? VOICE_CALL : VOICE_DOWNLINK)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()).setBufferSizeInBytes(Math.max(min, 5120));
            AudioRecord.Builder.class.getMethod("setContext", Context.class).invoke(rb, ctx);
            rec = rb.build();
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("no downlink");
            out.write("ok\n".getBytes());
            rec.startRecording();
            trk.play();
            if (own != null) { own.play(); own.write(new short[1280], 0, 1280, AudioTrack.WRITE_NON_BLOCKING); }
            if (!conf) muted = mute(true);
            report = "down=0 up=0 mute=" + muted;
            trk.write(new short[1280], 0, 1280, AudioTrack.WRITE_NON_BLOCKING);     // ۸۰ms پیش‌بافر
            final AudioRecord r = rec;
            th = new Thread(new Runnable() {
                @Override
                public void run() {
                    short[] p = new short[320];
                    byte[] b = new byte[320];
                    try {
                        while (!s.isClosed()) {
                            int n = r.read(p, 0, p.length);
                            if (n <= 0) break;
                            for (int i = 0; i + 1 < n; i += 2) {
                                int v = (p[i] + p[i + 1]) >> 1;
                                peak[0] = Math.max(peak[0], Math.abs(v));
                                b[i] = (byte) v; b[i + 1] = (byte) (v >> 8);
                            }
                            out.write(b, 0, n & ~1);
                        }
                    } catch (Exception ignored) { }
                    try { s.close(); } catch (Exception ignored) { }
                }
            }, "downlink");
            th.start();
            byte[] b = new byte[320];
            short[] p = new short[320];
            int last = 0;
            while (true) {
                for (int got = 0, n; got < b.length; got += n) if ((n = in.read(b, got, b.length - got)) < 0) return;
                for (int i = 0; i < 160; i++) {
                    int v = (short) ((b[2 * i] & 0xFF) | (b[2 * i + 1] << 8));
                    peak[1] = Math.max(peak[1], Math.abs(v));
                    p[2 * i] = (short) ((last + v) >> 1);
                    p[2 * i + 1] = (short) v;
                    last = v;
                }
                trk.write(p, 0, p.length, AudioTrack.WRITE_NON_BLOCKING);
                if (own != null) own.write(p, 0, p.length, AudioTrack.WRITE_NON_BLOCKING);
            }
        } finally {
            if (muted && audio == s) mute(false);
            if (report.startsWith("down=")) { report = "down=" + peak[0] + " up=" + peak[1] + " mute=" + muted + (conf ? " conf" : ""); System.out.println(report); }
            s.close();
            if (rec != null) { try { rec.stop(); } catch (Exception ignored) { } }
            if (th != null) th.join(1000);
            if (rec != null) rec.release();
            if (trk != null) trk.release();
            if (own != null) own.release();
        }
    }

    private static AudioManager am;

    private static AudioManager audioManager() throws Exception {
        Constructor<AudioManager> c = AudioManager.class.getDeclaredConstructor(Context.class);
        c.setAccessible(true);
        return c.newInstance(ctx);
    }

    /** میکروفون خود گوشی در تماس پل بسته می‌شود تا صدای اتاق نرود؛ اگر کاربر از قبل بسته بوده دست نمی‌خورد */
    private static boolean mute(boolean on) {
        try {
            if (on && am.isMicrophoneMute()) return false;
            am.setMicrophoneMute(on);
            return on && am.isMicrophoneMute();
        } catch (Throwable t) { System.out.println("mute: " + root(t)); return false; }
    }

    /** toCall: مسیر ارسال به تماس در سامسونگ/کوالکام، برچسب VOICE_TX و خروجی TELEPHONY (روی S25 آزموده شد)؛ وگرنه گوشی یا بلندگوی همین دستگاه */
    private static AudioTrack track(boolean toCall) throws Exception {
        AudioAttributes.Builder ab = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH);
        if (toCall) try { AudioAttributes.Builder.class.getMethod("semAddAudioTag", String.class).invoke(ab, "VOICE_TX"); }
        catch (Throwable t) { System.out.println("no VOICE_TX: " + root(t)); }
        AudioTrack.Builder tb = new AudioTrack.Builder().setAudioAttributes(ab.build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(5120);
        AudioTrack.Builder.class.getMethod("setContext", Context.class).invoke(tb, ctx);
        AudioTrack t = tb.build();
        if (!toCall) {
            if (t.getState() != AudioTrack.STATE_INITIALIZED) { t.release(); throw new IllegalStateException("no local output"); }
            return t;
        }
        boolean pinned = false;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
            if (d.getType() == TYPE_TELEPHONY) pinned = t.setPreferredDevice(d);
        // بدون این مسیر، صدا به‌جای تماس از بلندگوی گوشی پخش می‌شود
        if (!pinned) { t.release(); throw new IllegalStateException("no telephony output"); }
        return t;
    }

    private static final class ShellContext extends ContextWrapper {
        private final AttributionSource src = new AttributionSource.Builder(Process.myUid()).setPackageName("com.android.shell").build();
        ShellContext(Context base) { super(base); }
        @Override public Context getApplicationContext() { return this; }
        @Override public AttributionSource getAttributionSource() { return src; }
        @Override public int getDeviceId() { return 0; }
        @Override public String getOpPackageName() { return "com.android.shell"; }
        @Override public String getPackageName() { return "com.android.shell"; }
    }

    private static String root(Throwable t) { while (t.getCause() != null) t = t.getCause(); return t.toString(); }
}
