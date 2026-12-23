// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.ssl.SSLSockets;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLSocket;

import ir.nsms.app.bridge.AdbClient;

/**
 * راه‌اندازی ShellBridge بدون رایانه: اپ به «اشکال‌زدایی بی‌سیم» همین گوشی وصل می‌شود. یک بار با کد جفت می‌شود (کد در
 * اعلان وارد می‌شود، چون با ترک صفحه تنظیمات کد باطل می‌شود) و بعد از هر روشن شدن گوشی خودش دوباره وصل می‌شود.
 */
@TargetApi(31)
public class SelfAdb extends BroadcastReceiver {
    /** "", work, code, badcode, nodialog, nowifi, unpaired, error, ok */
    static volatile String status = "";
    private static final String CH = "adb-setup", LOCAL = "127.0.0.1", SECURE = "android.permission.WRITE_SECURE_SETTINGS";
    private static final int NOTE = 47;
    private static final Object LOCK = new Object();
    private static volatile boolean running;

    static boolean supported() { return Build.VERSION.SDK_INT >= 31; }
    static boolean paired(Context c) { return SipService.prefs(c).getBoolean("adbPaired", false); }

    private static void set(String s) { status = s; SipService.notifyUi(); }

    private static AdbClient client(Context c) throws Exception {
        SharedPreferences p = SipService.prefs(c);
        String k = p.getString("adbKey", "");
        if (k.isEmpty()) {
            k = Base64.encodeToString(AdbClient.newKey(), Base64.NO_WRAP);
            p.edit().putString("adbKey", k).apply();
        }
        return new AdbClient(Base64.decode(k, Base64.NO_WRAP));
    }

    // ---------------------------------------------------------------- pairing

