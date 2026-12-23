// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.bridge;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/** SPAKE2 روی edwards25519، سازگار با BoringSSL (همان که adb برای جفت شدن به کار می‌برد)؛ فقط نقش آغازگر. */
final class Spake2 {
    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger L = BigInteger.ONE.shiftLeft(252).add(new BigInteger("27742317777372353535851937790883648493"));
    private static final BigInteger D = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P);
    private static final BigInteger I = BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P);
    private static final BigInteger[] B = decode(le(BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)));
    private static final BigInteger[] M = seed("edwards25519 point generation seed (M)"), N = seed("edwards25519 point generation seed (N)");

    private final byte[] me, peer, hash, msg;
    private final BigInteger w, x;

    Spake2(byte[] me, byte[] peer, byte[] password) throws Exception {
        this.me = me; this.peer = peer;
        hash = sha("SHA-512", password);
        BigInteger s = num(hash).mod(L);
        for (int i = 0; i < 3; i++) if (s.testBit(i)) s = s.add(L.shiftLeft(i));     // مضرب ۸، مثل BoringSSL
        w = s;
        byte[] r = new byte[64];
        new SecureRandom().nextBytes(r);
        x = num(r).mod(L).shiftLeft(3);
        msg = encode(add(mul(B, x), mul(M, w)));
    }

    byte[] message() { return msg.clone(); }

    byte[] key(byte[] theirs) throws Exception {
        BigInteger[] q = theirs.length == 32 ? decode(theirs) : null;
        if (q == null) throw new IllegalArgumentException("bad point");
        BigInteger[] m = mul(N, w);
        m[0] = P.subtract(m[0]).mod(P);
        m[3] = P.subtract(m[3]).mod(P);
        byte[] dh = encode(mul(add(q, m), x));
        MessageDigest h = MessageDigest.getInstance("SHA-512");
        for (byte[] b : new byte[][]{me, peer, msg, theirs, dh, hash}) {
            byte[] n = new byte[8];
            for (int i = 0; i < 4; i++) n[i] = (byte) (b.length >> 8 * i);
            h.update(n);
            h.update(b);
        }
        return h.digest();
    }

    private static byte[] sha(String alg, byte[] b) {
        try { return MessageDigest.getInstance(alg).digest(b); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static BigInteger[] seed(String s) {
        byte[] v = sha("SHA-256", s.getBytes());
        BigInteger[] p;
        while ((p = decode(v)) == null) v = sha("SHA-256", v);
        return p;
    }

    private static BigInteger num(byte[] le) {
        byte[] b = new byte[le.length + 1];
        for (int i = 0; i < le.length; i++) b[le.length - i] = le[i];
        return new BigInteger(b);
    }

    private static byte[] le(BigInteger v) {
        byte[] b = v.toByteArray(), r = new byte[32];
        for (int i = 0; i < 32 && i < b.length; i++) r[i] = b[b.length - 1 - i];
        return r;
    }

    // نقطه‌ها: X, Y, Z, T
    private static BigInteger[] add(BigInteger[] p, BigInteger[] q) {
        BigInteger a = p[1].subtract(p[0]).multiply(q[1].subtract(q[0])).mod(P), b = p[1].add(p[0]).multiply(q[1].add(q[0])).mod(P);
        BigInteger c = p[3].multiply(q[3]).mod(P).multiply(D).shiftLeft(1).mod(P), d = p[2].multiply(q[2]).shiftLeft(1).mod(P);
        BigInteger e = b.subtract(a), f = d.subtract(c), g = d.add(c), h = b.add(a);
        return new BigInteger[]{e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P)};
    }

    private static BigInteger[] mul(BigInteger[] p, BigInteger k) {
        BigInteger[] r = {BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO};
        for (int i = k.bitLength() - 1; i >= 0; i--) { r = add(r, r); if (k.testBit(i)) r = add(r, p); }
        return r;
    }

    private static byte[] encode(BigInteger[] p) {
        BigInteger z = p[2].modInverse(P);
        byte[] r = le(p[1].multiply(z).mod(P));
        if (p[0].multiply(z).mod(P).testBit(0)) r[31] |= (byte) 0x80;
        return r;
    }

    private static BigInteger[] decode(byte[] b) {
        byte[] c = Arrays.copyOf(b, 32);
        boolean odd = (c[31] & 0x80) != 0;
        c[31] &= 0x7F;
        BigInteger y = num(c).mod(P), y2 = y.multiply(y).mod(P);
        BigInteger xx = y2.subtract(BigInteger.ONE).multiply(D.multiply(y2).add(BigInteger.ONE).modInverse(P)).mod(P);
        BigInteger x = xx.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P);
        if (!x.multiply(x).mod(P).equals(xx)) x = x.multiply(I).mod(P);
        if (!x.multiply(x).mod(P).equals(xx)) return null;
        if (x.testBit(0) != odd) x = P.subtract(x).mod(P);
        return new BigInteger[]{x, y, BigInteger.ONE, x.multiply(y).mod(P)};
    }
}
