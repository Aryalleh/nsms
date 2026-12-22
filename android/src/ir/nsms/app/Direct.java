// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * ارتباط مستقیم دو گوشی روی یک شبکه (وای‌فای یا هات‌اسپات)، بدون سرور. (بدون وابستگی به اندروید)
 * رمز: AES-256-GCM با کلیدی که از کد اتصال ۸۰ بیتی ساخته می‌شود. میزبان برای هر اتصال یک چالش تصادفی می‌فرستد
 * که در درخواست و پاسخ تأیید می‌شود، پس بسته ضبط‌شده دوباره قابل استفاده نیست.
 */
final class Direct {

    static final int PORT = 47821;
    private static final int MAX_FRAME = 4 * 1024 * 1024, MAX_REQUEST = 64 * 1024;
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // بدون I O 0 1
    private static final SecureRandom RND = new SecureRandom();

    interface Handler { String handle(String request) throws Exception; }

    private Direct() { }

    static String newCode() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 16; i++) {
            if (i > 0 && i % 4 == 0) sb.append('-');
            sb.append(ALPHABET.charAt(RND.nextInt(32)));
        }
        return sb.toString();
    }

    static String cleanCode(String code) {
        return code == null ? "" : code.toUpperCase(java.util.Locale.US).replaceAll("[^A-Z0-9]", "");
    }

    static boolean validCode(String code) { return cleanCode(code).length() == 16; }

    static byte[] key(String code) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(("nsms-direct-v1:" + cleanCode(code)).getBytes("UTF-8"));
    }

    private static byte[] crypt(int mode, byte[] key, byte[] iv, byte[] nonce, String dir, byte[] data, int off, int len) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        c.updateAAD(nonce);
        c.updateAAD(dir.getBytes("UTF-8"));
        return c.doFinal(data, off, len);
    }

    private static void write(DataOutputStream out, byte[] key, byte[] nonce, String dir, String text) throws Exception {
        byte[] iv = new byte[12];
        RND.nextBytes(iv);
        byte[] plain = text.getBytes("UTF-8");
        byte[] ct = crypt(Cipher.ENCRYPT_MODE, key, iv, nonce, dir, plain, 0, plain.length);
        out.writeInt(iv.length + ct.length);
        out.write(iv);
        out.write(ct);
        out.flush();
    }

    private static String read(DataInputStream in, byte[] key, byte[] nonce, String dir, int max) throws Exception {
        int n = in.readInt();
        if (n < 28 || n > max) throw new IOException("bad frame");
        byte[] b = new byte[n];
        in.readFully(b);
        return new String(crypt(Cipher.DECRYPT_MODE, key, Arrays.copyOf(b, 12), nonce, dir, b, 12, n - 12), "UTF-8");
    }

    /** سمت میزبان: یک اتصال = یک درخواست. کد اشتباه بدون پاسخ قطع می‌شود. */
    static void serve(Socket s, byte[] key, Handler h) {
        try {
            s.setSoTimeout(8000);
            byte[] nonce = new byte[16];
            RND.nextBytes(nonce);
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            out.write(nonce);
            out.flush();
            String req = read(new DataInputStream(s.getInputStream()), key, nonce, "q", MAX_REQUEST);
            write(out, key, nonce, "r", h.handle(req));
        } catch (Exception ignored) {
        } finally {
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    static String call(InetAddress host, int port, byte[] key, String request, int readTimeout) throws Exception {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), 2500);
            s.setSoTimeout(readTimeout);
            DataInputStream in = new DataInputStream(s.getInputStream());
            byte[] nonce = new byte[16];
            in.readFully(nonce);
            write(new DataOutputStream(s.getOutputStream()), key, nonce, "q", request);
            return read(in, key, nonce, "r", MAX_FRAME);
        } finally {
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    // ------------------------------------------------------------ پیدا کردن گوشی میزبان روی شبکه

    private static byte[] tag(byte[] key, String what, byte[] nonce) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        m.update(what.getBytes("UTF-8"));
        return Arrays.copyOf(m.doFinal(nonce), 16);
    }

    /** پاسخ به یک بسته جستجو؛ null یعنی بسته مال این کد نیست. بسته: nonce(16) + tag(16) */
    static byte[] discoveryReply(byte[] key, byte[] data, int len) throws Exception {
        if (len != 32) return null;
        byte[] nonce = Arrays.copyOf(data, 16);
        if (!MessageDigest.isEqual(tag(key, "who", nonce), Arrays.copyOfRange(data, 16, 32))) return null;
        return tag(key, "here", nonce);
    }

    static InetAddress discover(byte[] key, int port, int timeoutMs) {
        DatagramSocket s = null;
        try {
            s = new DatagramSocket();
            s.setBroadcast(true);
            byte[] nonce = new byte[16];
            RND.nextBytes(nonce);
            byte[] q = Arrays.copyOf(nonce, 32);
            System.arraycopy(tag(key, "who", nonce), 0, q, 16, 16);
            byte[] want = tag(key, "here", nonce);
            long end = System.currentTimeMillis() + timeoutMs;
            byte[] buf = new byte[64];
            while (System.currentTimeMillis() < end) {
                for (InetAddress a : broadcastAddresses()) {
                    try { s.send(new DatagramPacket(q, q.length, a, port)); } catch (IOException ignored) { }
                }
                long round = Math.min(end, System.currentTimeMillis() + 500);
                long left;
                while ((left = round - System.currentTimeMillis()) > 0) {
                    s.setSoTimeout((int) left);
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    try { s.receive(p); } catch (SocketTimeoutException e) { break; }
                    if (p.getLength() == 16 && MessageDigest.isEqual(want, Arrays.copyOf(buf, 16))) return p.getAddress();
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (s != null) s.close();
        }
        return null;
    }

    private static List<InetAddress> broadcastAddresses() {
        List<InetAddress> l = new ArrayList<>();
        try {
            l.add(InetAddress.getByName("255.255.255.255"));
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp()) continue;
                for (InterfaceAddress a : n.getInterfaceAddresses()) if (a.getBroadcast() != null) l.add(a.getBroadcast());
            }
        } catch (Exception ignored) { }
        return l;
    }
}
