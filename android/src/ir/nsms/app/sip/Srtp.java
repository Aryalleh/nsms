// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.sip;

import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** SRTP یک‌طرفه (RFC 3711) با AES_CM_128_HMAC_SHA1_80؛ برای هر جهت یک نمونه، هر کدام فقط در یک نخ. */
final class Srtp {
    static final String SUITE = "AES_CM_128_HMAC_SHA1_80";
    static final int KEY = 30, TAG = 10;            // ۱۶ بایت کلید و ۱۴ بایت نمک
    private final SecretKeySpec key;
    private final byte[] salt;
    private final Cipher aes = Cipher.getInstance("AES/CTR/NoPadding");
    private final Mac mac = Mac.getInstance("HmacSHA1");
    private boolean started;
    private long top;           // بزرگ‌ترین شماره ۴۸ بیتی دیده‌شده
    private long window;        // جلوگیری از بازپخش، ۶۴ بسته آخر

    Srtp(byte[] master) throws Exception {
        if (master.length != KEY) throw new IllegalArgumentException("key");
        SecretKeySpec mk = new SecretKeySpec(master, 0, 16, "AES");
        byte[] ms = Arrays.copyOfRange(master, 16, 30);
        key = new SecretKeySpec(derive(mk, ms, 0, 16), "AES");
        mac.init(new SecretKeySpec(derive(mk, ms, 1, 20), "HmacSHA1"));
        salt = derive(mk, ms, 2, 14);
    }

    static byte[] derive(SecretKeySpec mk, byte[] ms, int label, int len) throws Exception {
        byte[] iv = Arrays.copyOf(ms, 16);
        iv[7] ^= label;
        Cipher c = Cipher.getInstance("AES/CTR/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, mk, new IvParameterSpec(iv));
        return c.doFinal(new byte[len]);
    }

    private void crypt(byte[] b, int off, int len, long index) throws Exception {
        byte[] iv = Arrays.copyOf(salt, 16);
        for (int i = 0; i < 4; i++) iv[4 + i] ^= b[8 + i];                      // SSRC
        for (int i = 0; i < 6; i++) iv[8 + i] ^= (byte) (index >> (40 - 8 * i));
        aes.init(Cipher.ENCRYPT_MODE, key, new IvParameterSpec(iv));
        aes.doFinal(b, off, len, b, off);
    }

    private byte[] tag(byte[] b, int len, long index) {
        int roc = (int) (index >> 16);
        mac.update(b, 0, len);
        return mac.doFinal(new byte[]{(byte) (roc >> 24), (byte) (roc >> 16), (byte) (roc >> 8), (byte) roc});
    }

    /** b باید ۱۰ بایت جای خالی بعد از len داشته باشد؛ طول تازه را برمی‌گرداند */
    int protect(byte[] b, int len) throws Exception {
        long i = index(((b[2] & 0xFF) << 8) | (b[3] & 0xFF));
        if (!started || i > top) { top = i; started = true; }
        crypt(b, 12, len - 12, i);
        System.arraycopy(tag(b, len, i), 0, b, len, TAG);
        return len + TAG;
    }

    /** طول RTP ساده، یا -1 اگر بسته جعلی، تکراری یا خراب است */
    int unprotect(byte[] b, int len) throws Exception {
        len -= TAG;
        if (len < 12) return -1;
        int hdr = 12 + 4 * (b[0] & 0x0F);
        if ((b[0] & 0x10) != 0) {
            if (len < hdr + 4) return -1;
            hdr += 4 + 4 * (((b[hdr + 2] & 0xFF) << 8) | (b[hdr + 3] & 0xFF));
        }
        if (len < hdr) return -1;
        long i = index(((b[2] & 0xFF) << 8) | (b[3] & 0xFF)), back = top - i;
        if (i < 0 || (started && back >= 0 && (back > 63 || (window >> back & 1) != 0))) return -1;
        byte[] t = tag(b, len, i);
        int diff = 0;
        for (int k = 0; k < TAG; k++) diff |= t[k] ^ b[len + k];
        if (diff != 0) return -1;
        if (!started) { started = true; top = i; window = 1; }
        else if (back < 0) { window = -back > 63 ? 1 : window << -back | 1; top = i; }
        else window |= 1L << back;
        crypt(b, hdr, len - hdr, i);
        return len;
    }

    private long index(int seq) {
        if (!started) return seq;
        long roc = top >> 16;
        int s = (int) (top & 0xFFFF);
        if (s < 32768 && seq - s > 32768) roc--;
        else if (s >= 32768 && s - 32768 > seq) roc++;
        return roc << 16 | seq;
    }
}
