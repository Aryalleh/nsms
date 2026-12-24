// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * استفاده از سیم‌کارت‌های گوشی دیگر. سمت کاربر: مستقیم (Direct) و/یا از راه سرور (/gw).
 * mode: auto = اول مستقیم، بعد سرور؛ direct = فقط مستقیم؛ server = فقط سرور.
 */
final class Link {

    static final String PREFS = "link";
    static final int OFFLINE = -103, UNREACHABLE = -104, UNKNOWN_RESULT = -105;
    private static final long NEGATIVE_MS = 20000;

    private static InetAddress peer;           // آخرین نشانی گوشی میزبان
    private static String peerCode = "";
    private static volatile String peerId = "";
    private static long notFoundAt = 0;

    private Link() { }

    static SharedPreferences prefs(Context ctx) { return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static synchronized String deviceId(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String id = p.getString("id", "");
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            p.edit().putString("id", id).commit();
        }
        return id;
    }

    static synchronized String ownCode(Context ctx, boolean renew) {
        SharedPreferences p = prefs(ctx);
        String c = p.getString("code", "");
        if (c.isEmpty() || renew) {
            c = Direct.newCode();
            p.edit().putString("code", c).commit();
        }
        return c;
    }

    /** cfg: {share, use, mode, name, peerCode, svcUrl, svcKey} */
    static void configure(Context ctx, String json) {
        try {
            JSONObject c = new JSONObject(json);
            String name = c.optString("name", "").trim();
            prefs(ctx).edit()
                    .putBoolean("share", c.optBoolean("share", false))
                    .putBoolean("use", c.optBoolean("use", false))
                    .putString("mode", c.optString("mode", "auto"))
                    .putString("name", name.isEmpty() ? Build.MODEL : name)
                    .putString("peerCode", c.optString("peerCode", ""))
                    .putString("svcUrl", c.optString("svcUrl", ""))
                    .putString("svcKey", c.optString("svcKey", ""))
                    .commit();
            synchronized (Link.class) { notFoundAt = 0; }
            GatewayService.apply(ctx);
            InboxJob.reschedule(ctx);
            InboxPush.apply(ctx);
        } catch (Exception ignored) { }
    }

    static boolean using(Context ctx) { return prefs(ctx).getBoolean("use", false); }

    static boolean serverOn(SharedPreferences p) {
        return !"direct".equals(p.getString("mode", "auto")) && !p.getString("svcKey", "").isEmpty()
                && p.getString("svcUrl", "").startsWith("https://");
    }

    static boolean directOn(SharedPreferences p) { return !"server".equals(p.getString("mode", "auto")); }

    // ------------------------------------------------------------ transports

    /** پاسخ سرویس، یا خطا */
    static JSONObject server(SharedPreferences p, String op, JSONObject body) throws Exception {
        String url = p.getString("svcUrl", "").replaceAll("/+$", "") + "/gw/" + op;
        JSONObject r = new JSONObject(MainActivity.postJson(url, body.toString(),
                new String[][]{{"Authorization", "Bearer " + p.getString("svcKey", "")}}));
        if (r.has("error")) throw new Exception(r.optString("error"));
        int http = r.optInt("http");
        if (http != 200) throw new Exception("HTTP " + http);
        return new JSONObject(r.optString("body", "{}"));
    }

