// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ir.nsms.app.sip.AudioIo;

/**
 * پیام‌گیر صوتی تماس‌های SIP و سیم‌کارت (SimBox): خود گوشی بعد از چند ثانیه جواب می‌دهد و پیام فقط همین‌جا می‌ماند.
 * سرور فقط وقتی کاربر اجازه داده باشد (vmShare) فهرست یا یک صدا را همان لحظه می‌پرسد. صداها WAV هشت کیلوهرتز ۱۶ بیتی‌اند.
 */
final class VoiceMail {
    private static final int RATE = 8000, HEAD = 44, KEEP = 100, MAX_GREETING = 30;
    private static final Pattern MSG = Pattern.compile("msg-([0-9]{13})-([+0-9]{0,20})\\.wav");
    private static volatile Greeter greeter;

    private VoiceMail() { }

    /** phone یا خالی؛ «server» از نسخه 4.33 مانده و حالا یعنی همین گوشی */
    static String mode(Context c) { return SipService.prefs(c).getString("vm", "").isEmpty() ? "" : "phone"; }

    static boolean simOn(Context c) { return !mode(c).isEmpty() && SipService.prefs(c).getBoolean("vmSim", true); }

    static int seconds(Context c) { return SipService.prefs(c).getInt("vmSec", 20); }

    private static File dir(Context c) { File d = new File(c.getFilesDir(), "voicemail"); d.mkdirs(); return d; }

    private static File greeting(Context c) { return new File(dir(c), "greeting.wav"); }

    // ---------------------------------------------------------------- درخواست‌های رابط کاربری (نه روی نخ اصلی)

    static String run(Context c, String op, String arg) {
        try {
            JSONObject a = arg == null || arg.isEmpty() ? new JSONObject() : new JSONObject(arg);
            String id = a.optString("id");
            switch (op) {
                case "list": return list(c);
                case "set": return set(c, a);
                case "sound":
                    return new JSONObject().put("audio", b64("greeting".equals(id) ? greeting(c) : message(c, id))).toString();
                case "remove":
                    message(c, id).delete();
                    return list(c);
                case "greetStart":
                    if (greeter != null || SipService.busy() || Telephony.inCall() || !Telephony.has(c, Manifest.permission.RECORD_AUDIO)) return "{\"ok\":false}";
                    Greeter g = new Greeter(new File(dir(c), "greeting.new"));
                    if (!g.begin()) return "{\"ok\":false}";
                    greeter = g;
                    return "{\"ok\":true}";
                case "greetStop": {
                    Greeter r = greeter;
                    greeter = null;
                    boolean ok = r != null && r.end() && a.optBoolean("keep", true) && r.file.renameTo(greeting(c));
                    if (r != null) r.file.delete();
                    return ok ? list(c) : "{\"ok\":false}";
                }
                case "greetRemove": greeting(c).delete(); return list(c);
                default: return "{}";
            }
        } catch (Exception e) { return "{\"ok\":false}"; }
    }

    private static String set(Context c, JSONObject a) throws JSONException {
        SharedPreferences.Editor e = SipService.prefs(c).edit();
        if (a.has("mode")) {
            if (!a.getString("mode").matches("|phone")) return "{\"ok\":false}";
            e.putString("vm", a.getString("mode"));
        }
        if (a.has("seconds")) e.putInt("vmSec", Math.max(5, Math.min(40, a.getInt("seconds"))));
        if (a.has("sim")) e.putBoolean("vmSim", a.getBoolean("sim"));
        if (a.has("share")) e.putBoolean("vmShare", a.getBoolean("share"));
        e.apply();
        return list(c);
    }

    /** پیام‌های این گوشی، تازه‌ترین اول */
    private static JSONArray messages(Context c) throws JSONException {
        JSONArray l = new JSONArray();
        for (File f : files(c)) {
            Matcher m = MSG.matcher(f.getName());
            if (m.matches()) l.put(new JSONObject().put("id", f.getName()).put("ts", Long.parseLong(m.group(1))).put("from", m.group(2)).put("seconds", Math.max(1, (f.length() - HEAD) / (2 * RATE))));
        }
        return l;
    }

