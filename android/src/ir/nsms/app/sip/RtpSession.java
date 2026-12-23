// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.sip;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Random;

/**
 * یک جریان صوتی RTP با G.711 روی ۸ کیلوهرتز، فریم ۲۰ms (۱۶۰ نمونه).
 * صدا از میکروفون گوشی گرفته و از بلندگو پخش می‌شود (کلاینت SIP نرم‌افزاری).
 */
public final class RtpSession {
    private static final int RATE = 8000, FRAME = 160; // 20ms
    private final DatagramSocket sock;
    private final InetAddress remote;
    private volatile int remotePort;
    private final int payload;      // 0 = PCMU, 8 = PCMA
    private final boolean alaw;
    private volatile boolean running;
    private Thread tx, rx;
    private final int ssrc = new Random().nextInt();

    public RtpSession(DatagramSocket sock, InetAddress remote, int remotePort, int payload) {
        this.sock = sock;
        this.remote = remote;
        this.remotePort = remotePort;
        this.payload = payload;
        this.alaw = payload == 8;
    }

    public int localPort() { return sock.getLocalPort(); }
    public void setRemotePort(int p) { if (p > 0) remotePort = p; }

    public void start(AudioManager am) {
        running = true;
        try { am.setMode(AudioManager.MODE_IN_COMMUNICATION); } catch (Throwable ignored) {}
        tx = new Thread(this::sendLoop, "rtp-tx");
        rx = new Thread(this::recvLoop, "rtp-rx");
        tx.setDaemon(true); rx.setDaemon(true);
        rx.start(); tx.start();
    }

    public void stop(AudioManager am) {
        running = false;
        try { if (tx != null) tx.interrupt(); } catch (Throwable ignored) {}
        try { if (rx != null) rx.interrupt(); } catch (Throwable ignored) {}
        try { am.setMode(AudioManager.MODE_NORMAL); } catch (Throwable ignored) {}
        try { sock.close(); } catch (Throwable ignored) {}
    }

    private void sendLoop() {
        AudioRecord rec = null;
        try {
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME * 4));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) return;
            rec.startRecording();
            short[] pcm = new short[FRAME];
            byte[] enc = new byte[FRAME];
            byte[] pkt = new byte[12 + FRAME];
            int seq = new Random().nextInt(0xFFFF), ts = 0;
            while (running) {
                int got = 0;
                while (got < FRAME && running) {
                    int n = rec.read(pcm, got, FRAME - got);
                    if (n <= 0) break;
                    got += n;
                }
                if (got < FRAME) continue;
                G711.encode(pcm, FRAME, enc, alaw);
                // RTP header
                pkt[0] = (byte) 0x80;
                pkt[1] = (byte) (payload & 0x7F);
                pkt[2] = (byte) (seq >> 8); pkt[3] = (byte) seq;
                pkt[4] = (byte) (ts >> 24); pkt[5] = (byte) (ts >> 16); pkt[6] = (byte) (ts >> 8); pkt[7] = (byte) ts;
                pkt[8] = (byte) (ssrc >> 24); pkt[9] = (byte) (ssrc >> 16); pkt[10] = (byte) (ssrc >> 8); pkt[11] = (byte) ssrc;
                System.arraycopy(enc, 0, pkt, 12, FRAME);
                try { sock.send(new DatagramPacket(pkt, pkt.length, remote, remotePort)); } catch (Throwable ignored) {}
                seq = (seq + 1) & 0xFFFF;
                ts += FRAME;
            }
        } catch (Throwable ignored) {
        } finally {
            if (rec != null) try { rec.stop(); rec.release(); } catch (Throwable ignored) {}
        }
    }

    private void recvLoop() {
        AudioTrack trk = null;
        try {
            int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            trk = new AudioTrack(
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                    new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                    Math.max(min, FRAME * 8), AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
            trk.play();
            byte[] buf = new byte[12 + 512];
            short[] pcm = new short[512];
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            while (running) {
                try { sock.receive(p); } catch (Throwable t) { if (running) continue; else break; }
                int len = p.getLength() - 12;
                if (len <= 0 || len > pcm.length) continue;
                boolean a = (buf[1] & 0x7F) == 8;
                G711.decode(buf, 12, len, pcm, a);
                trk.write(pcm, 0, len);
            }
        } catch (Throwable ignored) {
        } finally {
            if (trk != null) try { trk.stop(); trk.release(); } catch (Throwable ignored) {}
        }
    }
}