    private static JSONObject direct(Context ctx, SharedPreferences p, String op, JSONObject body, int timeout) throws Exception {
        String code = p.getString("peerCode", "");
        if (!Direct.validCode(code)) throw new Exception("no pairing code");
        byte[] key = Direct.key(code);
        InetAddress a;
        synchronized (Link.class) {
            if (!code.equals(peerCode)) { peer = null; peerId = ""; peerCode = code; notFoundAt = 0; }
            a = peer;
            if (a == null && System.currentTimeMillis() - notFoundAt < NEGATIVE_MS) throw new Exception("not found");
        }
        String req = new JSONObject(body.toString()).put("op", op).toString();
        boolean lost = false; // شاید درخواست رسیده ولی پاسخش نه
        if (a != null) {
            try {
                return new JSONObject(Direct.call(a, Direct.PORT, key, req, timeout));
            } catch (Exception e) {
                lost = e instanceof java.io.IOException && !(e instanceof java.net.ConnectException);
                synchronized (Link.class) { if (a.equals(peer)) peer = null; } // شاید نشانی عوض شده
            }
        }
        a = Direct.discover(key, Direct.PORT, 1500);
        synchronized (Link.class) {
            peer = a;
            notFoundAt = a == null ? System.currentTimeMillis() : 0;
        }
        if (a == null && lost) throw new java.io.IOException("lost");
        if (a == null) throw new Exception("not found");
        return new JSONObject(Direct.call(a, Direct.PORT, key, req, timeout));
    }

    // ------------------------------------------------------------ client operations (روی نخ پس‌زمینه)

    /** {devices:[{id,name,sims,online,via}], direct, server} */
    static JSONObject devices(Context ctx) throws Exception {
        SharedPreferences p = prefs(ctx);
        String me = deviceId(ctx);
        JSONArray out = new JSONArray();
        List<String> ids = new ArrayList<>();
        String dErr = "off", sErr = "off";
        if (directOn(p)) {
            try {
                JSONObject d = direct(ctx, p, "hello", new JSONObject(), 8000);
                peerId = d.getString("id");
                if (!peerId.equals(me)) { out.put(d.put("online", true).put("via", "direct")); ids.add(peerId); }
                dErr = "";
            } catch (Exception e) { dErr = String.valueOf(e.getMessage()); }
        }
        if (serverOn(p)) {
            try {
                JSONArray l = server(p, "devices", new JSONObject()).getJSONArray("devices");
                for (int i = 0; i < l.length(); i++) {
                    JSONObject d = l.getJSONObject(i);
                    if (!me.equals(d.optString("id")) && !ids.contains(d.optString("id"))) out.put(d.put("via", "server"));
                }
                sErr = "";
            } catch (Exception e) { sErr = String.valueOf(e.getMessage()); }
        }
        return new JSONObject().put("devices", out).put("direct", dErr).put("server", sErr);
    }

    static JSONObject messages(Context ctx, String device, long after) throws Exception {
        SharedPreferences p = prefs(ctx);
        JSONObject body = new JSONObject().put("device", device).put("after", after).put("limit", 200);
        if (directOn(p) && (peerId.isEmpty() || peerId.equals(device))) {
            try {
                JSONObject r = direct(ctx, p, "messages", body, 15000);
                if (r.has("messages")) return r;
            } catch (Exception e) { if (!serverOn(p)) throw e; }
        }
        if (!serverOn(p)) throw new Exception("unreachable");
        return server(p, "messages", body);
    }

