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
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * دریافت پیامک‌های خط API در پس‌زمینه و نمایش اعلان. دریافت فوری کار InboxPush است؛ این کار هر ۱۵ دقیقه پشتیبان آن است.
 * تنظیمات را رابط کاربری با setInboxConfig می‌فرستد، چون این کار به localStorage وب‌ویو دسترسی ندارد.
 */
public class InboxJob extends JobService {

    static final int JOB_ID = 4201;
    static final String PREFS = "inbox";
    static final String CHANNEL = "api_inbox";
    static final long PERIOD_MS = 15 * 60 * 1000L;
    private static final int MAX_PAGES = 5;
    private static final Object LOCK = new Object();
    /** رابط کاربری باز است و پیام تازه رسیده */
    static volatile Runnable onNew;

    static boolean enabled(Context c) { return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("enabled", false); }

    // ------------------------------------------------------------ JobService

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try { runOnce(InboxJob.this, 0); } catch (Exception ignored) { }
                try { Link.background(InboxJob.this); } catch (Exception ignored) { }
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true; // دفعه بعد دوباره امتحان شود
    }

    // ------------------------------------------------------------ config

    /** cfg: {enabled, svcUrl, svcKey, after}؛ after = آخرین تغییری که رابط کاربری از سرور خوانده */
    static void configure(Context ctx, String json) {
        try {
            JSONObject c = new JSONObject(json);
            String url = c.optString("svcUrl", ""), key = c.optString("svcKey", "");
            long after = c.optLong("after", 0);
            synchronized (LOCK) {
                SharedPreferences p = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
                boolean same = url.equals(p.getString("svcUrl", "")) && key.equals(p.getString("svcKey", ""));
                // وب‌ویو ممکن است پشت صفحه هم پیام بگیرد؛ آنچه کاربر ندیده نباید بی‌اعلان بماند
                long old = p.getLong("after", 0);
                if (same && old > 0) after = MainActivity.foreground ? Math.max(after, old) : old;
                p.edit().putBoolean("enabled", c.optBoolean("enabled", false)).putString("svcUrl", url).putString("svcKey", key)
                        .putLong("after", after)
                        .remove("mode").remove("token").remove("src").remove("since").remove("seen").apply();
            }
            reschedule(ctx);
            InboxPush.apply(ctx);
            InboxPush.poke();
        } catch (Exception ignored) { }
    }

    /** کار دوره‌ای برای خط API و/یا گوشی دیگر */
    static void reschedule(Context ctx) {
        schedule(ctx, ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("enabled", false) || Link.using(ctx));
    }

    static void schedule(Context ctx, boolean on) {
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        if (!on) { js.cancel(JOB_ID); return; }
        for (JobInfo j : js.getAllPendingJobs()) if (j.getId() == JOB_ID) return; // قبلاً زمان‌بندی شده
        JobInfo.Builder b = new JobInfo.Builder(JOB_ID, new ComponentName(ctx, InboxJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(PERIOD_MS)
                .setPersisted(true);
        try { js.schedule(b.build()); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------ fetch

    /** wait: سرور تا این چند ثانیه برای پیام تازه صبر کند. خروجی: کد HTTP، یا 0 اگر وصل نشد */
    static int runOnce(Context ctx, int wait) throws Exception {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!p.getBoolean("enabled", false)) return 0;
        String url = p.getString("svcUrl", ""), svcKey = p.getString("svcKey", "");
        long start = p.getLong("after", 0), after = start;
        // key -> پیام‌های جدید آن شماره
        Map<String, List<String>> fresh = new LinkedHashMap<>();
        for (int page = 0; page < MAX_PAGES; page++) {
            JSONObject r = new JSONObject(MainActivity.apiCall(url, svcKey, "messages", new JSONObject().put("after", after).put("limit", 200).put("wait", page == 0 ? wait : 0).toString()));
            if (r.optInt("http") != 200) return r.optInt("http"); // دفعه بعد
            JSONObject j = new JSONObject(r.optString("body", "{}"));
            JSONArray msgs = j.getJSONArray("messages");
            for (int i = 0; i < msgs.length(); i++) {
                JSONObject m = msgs.getJSONObject(i);
                if (!"in".equals(m.optString("dir"))) continue;
                String key = MainActivity.threadKey(m.optString("addr", ""));
                List<String> l = fresh.get(key);
                if (l == null) { l = new ArrayList<>(); fresh.put(key, l); }
                l.add(m.optString("text", ""));
            }
            after = j.getLong("last");
            if (!j.optBoolean("more")) break;
        }
        synchronized (LOCK) {
            // رابط کاربری هم‌زمان خوانده یا سرور عوض شده: چیزی برای اعلان نمانده
            if (p.getLong("after", 0) != start || !svcKey.equals(p.getString("svcKey", "")) || !url.equals(p.getString("svcUrl", ""))) return 200;
            if (after != start) p.edit().putLong("after", after).apply();
        }
        // بار اول (یا سرور از نو راه افتاده) پیامک‌های قدیمی اعلان نشوند
        if (MainActivity.foreground) {
            Runnable r = onNew;
            if (after != start && r != null) r.run();
            return 200;
        }
        if (start == 0 || after < start) return 200;
        for (Map.Entry<String, List<String>> e : fresh.entrySet()) notify(ctx, e.getKey(), e.getValue(), "خط API");
        return 200;
    }

    // ------------------------------------------------------------ notifications

    static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            Class<?> chC = Class.forName("android.app.NotificationChannel");
            Object ch = chC.getConstructor(String.class, CharSequence.class, int.class)
                    .newInstance(CHANNEL, "پیامک‌ها", 4 /* IMPORTANCE_HIGH */);
            NotificationManager.class.getMethod("createNotificationChannel", chC).invoke(nm, ch);
        } catch (Exception ignored) { }
    }

    @SuppressWarnings("deprecation")
    static void notify(Context ctx, String key, List<String> texts, String line) {
        if (Build.VERSION.SDK_INT >= 33
                && ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        ensureChannel(ctx);
        Notification.Builder b;
        try {
            b = Build.VERSION.SDK_INT >= 26
                    ? Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(ctx, CHANNEL)
                    : new Notification.Builder(ctx);
        } catch (Exception e) {
            b = new Notification.Builder(ctx);
        }
        String last = texts.get(texts.size() - 1);
        StringBuilder all = new StringBuilder();
        for (String t : texts) { if (all.length() > 0) all.append('\n'); all.append(t); }
        Intent open = new Intent(ctx, MainActivity.class).putExtra("open", key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int id = key.hashCode();
        PendingIntent pi = PendingIntent.getActivity(ctx, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        b.setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(MainActivity.contactName(ctx, key))
                .setContentText(last)
                .setStyle(new Notification.BigTextStyle().bigText(all.toString()))
                .setSubText(line)
                .setNumber(texts.size())
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_ALL);
        try { nm.notify(id, b.build()); } catch (Exception ignored) { }
    }
}
