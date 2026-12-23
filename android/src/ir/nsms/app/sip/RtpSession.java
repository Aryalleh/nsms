// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.sip;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Random;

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
    private volatile Srtp in, out;     // null = RTP ساده

    public RtpSession(DatagramSocket sock, AudioIo audio) { this.sock = sock; this.audio = audio; }

    public void setRemote(InetAddress addr, int port, int payload) {
        this.remote = addr; this.remotePort = port; this.payload = payload;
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
            int pt = payload;
            G711.encode(pcm, FRAME, enc, pt == 8);
            pkt[0] = (byte) 0x80;
            pkt[1] = (byte) (pt & 0x7F);
            pkt[2] = (byte) (seq >> 8); pkt[3] = (byte) seq;
            pkt[4] = (byte) (ts >> 24); pkt[5] = (byte) (ts >> 16); pkt[6] = (byte) (ts >> 8); pkt[7] = (byte) ts;
            pkt[8] = (byte) (ssrc >> 24); pkt[9] = (byte) (ssrc >> 16); pkt[10] = (byte) (ssrc >> 8); pkt[11] = (byte) ssrc;
            System.arraycopy(enc, 0, pkt, 12, FRAME);
            Srtp o = out;
            try { sock.send(new DatagramPacket(pkt, o == null ? 12 + FRAME : o.protect(pkt, 12 + FRAME), remote, remotePort)); } catch (Exception ignored) { }
            seq = (seq + 1) & 0xFFFF;
            ts += FRAME;
        }
    }

    private void recvLoop() {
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
            if (len <= off || (pt != 0 && pt != 8)) continue;
            G711.decode(buf, off, len - off, pcm, pt == 8);
            audio.write(pcm, len - off);
        }
    }
}
