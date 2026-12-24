// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;
import android.telecom.Call;
import android.telecom.CallAudioState;

/**
 * وقتی nsms «برنامه تلفن پیش‌فرض» است سیستم به‌جای صفحه تماس گوشی این سرویس را وصل می‌کند: اعلان زنگ، صفحه تماس و خاموش شدن صفحه کنار گوش.
 * خود زنگ و لرزش را سیستم انجام می‌دهد. اگر این سرویس از کار بیفتد سیستم به برنامه تلفن خود گوشی برمی‌گردد.
 */
public final class PhoneService extends CallService {
    private static final String CH_RING = "phone_ring", CH_CALL = "phone_call";
    private static final int NOTE = 4501;
    /** صفحه تماس باز؛ روی نخ اصلی */
    static volatile Runnable screen;
    private PowerManager.WakeLock near;
    private String shown = "";

    /** دکمه رد/قطع اعلان */
    public static final class Action extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) { control(i.getAction()); }
    }

    static void refresh() { CallService s = self; if (s instanceof PhoneService) { ((PhoneService) s).shown = ""; ((PhoneService) s).update(); } }

    @Override
    public void onCreate() {
        super.onCreate();
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) near = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "nsms:phone-near");
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel r = new NotificationChannel(CH_RING, "زنگ تماس سیم‌کارت", NotificationManager.IMPORTANCE_HIGH);
            r.setSound(null, null);
            r.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm().createNotificationChannel(r);
            nm().createNotificationChannel(new NotificationChannel(CH_CALL, "تماس جاری سیم‌کارت", NotificationManager.IMPORTANCE_LOW));
        }
    }

    @Override
    public void onDestroy() {
        nm().cancel(NOTE);
        if (near != null && near.isHeld()) near.release();
        Runnable r = screen;
        super.onDestroy();
        if (r != null) r.run();
    }

    @Override
    public void onCallAdded(Call c) {
        super.onCallAdded(c);
        // تماسی که کاربر VoIP از راه این گوشی می‌گیرد صفحه را روشن نکند
        if (c.getState() != Call.STATE_RINGING && !SipService.bridging()) open();
        else if (c.getState() == Call.STATE_RINGING && !nm().areNotificationsEnabled()) open();
    }

    @Override
    void changed() {
        super.changed();
        update();
        Runnable r = screen;
        if (r != null) r.run();
    }

    private void open() {
        try { startActivity(new Intent(this, CallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
    }

    private void update() {
        Call ring = ringing(), c = ring != null ? ring : primary();
        CallAudioState as = getCallAudioState();
        boolean talk = c != null && ring == null && !SipService.bridging() && as != null && as.getRoute() == CallAudioState.ROUTE_EARPIECE;
        if (near != null && talk != near.isHeld()) { if (talk) near.acquire(); else near.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY); }
        if (c == null) { shown = ""; nm().cancel(NOTE); return; }
        String num = number(c), sig = (ring != null) + num + c.getState();
        if (sig.equals(shown)) return;
        shown = sig;
        String who = num.isEmpty() ? "شماره پنهان" : MainActivity.contactName(this, num);
        PendingIntent show = screenIntent(false);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, ring != null ? CH_RING : CH_CALL) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_notify).setContentTitle(who).setCategory(Notification.CATEGORY_CALL).setOngoing(true).setContentIntent(show).setVisibility(Notification.VISIBILITY_PUBLIC);
        if (ring != null) {
            b.setContentText("تماس ورودی").setFullScreenIntent(show, true);
            if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_MAX);
            if (Build.VERSION.SDK_INT >= 31) b.setStyle(Notification.CallStyle.forIncomingCall(new Person.Builder().setName(who).setImportant(true).build(), action("rejectRinging"), screenIntent(true)));
            else b.addAction(0, "رد", action("rejectRinging")).addAction(0, "پاسخ", screenIntent(true));
        } else {
            b.setContentText("تماس سیم‌کارت").addAction(0, "پایان تماس", action("hangup"));
            if (c.getState() == Call.STATE_ACTIVE) b.setUsesChronometer(true).setWhen(c.getDetails().getConnectTimeMillis());
        }
        try { nm().notify(NOTE, b.build()); } catch (Exception e) { if (ring != null) open(); }
    }

    private PendingIntent screenIntent(boolean answer) {
        return PendingIntent.getActivity(this, answer ? 2 : 1, new Intent(this, CallActivity.class).putExtra("answer", answer).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags());
    }

    private PendingIntent action(String a) { return PendingIntent.getBroadcast(this, 0, new Intent(this, Action.class).setAction(a), flags()); }

    private static int flags() { return PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0); }

    private NotificationManager nm() { return (NotificationManager) getSystemService(NOTIFICATION_SERVICE); }
}
