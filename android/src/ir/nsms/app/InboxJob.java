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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * دریافت پیامک‌های خط API در پس‌زمینه (هر ۱۵ دقیقه، کمترین فاصله مجاز اندروید) و نمایش اعلان.
 * تنظیمات را رابط کاربری با setInboxConfig می‌فرستد، چون این کار به localStorage وب‌ویو دسترسی ندارد.
 */
public class InboxJob extends JobService {

    static final int JOB_ID = 4201;
    static final String PREFS = "inbox";
    static final String CHANNEL = "api_inbox";
    static final long PERIOD_MS = 15 * 60 * 1000L;
    private static final int MAX_SEEN = 400;
    private static final int MAX_PAGES = 5;
    private static final Object LOCK = new Object();

    // ------------------------------------------------------------ JobService

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try { runOnce(InboxJob.this); } catch (Exception ignored) { }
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

    /** cfg: {enabled, mode: "service"|"token", svcUrl, svcKey, token, src} */
    static void configure(Context ctx, String json) {
        try {
            JSONObject c = new JSONObject(json);
            SharedPreferences p = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
            String oldSig = p.getString("mode", "") + "|" + p.getString("svcUrl", "") + "|" + p.getString("src", "");
            String mode = c.optString("mode", "");
            boolean enabled = c.optBoolean("enabled", false) && !mode.isEmpty();
            SharedPreferences.Editor e = p.edit()
                    .putBoolean("enabled", enabled)
                    .putString("mode", mode)
                    .putString("svcUrl", c.optString("svcUrl", ""))
                    .putString("svcKey", c.optString("svcKey", ""))
                    .putString("token", c.optString("token", ""))
                    .putString("src", c.optString("src", ""));
            String newSig = mode + "|" + c.optString("svcUrl", "") + "|" + c.optString("src", "");
            // شروع تازه: پیامک‌های قدیمی اعلان نشوند
            if (p.getLong("since", 0) == 0 || !newSig.equals(oldSig)) e.putLong("since", System.currentTimeMillis() / 1000);
            e.apply();
            reschedule(ctx);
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

    /** پیامک‌هایی که رابط کاربری خودش دیده، دوباره اعلان نشوند. */
    static void markSeen(Context ctx, String jsonArray) {
        try {
            JSONArray a = new JSONArray(jsonArray);
            synchronized (LOCK) {
                SharedPreferences p = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
                LinkedHashSet<String> seen = loadSeen(p);
                for (int i = 0; i < a.length(); i++) seen.add(a.getString(i));
                saveSeen(p.edit(), seen).apply();
            }
        } catch (Exception ignored) { }
    }

    private static LinkedHashSet<String> loadSeen(SharedPreferences p) {
        String s = p.getString("seen", "");
        return new LinkedHashSet<>(s.isEmpty() ? new ArrayList<String>() : Arrays.asList(s.split(",")));
    }

    private static SharedPreferences.Editor saveSeen(SharedPreferences.Editor e, LinkedHashSet<String> seen) {
        List<String> l = new ArrayList<>(seen);
        if (l.size() > MAX_SEEN) l = l.subList(l.size() - MAX_SEEN, l.size());
        StringBuilder sb = new StringBuilder();
        for (String u : l) { if (sb.length() > 0) sb.append(','); sb.append(u); }
        return e.putString("seen", sb.toString());
    }

    // ------------------------------------------------------------ fetch

    static String fetchPage(SharedPreferences p, String body) {
        if ("service".equals(p.getString("mode", ""))) {
            String url = p.getString("svcUrl", "").replaceAll("/+$", "") + "/inbox";
            return MainActivity.postJson(url, body, new String[][]{{"Authorization", "Bearer " + p.getString("svcKey", "")}});
        }
        return MainActivity.postJson(MainActivity.INBOX_URL, body, MainActivity.panelHeaders(p.getString("token", "")));
    }

    static void runOnce(Context ctx) throws Exception {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!p.getBoolean("enabled", false)) return;
        long now = System.currentTimeMillis() / 1000;
        long since = p.getLong("since", now);
        String src = p.getString("src", "");
        // key -> پیام‌های جدید آن شماره
        Map<String, List<String>> fresh = new LinkedHashMap<>();
        List<String> newIds = new ArrayList<>();
        LinkedHashSet<String> seen;
        synchronized (LOCK) { seen = loadSeen(p); }

        int offset = 0;
        for (int page = 0; page < MAX_PAGES; page++) {
            JSONObject body = new JSONObject().put("limit", 100).put("offset", offset)
                    .put("from_timestamp", since - 3600).put("to_timestamp", now);
            JSONObject r = new JSONObject(fetchPage(p, body.toString()));
            if (r.has("error") || r.optInt("http") != 200) return; // دفعه بعد
            JSONObject j = new JSONObject(r.optString("body", "{}"));
            if (j.has("status") && j.optInt("status") != 200) return;
            JSONObject data = j.optJSONObject("data");
            JSONArray msgs = data == null ? null : data.optJSONArray("messages");
            int n = msgs == null ? 0 : msgs.length();
            for (int i = 0; i < n; i++) {
                JSONObject m = msgs.getJSONObject(i);
                String ulid = m.optString("ulid", "");
                if (ulid.isEmpty() || seen.contains(ulid) || newIds.contains(ulid)) continue;
                if (!src.isEmpty() && !m.optString("phone", "").isEmpty() && !src.equals(m.optString("phone"))) continue;
                newIds.add(ulid);
                String key = MainActivity.threadKey(m.optString("src_phone", ""));
                List<String> l = fresh.get(key);
                if (l == null) { l = new ArrayList<>(); fresh.put(key, l); }
                l.add(m.optString("message", ""));
            }
            offset += n;
            if (n == 0 || data == null || offset >= data.optInt("all_count", 0)) break;
        }

        synchronized (LOCK) {
            LinkedHashSet<String> s = loadSeen(p);
            s.addAll(newIds);
            saveSeen(p.edit(), s).putLong("since", now).apply();
        }
        if (!MainActivity.foreground) {
            for (Map.Entry<String, List<String>> e : fresh.entrySet()) notify(ctx, e.getKey(), e.getValue(), "خط API");
        }
    }

    // ------------------------------------------------------------ notifications

    static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            Class<?> chC = Class.forName("android.app.NotificationChannel");
            Object ch = chC.getConstructor(String.class, CharSequence.class, int.class)
                    .newInstance(CHANNEL, "پیامک‌های خط API", 4 /* IMPORTANCE_HIGH */);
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
                .setContentTitle(MainActivity.prettyPhone(key))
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
