// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;

import ir.nsms.app.sip.AudioIo;

/**
 * یک تماس بین SIP و سیم‌کارت؛ صدا از ShellBridge رد می‌شود.
 * خروجی: شماره را می‌گیرد و پاسخ طرف مقابل را تشخیص می‌دهد.
 * ورودی: کاربران VoIP را زنگ می‌زند و تا یکی جواب نداده به تماس سیم دست نمی‌زند؛ صاحب گوشی هم می‌تواند خودش جواب بدهد.
 */
final class SimBridge {
    interface Callback {
        /** طرف مقابل جواب داد */
        void answered();
        /** تماس سیم‌کارت برقرار نشد یا تمام شد؛ code کد پاسخ SIP پیش از جواب است */
        void ended(int code);
        /** تماس ورودی سیم؛ dest مقصد روی سرور است */
        void ring(String dest, String number);
    }

    /** آیا کمک‌کننده در حال اجراست؛ با check تازه می‌شود */
    static volatile boolean helper;
    private static final Object BUSY = new Object();
    private final Context ctx;
    private final String number;
    private final int sub;
    private final Callback cb;
    private volatile boolean canceled, sipUp;
    final boolean inbound;
    /** داخلی‌ای که تماس جاری سیم به آن داده می‌شود؛ خالی یعنی این انتقال نیست */
    final String give;
    /** گفتگوی سه‌نفره: give می‌تواند شماره بیرونی هم باشد، صاحب گوشی در تماس می‌ماند و رفتن نفر سوم تماس سیم را قطع نمی‌کند */
    final boolean conf;
    /** صدای گفتگوی سه‌نفره باز نشد */
    private volatile boolean failed;
    /** صاحب گوشی تماس را پس گرفت: تماس سیم قطع نشود */
    volatile boolean back;
    /** باز شدن یعنی تماس سیم‌کارت برقرار است و صدا می‌تواند شروع شود */
    private final java.util.concurrent.CountDownLatch live = new java.util.concurrent.CountDownLatch(1);

    SimBridge(Context c, String number, int sub, Callback cb) { ctx = c.getApplicationContext(); this.number = number; this.sub = sub; this.cb = cb; inbound = false; give = ""; conf = false; }

    SimBridge(Context c, Callback cb) { ctx = c.getApplicationContext(); number = ""; sub = -1; this.cb = cb; inbound = true; give = ""; conf = false; }

    /** انتقال تماس جاری سیم به یک داخلی */
    SimBridge(Context c, String ext, String number, boolean conf, Callback cb) { ctx = c.getApplicationContext(); this.number = number; sub = -1; this.cb = cb; inbound = true; give = ext; this.conf = conf; }

