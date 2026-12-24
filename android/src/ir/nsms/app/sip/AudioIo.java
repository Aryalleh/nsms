// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.sip;

/**
 * سر صوتی یک تماس: PCM16 مونو، ۸ کیلوهرتز. پیاده‌سازی فعلی میکروفون/بلندگوی گوشی است (DeviceAudio)؛
 * پل سیم‌کارت (مرحله ۳) همین رابط را پیاده می‌کند.
 */
public interface AudioIo {
    void open() throws Exception;
    /** خواندن مسدودکننده؛ تعداد نمونه، یا <= 0 اگر صدایی در دسترس نیست */
    int read(short[] pcm, int off, int len);
    void write(short[] pcm, int len);
    /** کلیدی که طرف مقابل زد؛ false یعنی صدای کلید مثل بقیه صدا پخش شود */
    boolean key(char k);
    void close();
}
