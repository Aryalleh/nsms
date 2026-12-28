// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import ir.nsms.app.sip.AudioIo;
import ir.nsms.app.sip.DeviceAudio;
import ir.nsms.app.sip.SipClient;

/** خط SIP: ثبت‌نام روی سرور را در پس‌زمینه زنده نگه می‌دارد و تماس‌ها را با میکروفون/بلندگوی گوشی برقرار می‌کند. */
public class SipService extends Service {
    private static final String PREFS = "sip", CH_STATUS = "sip_status", CH_RING = "sip_ring", CH_VM = "sip_voicemail";
    private static final int NOTE_ID = 4401, RING_ID = 4402, VM_ID = 4403;
    private static final String ANSWER = "ir.nsms.app.sip.ANSWER", HANGUP = "ir.nsms.app.sip.HANGUP";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile SipService self;
    /** رابط کاربری؛ روی نخ اصلی صدا زده می‌شود */
    static volatile Runnable onChange;

    // فقط روی نخ اصلی نوشته می‌شوند
    private static volatile String reg = "off", regInfo = "";
    private static volatile String callState = "", callNumber = "", callEnd = "";
    private static volatile boolean callIncoming, callMuted;
    private static volatile int endSeq;
    /** نتیجه انتقال همین تماس SIP: «transfer:» یعنی در راه، با کد یعنی رد شد */
    private static volatile String xfer = "";
    /** تماس SIP جاری به اتاق گروهی سرور برده شده است */
    private static volatile boolean room;

    private SipClient client;
    private String sig = "";
    private SimBridge bridge;
    private PowerManager.WakeLock wake, proximity;