    static void check(final Context c) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok;
                try { state(c); ok = true; } catch (Exception e) { ok = false; }
                boolean was = helper;
                helper = ok;
                if (ok != was) SipService.notifyUi();
            }
        }, "bridge-check").start();
    }

    /** گزارش صدای آخرین تماس، در تنظیمات می‌ماند تا در صفحه SIP دیده شود */
    private static void saveReport(Context c) {
        try { SipService.prefs(c).edit().putString("bridgeReport", ask(c, "report")).apply(); SipService.notifyUi(); } catch (IOException ignored) { }
    }

    /** نسخه تازه خود nsms را به کمک‌برنامه می‌دهد؛ خروجی ok یا متن خطا */
    static String install(Context c, java.io.File f) throws IOException {
        Socket s = open(c, "install " + f.length());
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            s.setSoTimeout(120000);
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) s.getOutputStream().write(b, 0, n);
            s.getOutputStream().flush();
            return line(s.getInputStream());
        } finally { in.close(); s.close(); }
    }

    static boolean alive(Context c) { try { state(c); return true; } catch (IOException e) { return false; } }

    static Socket open(Context c, String cmd) throws IOException {
        SharedPreferences p = SipService.prefs(c);
        int port = p.getInt("bridgePort", 0);
        if (port == 0) throw new IOException("no helper");
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 1500);
            s.setSoTimeout(5000);
            s.setTcpNoDelay(true);
            s.getOutputStream().write((p.getString("bridgeToken", "") + "\n" + cmd + "\n").getBytes("US-ASCII"));
            return s;
        } catch (IOException e) { s.close(); throw e; }
    }

    static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int ch; (ch = in.read()) >= 0; ) { if (ch == '\n') return b.toString(); if (b.append((char) ch).length() > 100) break; }
        throw new IOException("helper closed");
    }

    static String ask(Context c, String cmd) throws IOException {
        Socket s = open(c, cmd);
        try { return line(s.getInputStream()); } finally { s.close(); }
    }

    static int state(Context c) throws IOException {
        try { return Integer.parseInt(ask(c, "state")); } catch (NumberFormatException e) { throw new IOException("bad state"); }
    }

    void start() {
        new Thread(new Runnable() {
            @Override
            public void run() { synchronized (BUSY) { if (!give.isEmpty()) runGive(); else if (inbound) runIn(); else SimBridge.this.run(); } }
        }, "sim-bridge").start();
    }

    /** سمت SIP قطع شد: تماس سیم‌کارت هم قطع شود */
    void cancel() { canceled = true; }

    /** کاربر VoIP جواب داد */
    synchronized void sipAnswered() { sipUp = true; }

    /** زنگ ورودی بی‌جواب مانده و پیام‌گیر برش می‌دارد؛ چون هنوز پاسخی داده نشده، لغو به تماس سیم دست نمی‌زند */
    synchronized boolean yieldRing() {
        if (!inbound || !give.isEmpty() || sipUp) return false;
        canceled = true;
        return true;
    }

    private void runIn() {
        boolean taken = false;
        long asked = 0;
        int code = 480;
        try {
            String r = "-";
            for (int i = 0; i < 4 && (r.equals("-") || r.endsWith(" -")); i++) {     // شماره کمی دیرتر از زنگ می‌رسد
                if (i > 0) Thread.sleep(300);
                r = ask(ctx, "ring");
            }
            if (canceled || !r.matches("[1-4] (-|\\+?[0-9]{1,20})")) return;
            String num = r.substring(2);
            cb.ring("in" + r.charAt(0) + "_" + (num.equals("-") ? "0" : num), num.equals("-") ? "" : num);
            int errors = 0;
            while (!canceled) {
                Thread.sleep(taken ? 700 : 300);
                int st;
                try { st = state(ctx); errors = 0; } catch (IOException e) { if (++errors > 3) return; continue; }
                if (st == 0) { taken = false; return; }                 // تماس‌گیرنده قطع کرد
                if (st == 5 && sipUp) {
                    if (asked != 0 && System.nanoTime() - asked > 6000000000L) return;
                    ask(ctx, "answer");
                    if (asked == 0) asked = System.nanoTime();
                } else if (st == 1 && !taken) {
                    if (asked == 0) return;                             // صاحب گوشی خودش جواب داد
                    taken = true;
                    live.countDown();
                }
            }
        } catch (IOException e) { helper = false; SipService.notifyUi();
        } catch (InterruptedException ignored) {
        } finally {
            if (taken || canceled && asked != 0) hangup();      // شاید پاسخ هنوز در راه باشد
            cb.ended(code);
            if (live.getCount() == 0) {
                try { Thread.sleep(1200); } catch (InterruptedException ignored) { }
                saveReport(ctx);
            }
        }
    }

    /** تا داخلی جواب نداده تماس پیش صاحب گوشی می‌ماند؛ بعد از جواب، پایان هر سو پایان تماس است مگر اینکه پس گرفته شود */
    private void runGive() {
        boolean taken = false;
        try {
            if (canceled || state(ctx) != 1) return;
            if (conf) cb.ring(give, give.replaceFirst("\\*.*", ""));
            else cb.ring("to" + give + "_" + (number.isEmpty() ? "0" : number), number);
            int errors = 0;
            while (!canceled && !failed) {
                Thread.sleep(taken ? 700 : 250);
                int st;
                try { st = state(ctx); errors = 0; } catch (IOException e) { if (++errors > 3) return; continue; }
                if (st == 0) { taken = false; return; }
                if (st == 1 && sipUp && !taken && !canceled) { taken = true; live.countDown(); }
            }
        } catch (IOException e) { helper = false; SipService.notifyUi();
        } catch (InterruptedException ignored) {
        } finally {
            if (taken && !back && !conf) hangup();
            cb.ended(480);
            if (live.getCount() == 0) {
                try { Thread.sleep(1200); } catch (InterruptedException ignored) { }
                saveReport(ctx);
            }
        }
    }

    private void run() {
        int code = 480;
        boolean dialed = false, seen = false, answered = false;
        try {
            if (canceled) return;
            if (state(ctx) != 0) { code = 486; return; }        // تماس خود صاحب گوشی را دست نزن
            if (canceled) return;
            if (Telephony.placeCall(ctx, sub, number) != 0) { code = 503; return; }
            dialed = true;
            long t0 = System.nanoTime();
            int errors = 0;
            while (!canceled) {
                Thread.sleep(answered ? 700 : 350);
                int st;
                try { st = state(ctx); errors = 0; } catch (IOException e) { if (++errors > 3) { code = 503; return; } continue; }
                long sec = (System.nanoTime() - t0) / 1000000000L;
                if (st != 0) seen = true;
                if (st == 1 && !answered) { answered = true; live.countDown(); cb.answered(); }
                if (st == 0 && seen) { dialed = false; return; }
                if (!seen && sec > 15) { code = 503; return; }
                if (!answered && sec > 85) return;
            }
        } catch (IOException e) { code = 503; helper = false; SipService.notifyUi();
        } catch (InterruptedException ignored) {
        } finally {
            if (dialed) hangup();
            cb.ended(code);
            if (answered) {
                try { Thread.sleep(1200); } catch (InterruptedException ignored) { }
                saveReport(ctx);
            }
        }
    }

    /** شاید تماس هنوز در راه باشد؛ تا چند ثانیه صبر و قطع می‌کند تا تماسی باز نماند */
    private void hangup() {
        boolean seen = false;
        for (int i = 0; i < 16; i++) {
            try {
                int st = state(ctx);
                if (st != 0) { seen = true; ask(ctx, "hangup"); }
                else if (seen) return;
            } catch (IOException e) { Telephony.control(ctx, "hangup"); }
            try { Thread.sleep(500); } catch (InterruptedException e) { return; }
        }
    }

    /** صدای تماس سیم‌کارت برای RtpSession */
    static final class Audio implements AudioIo {
        private final Context c;
        private final SimBridge b;
        private volatile Socket s;
        private InputStream in;
        private OutputStream out;
        private final byte[] rb = new byte[4096];

        Audio(Context c, SimBridge b) { this.c = c; this.b = b; }

        @Override
        public void open() throws Exception {
            if (!b.live.await(9, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("SIM call not up");
            Socket k = SimBridge.open(c, b.conf ? "audio conf" : "audio");
            try {
                in = k.getInputStream();
                String r = line(in);
                if (!"ok".equals(r)) throw new IOException(r);
            } catch (IOException e) { b.failed = true; k.close(); throw e; }
            k.setSoTimeout(1000);
            k.setSendBufferSize(4096);
            out = k.getOutputStream();
            s = k;
        }

        @Override
        public int read(short[] pcm, int off, int len) {
            if (s == null) return -1;
            int want = Math.min(len * 2, rb.length), got = 0;
            try {
                while (got < want) { int n = in.read(rb, got, want - got); if (n < 0) { close(); return -1; } got += n; }
            } catch (IOException e) { close(); return -1; }
            for (int i = 0; i < want / 2; i++) pcm[off + i] = (short) ((rb[2 * i] & 0xFF) | (rb[2 * i + 1] << 8));
            return want / 2;
        }

        /** اگر nsms برنامه تلفن این گوشی است، کلید را خود شبکه موبایل می‌فرستد که مطمئن‌تر از صداست */
        @Override
        public boolean key(char k) { return s != null && CallService.self != null && CallService.control("dtmf:" + k); }

        @Override
        public void write(short[] pcm, int len) {
            if (s == null) return;
            byte[] b = new byte[len * 2];
            for (int i = 0; i < len; i++) { b[2 * i] = (byte) pcm[i]; b[2 * i + 1] = (byte) (pcm[i] >> 8); }
            try { out.write(b); } catch (IOException e) { close(); }
        }

        @Override
        public void close() {
            Socket k = s; s = null;
            if (k != null) try { k.close(); } catch (IOException ignored) { }
        }
    }
}
