// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.bridge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

/** کلاینت کوچک adb برای «اشکال‌زدایی بی‌سیم» همین گوشی: جفت شدن با کد و اجرای یک دستور shell. */
public final class AdbClient {
    /** SSLSockets.exportKeyingMaterial (اندروید ۱۲ به بعد) */
    public interface Exporter { byte[] export(SSLSocket s, String label, int len) throws Exception; }

    private static final int CNXN = 0x4e584e43, STLS = 0x534c5453, OPEN = 0x4e45504f, OKAY = 0x59414b4f, WRTE = 0x45545257, CLSE = 0x45534c43;
    private final PrivateKey key;
    private final RSAPublicKey pub;
    private final X509Certificate cert;

    public static byte[] newKey() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return g.generateKeyPair().getPrivate().getEncoded();
    }

    public AdbClient(byte[] pkcs8) throws Exception {
        KeyFactory f = KeyFactory.getInstance("RSA");
        key = f.generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        RSAPrivateCrtKey k = (RSAPrivateCrtKey) key;
        pub = (RSAPublicKey) f.generatePublic(new RSAPublicKeySpec(k.getModulus(), k.getPublicExponent()));
        cert = selfSigned();
    }

    // ---------------------------------------------------------------- pairing

    public void pair(String host, int port, String code, Exporter ex) throws Exception {
        SSLSocket s = tls(open(host, port), host, port);
        try {
            byte[] ekm = ex.export(s, "adb-label\0", 64);
            if (ekm == null || ekm.length != 64) throw new IOException("no exporter");
            Spake2 sp = new Spake2("adb pair client\0".getBytes("US-ASCII"), "adb pair server\0".getBytes("US-ASCII"), cat(code.getBytes("US-ASCII"), ekm));
            DataInputStream in = new DataInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            packet(out, 0, sp.message());
            SecretKeySpec aes = new SecretKeySpec(hkdf(sp.key(packet(in, 0)), "adb pairing_auth aes-128-gcm key"), "AES");
            byte[] info = new byte[8192];       // نوع ۰ (کلید RSA) و متن کلید
            byte[] pk = publicKey().getBytes("US-ASCII");
            System.arraycopy(pk, 0, info, 1, pk.length);
            packet(out, 1, gcm(Cipher.ENCRYPT_MODE, aes, info));
            byte[] theirs;
            try { theirs = packet(in, 1); } catch (IOException e) { throw new SecurityException("wrong code"); }
            gcm(Cipher.DECRYPT_MODE, aes, theirs);      // اثبات اینکه طرف مقابل هم کد را می‌داند
        } finally { s.close(); }
    }

    private static byte[] gcm(int mode, SecretKeySpec k, byte[] d) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, k, new GCMParameterSpec(128, new byte[12]));     // شمارنده هر جهت از صفر؛ در هر جهت فقط یک پیام
        return c.doFinal(d);
    }

    static byte[] hkdf(byte[] ikm, String info) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(new byte[32], "HmacSHA256"));
        byte[] prk = m.doFinal(ikm);
        m.init(new SecretKeySpec(prk, "HmacSHA256"));
        m.update(info.getBytes("US-ASCII"));
        return java.util.Arrays.copyOf(m.doFinal(new byte[]{1}), 16);
    }

    private static void packet(OutputStream out, int type, byte[] d) throws IOException {
        out.write(cat(ByteBuffer.allocate(6).put((byte) 1).put((byte) type).putInt(d.length).array(), d));
        out.flush();
    }

    private static byte[] packet(DataInputStream in, int type) throws IOException {
        in.readByte();
        int t = in.readByte(), n = in.readInt();
        if (t != type || n <= 0 || n > 16384) throw new IOException("bad pairing packet");
        byte[] d = new byte[n];
        in.readFully(d);
        return d;
    }

    // ---------------------------------------------------------------- shell

    /** دستور را اجرا می‌کند و خروجی را برمی‌گرداند؛ SecurityException یعنی این کلید جفت نشده است */
    public String shell(String host, int port, String cmd) throws Exception {
        Socket raw = open(host, port);
        SSLSocket s = null;
        try {
            send(raw.getOutputStream(), CNXN, 0x01000001, 1 << 18, "host::features=cmd\0".getBytes("US-ASCII"));
            int[] h = new int[3];
            recv(new DataInputStream(raw.getInputStream()), h);
            if (h[0] != STLS) throw new IOException("no TLS");
            send(raw.getOutputStream(), STLS, 0x01000000, 0, new byte[0]);
            DataInputStream in;
            try {
                s = tls(raw, host, port);
                in = new DataInputStream(s.getInputStream());
                recv(in, h);
            } catch (java.net.SocketTimeoutException e) { throw e;
            } catch (IOException e) { throw new SecurityException("not paired", e); }
            if (h[0] != CNXN) throw new IOException("no CNXN");
            OutputStream out = s.getOutputStream();
            send(out, OPEN, 1, 0, ("shell:" + cmd + "\0").getBytes("UTF-8"));
            ByteArrayOutputStream r = new ByteArrayOutputStream();
            while (true) {
                byte[] d = recv(in, h);
                if (h[0] == CLSE) break;
                if (h[0] == WRTE) { if (r.size() < 65536) r.write(d); send(out, OKAY, 1, h[1], new byte[0]); }
            }
            return r.toString("UTF-8");
        } finally { if (s != null) s.close(); raw.close(); }
    }

    private static void send(OutputStream out, int cmd, int a, int b, byte[] d) throws IOException {
        int sum = 0;
        for (byte x : d) sum += x & 0xFF;
        out.write(ByteBuffer.allocate(24 + d.length).order(ByteOrder.LITTLE_ENDIAN).putInt(cmd).putInt(a).putInt(b).putInt(d.length).putInt(sum).putInt(~cmd).put(d).array());
        out.flush();
    }

    private static byte[] recv(DataInputStream in, int[] h) throws IOException {
        byte[] b = new byte[24];
        in.readFully(b);
        ByteBuffer p = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        h[0] = p.getInt(); h[1] = p.getInt(); h[2] = p.getInt();
        int n = p.getInt();
        if (n < 0 || n > 1 << 20) throw new IOException("bad adb packet");
        byte[] d = new byte[n];
        in.readFully(d);
        return d;
    }

    // ---------------------------------------------------------------- keys and TLS

    private static Socket open(String host, int port) throws IOException {
        Socket s = new Socket();
        try { s.connect(new InetSocketAddress(host, port), 4000); s.setSoTimeout(12000); s.setTcpNoDelay(true); }
        catch (IOException e) { s.close(); throw e; }
        return s;
    }

    private SSLSocket tls(Socket raw, String host, int port) throws Exception {
        SSLContext c = SSLContext.getInstance("TLSv1.3");
        c.init(new KeyManager[]{new X509ExtendedKeyManager() {
            @Override public String chooseClientAlias(String[] t, Principal[] i, Socket s) { return "nsms"; }
            @Override public String chooseEngineClientAlias(String[] t, Principal[] i, javax.net.ssl.SSLEngine e) { return "nsms"; }
            @Override public String chooseServerAlias(String t, Principal[] i, Socket s) { return null; }
            @Override public X509Certificate[] getCertificateChain(String a) { return new X509Certificate[]{cert}; }
            @Override public String[] getClientAliases(String t, Principal[] i) { return new String[]{"nsms"}; }
            @Override public String[] getServerAliases(String t, Principal[] i) { return null; }
            @Override public PrivateKey getPrivateKey(String a) { return key; }
        }}, new TrustManager[]{new X509TrustManager() {
            // گواهی adbd خودامضا و هر بار تازه است. اتصال فقط به همین گوشی است و هنگام جفت شدن، کد هر دو سو را ثابت می‌کند
            @Override public void checkClientTrusted(X509Certificate[] x, String a) { }
            @Override public void checkServerTrusted(X509Certificate[] x, String a) { }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        }}, null);
        SSLSocket s = null;
        try {
            s = (SSLSocket) c.getSocketFactory().createSocket(raw, host, port, true);
            s.setEnabledProtocols(new String[]{"TLSv1.3"});
            s.startHandshake();
            return s;
        } catch (IOException e) { raw.close(); throw e; }
    }

    /** قالب کلید عمومی adb */
    String publicKey() {
        BigInteger n = pub.getModulus(), w = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(w.subtract(n.modInverse(w)).intValue());
        b.put(le256(n)).put(le256(BigInteger.ONE.shiftLeft(4096).mod(n))).putInt(pub.getPublicExponent().intValue());
        return base64(b.array()) + " nsms@phone\0";
    }

    private static byte[] le256(BigInteger v) {
        byte[] b = v.toByteArray(), r = new byte[256];
        for (int i = 0; i < 256 && i < b.length; i++) r[i] = b[b.length - 1 - i];
        return r;
    }

    private static String base64(byte[] d) {
        String t = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < d.length; i += 3) {
            int l = d.length - i, v = (d[i] & 0xFF) << 16 | (l > 1 ? (d[i + 1] & 0xFF) << 8 : 0) | (l > 2 ? d[i + 2] & 0xFF : 0);
            b.append(t.charAt(v >> 18)).append(t.charAt(v >> 12 & 63)).append(l > 1 ? t.charAt(v >> 6 & 63) : '=').append(l > 2 ? t.charAt(v & 63) : '=');
        }
        return b.toString();
    }

    /** گواهی خودامضا؛ adbd فقط کلید داخلش را نگاه می‌کند */
    private X509Certificate selfSigned() throws Exception {
        byte[] alg = der(0x30, new byte[]{6, 9, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 1, 1, 0x0b, 5, 0});
        byte[] name = der(0x30, der(0x31, der(0x30, cat(new byte[]{6, 3, 0x55, 4, 3}, der(0x0c, "nsms".getBytes("US-ASCII"))))));
        byte[] time = der(0x30, cat(der(0x17, "200101000000Z".getBytes("US-ASCII")), der(0x17, "491231235959Z".getBytes("US-ASCII"))));
        byte[] tbs = der(0x30, cat(new byte[]{(byte) 0xa0, 3, 2, 1, 2, 2, 1, 1}, alg, name, time, name, pub.getEncoded()));
        Signature g = Signature.getInstance("SHA256withRSA");
        g.initSign(key, new SecureRandom());
        g.update(tbs);
        byte[] all = der(0x30, cat(tbs, alg, der(3, cat(new byte[]{0}, g.sign()))));
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(all));
    }

    private static byte[] der(int tag, byte[] d) {
        int n = d.length;
        byte[] h = n < 128 ? new byte[]{(byte) tag, (byte) n} : n < 256 ? new byte[]{(byte) tag, (byte) 0x81, (byte) n}
                : new byte[]{(byte) tag, (byte) 0x82, (byte) (n >> 8), (byte) n};
        return cat(h, d);
    }

    private static byte[] cat(byte[]... p) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (byte[] x : p) b.write(x, 0, x.length);
        return b.toByteArray();
    }
}