    // ---------------------------------------------------------------- settings

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, MODE_PRIVATE); }

    static boolean ready(SharedPreferences p) {
        return p.getBoolean("enabled", false) && !p.getString("host", "").isEmpty()
                && !p.getString("user", "").isEmpty() && !p.getString("pass", "").isEmpty();
    }

    /** {enabled, host, port, user, pass}؛ رمز خالی یعنی رمز قبلی بماند */
    static void configure(Context c, String json) {
        try {
            JSONObject o = new JSONObject(json);
            SharedPreferences.Editor e = prefs(c).edit().putBoolean("enabled", o.optBoolean("enabled"))
                    .putString("host", o.optString("host").trim()).putInt("port", o.optInt("port", 5060)).putBoolean("tls", o.optBoolean("tls"))
                    .putString("user", o.optString("user").trim());
            if (o.has("gateway")) e.putBoolean("gateway", o.optBoolean("gateway"));
            if (o.has("gwIn")) e.putBoolean("gwIn", o.optBoolean("gwIn"));
            if (o.has("gwSub")) e.putInt("gwSub", o.optInt("gwSub", -1));
            if (!o.optString("pass").isEmpty()) e.putString("pass", o.optString("pass"));
            e.apply();
        } catch (JSONException ignored) { return; }
        apply(c);
        InboxPush.apply(c);
        SelfAdb.ensure(c);
    }

    static boolean bridging() { SipService s = self; return s != null && s.bridge != null; }

    /** شروع یا توقف بر اساس تنظیمات */
    static void apply(Context c) {
        Intent i = new Intent(c, SipService.class);
        if (!ready(prefs(c))) { c.stopService(i); return; }
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception e) { reg = "error"; regInfo = "service"; changed(); }
    }

    static void notifyUi() { MAIN.post(new Runnable() { @Override public void run() { changed(); } }); }

    /** سرور فهرست داخلی‌ها؛ رمز فقط با HTTPS و فقط به همان سرور SIP می‌رود */
    private static String webHost(Context c, SharedPreferences p) {
        String h = p.getString("host", "");
        if (h.matches("[A-Za-z0-9.-]*[A-Za-z][A-Za-z0-9.-]*")) return h;
        // نشانی عددی (تیل‌اسکیل) گواهی HTTPS ندارد؛ سرور nsms خود کاربر از تنظیمات
        String u = Uri.parse(c.getSharedPreferences(InboxJob.PREFS, MODE_PRIVATE).getString("svcUrl", "")).getHost();
        return u == null || !u.matches("[A-Za-z0-9.-]*[A-Za-z][A-Za-z0-9.-]*") ? "" : u;
    }

    /** داخلی‌ها از سرور، یا آخرین فهرست ذخیره‌شده (نخ پس‌زمینه) */
    static String contacts(Context c) {
        SharedPreferences p = prefs(c);
        String h = webHost(c, p), old = "{\"contacts\":" + p.getString("contacts", "[]") + ",\"lines\":" + p.getString("lines", "[]") + ",\"room\":" + p.getBoolean("room", false) + ",\"roomSip\":" + p.getBoolean("roomSip", false) + "}";
        if (!ready(p) || h.isEmpty()) return "{}";
        try {
            JSONObject r = web(p, h, "contacts", new JSONObject());
            if (r.optInt("http") != 200) return old;
            JSONArray lines = r.optJSONArray("lines");      // سرور پیش از 4.17 ندارد
            p.edit().putString("contacts", r.getJSONArray("contacts").toString()).putString("lines", lines == null ? "[]" : lines.toString()).putBoolean("room", r.optBoolean("room")).putBoolean("roomSip", r.optBoolean("roomSip")).apply();
            return r.toString();
        } catch (Exception e) { return old; }
    }

    /** گفتگوی گروهی روی سرور: op یکی از list، add (شماره یا شماره*خط) و drop (id)؛ خروجی {guests} یا {message} */
    static String room(Context c, String op, String arg) {
        SharedPreferences p = prefs(c);
        String h = webHost(c, p);
        if (!ready(p) || h.isEmpty()) return "{}";
        try {
            JSONObject q = new JSONObject().put("op", op).put("drop".equals(op) ? "id" : "to", arg);
            SipService s = self;
            SipClient cl = s == null ? null : s.client;
            // بی‌پل یعنی تماس خود SIP است؛ سرور اگر هنوز نبرده باشد هر دو سویش را به اتاق می‌برد
            String id = "add".equals(op) && cl != null && s.bridge == null && "active".equals(callState) ? cl.callId() : "";
            if (!id.isEmpty()) q.put("call", id).put("peer", callNumber);
            JSONObject r = web(p, h, "room", q);
            if (!id.isEmpty() && r.optInt("http") == 200 && id.equals(cl.callId())) { room = true; changed(); }
            return r.toString();
        } catch (Exception e) { return "{}"; }
    }

    /** درخواست به سرور nsms با همان حساب SIP؛ کد پاسخ در http است */
    private static JSONObject web(SharedPreferences p, String host, String path, JSONObject q) throws Exception {
        java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL("https://" + host + "/nsms/sip/" + path).openConnection();
        try {
            k.setConnectTimeout(6000); k.setReadTimeout(12000);
            k.setInstanceFollowRedirects(false);
            k.setRequestMethod("POST"); k.setDoOutput(true);
            k.setRequestProperty("content-type", "application/json");
            k.getOutputStream().write(q.put("user", p.getString("user", "")).put("pass", p.getString("pass", "")).toString().getBytes("UTF-8"));
            int code = k.getResponseCode();
            java.io.InputStream in = code < 400 ? k.getInputStream() : k.getErrorStream();
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] d = new byte[8192];
            for (int n; in != null && (n = in.read(d)) > 0 && b.size() < 4000000; ) b.write(d, 0, n);
            JSONObject r;
            try { r = new JSONObject(b.toString("UTF-8")); } catch (JSONException e) { r = new JSONObject(); }
            return r.put("http", code);
        } finally { k.disconnect(); }
    }

    /** نام داخلی اگر شماره یکی از آن‌هاست، وگرنه خود شماره */
    private static String name(Context c, String number) {
        try {
            JSONArray a = new JSONArray(prefs(c).getString("contacts", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (number.equals(o.optString("ext")) || number.equals(o.optString("name"))) return o.optString("label").isEmpty() ? o.optString("name") : o.optString("label");
            }
        } catch (JSONException ignored) { }
        return MainActivity.contactName(c, number);
    }

    static JSONObject info(Context c) {
        SharedPreferences p = prefs(c);
        try {
            return new JSONObject().put("enabled", p.getBoolean("enabled", false)).put("host", p.getString("host", ""))
                    .put("port", p.getInt("port", 5060)).put("tls", p.getBoolean("tls", false)).put("user", p.getString("user", ""))
                    .put("hasPass", !p.getString("pass", "").isEmpty()).put("reg", reg).put("regInfo", regInfo)
                    .put("mic", Telephony.has(c, Manifest.permission.RECORD_AUDIO)).put("gateway", p.getBoolean("gateway", false)).put("gwSub", p.getInt("gwSub", -1)).put("gwIn", p.getBoolean("gwIn", true)).put("helper", SimBridge.helper).put("adb", SelfAdb.supported()).put("adbPaired", SelfAdb.paired(c)).put("adbStatus", SelfAdb.status).put("bridgeReport", p.getString("bridgeReport", "")).put("call", state(c));
        } catch (JSONException e) { return new JSONObject(); }
    }

    static JSONObject state(Context c) {
        try {
            JSONObject o = new JSONObject().put("active", !callState.isEmpty()).put("endSeq", endSeq).put("end", callEnd);
            if (callState.isEmpty()) return o;
            AudioManager am = (AudioManager) c.getSystemService(AUDIO_SERVICE);
            return o.put("bridge", self != null && (self.bridge != null || self.vm != null)).put("state", callState).put("number", callNumber).put("muted", callMuted).put("canXfer", "active".equals(callState)).put("sipXfer", xfer).put("room", room)
                    .put("incoming", callIncoming && "ringing".equals(callState))
                    .put("route", DeviceAudio.route(am)).put("routes", new JSONArray(DeviceAudio.routes(am)));
        } catch (JSONException e) { return new JSONObject(); }
    }

    // ---------------------------------------------------------------- control (main thread)

    /** line خالی یعنی سرور خودش خط خروجی را انتخاب کند */
    static boolean call(String number, String line) {
        SipService s = self;
        if (s == null || s.client == null || !"registered".equals(reg) || !callState.isEmpty()) return false;
        boolean pick = line != null && line.matches("[a-z0-9_.-]{2,40}") && number.matches("\\+?[0-9]+");
        s.client.call(pick ? number + "*" + line : number);
        return true;
    }

    static boolean control(String action) {
        SipService s = self;
        if (s == null || s.client == null || callState.isEmpty()) return false;
        if ("hangup".equals(action)) { if (!s.takeMessage()) s.client.hangup(); }     // رد کردن هم به پیام‌گیر می‌رود
        else if ("answer".equals(action)) { s.foreground(true); s.client.answer(); }
        else if (action.matches("dtmf:[0-9*#]")) {
            if (!"active".equals(callState)) return false;
            s.client.key(action.charAt(5));
        }
        else if (action.matches("transfer:2[0-9]{2}")) {
            if (!"active".equals(callState) || s.bridge != null) return false;
            s.client.transfer(action.substring(9));
        }
        else if ("mute".equals(action) || "unmute".equals(action)) { callMuted = "mute".equals(action); s.client.setMuted(callMuted); changed(); }
        else {
            boolean ok = DeviceAudio.setRoute((AudioManager) s.getSystemService(AUDIO_SERVICE), action);
            s.updateProximity();
            changed();
            return ok;
        }
        return true;
    }

    private static void changed() {
        Telephony.REV.incrementAndGet();
        Runnable r = onChange, p = PhoneService.screen;
        if (r != null) r.run();
        if (p != null) MAIN.post(p);
    }

    /** تماس SIP خود کاربر که باید در صفحه تماس دیده شود؛ نه تماسی که فقط از این گوشی رد می‌شود */
    static boolean onScreen() { SipService s = self; return s != null && s.bridge == null && s.vm == null && !callState.isEmpty(); }

    static boolean ringing() { return onScreen() && callIncoming && "ringing".equals(callState); }

    // ---------------------------------------------------------------- lifecycle

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        self = this;
        channels();
        foreground(false);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nsms:sip");
        wake.acquire();
        InboxPush.hold(this);
        if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK))
            proximity = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "nsms:sip-near");
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String a = i == null ? null : i.getAction();
        foreground(bridge == null && vm == null && !callState.isEmpty() && !"ringing".equals(callState));
        if (ANSWER.equals(a)) { control("answer"); return START_STICKY; }
        if (HANGUP.equals(a)) { control("hangup"); return START_STICKY; }
        SharedPreferences p = prefs(this);
        SimBridge.check(this);
        SelfAdb.ensure(this);
        if (!ready(p)) { stopSelf(); return START_NOT_STICKY; }
        String s = p.getString("host", "") + "|" + p.getInt("port", 5060) + "|" + p.getBoolean("tls", false) + "|" + p.getString("user", "") + "|" + p.getString("pass", "");
        // همان تنظیمات و ثبت‌نام سالم: دست نزن؛ بعد از خطا «ذخیره» دوباره تلاش می‌کند
        if (client != null && s.equals(sig) && !"error".equals(reg)) return START_STICKY;
        drop();
        sig = s;
        Events ev = new Events();
        client = new SipClient(p.getString("host", ""), p.getInt("port", 5060), p.getBoolean("tls", false), p.getString("user", ""), p.getString("pass", ""),
                new SipClient.AudioFactory() { @Override public AudioIo create() { VoiceMail.Recorder v = vm; return bridge != null ? new SimBridge.Audio(SipService.this, bridge) : v != null ? v : new DeviceAudio(SipService.this); } }, ev);
        ev.owner = client;
        client.start();
        return START_STICKY;
    }

    private void drop() {
        if (client != null) client.stop();
        client = null;
        if (!callState.isEmpty()) endCall("local");
    }

    @Override
    public void onDestroy() {
        InboxPush.release();
        drop();
        self = null;
        reg = "off"; regInfo = "";
        if (wake.isHeld()) wake.release();
        changed();
        super.onDestroy();
    }

    /** رویدادهای SipClient را به نخ اصلی می‌آورد و رویداد کلاینت قدیمی را نادیده می‌گیرد */
    private final class Events implements SipClient.Listener {
        volatile SipClient owner;

        @Override
        public void onRegistration(final String s, final String info) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    if (client == null || client != owner) return;
                    reg = s; regInfo = info;
                    if ("registered".equals(s)) SelfAdb.ensure(SipService.this);
                    foreground(bridge == null && vm == null && !callState.isEmpty() && !"ringing".equals(callState));
                    changed();
                }
            });
        }

        @Override
        public void onCall(final String s, final String number, final boolean incoming, final String info) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    if (client == null || client != owner) return;
                    if ("ended".equals(s)) { endCall(info); return; }
                    if (callState.isEmpty()) { callMuted = false; xfer = ""; room = false; logStart = System.currentTimeMillis(); logTalk = 0; }
                    if ("active".equals(s) && logTalk == 0) logTalk = System.currentTimeMillis();
                    if (info.startsWith("transfer:")) { xfer = info; changed(); return; }
                    callState = s; callIncoming = incoming;
                    if (bridge == null) callNumber = incoming ? number : number.replaceFirst("(?<=[0-9])\\*[a-z].*", "");    // خط انتخابی جزو شماره نیست
                    if (incoming && "ringing".equals(s)) { if (!bridge(owner)) { ring(); if (canTake()) MAIN.postDelayed(take, VoiceMail.seconds(SipService.this) * 1000L); } }
                    else if (bridge != null) { if ("active".equals(s) && bridge.inbound) bridge.sipAnswered(); foreground(false); }
                    else if (vm != null) { nm().cancel(RING_ID); foreground(false); }
                    else { MAIN.removeCallbacks(take); nm().cancel(RING_ID); foreground(true); ringback("ringing".equals(s), "active".equals(s)); }
                    updateProximity();
                    changed();
                }
            });
        }
    }

    /** تماس کاربر VoIP با یک شماره: به‌جای زنگ زدن، با سیم‌کارت همین گوشی گرفته شود */
    private boolean bridge(final SipClient cl) {
        SharedPreferences p = prefs(this);
        String to = cl.dialed;
        int sub = p.getInt("gwSub", -1);
        boolean noSim = false;
        if (to.matches("sim[1-4]_.*")) {        // سرور سیم را انتخاب کرده است
            sub = subFor(to.charAt(3) - '1');
            noSim = sub < 0;
            to = to.substring(5);
        }
        if (!p.getBoolean("gateway", false) || !to.matches("\\+?[0-9]{2,15}")) return false;
        if (noSim) { cl.hangup(503); return true; }
        callNumber = to;
        final SimBridge[] me = new SimBridge[1];
        me[0] = bridge = new SimBridge(this, to, sub, new SimBridge.Callback() {
            @Override
            public void ring(String dest, String number) { }
            @Override
            public void answered() { MAIN.post(new Runnable() { @Override public void run() { if (bridge == me[0] && client == cl) cl.answer(); } }); }
            @Override
            public void ended(final int code) {
                MAIN.post(new Runnable() { @Override public void run() { if (bridge == me[0] && client == cl) cl.hangup(code); } });
            }
        });
        bridge.start();
        foreground(false);
        return true;
    }

    /** شناسه اشتراک سیمِ یک شیار، یا -1 */
    private int subFor(int slot) {
        if (Build.VERSION.SDK_INT < 22) return -1;
        try {
            android.telephony.SubscriptionInfo i = ((android.telephony.SubscriptionManager) getSystemService(TELEPHONY_SUBSCRIPTION_SERVICE)).getActiveSubscriptionInfoForSimSlotIndex(slot);
            return i == null ? -1 : i.getSubscriptionId();
        } catch (SecurityException e) { return -1; }
    }

    /** سیم این گوشی زنگ می‌خورد: کاربران VoIP هم از راه سرور زنگ بخورند */
    static void simRinging() {
        final SipService s = self;
        if (s == null || s.client == null || s.bridge != null || !callState.isEmpty() || !"registered".equals(reg)) return;
        SharedPreferences p = prefs(s);
        if (!p.getBoolean("gateway", false) || !p.getBoolean("gwIn", true)) return;
        final SimBridge[] me = new SimBridge[1];
        me[0] = s.bridge = new SimBridge(s, s.simSide(s.client, me));
        me[0].start();
    }

    /** تماس سیم به سمت کاربران VoIP می‌رود: زنگ ورودی یا انتقال تماس جاری */
    private SimBridge.Callback simSide(final SipClient cl, final SimBridge[] me) {
        return new SimBridge.Callback() {
            @Override
            public void answered() { }
            @Override
            public void ring(final String dest, final String number) {
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (bridge != me[0] || client != cl) return;
                        if (!callState.isEmpty()) { me[0].cancel(); return; }
                        callNumber = number.isEmpty() ? "شماره پنهان" : number;
                        cl.call(dest);
                    }
                });
            }
            @Override
            public void ended(int code) {
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (bridge != me[0]) return;
                        if (client == cl) cl.hangup();
                        if (!callState.isEmpty()) return;
                        if (!me[0].give.isEmpty()) { callEnd = "transfer"; endSeq++; }
                        bridge = null; callNumber = "";
                        foreground(false);
                        changed();
                    }
                });
            }
        };
    }

    // ---- انتقال تماس جاری سیم‌کارت این گوشی به یک داخلی

    static boolean canGive() {
        SipService s = self;
        return s != null && s.client != null && s.bridge == null && callState.isEmpty() && "registered".equals(reg) && SimBridge.helper && prefs(s).getBoolean("gateway", false);
    }

    /** برای صفحه تماس سیم: null یا {to, state} */
    static JSONObject given() {
        SipService s = self;
        SimBridge b = s == null ? null : s.bridge;
        if (b == null || b.give.isEmpty()) return null;
        try { return new JSONObject().put("to", b.give.replaceFirst("\\*.*", "")).put("conf", b.conf).put("state", callState.isEmpty() ? "dialing" : callState); } catch (JSONException e) { return null; }
    }

    /** action: «transfer:داخلی» یا «transfer:back»؛ از هر نخی */
    static boolean give(final String action, final String number) {
        final SipService s = self;
        final String to = action.substring(9);
        final boolean back = "back".equals(to);
        if (s == null || !(back ? given() != null : to.matches("2[0-9]{2}") && canGive())) return false;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (back) {
                    SimBridge b = s.bridge;
                    if (b == null || b.give.isEmpty()) return;
                    b.back = true;
                    b.cancel();
                    if (s.client != null) s.client.hangup();
                    return;
                }
                if (!canGive()) return;
                SimBridge[] me = new SimBridge[1];
                me[0] = s.bridge = new SimBridge(s, to, number.replaceAll("[^+0-9]", ""), false, s.simSide(s.client, me));
                me[0].start();
                changed();
            }
        });
        return true;
    }

    /** یک داخلی، «شماره*خط» یا اتاق گروهی خود کاربر روی سرور (room*) به تماس جاری سیم اضافه شود؛ پایانش همان transfer:back است */
    static boolean conf(final String to) {
        final SipService s = self;
        if (s == null || !to.matches("room\\*|\\+?[0-9]{3,20}(\\*[a-z][a-z0-9_.-]{0,40})?") || !canGive()) return false;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!canGive()) return;
                SimBridge[] me = new SimBridge[1];
                me[0] = s.bridge = new SimBridge(s, to, "", true, s.simSide(s.client, me));
                me[0].start();
                changed();
            }
        });
        return true;
    }

    /** برای گزارش تماس: شروع زنگ و شروع مکالمه */
    private long logStart, logTalk;

    static boolean busy() { return self != null && !callState.isEmpty(); }

    // ---------------------------------------------------------------- پیام‌گیر خود گوشی

    /** null یعنی کاربر خودش حرف می‌زند؛ فقط روی نخ اصلی نوشته می‌شود */
    private volatile VoiceMail.Recorder vm;
    private final Runnable take = new Runnable() { @Override public void run() { takeMessage(); } };

    private boolean canTake() {
        return ringing() && client != null && client.direct && "phone".equals(VoiceMail.mode(this));
    }

    private boolean takeMessage() {
        if (!canTake()) return false;
        MAIN.removeCallbacks(take);
        final SipClient cl = client;
        final String number = callNumber;
        final VoiceMail.Recorder[] me = new VoiceMail.Recorder[1];
        me[0] = vm = new VoiceMail.Recorder(this, number, new VoiceMail.Done() {
            @Override
            public void hangup() { MAIN.post(new Runnable() { @Override public void run() { if (vm == me[0] && client == cl) cl.hangup(); } }); }

            @Override
            public void finished(final boolean saved) {
                if (saved) MAIN.post(new Runnable() { @Override public void run() { messageNote(SipService.this, number, true); changed(); } });
            }
        });
        nm().cancel(RING_ID);
        cl.answer();
        changed();
        return true;
    }

    /** saved=false: پیام‌گیر سیم جواب داد ولی پیامی نماند؛ در گزارش گوشی این تماس بی‌پاسخ نیست، پس همین‌جا گفته شود */
    static void messageNote(Context c, String from, boolean saved) {
        String who = from.isEmpty() ? "شماره پنهان" : name(c, from);
        NotificationManager m = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        PendingIntent open = PendingIntent.getActivity(c, 5, new Intent(c, MainActivity.class).putExtra("open", "voicemail").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), immutable());
        if (Build.VERSION.SDK_INT >= 26) m.createNotificationChannel(new NotificationChannel(CH_VM, "پیام صوتی", NotificationManager.IMPORTANCE_DEFAULT));
        m.notify(VM_ID, (Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH_VM) : new Notification.Builder(c)).setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(saved ? "پیام صوتی تازه" : "تماس بی‌پاسخ، بدون پیام صوتی").setContentText(who).setContentIntent(open).setAutoCancel(true).build());
        notifyUi();
    }

    /** پیام‌گیر می‌خواهد تماس سیم را بردارد: زنگ خوردن نزد کاربران VoIP تمام شود. نادرست یعنی یکی از آن‌ها جواب داده است */
    static boolean yieldRing() {
        SimBridge b = self == null ? null : self.bridge;
        return b == null || b.yieldRing();
    }

    private ToneGenerator back;

    /** بوق انتظار تا طرف مقابل جواب بدهد: سرور فقط خبر زنگ خوردن را می‌دهد و صدایش با خود گوشی است */
    @SuppressWarnings("deprecation")
    private void ringback(boolean on, boolean talk) {
        if (on == (back != null)) return;
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (on) {
            try {
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);     // از گوشی کنار گوش، نه بلندگو
                back = new ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70);
                back.startTone(ToneGenerator.TONE_SUP_RINGTONE);
                return;
            } catch (RuntimeException e) { /* بی‌بوق ادامه می‌دهد */ }
        }
        if (back != null) { back.stopTone(); back.release(); back = null; }
        if (talk) return;       // از این‌جا حالت صدا با DeviceAudio است
        try {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice(); else am.setSpeakerphoneOn(false);
            am.setMode(AudioManager.MODE_NORMAL);
        } catch (RuntimeException ignored) { }
    }

    private void endCall(String why) {
        ringback(false, false);
        MAIN.removeCallbacks(take);
        boolean recorded = vm != null;
        vm = null;
        boolean bridged = bridge != null;
        if (bridged) { bridge.cancel(); bridge = null; }
        boolean missed = !bridged && callIncoming && (recorded || "missed".equals(why));
        boolean incoming = callIncoming;
        String number = callNumber;
        if (!bridged && logStart > 0 && !number.isEmpty())
            PhoneBook.sip(this, number, !callIncoming ? 2 : missed ? 3 : logTalk > 0 ? 1 : 5, logStart, logTalk > 0 && !recorded ? (System.currentTimeMillis() - logTalk) / 1000 : 0);
        logStart = 0;
        callState = ""; callNumber = ""; callMuted = false; callIncoming = false;
        callEnd = why; endSeq++;
        nm().cancel(RING_ID);
        if (missed) nm().notify(RING_ID, builder(CH_STATUS).setSmallIcon(R.drawable.ic_notify).setContentTitle("تماس بی‌پاسخ SIP")
                .setContentText(name(this, number)).setContentIntent(openApp()).setAutoCancel(true).build());
        foreground(false);
        updateProximity();
        changed();
    }

    /** هنگام مکالمه با گوشی کنار گوش، صفحه خاموش شود */
    private void updateProximity() {
        if (proximity == null) return;
        boolean want = bridge == null && vm == null && !callState.isEmpty() && !(callIncoming && "ringing".equals(callState))
                && "earpiece".equals(DeviceAudio.route((AudioManager) getSystemService(AUDIO_SERVICE)));
        if (want && !proximity.isHeld()) proximity.acquire();
        else if (!want && proximity.isHeld()) proximity.release();
    }

    // ---------------------------------------------------------------- notifications

    private NotificationManager nm() { return (NotificationManager) getSystemService(NOTIFICATION_SERVICE); }

    private void channels() {
        if (Build.VERSION.SDK_INT < 26) return;
        nm().createNotificationChannel(new NotificationChannel(CH_STATUS, "وضعیت خط SIP", NotificationManager.IMPORTANCE_LOW));
        NotificationChannel r = new NotificationChannel(CH_RING, "زنگ تماس SIP", NotificationManager.IMPORTANCE_HIGH);
        r.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build());
        r.enableVibration(true);
        r.setVibrationPattern(new long[]{0, 900, 900});
        nm().createNotificationChannel(r);
    }

    @SuppressWarnings("deprecation")
    private Notification.Builder builder(String ch) {
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, ch) : new Notification.Builder(this);
    }

    private static int immutable() { return PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0); }

    private PendingIntent openApp() {
        return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), immutable());
    }

    private PendingIntent action(String a) {
        return PendingIntent.getService(this, 0, new Intent(this, SipService.class).setAction(a), immutable());
    }

    /** نوع «میکروفون» فقط هنگام مکالمه؛ شروع آن از پس‌زمینه مجاز نیست */
    private void foreground(boolean mic) {
        String text = vm != null ? "پیام‌گیر پیام " + name(this, callNumber) + " را ضبط می‌کند" : bridge != null && bridge.inbound ? "تماس ورودی سیم به کاربران VoIP وصل می‌شود" : bridge != null ? "تماس کاربر VoIP از سیم این گوشی با " + MainActivity.prettyPhone(callNumber) : !callState.isEmpty() ? "در حال مکالمه با " + name(this, callNumber)
                : "registered".equals(reg) ? "خط SIP وصل است" : "error".equals(reg) ? "خط SIP وصل نیست" : "در حال اتصال خط SIP…";
        Notification.Builder b = builder(CH_STATUS).setSmallIcon(R.drawable.ic_notify).setContentTitle("تماس SIP")
                .setContentText(text).setContentIntent(openApp()).setOngoing(true);
        if (mic || bridge != null || vm != null) b.addAction(new Notification.Action.Builder(R.drawable.ic_notify, "قطع", action(HANGUP)).build());
        Notification n = b.build();
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(NOTE_ID, n, mic && Telephony.has(this, Manifest.permission.RECORD_AUDIO)
                    ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0);
            else startForeground(NOTE_ID, n);
        } catch (Exception e) { nm().notify(NOTE_ID, n); }
    }

    private PendingIntent screen(boolean answer) {
        return PendingIntent.getActivity(this, answer ? 4 : 3, new Intent(this, CallActivity.class).putExtra("answer", answer).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), immutable());
    }

    @SuppressWarnings("deprecation")
    private void ring() {
        String who = name(this, callNumber);
        if (who == null || who.isEmpty()) who = "شماره پنهان";
        Notification.Builder b = builder(CH_RING).setSmallIcon(R.drawable.ic_notify).setContentTitle("تماس ورودی SIP")
                .setContentText(who).setContentIntent(screen(false)).setFullScreenIntent(screen(false), true).setOngoing(true).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_CALL).setPriority(Notification.PRIORITY_MAX);
        // پاسخ از راه صفحه تماس: اندروید میکروفون را به سرویسی که در پس‌زمینه شروع شود نمی‌دهد
        if (Build.VERSION.SDK_INT >= 31) b.setContentTitle(who).setContentText("تماس ورودی SIP")
                .setStyle(Notification.CallStyle.forIncomingCall(new android.app.Person.Builder().setName(who).setImportant(true).build(), action(HANGUP), screen(true)));
        else b.addAction(new Notification.Action.Builder(R.drawable.ic_notify, "پاسخ", screen(true)).build())
                .addAction(new Notification.Action.Builder(R.drawable.ic_notify, "رد", action(HANGUP)).build());
        if (Build.VERSION.SDK_INT < 26) b.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)).setVibrate(new long[]{0, 900, 900});
        Notification n = b.build();
        n.flags |= Notification.FLAG_INSISTENT;
        nm().notify(RING_ID, n);
    }
}