    private static String list(Context c) throws JSONException {
        SharedPreferences p = SipService.prefs(c);
        return new JSONObject().put("ok", true).put("mode", mode(c)).put("seconds", seconds(c)).put("greeting", greeting(c).exists())
                .put("sim", p.getBoolean("vmSim", true)).put("share", p.getBoolean("vmShare", false)).put("helper", SimBridge.alive(c)).put("messages", messages(c)).toString();
    }

    /** درخواست سرور: «vm:list» یا «vm:sound:<شناسه>»؛ چیزی روی گوشی عوض نمی‌شود */
    static JSONObject remote(Context c, String action) {
        try {
            if (!SipService.prefs(c).getBoolean("vmShare", false)) return new JSONObject().put("denied", true);
            if (action.equals("vm:list")) return new JSONObject().put("messages", messages(c));
            if (action.startsWith("vm:sound:")) return new JSONObject().put("audio", b64(message(c, action.substring(9))));
            return new JSONObject().put("gone", true);
        } catch (Exception e) {
            try { return new JSONObject().put("gone", true); } catch (JSONException x) { return new JSONObject(); }
        }
    }

    // ---------------------------------------------------------------- فایل‌ها

    private static File[] files(Context c) {
        File[] l = dir(c).listFiles();
        if (l == null) return new File[0];
        Arrays.sort(l, new java.util.Comparator<File>() { @Override public int compare(File a, File b) { return b.getName().compareTo(a.getName()); } });
        return l;
    }

    private static File message(Context c, String id) throws IOException {
        if (!MSG.matcher(id).matches()) throw new IOException("bad id");
        return new File(dir(c), id);
    }

