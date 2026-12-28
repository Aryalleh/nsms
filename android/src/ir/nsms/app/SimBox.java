// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.content.Context;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * پیام‌گیر تماس‌های سیم‌کارت: اگر تا چند ثانیه نه صاحب گوشی جواب بدهد نه کاربران VoIP، کمک‌برنامه تماس را برمی‌دارد،
 * متن خوشامد به طرف مقابل پخش و صدایش روی همین گوشی ضبط می‌شود. بدون کمک‌برنامه به تماس دست نمی‌زند.
 */
final class SimBox implements Runnable {
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    /** همین حالا تماس سیم دست پیام‌گیر است */
    static volatile boolean on;
    private final Context c;
    private volatile boolean stop, saved;

    private SimBox(Context c) { this.c = c; }

    static void ringing(Context c) {
        Context a = c.getApplicationContext();
        if (!VoiceMail.simOn(a) || !BUSY.compareAndSet(false, true)) return;
        new Thread(new SimBox(a), "sim-box").start();
    }

    @Override
    public void run() {
        try {
            long end = System.nanoTime() + VoiceMail.seconds(c) * 1000000000L;
            String r = "-";
            // حالت ۱ یعنی تماس دیگری در جریان است یا کسی جواب داده؛ در هر دو به تماس دست نمی‌زنیم
            for (int st; (st = SimBridge.state(c)) == 5 || st == 0 && r.equals("-") && end - System.nanoTime() > 3000000000L; ) {
                if (r.equals("-") || r.endsWith(" -")) r = SimBridge.ask(c, "ring");      // شماره کمی دیرتر از زنگ می‌رسد
                if (System.nanoTime() >= end) { take(r.matches("[1-4] \\+?[0-9]{1,20}") ? r.substring(2) : ""); return; }
                Thread.sleep(400);
            }
        } catch (IOException | InterruptedException ignored) {
        } finally { on = false; BUSY.set(false); Telephony.REV.incrementAndGet(); SipService.notifyUi(); }
    }

    private void take(String number) throws IOException, InterruptedException {
        if (!SipService.yieldRing() || SimBridge.state(c) != 5) return;
        on = true;
        boolean up = false;
        try {
            for (int i = 0; i < 20 && !up; i++) {
                if (i % 8 == 0) SimBridge.ask(c, "answer");
                Thread.sleep(300);
                int st = SimBridge.state(c);
                if (st == 0) return;                // همان لحظه قطع کرد
                up = st == 1;
            }
            if (!up) return;
            CallService.control("mute");            // کمک‌برنامه هم میکروفون را می‌بندد؛ صدای اتاق نباید برود
            Telephony.REV.incrementAndGet();
            record(number);
        } finally {
            if (up) hangup();
            if (up) SipService.messageNote(c, number, saved);
        }
    }

    private void record(String number) {
        final VoiceMail.Recorder rec = new VoiceMail.Recorder(c, number, new VoiceMail.Done() {
            @Override public void hangup() { stop = true; }
            @Override public void finished(boolean ok) { saved = ok; }
        });
        Socket k = null;
        try {
            k = SimBridge.open(c, "audio");
            InputStream in = k.getInputStream();
            if (!"ok".equals(SimBridge.line(in))) return;
            k.setSoTimeout(3000);
            k.setSendBufferSize(4096);
            rec.open();
            final Socket s = k;
            Thread say = new Thread(new Runnable() { @Override public void run() { say(rec, s); } }, "sim-box-say");
            Thread watch = new Thread(new Runnable() { @Override public void run() { watch(s); } }, "sim-box-watch");
            say.start(); watch.start();
            byte[] b = new byte[320];
            short[] pcm = new short[160];
            while (!stop) {
                for (int got = 0, n; got < b.length; got += n) if ((n = in.read(b, got, b.length - got)) < 0) return;
                for (int i = 0; i < pcm.length; i++) pcm[i] = (short) (b[2 * i] & 0xFF | b[2 * i + 1] << 8);
                rec.write(pcm, pcm.length);
            }
        } catch (Exception ignored) {      // پایان تماس یا بسته شدن صدا؛ هر چه ضبط شده می‌ماند
        } finally {
            stop = true;
            if (k != null) try { k.close(); } catch (IOException ignored) { }
            rec.close();
        }
    }

    private void say(VoiceMail.Recorder rec, Socket s) {
        short[] pcm = new short[160];
        byte[] b = new byte[320];
        try {
            while (!stop && rec.read(pcm, 0, pcm.length) > 0) {
                for (int i = 0; i < pcm.length; i++) { b[2 * i] = (byte) pcm[i]; b[2 * i + 1] = (byte) (pcm[i] >> 8); }
                s.getOutputStream().write(b);
            }
        } catch (IOException ignored) { }
    }

    /** صدا با قطع تماس بسته نمی‌شود، پس حالت تماس جدا دیده می‌شود */
    private void watch(Socket s) {
        int errors = 0;
        while (!stop) {
            try {
                Thread.sleep(700);
                if (SimBridge.state(c) != 1) break;
                errors = 0;
            } catch (IOException e) { if (++errors > 3) break;
            } catch (InterruptedException e) { break; }
        }
        stop = true;
        try { s.close(); } catch (IOException ignored) { }
    }

    private void hangup() {
        for (int i = 0; i < 10; i++) {
            try {
                if (SimBridge.state(c) == 0) return;
                SimBridge.ask(c, "hangup");
            } catch (IOException e) { Telephony.control(c, "hangup"); }
            try { Thread.sleep(500); } catch (InterruptedException e) { return; }
        }
    }
}