    /**
     * job: {id, device, sub, dest, text}. خروجی {ok, code}.
     * میزبان شناسه تکراری را دوباره ارسال نمی‌کند، پس رفتن از مستقیم به سرور باعث پیامک دوباره نمی‌شود.
     */
    static JSONObject send(Context ctx, JSONObject job) throws Exception {
        SharedPreferences p = prefs(ctx);
        boolean maybeDelivered = false;
        if (directOn(p) && (peerId.isEmpty() || peerId.equals(job.optString("device")))) {
            for (int i = 0; i < 2; i++) {
                try {
                    JSONObject r = direct(ctx, p, "send", job, 110000);
                    if (r.has("code")) return result(r.getInt("code"));
                    break; // گوشی دیگری است
                } catch (java.io.IOException e) {
                    maybeDelivered = true;
                } catch (Exception e) { break; }
            }
        }
        if (!serverOn(p)) return result(maybeDelivered ? UNKNOWN_RESULT : UNREACHABLE);

        String id = job.getString("id");
        JSONObject ref = new JSONObject().put("id", id).put("wait", 15);
        long end = System.currentTimeMillis() + 45000, hardEnd = System.currentTimeMillis() + 150000;
        boolean posted = false;
        while (System.currentTimeMillis() < hardEnd) {
            try {
                JSONObject r = posted ? server(p, "status", ref) : server(p, "send", new JSONObject(job.toString()).put("wait", 15));
                posted = true;
                String st = r.optString("state");
                if ("queued".equals(st) && System.currentTimeMillis() > end) {
                    // گوشی دیگر آنلاین نیست: لغو کن تا بعداً دیر ارسال نشود
                    st = server(p, "cancel", ref).optString("state");
                }
                if ("sent".equals(st)) return result(0);
                if ("failed".equals(st)) return result(r.optInt("code", UNKNOWN_RESULT));
                if ("canceled".equals(st) || "expired".equals(st)) return result(OFFLINE);
            } catch (Exception e) {
                if (String.valueOf(e.getMessage()).startsWith("HTTP 4")) return result(UNREACHABLE);
                if (System.currentTimeMillis() > end) return result(UNKNOWN_RESULT);
                Thread.sleep(2000);
            }
        }
        return result(UNKNOWN_RESULT);
    }

    private static JSONObject result(int code) throws Exception {
        return new JSONObject().put("ok", code == 0).put("code", code);
    }

    // ------------------------------------------------------------ background (InboxJob)

    /** op: call | call_ctl | call_state؛ همان مسیر مستقیم/سرور send را دارد */
    static JSONObject callOp(Context ctx, String op, JSONObject body) throws Exception {
        SharedPreferences p = prefs(ctx);
        String device = body.optString("device");
        if (directOn(p) && (peerId.isEmpty() || peerId.equals(device))) {
            try {
                JSONObject r = direct(ctx, p, op, body, 15000);
                if (!r.has("error")) return r;
            } catch (Exception e) { if (!serverOn(p)) throw e; }
        }
        if (!serverOn(p)) throw new Exception("unreachable");
        return server(p, op, body);
    }

    static synchronized void markSeen(Context ctx, String device, long last) {
        SharedPreferences p = prefs(ctx);
        if (last > p.getLong("seen_" + device, -1)) p.edit().putLong("seen_" + device, last).commit();
    }

    /** اعلان پیامک‌های جدید گوشی دیگر وقتی اپ بسته است */
    static void background(Context ctx) throws Exception {
        if (!using(ctx)) return;
        JSONArray devs = devices(ctx).getJSONArray("devices");
        for (int i = 0; i < devs.length(); i++) {
            JSONObject d = devs.getJSONObject(i);
            String id = d.getString("id");
            long after = prefs(ctx).getLong("seen_" + id, -1);
            if (after < 0) continue; // رابط کاربری هنوز این گوشی را ندیده
            java.util.Map<String, List<String>> fresh = new java.util.LinkedHashMap<>();
            for (int page = 0; page < 5; page++) {
                JSONObject r = messages(ctx, id, after);
                JSONArray l = r.getJSONArray("messages");
                for (int k = 0; k < l.length(); k++) {
                    JSONObject m = l.getJSONObject(k);
                    if (m.optInt("type") != 1) continue;
                    String key = MainActivity.threadKey(m.optString("addr"));
                    if (!fresh.containsKey(key)) fresh.put(key, new ArrayList<String>());
                    fresh.get(key).add(m.optString("body"));
                }
                after = r.optLong("last", after);
                if (l.length() == 0) break;
            }
            markSeen(ctx, id, after);
            if (MainActivity.foreground) continue;
            for (java.util.Map.Entry<String, List<String>> e : fresh.entrySet())
                InboxJob.notify(ctx, e.getKey(), e.getValue(), d.optString("name"));
        }
    }
}
