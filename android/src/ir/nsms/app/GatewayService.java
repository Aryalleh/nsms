// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * سمت میزبان: سیم‌کارت‌های این گوشی را در اختیار گوشی دیگر می‌گذارد.
 * سرویس پیش‌زمینه با اعلان ثابت؛ از راه سرور (نظرسنجی طولانی) و/یا مستقیم روی شبکه محلی.
 */
public class GatewayService extends Service {

    static final String CHANNEL = "sim_share";
    private static final int NOTE_ID = 4301;
    private static final Uri SMS_URI = Uri.parse("content://sms");
    static volatile String status = "";

    private volatile Run run;                  // اجرای فعلی؛ با هر تغییر تنظیمات عوض می‌شود
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private WifiManager.MulticastLock multicast;
    private ContentObserver observer;
    private android.telephony.PhoneStateListener psl;

    /** شروع یا توقف بر اساس تنظیمات */
    static void apply(Context ctx) {
        Intent i = new Intent(ctx, GatewayService.class);
        if (!Link.prefs(ctx).getBoolean("share", false)) { ctx.stopService(i); return; }
        try {
            if (Build.VERSION.SDK_INT >= 26) Context.class.getMethod("startForegroundService", Intent.class).invoke(ctx, i);
            else ctx.startService(i);
        } catch (Exception e) { status = "error"; }
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(NOTE_ID, note());
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nsms:gateway");
        wake.acquire();
        InboxPush.hold(this);
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "nsms:gateway");
            wifi.acquire();
            multicast = wm.createMulticastLock("nsms:gateway");
            multicast.acquire();
        } catch (Exception ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTE_ID, note());
        if (!Link.prefs(this).getBoolean("share", false)) { stopSelf(); return START_NOT_STICKY; }
        String sig = signature();
        if (run == null || !run.sig.equals(sig)) {
            if (run != null) run.stop();
            run = new Run(sig);
            run.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        InboxPush.release();
        if (run != null) run.stop();
        run = null;
        status = "";
        if (observer != null) getContentResolver().unregisterContentObserver(observer);
        try { if (psl != null) ((android.telephony.TelephonyManager) getSystemService(TELEPHONY_SERVICE)).listen(psl, android.telephony.PhoneStateListener.LISTEN_NONE); } catch (Exception ignored) { }
        CallService.onChange = null;
        try { if (multicast != null) multicast.release(); } catch (Exception ignored) { }
        try { if (wifi != null) wifi.release(); } catch (Exception ignored) { }
        if (wake != null && wake.isHeld()) wake.release();
        super.onDestroy();
    }

    private String signature() {
        SharedPreferences p = Link.prefs(this);
        return p.getString("mode", "") + "|" + p.getString("name", "") + "|" + p.getString("svcUrl", "") + "|"
                + p.getString("svcKey", "") + "|" + Link.ownCode(this, false);
    }

    /** وضعیت تماس گوشی را دنبال می‌کند تا حتی بدون برنامه تلفن پیش‌فرض بشود «در حال تماس/زنگ/آزاد» را گزارش داد */
    private void monitor() {
        if (psl != null || Build.VERSION.SDK_INT < 23) return;
        try {
            final android.telephony.TelephonyManager tm = (android.telephony.TelephonyManager) getSystemService(TELEPHONY_SERVICE);
            psl = new android.telephony.PhoneStateListener() {
                @Override
                public void onCallStateChanged(int state, String number) {
                    Telephony.monState = state == android.telephony.TelephonyManager.CALL_STATE_RINGING ? "ringing"
                            : state == android.telephony.TelephonyManager.CALL_STATE_OFFHOOK ? "active" : "idle";
                    if (state == android.telephony.TelephonyManager.CALL_STATE_IDLE) Telephony.dialed = "";
                    Telephony.REV.incrementAndGet();
                    Run r = run;
                    if (r != null) r.callPush.release();
                }
            };
            tm.listen(psl, android.telephony.PhoneStateListener.LISTEN_CALL_STATE);
        } catch (Exception e) { psl = null; }
    }

    private boolean granted(String p) {
        return Build.VERSION.SDK_INT < 23 || checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressWarnings("deprecation")
    private Notification note() {
        Notification.Builder b = null;
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                try { NotificationManager.class.getMethod("deleteNotificationChannel", String.class).invoke(nm, "gateway"); } catch (Exception ig2) { }
                Class<?> chC = Class.forName("android.app.NotificationChannel");
                Object ch = chC.getConstructor(String.class, CharSequence.class, int.class)
                        .newInstance(CHANNEL, "اشتراک سیم‌کارت (وضعیت سرویس)", 1 /* IMPORTANCE_MIN */);
                try { chC.getMethod("setDescription", String.class)
                        .invoke(ch, "اعلان همیشگی که نشان می‌دهد سرویس اشتراک روشن است؛ می‌توانید همین دسته را خاموش کنید."); } catch (Exception ig3) { }
                NotificationManager.class.getMethod("createNotificationChannel", chC).invoke(nm, ch);
                b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(this, CHANNEL);
            } catch (Exception ignored) { }
        }
        if (b == null) b = new Notification.Builder(this);
        return b.setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("سیم‌کارت‌های این گوشی به اشتراک گذاشته شده")
                .setContentText("گوشی متصل می‌تواند با این گوشی پیامک بفرستد و بخواند")
                .setOngoing(true)
                .setPriority(Notification.PRIORITY_MIN)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .build();
    }

    // ------------------------------------------------------------ sending, هر شناسه فقط یک بار

    private static final Map<String, CountDownLatch> ACTIVE = new HashMap<>();

    /** ارسال می‌کند و تا نتیجه صبر می‌کند. شناسه قبل از ارسال ثبت می‌شود تا هیچ پیامکی دو بار نرود. */
    private int sendOnce(final String id, int sub, String dest, String text) throws Exception {
        if (id.isEmpty() || !dest.matches("\\+?[0-9]{3,15}") || text.isEmpty() || text.length() > 2000) return SmsSender.EXCEPTION;
        CountDownLatch latch;
        boolean mine = false;
        synchronized (ACTIVE) {
            latch = ACTIVE.get(id);
            if (latch == null) {
                JSONObject done = doneJobs();
                if (done.has(id)) return done.getInt(id);
                if (!granted(Manifest.permission.SEND_SMS)) return SmsSender.NO_PERMISSION;
                record(done, id, Link.UNKNOWN_RESULT);
                latch = new CountDownLatch(1);
                ACTIVE.put(id, latch);
                mine = true;
            }
        }
        if (mine) {
            final CountDownLatch l = latch;
            SmsSender.send(this, sub, dest, text, new SmsSender.Callback() {
                @Override
                public void done(int code, String error) {
                    synchronized (ACTIVE) {
                        try { record(doneJobs(), id, code); } catch (Exception ignored) { }
                        ACTIVE.remove(id);
                    }
                    l.countDown();
                }
            });
        }
        latch.await(100, TimeUnit.SECONDS);
        synchronized (ACTIVE) { return doneJobs().optInt(id, Link.UNKNOWN_RESULT); }
    }

    private JSONObject doneJobs() {
        try { return new JSONObject(Link.prefs(this).getString("done", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    private void record(JSONObject done, String id, int code) throws Exception {
        done.put(id, code);
        Iterator<String> it = done.keys();
        while (done.length() > 300 && it.hasNext()) { if (!it.next().equals(id)) it.remove(); }
        Link.prefs(this).edit().putString("done", done.toString()).commit();
    }

    // ------------------------------------------------------------ reading

    /** اولین بار: فقط پیامک‌های از این به بعد به اشتراک گذاشته می‌شوند */
    private synchronized long startId() {
        SharedPreferences p = Link.prefs(this);
        long s = p.getLong("startId", -1);
        if (s >= 0 || !granted(Manifest.permission.READ_SMS)) return s;
        Cursor c = null;
        try {
            c = getContentResolver().query(SMS_URI, new String[]{"_id"}, null, null, "_id DESC");
            s = c != null && c.moveToFirst() ? c.getLong(0) : 0;
            p.edit().putLong("startId", s).commit();
        } catch (Exception ignored) {
        } finally { if (c != null) c.close(); }
        return s;
    }

    private JSONObject messagesAfter(long after, int limit) throws Exception {
        long start = startId();
        JSONArray list = new JSONArray();
        if (start < 0) return new JSONObject().put("messages", list).put("last", after);
        long last = Math.max(after, start);
        Cursor c = getContentResolver().query(SMS_URI, null, "_id > ?", new String[]{String.valueOf(last)}, "_id ASC");
        if (c != null) {
            try {
                int iId = c.getColumnIndex("_id"), iAddr = c.getColumnIndex("address"), iBody = c.getColumnIndex("body"),
                        iDate = c.getColumnIndex("date"), iType = c.getColumnIndex("type"), iSub = c.getColumnIndex("sub_id");
                if (iSub < 0) iSub = c.getColumnIndex("subscription_id");
                if (iSub < 0) iSub = c.getColumnIndex("sim_id");
                while (list.length() < limit && c.moveToNext()) {
                    int type = c.getInt(iType);
                    // هنوز در حال ارسال: صبر کن تا نتیجه مشخص شود
                    if ((type == 4 || type == 6) && System.currentTimeMillis() - c.getLong(iDate) < 120000) break;
                    last = c.getLong(iId);
                    String addr = c.getString(iAddr);
                    if (addr == null || addr.isEmpty() || (type != 1 && type != 2 && type != 5)) continue;
                    String body = c.getString(iBody);
                    list.put(new JSONObject().put("mid", last).put("addr", addr).put("body", body == null ? "" : body)
                            .put("ts", c.getLong(iDate)).put("type", type).put("sub", iSub >= 0 ? c.getInt(iSub) : -1));
                }
            } finally { c.close(); }
        }
        return new JSONObject().put("messages", list).put("last", last);
    }

    private JSONObject hello() throws Exception {
        return new JSONObject().put("id", Link.deviceId(this)).put("name", Link.prefs(this).getString("name", Build.MODEL))
                .put("sims", new JSONObject(MainActivity.simInfoJson(this)).optJSONArray("sims")).put("caps", Telephony.caps(this));
    }

    // ------------------------------------------------------------ run

    private class Run {
        final String sig;
        final byte[] key;
        final String id = Link.deviceId(GatewayService.this);
        volatile boolean alive = true;
        volatile ServerSocket tcp;
        volatile DatagramSocket udp;
        volatile String server = "", direct = "";
        final Semaphore slots = new Semaphore(8), pushNow = new Semaphore(1), callPush = new Semaphore(0);

        Run(String sig) {
            this.sig = sig;
            byte[] k = null;
            try { k = Direct.key(Link.ownCode(GatewayService.this, false)); } catch (Exception ignored) { }
            key = k;
        }

        void show() { if (alive) status = "server=" + server + ";direct=" + direct; }

        void thread(Runnable r) { new Thread(r, "nsms-gw").start(); }

        void start() {
            startId();
            monitor();
            CallService.onChange = new Runnable() { @Override public void run() { Run r = run; if (r != null) r.callPush.release(); } };
            SharedPreferences p = Link.prefs(GatewayService.this);
            if (Link.serverOn(p)) {
                thread(new Runnable() { @Override public void run() { pollLoop(); } });
                thread(new Runnable() { @Override public void run() { pushLoop(); } });
                thread(new Runnable() { @Override public void run() { callLoop(); } });
                thread(new Runnable() { @Override public void run() { callStateLoop(); } });
            }
            if (Link.directOn(p) && key != null) {
                thread(new Runnable() { @Override public void run() { tcpLoop(); } });
                thread(new Runnable() { @Override public void run() { udpLoop(); } });
            }
            if (observer == null && granted(Manifest.permission.READ_SMS)) {
                observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                    @Override
                    public void onChange(boolean self) { Run r = run; if (r != null) r.pushNow.release(); }
                };
                try { getContentResolver().registerContentObserver(SMS_URI, true, observer); } catch (Exception e) { observer = null; }
            }
        }

        void stop() {
            alive = false;
            pushNow.release();
            callPush.release();
            try { if (tcp != null) tcp.close(); } catch (Exception ignored) { }
            if (udp != null) udp.close();
        }

        void pause(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }

        // ---- server

        void pollLoop() {
            long wait = 2000;
            while (alive) {
                try {
                    JSONObject r = Link.server(Link.prefs(GatewayService.this), "poll", hello().put("device", id).put("wait", 20));
                    server = "ok"; show();
                    wait = 2000;
                    JSONArray jobs = r.optJSONArray("jobs");
                    for (int i = 0; jobs != null && i < jobs.length(); i++) {
                        final JSONObject j = jobs.getJSONObject(i);
                        thread(new Runnable() { @Override public void run() { serverJob(j); } });
                    }
                } catch (Exception e) {
                    server = String.valueOf(e.getMessage()); show();
                    pause(wait);
                    wait = Math.min(wait * 2, 60000);
                }
            }
        }

        void serverJob(JSONObject j) {
            int code;
            try { code = sendOnce(j.optString("id"), j.optInt("sub", -1), j.optString("dest"), j.optString("text")); }
            catch (Exception e) { code = SmsSender.EXCEPTION; }
            for (int i = 0; i < 5; i++) {
                try {
                    Link.server(Link.prefs(GatewayService.this), "result",
                            new JSONObject().put("device", id).put("id", j.optString("id")).put("code", code));
                    return;
                } catch (Exception e) { pause(3000L * (i + 1)); }
            }
        }

        void pushLoop() {
            while (alive) {
                try {
                    pushNow.tryAcquire(30, TimeUnit.SECONDS);
                    pause(700); // چند تغییر پشت سر هم
                    pushNow.drainPermits();
                    while (alive) {
                        SharedPreferences p = Link.prefs(GatewayService.this);
                        long from = p.getLong("pushed", 0);
                        JSONObject m = messagesAfter(from, 100);
                        if (m.getJSONArray("messages").length() > 0) Link.server(p, "push", m.put("device", id));
                        else if (m.getLong("last") == from) break;
                        p.edit().putLong("pushed", m.getLong("last")).commit();
                    }
                } catch (Exception e) { pause(5000); }
            }
        }

        // ---- calls (server mode): take dial/control requests, publish call state

        void callLoop() {
            long wait = 2000;
            while (alive) {
                try {
                    JSONObject r = Link.server(Link.prefs(GatewayService.this), "call_poll",
                            new JSONObject().put("device", id).put("wait", 20));
                    wait = 2000;
                    JSONObject req = r.optJSONObject("req");
                    if (req != null) Telephony.placeCall(GatewayService.this, req.optInt("sub", -1), req.optString("dest"));
                    JSONArray ctl = r.optJSONArray("ctl");
                    for (int i = 0; ctl != null && i < ctl.length(); i++) {
                        final String a = ctl.getString(i);
                        if (a.startsWith("vm:")) thread(new Runnable() { @Override public void run() { mailbox(a); } });
                        else Telephony.control(GatewayService.this, a);
                    }
                } catch (Exception e) {
                    pause(wait);
                    wait = Math.min(wait * 2, 60000);
                }
            }
        }

        /** سرور پیام صوتی این گوشی را خواسته است؛ همان لحظه فرستاده می‌شود */
        void mailbox(String action) {
            try { Link.server(Link.prefs(GatewayService.this), "vm_put", new JSONObject().put("device", id).put("req", action).put("data", VoiceMail.remote(GatewayService.this, action))); }
            catch (Exception ignored) { }
        }

        void callStateLoop() {
            String last = "";
            while (alive) {
                try {
                    callPush.tryAcquire(5, TimeUnit.SECONDS);
                    String st = Telephony.state(GatewayService.this).toString();
                    if (!st.equals(last)) {
                        Link.server(Link.prefs(GatewayService.this), "call_set", new JSONObject().put("device", id).put("state", new JSONObject(st)));
                        last = st;
                    }
                } catch (Exception e) { pause(4000); }
            }
        }

        // ---- direct

        void tcpLoop() {
            while (alive) {
                try {
                    ServerSocket s = new ServerSocket();
                    s.setReuseAddress(true);
                    s.bind(new InetSocketAddress(Direct.PORT));
                    tcp = s;
                    direct = "ok"; show();
                    while (alive) {
                        final Socket c = s.accept();
                        if (!slots.tryAcquire()) { c.close(); continue; }
                        thread(new Runnable() {
                            @Override
                            public void run() {
                                try { Direct.serve(c, key, handler); } finally { slots.release(); }
                            }
                        });
                    }
                } catch (Exception e) {
                    if (!alive) break;
                    direct = String.valueOf(e.getMessage()); show();
                    pause(5000);
                }
                try { if (tcp != null) tcp.close(); } catch (Exception ignored) { }
            }
            try { if (tcp != null) tcp.close(); } catch (Exception ignored) { }
        }

        void udpLoop() {
            while (alive) {
                DatagramSocket s = null;
                try {
                    s = new DatagramSocket(null);
                    s.setReuseAddress(true);
                    s.bind(new InetSocketAddress(Direct.PORT));
                    udp = s;
                    byte[] buf = new byte[64];
                    while (alive) {
                        DatagramPacket q = new DatagramPacket(buf, buf.length);
                        s.receive(q);
                        byte[] r = Direct.discoveryReply(key, buf, q.getLength());
                        if (r != null) s.send(new DatagramPacket(r, r.length, q.getSocketAddress()));
                    }
                } catch (Exception e) {
                    if (alive) pause(3000);
                } finally { if (s != null) s.close(); }
            }
        }

        final Direct.Handler handler = new Direct.Handler() {
            @Override
            public String handle(String request) throws Exception {
                JSONObject q = new JSONObject(request);
                String op = q.optString("op");
                if ("hello".equals(op)) return hello().toString();
                if (!id.equals(q.optString("device"))) return "{\"error\":\"other device\"}";
                if ("messages".equals(op))
                    return messagesAfter(q.optLong("after"), Math.max(1, Math.min(q.optInt("limit", 200), 200))).toString();
                if ("send".equals(op))
                    return new JSONObject().put("code",
                            sendOnce(q.optString("id"), q.optInt("sub", -1), q.optString("dest"), q.optString("text"))).toString();
                if ("call".equals(op))
                    return new JSONObject().put("code", Telephony.placeCall(GatewayService.this, q.optInt("sub", -1), q.optString("dest"))).toString();
                if ("call_ctl".equals(op))
                    return new JSONObject().put("ok", Telephony.control(GatewayService.this, q.optString("action"))).toString();
                if ("call_state".equals(op))
                    return new JSONObject().put("state", Telephony.state(GatewayService.this)).put("rev", Telephony.REV.get()).toString();
                return "{\"error\":\"unknown op\"}";
            }
        };
    }
}
