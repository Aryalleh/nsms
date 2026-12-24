// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * پیامک خط API همان لحظه که به سرور می‌رسد: یک درخواست باز (نظرسنجی طولانی) روی سرور می‌ماند.
 * تا وقتی یکی از سرویس‌های پیش‌زمینه (اشتراک سیم‌کارت یا SIP) روشن است همان‌جا اجرا می‌شود؛
 * اگر هیچ‌کدام روشن نباشد همین سرویس با اعلان کوچک خودش روشن می‌شود.
 */
public class InboxPush extends Service {
    private static final String CHANNEL = "api_listen";
    private static final int NOTE_ID = 4501, WAIT = 20;
    private static final Object LOCK = new Object();
    private static int holders;
    private static Thread thread;

    // ------------------------------------------------------------ حلقه

    static void hold(Context c) {
        final Context ctx = c.getApplicationContext();
        synchronized (LOCK) {
            holders++;
            if (thread != null) return;
            thread = new Thread(new Runnable() { @Override public void run() { loop(ctx); } }, "nsms-inbox-push");
            thread.start();
        }
    }

    static void release() { synchronized (LOCK) { holders--; LOCK.notifyAll(); } }

    /** تنظیمات عوض شد؛ منتظر نماند */
    static void poke() { synchronized (LOCK) { LOCK.notifyAll(); } }

    private static void loop(Context ctx) {
        long pause = 0;
        while (true) {
            synchronized (LOCK) {
                try { if (pause > 0 && holders > 0) LOCK.wait(pause); } catch (InterruptedException ignored) { }
                if (holders <= 0) { thread = null; return; }
            }
            if (!InboxJob.enabled(ctx)) { pause = 60000; continue; }
            long t = System.currentTimeMillis();
            int r;
            try { r = InboxJob.runOnce(ctx, WAIT); } catch (Exception e) { r = 0; }
            if (r == 200) pause = System.currentTimeMillis() - t < 1000 ? 5000 : 0;   // سرور قدیمی منتظر نمی‌ماند
            else if (r == 401 || r == 403) pause = 300000;
            else pause = Math.min(Math.max(pause * 2, 5000), 60000);
        }
    }

    // ------------------------------------------------------------ سرویس، فقط وقتی سرویس دیگری روشن نیست

    static void apply(Context c) {
        Intent i = new Intent(c, InboxPush.class);
        if (!wanted(c)) { c.stopService(i); return; }
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) { }      // کار ۱۵ دقیقه‌ای همچنان هست
    }

    private static boolean wanted(Context c) {
        return InboxJob.enabled(c) && !Link.prefs(c).getBoolean("share", false) && !SipService.ready(SipService.prefs(c));
    }

    private PowerManager.WakeLock wake;

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(NOTE_ID, note());
        wake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nsms:inbox");
        wake.acquire();
        hold(this);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        startForeground(NOTE_ID, note());
        if (wanted(this)) return START_STICKY;
        stopSelf();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        release();
        if (wake.isHeld()) wake.release();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private Notification note() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(
                    new NotificationChannel(CHANNEL, "دریافت خط API (وضعیت سرویس)", NotificationManager.IMPORTANCE_MIN));
            b = new Notification.Builder(this, CHANNEL);
        } else b = new Notification.Builder(this).setPriority(Notification.PRIORITY_MIN);
        return b.setSmallIcon(R.drawable.ic_notify).setContentTitle("منتظر پیامک‌های خط API").setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).build();
    }
}