    /** اعلان ورود کد را نشان می‌دهد و صفحه تنظیمات را باز می‌کند */
    static void setup(Context c) {
        if (!supported()) return;
        note(c, "کد جفت‌سازی را این‌جا وارد کنید", "در «اشکال‌زدایی بی‌سیم» گزینه «جفت کردن با کد» را بزنید و کد ۶ رقمی را همین‌جا بنویسید.", true);
        set("code");
        Bundle b = new Bundle();
        b.putString(":settings:fragment_args_key", "toggle_adb_wireless");
        Intent i = new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(":settings:fragment_args_key", "toggle_adb_wireless").putExtra(":settings:show_fragment_args", b);
        try { c.startActivity(i); } catch (Exception e) { try { c.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { } }
    }

    private static void note(Context c, String title, String text, boolean input) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CH, "راه‌اندازی پل سیم‌کارت", NotificationManager.IMPORTANCE_HIGH));
        Notification.Builder b = new Notification.Builder(c, CH).setSmallIcon(R.drawable.ic_notify).setContentTitle(title)
                .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setOnlyAlertOnce(!input);
        if (input) {
            PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(c, SelfAdb.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            b.addAction(new Notification.Action.Builder(null, "وارد کردن کد", pi)
                    .addRemoteInput(new RemoteInput.Builder("code").setLabel("کد ۶ رقمی").build()).build());
        }
        nm.notify(NOTE, b.build());
    }

    @Override
    public void onReceive(Context ctx, Intent i) {
        Bundle r = RemoteInput.getResultsFromIntent(i);
        CharSequence t = r == null ? null : r.getCharSequence("code");
        if (t == null) return;
        StringBuilder d = new StringBuilder();
        for (int k = 0; k < t.length(); k++) { int v = Character.digit(t.charAt(k), 10); if (v >= 0) d.append(v); }     // ارقام فارسی هم
        final String code = d.toString();
        final Context c = ctx.getApplicationContext();
        final PendingResult done = goAsync();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try { pair(c, code); } finally { done.finish(); }
                if (paired(c)) launch(c, true);
            }
        }, "adb-pair").start();
    }

    private static void pair(Context c, String code) {
        if (code.length() != 6) { note(c, "کد باید ۶ رقم باشد", "دوباره وارد کنید.", true); set("badcode"); return; }
        note(c, "در حال جفت شدن…", "صفحه کد را نبندید.", false);
        set("work");
        try {
            int port = find(c, "_adb-tls-pairing._tcp", 6);
            if (port == 0) { note(c, "صفحه کد پیدا نشد", "صفحه «جفت کردن با کد» باید باز بماند و وای‌فای وصل باشد. دوباره کد را وارد کنید.", true); set("nodialog"); return; }
            client(c).pair(LOCAL, port, code, new AdbClient.Exporter() {
                @Override
                public byte[] export(SSLSocket s, String label, int len) throws Exception { return SSLSockets.exportKeyingMaterial(s, label, null, len); }
            });
            SipService.prefs(c).edit().putBoolean("adbPaired", true).apply();
        } catch (SecurityException e) { note(c, "کد درست نبود", "کد تازه را از صفحه تنظیمات بگیرید و وارد کنید.", true); set("badcode");
        } catch (Exception e) { android.util.Log.w("nsms-adb", "pair", e); note(c, "جفت شدن انجام نشد", "دوباره کد تازه بگیرید و وارد کنید.", true); set("error"); }
    }

    // ---------------------------------------------------------------- start

    /** اگر پل روشن و کمک‌کننده خاموش (یا از نسخه قبلی) است، چند بار تلاش می‌کند آن را راه بیندازد */
    static void ensure(final Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (!supported() || running || !paired(c) || !SipService.prefs(c).getBoolean("gateway", false)) return;
        running = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // بعد از روشن شدن گوشی، وای‌فای کمی دیرتر وصل می‌شود
                    for (int wait : new int[]{0, 15, 30, 60, 120, 300}) {
                        Thread.sleep(wait * 1000L);
                        if (!SipService.prefs(c).getBoolean("gateway", false) || launch(c, false) || "unpaired".equals(status)) return;
                    }
                } catch (InterruptedException ignored) {
                } finally { running = false; }
            }
        }, "adb-start").start();
    }

    private static boolean fresh(Context c) { return SipService.prefs(c).getInt("bridgeVer", 0) == version(c) && SimBridge.alive(c); }

    static int version(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    private static boolean launch(Context c, boolean tell) {
        synchronized (LOCK) {
            if (fresh(c)) { if (tell) note(c, "پل سیم‌کارت آماده است", "از این پس بدون رایانه روشن می‌شود.", false); set("ok"); return true; }
            if (SipService.bridging()) return false;
            set("work");
            try {
                if (c.checkSelfPermission(SECURE) == PackageManager.PERMISSION_GRANTED && Settings.Global.getInt(c.getContentResolver(), "adb_wifi_enabled", 0) != 1) {
                    Settings.Global.putInt(c.getContentResolver(), "adb_wifi_enabled", 1);
                    Thread.sleep(1500);
                }
                int port = find(c, "_adb-tls-connect._tcp", 8);
                if (port == 0) { if (tell) note(c, "اشکال‌زدایی بی‌سیم پیدا نشد", "روشن بودن آن و وای‌فای را ببینید.", false); set("nowifi"); return false; }
                String apk = c.getApplicationInfo().sourceDir, pkg = c.getPackageName();
                // مجوز SECURE فقط برای روشن کردن دوباره اشکال‌زدایی بی‌سیم بعد از ری‌استارت است
                String out = client(c).shell(LOCAL, port, "pm grant " + pkg + " " + SECURE + "; P=$(pidof nsms_bridge) && kill $P; CLASSPATH='" + apk
                        + "' setsid app_process /system/bin --nice-name=nsms_bridge ir.nsms.app.bridge.ShellBridge </dev/null >/data/local/tmp/nsms-bridge.log 2>&1 & sleep 1");
                if (!out.trim().isEmpty()) android.util.Log.i("nsms-adb", out.trim());
                for (int i = 0; i < 16; i++) {
                    Thread.sleep(500);
                    if (fresh(c)) { SimBridge.check(c); if (tell) note(c, "پل سیم‌کارت آماده است", "از این پس بدون رایانه روشن می‌شود.", false); set("ok"); return true; }
                }
                throw new IOException("helper did not start");
            } catch (SecurityException e) {
                SipService.prefs(c).edit().putBoolean("adbPaired", false).apply();
                set("unpaired");
            } catch (Exception e) { android.util.Log.w("nsms-adb", "start", e); set("error"); }
            if (tell) note(c, "پل روشن نشد", "اپ را باز کنید و دوباره راه‌اندازی کنید.", false);
            return false;
        }
    }

    // ---------------------------------------------------------------- mDNS

    /** پورت سرویس adb همین گوشی (نه گوشی‌های دیگر شبکه)؛ 0 یعنی پیدا نشد */
    private static int find(Context c, String type, int seconds) throws InterruptedException {
        final NsdManager nsd = (NsdManager) c.getSystemService(Context.NSD_SERVICE);
        final LinkedBlockingQueue<NsdServiceInfo> found = new LinkedBlockingQueue<>();
        NsdManager.DiscoveryListener dl = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String t) { }
            @Override public void onDiscoveryStopped(String t) { }
            @Override public void onServiceLost(NsdServiceInfo s) { }
            @Override public void onServiceFound(NsdServiceInfo s) { found.add(s); }
            @Override public void onStartDiscoveryFailed(String t, int e) { }
            @Override public void onStopDiscoveryFailed(String t, int e) { }
        };
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, dl);
        try {
            long end = System.currentTimeMillis() + seconds * 1000L;
            for (long left; (left = end - System.currentTimeMillis()) > 0; ) {
                NsdServiceInfo s = found.poll(left, TimeUnit.MILLISECONDS);
                if (s == null) break;
                final NsdServiceInfo[] r = new NsdServiceInfo[1];
                final CountDownLatch l = new CountDownLatch(1);
                nsd.resolveService(s, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo i, int e) { l.countDown(); }
                    @Override public void onServiceResolved(NsdServiceInfo i) { r[0] = i; l.countDown(); }
                });
                l.await(3, TimeUnit.SECONDS);
                if (r[0] == null) continue;
                InetAddress h = r[0].getHost();
                try { if (h != null && NetworkInterface.getByInetAddress(h) != null) return r[0].getPort(); } catch (IOException ignored) { }
            }
        } finally { try { nsd.stopServiceDiscovery(dl); } catch (Exception ignored) { } }
        return 0;
    }
}
