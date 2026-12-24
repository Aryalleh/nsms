// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.sip;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;

/** یک جریان صوتی RTP با G.711 روی ۸ کیلوهرتز، فریم ۲۰ms (۱۶۰ نمونه). */
public final class RtpSession {
    private static final int FRAME = 160; // 20ms
    private final DatagramSocket sock;
    private final AudioIo audio;
    private volatile InetAddress remote;
    private volatile int remotePort;
    private volatile int payload;      // 0 = PCMU, 8 = PCMA
    private volatile boolean running;
    private volatile boolean muted;
    private Thread tx, rx;
    private static final String KEYS = "0123456789*#ABCD";
    private static final int TONE = 8;                      // طول هر کلید: ۸ فریم (۱۶۰ms)
    private final ConcurrentLinkedQueue<Integer> keys = new ConcurrentLinkedQueue<Integer>();
    private volatile int events = -1;                       // payload کلیدها (telephone-event)؛ -1 یعنی کلید با خود صدا برود
    private volatile Srtp in, out;     // null = RTP ساده

    public RtpSession(DatagramSocket sock, AudioIo audio) { this.sock = sock; this.audio = audio; }

    public void setRemote(InetAddress addr, int port, int payload) {
        this.remote = addr; this.remotePort = port; this.payload = payload;
    }

    void setEvents(int pt) { events = pt; }

    /** زدن یک کلید وسط تماس (منوی صوتی). کلیدها پشت سر هم و با فاصله می‌روند */
    boolean key(char k) {
        int i = KEYS.indexOf(k);
        return i >= 0 && keys.size() < 40 && keys.add(i);
    }

    /** صدای یک کلید روی pcm؛ at شماره نمونه از شروع کلید است */
    static void tone(int key, int at, short[] pcm, int n) {
        char k = KEYS.charAt(key);
        int p = "123A456B789C*0#D".indexOf(k);
        double lo = 2 * Math.PI * new int[]{697, 770, 852, 941}[p / 4] / 8000, hi = 2 * Math.PI * new int[]{1209, 1336, 1477, 1633}[p % 4] / 8000;
        for (int i = 0; i < n; i++) pcm[i] = (short) (6500 * Math.sin(lo * (at + i)) + 8000 * Math.sin(hi * (at + i)));
    }

    void setCrypto(Srtp in, Srtp out) { this.in = in; this.out = out; }

    public void setMuted(boolean m) { muted = m; }

