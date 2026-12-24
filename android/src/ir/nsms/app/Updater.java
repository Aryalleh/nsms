// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * به‌روزرسانی از سرور خود کاربر (server/publish-app.sh). با کمک‌برنامه adb بی‌صدا نصب می‌شود؛ بدون آن فقط خبر می‌دهد و اندروید می‌پرسد.
 * امضای برنامه را خود اندروید با نسخه نصب‌شده مقایسه می‌کند، پس فقط نسخه‌ای با همان کلید نصب می‌شود.
 */
public final class Updater extends JobService {
    private static final int JOB_ID = 4202, NOTE = 4502, MAX = 60_000_000;
    private static final Object ONE = new Object();

    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        for (JobInfo j : js.getAllPendingJobs()) if (j.getId() == JOB_ID) return;
        try {
            js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, Updater.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(6 * 3600 * 1000L).setPersisted(true).build());
        } catch (Exception ignored) { }
    }

    @Override
    public boolean onStartJob(final JobParameters p) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try { if (PhoneBook.prefs(Updater.this).getBoolean("autoUpdate", true)) check(Updater.this, true, false); } catch (Exception ignored) { }
                jobFinished(p, false);
            }
        }, "update").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) { return false; }

    private static HttpURLConnection open(Context c, String op) throws IOException {
        SharedPreferences p = c.getSharedPreferences(InboxJob.PREFS, MODE_PRIVATE);
        String url = p.getString("svcUrl", ""), key = p.getString("svcKey", "");
        if (!url.startsWith("https://") || key.isEmpty()) throw new IOException("no server");
        HttpURLConnection k = (HttpURLConnection) new URL(url.replaceAll("/+$", "") + "/app/" + op).openConnection();
        k.setRequestMethod("POST");
        k.setInstanceFollowRedirects(false);
        k.setConnectTimeout(15000);
        k.setReadTimeout(30000);
        k.setDoOutput(true);
        k.setRequestProperty("Authorization", "Bearer " + key);
        k.getOutputStream().close();
        return k;
    }

    private static boolean busy(Context c) { return Telephony.inCall() || !"idle".equals(Telephony.monState) || SipService.busy(); }

    /** خروجی: {name, newer, state: none|latest|available|busy|installing|asking|failed} */
    static JSONObject check(Context c, boolean install, boolean user) throws Exception {
        synchronized (ONE) {
            JSONObject o = new JSONObject(), v;
            HttpURLConnection k = null;
            try {
                k = open(c, "latest");
                if (k.getResponseCode() != 200) return o.put("state", "none");
                byte[] b = new byte[4096];
                int n = 0;
                InputStream in = k.getInputStream();
                for (int r; n < b.length && (r = in.read(b, n, b.length - n)) > 0; ) n += r;
                v = new JSONObject(new String(b, 0, n, "UTF-8"));
            } catch (Exception e) { return o.put("state", "none"); }
            finally { if (k != null) k.disconnect(); }
            o.put("name", v.optString("name"));
            if (v.optInt("code") <= c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode) return o.put("state", "latest");
            boolean helper = SimBridge.alive(c);
            if (!install || (!user && !helper)) { if (!user && !MainActivity.foreground) tell(c, v); return o.put("state", "available"); }
            if (busy(c) || (!user && MainActivity.foreground)) return o.put("state", "busy");
            File f = new File(c.getCacheDir(), "update.apk");
            try {
                download(c, f, v.optString("sha256"));
                PackageInfo pi = c.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
                if (pi == null || !c.getPackageName().equals(pi.packageName) || pi.versionCode != v.optInt("code")) throw new IOException("wrong apk");
                if (busy(c)) return o.put("state", "busy");
                if (helper) {
                    String r = SimBridge.install(c, f);      // اگر موفق شود همین‌جا برنامه بسته و دوباره باز می‌شود
                    return o.put("state", "ok".equals(r) ? "installing" : "failed").put("why", r);
                }
                ask(c, f);
                return o.put("state", "asking");
            } catch (Exception e) { return o.put("state", "failed").put("why", String.valueOf(e.getMessage())); }
            finally { f.delete(); }
        }
    }

    private static void download(Context c, File f, String sha) throws Exception {
        HttpURLConnection k = open(c, "apk");
        try {
            if (k.getResponseCode() != 200) throw new IOException("http " + k.getResponseCode());
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            InputStream in = k.getInputStream();
            OutputStream out = new FileOutputStream(f);
            try {
                byte[] b = new byte[65536];
                int all = 0;
                for (int n; (n = in.read(b)) > 0; ) { if ((all += n) > MAX) throw new IOException("too big"); d.update(b, 0, n); out.write(b, 0, n); }
            } finally { out.close(); }
            StringBuilder h = new StringBuilder();
            for (byte x : d.digest()) h.append(String.format("%02x", x & 0xFF));
            if (!h.toString().equalsIgnoreCase(sha)) throw new IOException("bad download");
        } finally { k.disconnect(); }
    }

    /** بدون کمک‌برنامه: پرسش خود اندروید */
    private static void ask(Context c, File f) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(c.getPackageName());
        PackageInstaller.Session s = pi.openSession(pi.createSession(sp));
        try {
            OutputStream out = s.openWrite("nsms", 0, f.length());
            FileInputStream in = new FileInputStream(f);
            try { byte[] b = new byte[65536]; for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n); s.fsync(out); } finally { in.close(); out.close(); }
            s.commit(PendingIntent.getBroadcast(c, 0, new Intent(c, Result.class), PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0)).getIntentSender());
        } finally { s.close(); }
    }

    public static final class Result extends BroadcastReceiver {
        @SuppressWarnings("deprecation")
        @Override
        public void onReceive(Context c, Intent i) {
            if (i.getIntExtra(PackageInstaller.EXTRA_STATUS, 0) != PackageInstaller.STATUS_PENDING_USER_ACTION) return;
            Intent q = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (q != null) try { c.startActivity(q.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
        }
    }

    private static void tell(Context c, JSONObject v) {
        if (PhoneBook.prefs(c).getInt("told", 0) >= v.optInt("code")) return;
        PhoneBook.prefs(c).edit().putInt("told", v.optInt("code")).apply();
        InboxJob.ensureChannel(c);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, InboxJob.CHANNEL) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_notify).setContentTitle("نسخه " + v.optString("name") + " آماده است").setContentText("برای نصب: تنظیمات، به‌روزرسانی").setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 5, new Intent(c, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0)));
        ((NotificationManager) c.getSystemService(NOTIFICATION_SERVICE)).notify(NOTE, b.build());
    }
}