    private static byte[] bytes(File f) throws IOException {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] b = new byte[(int) Math.min(r.length(), 4000000)];
            r.readFully(b);
            return b;
        }
    }

    private static String b64(File f) throws IOException { return Base64.encodeToString(bytes(f), Base64.NO_WRAP); }

    /** نمونه‌ها پشت سر هم نوشته می‌شوند و سرآیند WAV آخر کار */
    private static final class Wav {
        private final RandomAccessFile f;
        private int samples;

        Wav(File file) throws IOException { f = new RandomAccessFile(file, "rw"); f.setLength(0); f.write(new byte[HEAD]); }

        void add(short[] pcm, int n) throws IOException {
            byte[] b = new byte[2 * n];
            for (int i = 0; i < n; i++) { b[2 * i] = (byte) pcm[i]; b[2 * i + 1] = (byte) (pcm[i] >> 8); }
            f.write(b);
            samples += n;
        }

        void close(int drop) throws IOException {
            samples = Math.max(0, samples - drop);
            java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(HEAD).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            h.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + 2 * samples).put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '}).putInt(16)
                    .putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(2 * RATE).putShort((short) 2).putShort((short) 16)
                    .put(new byte[]{'d', 'a', 't', 'a'}).putInt(2 * samples);
            f.setLength(HEAD + 2L * samples);
            f.seek(0);
            f.write(h.array());
            f.close();
        }
    }

    // ---------------------------------------------------------------- جواب دادن خود گوشی

    interface Done {
        /** سکوت یا پر شدن زمان: تماس را قطع کن */
        void hangup();
        /** تماس تمام شد؛ saved یعنی پیامی ماند */
        void finished(boolean saved);
    }

    /** سر صوتی تماس به‌جای میکروفون و بلندگو: متن خوشامد و بوق را می‌فرستد و صدای طرف مقابل را ضبط می‌کند */
    static final class Recorder implements AudioIo {
        private static final int QUIET = 400, MAX = 120 * RATE, SILENCE = 6 * RATE;
        private final Context c;
        private final String number;
        private final Done done;
        private short[] say = new short[0];
        private int at;                 // فقط نخ فرستنده
        private long next;
        private volatile boolean rec;
        private boolean asked;
        private Wav wav;                // این و دو تای بعد زیر قفل this
        private int total, quiet, loud;
        private File part;

        Recorder(Context c, String number, Done done) { this.c = c; this.number = number.replaceAll("[^+0-9]", ""); this.done = done; }

        @Override
        public void open() throws Exception {
            byte[] g = greeting(c).exists() ? bytes(greeting(c)) : new byte[HEAD];
            int n = Math.max(0, g.length - HEAD) / 2, lead = RATE / 2, beep = RATE * 2 / 5;
            short[] s = new short[lead + n + lead / 2 + beep];
            for (int i = 0; i < n; i++) s[lead + i] = (short) (g[HEAD + 2 * i] & 0xFF | g[HEAD + 2 * i + 1] << 8);
            for (int i = 0; i < beep; i++) s[s.length - beep + i] = (short) (7000 * Math.sin(2 * Math.PI * 1000 * i / RATE));
            say = s;
            synchronized (this) { part = new File(dir(c), "msg.part"); wav = new Wav(part); }
            next = System.nanoTime();
        }

        /** با آهنگ واقعی، وگرنه همه متن در یک لحظه فرستاده می‌شد */
        @Override
        public int read(short[] pcm, int off, int len) {
            next += len * 1000000000L / RATE;
            long wait = next - System.nanoTime();
            if (wait > 0) { try { Thread.sleep(wait / 1000000, (int) (wait % 1000000)); } catch (InterruptedException e) { return -1; } }
            else if (wait < -500000000L) next = System.nanoTime();
            for (int i = 0; i < len; i++) pcm[off + i] = at < say.length ? say[at++] : 0;
            if (at >= say.length) rec = true;
            return len;
        }

        @Override
        public synchronized void write(short[] pcm, int len) {
            if (!rec || wav == null || asked) return;
            long e = 0;
            for (int i = 0; i < len; i++) e += (long) pcm[i] * pcm[i];
            boolean talk = len > 0 && Math.sqrt((double) e / len) > QUIET;
            quiet = talk ? 0 : quiet + len;
            if (talk) loud += len;
            try { wav.add(pcm, len); total += len; } catch (IOException x) { quiet = SILENCE; }
            if (total >= MAX || quiet >= SILENCE) { asked = true; done.hangup(); }
        }

        @Override public boolean key(char k) { return true; }

        @Override
        public void close() {
            boolean ok = false;
            synchronized (this) {
                if (wav != null) {
                    try {
                        wav.close(quiet >= SILENCE ? SILENCE - RATE : 0);
                        // کمتر از نیم ثانیه صدا یعنی فقط گوشی را گذاشته‌اند
                        ok = loud >= RATE / 2 && part.renameTo(new File(dir(c), "msg-" + System.currentTimeMillis() + "-" + (number.length() > 20 ? "" : number) + ".wav"));
                    } catch (IOException ignored) { }
                    part.delete();
                    wav = null;
                }
            }
            if (ok) {
                int n = 0;
                for (File f : files(c)) if (MSG.matcher(f.getName()).matches() && ++n > KEEP) f.delete();
            }
            done.finished(ok);
        }
    }

    // ---------------------------------------------------------------- ضبط متن خوشامد

    private static final class Greeter extends Thread {
        final File file;
        private AudioRecord r;
        private Wav wav;
        private volatile boolean on = true;
        private int n;

        Greeter(File f) { super("vm-greeting"); file = f; }

        boolean begin() {
            try {
                int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                r = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 3200));
                if (r.getState() != AudioRecord.STATE_INITIALIZED) { r.release(); return false; }
                wav = new Wav(file);
                r.startRecording();
            } catch (Exception e) { if (r != null) r.release(); return false; }
            start();
            return true;
        }

        @Override
        public void run() {
            short[] b = new short[800];
            try {
                while (on && n < MAX_GREETING * RATE) {
                    int got = r.read(b, 0, b.length);
                    if (got <= 0) break;
                    wav.add(b, got);
                    n += got;
                }
            } catch (IOException e) { n = 0; }
            try { r.stop(); } catch (Exception ignored) { }
            r.release();
            try { wav.close(0); } catch (IOException e) { n = 0; }
        }

        boolean end() {
            on = false;
            try { join(2000); } catch (InterruptedException ignored) { }
            return !isAlive() && n >= RATE;
        }
    }
}
