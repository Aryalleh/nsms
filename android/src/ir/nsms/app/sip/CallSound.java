// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.sip;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/**
 * صدای گوشی از شروع تا پایان تماس SIP: موزیک برنامه‌های دیگر می‌ایستد، هدست بلوتوث خودکار انتخاب می‌شود و بوق انتظار پخش می‌شود.
 * همه متدها روی نخ اصلی.
 */
public final class CallSound {
    private static final int RATE = 8000;
    private final AudioManager am;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioManager.OnAudioFocusChangeListener focus = new AudioManager.OnAudioFocusChangeListener() {
        @Override public void onAudioFocusChange(int f) { }
    };
    private boolean held, talking, hadBt;
    /** مسیری که خود کاربر در این تماس انتخاب کرده است؛ null یعنی خودکار */
    private String chosen;
    private AudioTrack tone;
    private boolean audible;
    private Object devices, active;

    /** changed: مسیر صدا عوض شد */
    public CallSound(Context c, Runnable changed) {
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        this.changed = changed;
    }

    /** تماس شروع شد یا زنگ می‌خورد: موزیک بایستد */
    @SuppressWarnings("deprecation")
    public void hold() {
        if (held) return;
        held = true;
        try { am.requestAudioFocus(focus, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT); } catch (RuntimeException ignored) { }
    }

    /** گرفتن شماره یا مکالمه: حالت صدای تماس و مسیر خودکار. هنگام زنگ ورودی نه، چون زنگ گوشی را خاموش می‌کند */
    public void talk() {
        hold();
        try { am.setMode(AudioManager.MODE_IN_COMMUNICATION); } catch (RuntimeException ignored) { }
        if (talking) return;
        talking = true;
        chosen = null;
        hadBt = DeviceAudio.routes(am).contains("bluetooth");
        auto();
        if (Build.VERSION.SDK_INT >= 23) devices = Devices.watch(this);
        if (Build.VERSION.SDK_INT >= 31) active = Active.watch(this);
    }

    /** انتخاب کاربر */
    public boolean route(String r) {
        if (!DeviceAudio.setRoute(am, r)) return false;
        chosen = r;
        later();
        return true;
    }

    private void auto() {
        if (chosen != null || !hadBt || DeviceAudio.routes(am).contains("wired")) return;
        DeviceAudio.setRoute(am, "bluetooth");
        later();
    }

    /** هدستی وصل یا جدا شد */
    private void devicesChanged() {
        if (!talking) return;
        boolean bt = DeviceAudio.routes(am).contains("bluetooth");
        if (bt != hadBt) {
            hadBt = bt;
            if (bt || "bluetooth".equals(chosen)) chosen = null;
            if (bt) auto();
            else if (Build.VERSION.SDK_INT < 31 && chosen == null) DeviceAudio.setRoute(am, "earpiece");
        }
        changed.run();
    }

    /** عوض شدن مسیر کمی طول می‌کشد؛ اندروید ۱۲ به بعد خودش خبر می‌دهد */
    private void later() {
        if (Build.VERSION.SDK_INT < 31) main.postDelayed(changed, 1500);
    }

    /**
     * بوق انتظار تا طرف مقابل جواب بدهد: سرور فقط خبر زنگ خوردن را می‌دهد. پیش از آن همین صدا بی‌صدا پخش می‌شود،
     * چون اندروید حالت تماس و مسیر بلوتوثِ برنامه‌ای را که چیزی پخش نمی‌کند پس می‌گیرد (ToneGenerator هم به حساب نمی‌آید).
     */
    public void waiting(boolean ringing) {
        if (tone != null && audible == ringing) return;
        stopTone();
        short[] pcm = ringing ? ringback() : new short[RATE];
        AudioTrack t = null;
        try {
            t = new AudioTrack(
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                    new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                    pcm.length * 2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE);
            t.write(pcm, 0, pcm.length);
            t.setLoopPoints(0, pcm.length, -1);
            t.play();
            tone = t; audible = ringing;
        } catch (RuntimeException e) { if (t != null) t.release(); /* بی‌بوق ادامه می‌دهد */ }
    }

    /** ۴۲۵ هرتز، یک ثانیه بوق و چهار ثانیه سکوت */
    static short[] ringback() {
        short[] pcm = new short[RATE * 5];
        int fade = RATE / 100;
        for (int i = 0; i < RATE; i++) {
            double g = Math.min(1, Math.min(i, RATE - 1 - i) / (double) fade);
            pcm[i] = (short) (7000 * g * Math.sin(2 * Math.PI * 425 * i / RATE));
        }
        return pcm;
    }

    public void stopTone() {
        AudioTrack t = tone;
        tone = null;
        if (t == null) return;
        try { t.stop(); } catch (RuntimeException ignored) { }
        t.release();
    }

    /** پایان تماس: همه چیز به حال قبل برمی‌گردد و موزیک ادامه پیدا می‌کند */
    @SuppressWarnings("deprecation")
    public void end() {
        stopTone();
        main.removeCallbacks(changed);
        if (devices != null) { Devices.stop(this); devices = null; }
        if (active != null) { Active.stop(this); active = null; }
        if (talking) {
            talking = false;
            DeviceAudio.clearRoute(am);
            try { am.setMode(AudioManager.MODE_NORMAL); } catch (RuntimeException ignored) { }
        }
        if (held) {
            held = false;
            try { am.abandonAudioFocus(focus); } catch (RuntimeException ignored) { }
        }
    }

    // کلاس‌های جدا تا اندروید قدیمی‌تر سراغشان نرود

    private static final class Devices {
        static Object watch(final CallSound s) {
            AudioDeviceCallback cb = new AudioDeviceCallback() {
                @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) { s.devicesChanged(); }
                @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) { s.devicesChanged(); }
            };
            s.am.registerAudioDeviceCallback(cb, s.main);
            return cb;
        }

        static void stop(CallSound s) { s.am.unregisterAudioDeviceCallback((AudioDeviceCallback) s.devices); }
    }

    private static final class Active {
        static Object watch(final CallSound s) {
            AudioManager.OnCommunicationDeviceChangedListener l = new AudioManager.OnCommunicationDeviceChangedListener() {
                @Override public void onCommunicationDeviceChanged(AudioDeviceInfo d) { if (s.talking) s.changed.run(); }
            };
            s.am.addOnCommunicationDeviceChangedListener(new java.util.concurrent.Executor() {
                @Override public void execute(Runnable r) { s.main.post(r); }
            }, l);
            return l;
        }

        static void stop(CallSound s) { s.am.removeOnCommunicationDeviceChangedListener((AudioManager.OnCommunicationDeviceChangedListener) s.active); }
    }
}
