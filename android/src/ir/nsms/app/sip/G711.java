// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.sip;

/** کدک G.711 (µ-law = PCMU/0، A-law = PCMA/8). ساده و بدون وابستگی. */
public final class G711 {
    private G711() {}

    // ---- µ-law ----
    public static byte linToUlaw(short pcm) {
        int BIAS = 0x84, CLIP = 32635;
        int sign = (pcm >> 8) & 0x80;
        if (sign != 0) pcm = (short) -pcm;
        if (pcm > CLIP) pcm = (short) CLIP;
        pcm = (short) (pcm + BIAS);
        int exp = 7;
        for (int mask = 0x4000; (pcm & mask) == 0 && exp > 0; exp--, mask >>= 1) ;
        int mant = (pcm >> (exp + 3)) & 0x0F;
        return (byte) ~(sign | (exp << 4) | mant);
    }

    public static short ulawToLin(byte ulaw) {
        int u = ~ulaw;
        int sign = u & 0x80, exp = (u >> 4) & 0x07, mant = u & 0x0F;
        int sample = ((mant << 3) + 0x84) << exp;
        sample -= 0x84;
        return (short) (sign != 0 ? -sample : sample);
    }

    // ---- A-law ----
    public static byte linToAlaw(short pcm) {
        int sign = (pcm & 0x8000) == 0 ? 0x80 : 0x00;
        if (sign == 0) pcm = (short) -pcm;
        if (pcm > 32635) pcm = 32635;
        int exp, mant;
        if (pcm >= 256) {
            exp = 7;
            for (int mask = 0x4000; (pcm & mask) == 0 && exp > 1; exp--, mask >>= 1) ;
            mant = (pcm >> (exp + 3)) & 0x0F;
        } else {
            exp = 0;
            mant = pcm >> 4;
        }
        return (byte) ((sign | (exp << 4) | mant) ^ 0x55);
    }

    public static short alawToLin(byte alaw) {
        int a = (alaw ^ 0x55) & 0xFF;
        int sign = a & 0x80, exp = (a >> 4) & 0x07, mant = a & 0x0F;
        int sample = (mant << 4) + 8;
        if (exp > 0) sample = (sample + 0x100) << (exp - 1);
        return (short) (sign != 0 ? sample : -sample);
    }

    public static void encode(short[] pcm, int n, byte[] out, boolean alaw) {
        for (int i = 0; i < n; i++) out[i] = alaw ? linToAlaw(pcm[i]) : linToUlaw(pcm[i]);
    }

    public static void decode(byte[] enc, int off, int n, short[] out, boolean alaw) {
        for (int i = 0; i < n; i++) out[i] = alaw ? alawToLin(enc[off + i]) : ulawToLin(enc[off + i]);
    }
}