    public void start() {
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try { audio.open(); } catch (Throwable ignored) { }
                if (running) { rx.start(); sendLoop(); }
                try { rx.join(1000); } catch (InterruptedException ignored) { }
                audio.close();      // فقط همین نخ باز و بسته می‌کند تا رقابتی نباشد
            }
        }, "rtp-tx");
        rx = new Thread(new Runnable() { @Override public void run() { recvLoop(); } }, "rtp-rx");
        t.setDaemon(true); rx.setDaemon(true);
        tx = t;
        t.start();
    }

    public void stop() {
        running = false;
        sock.close();               // receive مسدود را آزاد می‌کند
        if (tx != null) tx.interrupt();
    }

    private void sendLoop() {
        Random rnd = new Random();
        int seq = rnd.nextInt(0x8000), ts = rnd.nextInt(), ssrc = rnd.nextInt();
        short[] pcm = new short[FRAME];
        byte[] enc = new byte[FRAME], pkt = new byte[12 + FRAME + Srtp.TAG];
        int key = -1, frame = 0, ev = -1, keyTs = 0;
        while (running) {
            int got = 0;
            while (got < FRAME && running) {
                int n = audio.read(pcm, got, FRAME - got);
                if (n <= 0) break;
                got += n;
            }
            if (!running) return;
            if (got < FRAME) {      // میکروفون نیست: سکوت با آهنگ درست
                java.util.Arrays.fill(pcm, (short) 0);
                try { Thread.sleep(20); } catch (InterruptedException e) { continue; }
            }
            if (muted) java.util.Arrays.fill(pcm, (short) 0);
            if (key < 0 && !keys.isEmpty()) { key = keys.poll(); frame = 0; ev = events; keyTs = ts; }
            if (key >= 0 && frame < TONE) {
                if (ev < 0) tone(key, frame * FRAME, pcm, FRAME);
                else {
                    int dur = (frame + 1) * FRAME;
                    boolean end = frame == TONE - 1;
                    for (int i = 0; i < (end ? 3 : 1); i++) {       // پایان سه بار، چون بسته ممکن است گم شود
                        head(pkt, ev | (frame == 0 ? 0x80 : 0), seq, keyTs, ssrc);
                        pkt[12] = (byte) key; pkt[13] = (byte) (end ? 0x8A : 0x0A); pkt[14] = (byte) (dur >> 8); pkt[15] = (byte) dur;
                        send(pkt, 16);
                        seq = (seq + 1) & 0xFFFF;
                    }
                    frame++; ts += FRAME;
                    continue;
                }
            }
            if (key >= 0 && ++frame >= TONE + 4) key = -1;          // ۸۰ms فاصله تا کلید بعدی
            int pt = payload;
            G711.encode(pcm, FRAME, enc, pt == 8);
            head(pkt, pt, seq, ts, ssrc);
            System.arraycopy(enc, 0, pkt, 12, FRAME);
            send(pkt, 12 + FRAME);
            seq = (seq + 1) & 0xFFFF;
            ts += FRAME;
        }
    }

    private static void head(byte[] pkt, int type, int seq, int ts, int ssrc) {
        pkt[0] = (byte) 0x80;
        pkt[1] = (byte) type;
        pkt[2] = (byte) (seq >> 8); pkt[3] = (byte) seq;
        pkt[4] = (byte) (ts >> 24); pkt[5] = (byte) (ts >> 16); pkt[6] = (byte) (ts >> 8); pkt[7] = (byte) ts;
        pkt[8] = (byte) (ssrc >> 24); pkt[9] = (byte) (ssrc >> 16); pkt[10] = (byte) (ssrc >> 8); pkt[11] = (byte) ssrc;
    }

    private void send(byte[] pkt, int len) {
        Srtp o = out;
        try { sock.send(new DatagramPacket(pkt, o == null ? len : o.protect(pkt, len), remote, remotePort)); } catch (Exception ignored) { }
    }

    private void recvLoop() {
        long lastKey = -1;

        byte[] buf = new byte[2048];
        short[] pcm = new short[2048];
        while (running) {
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            try { sock.receive(p); } catch (Exception e) { if (sock.isClosed()) return; continue; }
            if (!p.getAddress().equals(remote)) continue;
            int len = p.getLength();
            if (len < 12 || (buf[0] & 0xC0) != 0x80) continue;
            Srtp d = in;
            if (d != null) {
                try { len = d.unprotect(buf, len); } catch (Exception e) { continue; }
                if (len < 12) continue;
            }
            int off = 12 + 4 * (buf[0] & 0x0F);                       // CSRC
            if ((buf[0] & 0x10) != 0) {                               // header extension
                if (len < off + 4) continue;
                off += 4 + 4 * (((buf[off + 2] & 0xFF) << 8) | (buf[off + 3] & 0xFF));
            }
            if ((buf[0] & 0x20) != 0) len -= buf[len - 1] & 0xFF;     // padding
            int pt = buf[1] & 0x7F;
            if (pt == events && len >= off + 4) {                     // کلید طرف مقابل: هر کلید چند بسته با یک زمان است
                long at = (buf[4] & 0xFFL) << 24 | (buf[5] & 0xFF) << 16 | (buf[6] & 0xFF) << 8 | (buf[7] & 0xFF);
                int k = buf[off] & 0xFF;
                if (at == lastKey || k >= KEYS.length()) continue;
                lastKey = at;
                if (!audio.key(KEYS.charAt(k))) { tone(k, 0, pcm, TONE * FRAME); audio.write(pcm, TONE * FRAME); }
                continue;
            }
            if (len <= off || (pt != 0 && pt != 8)) continue;
            G711.decode(buf, off, len - off, pcm, pt == 8);
            audio.write(pcm, len - off);
        }
    }
}
