// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import java.util.List;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.ValueCallback;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * پیام‌ها — اپ پیامک شخصی که به‌جای سیم‌کارت از وب‌سرویس نواتل ارسال می‌کند.
 * رابط کاربری در assets (HTML/CSS/JS) است و این کلاس پل ارتباطی با سیستم است.
 */
public class MainActivity extends Activity {

    private static final int REQ_CONTACTS = 7;
    private static final int REQ_SMS = 8;
    private static final int REQ_NOTIF = 9;
    private static final int REQ_CAMERA = 11;
    private static final int REQ_MIC = 12;
    private static final int REQ_BOOK = 13;
    private int pendingMicCb = -1;
    private final Runnable sipChanged = new Runnable() {
        @Override
        public void run() {
            if (pageReady) web.evaluateJavascript("window.__nsms && window.__nsms.sip && window.__nsms.sip(" + SipService.info(MainActivity.this) + ")", null);
        }
    };
    private PermissionRequest pendingCamReq;
    private int pendingCamCb = -1;
    /** آیا اپ روی صفحه است؟ (در این حالت اعلان پس‌زمینه نشان داده نمی‌شود) */
    static volatile boolean foreground = false;
    private boolean pageReady = false;
    private String pendingOpen = null;
    private int pendingNotifCb = -1;
    private static final Uri SMS_URI = Uri.parse("content://sms");

    private final Handler main = new Handler(Looper.getMainLooper());
    private int pendingPermsCb = -1;
    private boolean started = false;
    private ContentObserver smsObserver;

    private WebView web;
    private int pendingContactsCb = -1;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(isDarkMode() ? Color.rgb(11, 18, 32) : Color.rgb(248, 250, 252));
        applyBars(isDarkMode() ? "#0b1220" : "#f8fafc", !isDarkMode());

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setWebViewClient(new WebViewClient() {
            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !url.startsWith("file:///android_asset/");
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                deliverOpen();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        for (String r : request.getResources()) {
                            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) {
                                if (granted(Manifest.permission.CAMERA)) {
                                    request.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                                } else {
                                    pendingCamReq = request;
                                    requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
                                }
                                return;
                            }
                        }
                        request.deny();
                    }
                });
            }
        });
        pendingOpen = getIntent() == null ? null : getIntent().getStringExtra("open");
        web.addJavascriptInterface(new Bridge(), "NsmsNative");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html" + (callPage() ? "#call" : ""));
        if (callPage()) return;
        takeDial(getIntent());
        Updater.schedule(this);
        registerSmsObserver();
        SipService.onChange = sipChanged;
        InboxJob.onNew = inboxNew;
        SipService.apply(this);
    }

    /** صفحه تماس (CallActivity) همین رابط کاربری را فقط با بخش تماس نشان می‌دهد */
    boolean callPage() { return false; }

    void js(String code) { if (pageReady) web.evaluateJavascript(code, null); }

    private String pendingDial;
    private boolean pendingCalls;
    private int pendingBookCb = -1;

    /** لمس یک شماره در برنامه‌های دیگر: در شماره‌گیر نوشته شود، بدون گرفتن */
    private void takeDial(Intent i) {
        if (i != null && Intent.ACTION_VIEW.equals(i.getAction()) && "vnd.android.cursor.dir/calls".equals(i.getType())) { pendingCalls = true; deliverOpen(); return; }
        if (i == null || !Intent.ACTION_DIAL.equals(i.getAction())) return;
        String n = i.getData() == null || !"tel".equals(i.getData().getScheme()) ? "" : String.valueOf(i.getData().getSchemeSpecificPart()).replaceAll("[^0-9+*#]", "");
        pendingDial = n.length() > 20 ? "" : n;
        deliverOpen();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!callPage()) takeDial(intent);
        String key = intent == null ? null : intent.getStringExtra("open");
        if (key != null) { pendingOpen = key; deliverOpen(); }
    }

    private final Runnable inboxNew = new Runnable() {
        @Override
        public void run() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() { if (pageReady) web.evaluateJavascript("window.__nsms && window.__nsms.inboxNew && window.__nsms.inboxNew()", null); }
            });
        }
    };

    /** باز کردن گفتگوی اعلان لمس‌شده */
    private void deliverOpen() {
        if (pageReady && pendingCalls) { pendingCalls = false; js("window.__nsms && window.__nsms.calls && window.__nsms.calls()"); }
        if (pageReady && pendingDial != null) { js("window.__nsms && window.__nsms.dial && window.__nsms.dial(" + JSONObject.quote(pendingDial) + ")"); pendingDial = null; }
        if (!pageReady || pendingOpen == null) return;
        String key = pendingOpen;
        pendingOpen = null;
        web.evaluateJavascript("window.__nsms && window.__nsms.open && window.__nsms.open(" + JSONObject.quote(key) + ")", null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (callPage()) return;
        foreground = true;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancelAll();
        PhoneService.refresh();
        if (started) web.evaluateJavascript("window.__nsms && window.__nsms.resumed()", null);
        started = true;
        registerSmsObserver();
    }

    @Override
    protected void onDestroy() {
        if (smsObserver != null) getContentResolver().unregisterContentObserver(smsObserver);
        if (SipService.onChange == sipChanged) SipService.onChange = null;
        if (InboxJob.onNew == inboxNew) InboxJob.onNew = null;
        super.onDestroy();
    }

    private boolean granted(String p) {
        return Build.VERSION.SDK_INT < 23 || checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    /** با هر تغییر در پایگاه پیامک گوشی (پیامک جدید، ارسال شده) رابط کاربری به‌روز می‌شود. */
    private void registerSmsObserver() {
        if (smsObserver != null || !granted(Manifest.permission.READ_SMS)) return;
        final Runnable notifyJs = new Runnable() {
            @Override
            public void run() {
                web.evaluateJavascript("window.__nsms && window.__nsms.smsChanged()", null);
            }
        };
        smsObserver = new ContentObserver(main) {
            @Override
            public void onChange(boolean selfChange) {
                main.removeCallbacks(notifyJs);
                main.postDelayed(notifyJs, 700);
            }
        };
        try {
            getContentResolver().registerContentObserver(SMS_URI, true, smsObserver);
        } catch (Exception e) {
            smsObserver = null;
        }
    }

    private boolean notifGranted() {
        return Build.VERSION.SDK_INT < 33 || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
    }

    /** کلید گفتگو مثل keyOf در app.js: موبایل ایران به شکل 09xxxxxxxxx */
    static String threadKey(String addr) {
        String p = addr == null ? "" : addr.replaceAll("[\\s\\-()]", "");
        if (p.startsWith("+")) p = p.substring(1);
        if (p.startsWith("0098")) p = p.substring(2);
        if (p.matches("98\\d{10}")) return "0" + p.substring(2);
        if (p.matches("9\\d{9}")) return "0" + p;
        return p;
    }

    static String prettyPhone(String key) {
        String k = key.matches("09\\d{9}") ? key.substring(0, 4) + " " + key.substring(4, 7) + " " + key.substring(7) : key;
        return "\u2066" + k + "\u2069";
    }

    private static String nameKey = "", nameHit = "";
    private static long nameAt;

    /** نام مخاطب گوشی، یا خود شماره؛ مثل فهرست گفتگوها، پس 0912 و +98912 یکی حساب می‌شوند */
    static synchronized String contactName(Context ctx, String number) {
        String key = threadKey(number);
        if (key.isEmpty() || !key.matches("\\d+") || !has(ctx, Manifest.permission.READ_CONTACTS)) return prettyPhone(key);
        long now = android.os.SystemClock.elapsedRealtime();
        if (!key.equals(nameKey) || now - nameAt > 60000) {
            String hit = "";
            Cursor c = null;
            try {
                c = ctx.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null);
                while (c != null && hit.isEmpty() && c.moveToNext())
                    if (key.equals(threadKey(c.getString(1))) && c.getString(0) != null) hit = c.getString(0).trim();
            } catch (Exception ignored) {
            } finally { if (c != null) c.close(); }
            nameKey = key; nameHit = hit; nameAt = now;
        }
        return nameHit.isEmpty() ? prettyPhone(key) : nameHit;
    }

    private String simInfoJson() { return simInfoJson(this); }

    private static boolean has(Context ctx, String p) {
        return Build.VERSION.SDK_INT < 23 || ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    static String simInfoJson(Context ctx) {
        try {
            JSONObject perm = new JSONObject()
                    .put("sms", has(ctx, Manifest.permission.READ_SMS))
                    .put("send", has(ctx, Manifest.permission.SEND_SMS))
                    .put("phone", has(ctx, Manifest.permission.READ_PHONE_STATE))
                    .put("contacts", has(ctx, Manifest.permission.READ_CONTACTS))
                    .put("call", Telephony.canCall(ctx))
                    .put("phoneApp", Telephony.phoneApp(ctx));
            JSONArray sims = new JSONArray();
            if (Build.VERSION.SDK_INT < 22) { // فهرست سیم‌کارت‌ها در این نسخه وجود ندارد
                sims.put(new JSONObject().put("subId", -1).put("slot", 0).put("carrier", ""));
            } else if (has(ctx, Manifest.permission.READ_PHONE_STATE)) {
                try {
                    List<SubscriptionInfo> list = SubscriptionManager.from(ctx).getActiveSubscriptionInfoList();
                    if (list != null) {
                        for (SubscriptionInfo si : list) {
                            CharSequence carrier = si.getCarrierName();
                            if (carrier == null || carrier.length() == 0) carrier = si.getDisplayName();
                            sims.put(new JSONObject()
                                    .put("subId", si.getSubscriptionId())
                                    .put("slot", si.getSimSlotIndex())
                                    .put("carrier", carrier == null ? "" : carrier.toString()));
                        }
                    }
                } catch (Exception ignored) { }
            }
            return new JSONObject().put("perm", perm).put("sims", sims).toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.__nsms && window.__nsms.back()", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String v) {
                if (!"\"true\"".equals(v)) finish();
            }
        });
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        web.evaluateJavascript("window.__nsms && window.__nsms.theme()", null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        foreground = false;
        web.evaluateJavascript("window.dispatchEvent(new Event('pagehide'))", null);
    }

    private boolean batteryFree() {
        if (Build.VERSION.SDK_INT < 23) return true;
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private boolean isDarkMode() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private void applyBars(String color, boolean lightIcons) {
        try {
            int c = Color.parseColor(color);
            Window w = getWindow();
            w.setStatusBarColor(c);
            w.setNavigationBarColor(c);
            int flags = 0;
            if (lightIcons && Build.VERSION.SDK_INT >= 23) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (lightIcons && Build.VERSION.SDK_INT >= 26) flags |= 0x10; // SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            w.getDecorView().setSystemUiVisibility(flags);
        } catch (Exception ignored) { }
    }

    private void resolve(final int id, final String json) {
        web.post(new Runnable() {
            @Override
            public void run() {
                web.evaluateJavascript("window.__nsms.resolve(" + id + "," + JSONObject.quote(json) + ")", null);
            }
        });
    }

    // ------------------------------------------------------------ contacts

    private boolean hasContactsPermission() {
        return Build.VERSION.SDK_INT < 23
                || checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    private void deliverContacts(final int id) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                JSONArray list = new JSONArray();
                Cursor c = null;
                try {
                    c = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                                    ContactsContract.CommonDataKinds.Phone.NUMBER},
                            null, null, null);
                    if (c != null) {
                        while (c.moveToNext()) {
                            list.put(new JSONObject().put("name", c.getString(0)).put("phone", c.getString(1)));
                        }
                    }
                    resolve(id, new JSONObject().put("list", list).toString());
                } catch (Exception e) {
                    resolve(id, "{\"list\":[]}");
                } finally {
                    if (c != null) c.close();
                }
            }
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == REQ_CAMERA) {
            boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
            if (pendingCamReq != null) {
                if (ok) pendingCamReq.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                else pendingCamReq.deny();
                pendingCamReq = null;
            }
            if (pendingCamCb >= 0) { resolve(pendingCamCb, "{\"granted\":" + ok + "}"); pendingCamCb = -1; }
            return;
        }
        if (code == REQ_MIC) {
            if (pendingMicCb >= 0) resolve(pendingMicCb, "{\"granted\":" + granted(Manifest.permission.RECORD_AUDIO) + "}");
            pendingMicCb = -1;
            return;
        }
        if (code == REQ_BOOK) {
            if (pendingBookCb >= 0) resolve(pendingBookCb, simInfoJson());
            pendingBookCb = -1;
            return;
        }
        if (code == REQ_NOTIF) {
            if (pendingNotifCb >= 0) resolve(pendingNotifCb, "{\"granted\":" + notifGranted() + "}");
            pendingNotifCb = -1;
            return;
        }
        if (code == REQ_SMS) {
            registerSmsObserver();
            if (pendingPermsCb >= 0) resolve(pendingPermsCb, simInfoJson());
            pendingPermsCb = -1;
            return;
        }
        if (code != REQ_CONTACTS || pendingContactsCb < 0) return;
        int id = pendingContactsCb;
        pendingContactsCb = -1;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) deliverContacts(id);
        else resolve(id, "{\"denied\":true}");
    }

    // ------------------------------------------------------------ JS bridge

    private class Bridge {

        @JavascriptInterface
        public boolean isDark() {
            return isDarkMode();
        }

        @JavascriptInterface
        public void setBars(final String color, final boolean lightIcons) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() { applyBars(color, lightIcons); }
            });
        }

        @JavascriptInterface
        public void copy(String text) {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("sms", text));
        }

        @JavascriptInterface
        public String paste() {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData d = cm == null ? null : cm.getPrimaryClip();
                CharSequence t = d == null || d.getItemCount() == 0 ? null : d.getItemAt(0).getText();
                return t == null ? "" : t.subSequence(0, Math.min(t.length(), 2000)).toString();
            } catch (Exception e) { return ""; }
        }

        @JavascriptInterface
        public void vibrate() {
            web.post(new Runnable() {
                @Override
                public void run() { web.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); }
            });
        }

        @JavascriptInterface
        public void contacts(final boolean ask, final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (hasContactsPermission()) {
                        deliverContacts(id);
                    } else if (ask && Build.VERSION.SDK_INT >= 23) {
                        pendingContactsCb = id;
                        requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQ_CONTACTS);
                    } else {
                        resolve(id, "{\"denied\":true}");
                    }
                }
            });
        }

        @JavascriptInterface
        public void simInfo(final int id) {
            resolve(id, simInfoJson());
        }

        @JavascriptInterface
        public void requestPerms(final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (Build.VERSION.SDK_INT < 23) { resolve(id, simInfoJson()); return; }
                    pendingPermsCb = id;
                    requestPermissions(new String[]{
                            Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS,
                            Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CONTACTS,
                            Manifest.permission.CALL_PHONE}, REQ_SMS);
                }
            });
        }

        @JavascriptInterface
        public void openAppSettings() {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
            } catch (Exception ignored) { }
        }

        /** خواندن آخرین پیامک‌های گوشی (ورودی و خروجی هر دو سیم‌کارت) */
        @JavascriptInterface
        public void loadSms(final int limit, final int id) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    JSONArray list = new JSONArray();
                    Cursor c = null;
                    try {
                        if (granted(Manifest.permission.READ_SMS)) {
                            c = getContentResolver().query(SMS_URI, null, null, null, "date DESC");
                        }
                        if (c != null) {
                            int iId = c.getColumnIndex("_id"), iAddr = c.getColumnIndex("address"),
                                    iBody = c.getColumnIndex("body"), iDate = c.getColumnIndex("date"),
                                    iType = c.getColumnIndex("type"), iSub = c.getColumnIndex("sub_id");
                            if (iSub < 0) iSub = c.getColumnIndex("subscription_id");
                            if (iSub < 0) iSub = c.getColumnIndex("sim_id");
                            int iSlot = c.getColumnIndex("phone_id");
                            if (iSlot < 0) iSlot = c.getColumnIndex("sim_slot");
                            int n = 0;
                            while (c.moveToNext() && n++ < limit) {
                                String addr = c.getString(iAddr);
                                if (addr == null || addr.isEmpty()) continue;
                                JSONObject o = new JSONObject()
                                        .put("id", c.getLong(iId))
                                        .put("addr", addr)
                                        .put("body", c.getString(iBody))
                                        .put("ts", c.getLong(iDate))
                                        .put("type", c.getInt(iType))
                                        .put("sub", iSub >= 0 ? c.getInt(iSub) : -1)
                                        .put("slot", iSlot >= 0 ? c.getInt(iSlot) : -1);
                                list.put(o);
                            }
                        }
                        resolve(id, new JSONObject().put("list", list).toString());
                    } catch (Exception e) {
                        resolve(id, "{\"list\":[],\"error\":" + JSONObject.quote(String.valueOf(e.getMessage())) + "}");
                    } finally {
                        if (c != null) c.close();
                    }
                }
            }).start();
        }

        /** ارسال پیامک با سیم‌کارت مشخص؛ نتیجه پس از تأیید شبکه برگردانده می‌شود */
        @JavascriptInterface
        public void sendSim(final int subId, final String dest, final String text, final int id) {
            if (!granted(Manifest.permission.SEND_SMS)) { resolve(id, "{\"ok\":false,\"code\":-101}"); return; }
            SmsSender.send(MainActivity.this, subId, dest, text, new SmsSender.Callback() {
                @Override
                public void done(int code, String error) {
                    resolve(id, "{\"ok\":" + (code == 0) + ",\"code\":" + code
                            + (error == null ? "" : ",\"error\":" + JSONObject.quote(error)) + "}");
                }
            });
        }

        // ---- گوشی دیگر (Link / GatewayService)

        @JavascriptInterface
        public void setLinkConfig(final String json) {
            new Thread(new Runnable() {
                @Override
                public void run() { Link.configure(MainActivity.this, json); }
            }).start();
        }

        /** {id, code, model, status, battery} ؛ renew کد اتصال تازه می‌سازد */
        @JavascriptInterface
        public void linkInfo(final boolean renew, final int id) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        String code = Link.ownCode(MainActivity.this, renew);
                        if (renew) GatewayService.apply(MainActivity.this);
                        resolve(id, new JSONObject().put("id", Link.deviceId(MainActivity.this)).put("code", code)
                                .put("model", Build.MODEL).put("status", GatewayService.status)
                                .put("battery", batteryFree()).toString());
                    } catch (Exception e) { resolve(id, "{}"); }
                }
            }).start();
        }

        /** op: devices | messages | send */
        @JavascriptInterface
        public void linkCall(final String op, final String json, final int id) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        JSONObject b = new JSONObject(json);
                        JSONObject r = "devices".equals(op) ? Link.devices(MainActivity.this)
                                : "messages".equals(op) ? Link.messages(MainActivity.this, b.getString("device"), b.optLong("after"))
                                : "send".equals(op) ? Link.send(MainActivity.this, b)
                                : Link.callOp(MainActivity.this, op, b);
                        resolve(id, r.toString());
                    } catch (Exception e) {
                        resolve(id, "{\"error\":" + JSONObject.quote(String.valueOf(e.getMessage())) + "}");
                    }
                }
            }).start();
        }

        @JavascriptInterface
        public void linkSeen(String device, String last) {
            try { Link.markSeen(MainActivity.this, device, Long.parseLong(last)); } catch (Exception ignored) { }
        }

        /** تماس با سیم‌کارت همین گوشی (گوشی دیگر از راه linkCall استفاده می‌کند) */
        @JavascriptInterface
        public void placeCall(final int sub, final String dest, final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() { resolve(id, "{\"code\":" + Telephony.placeCall(MainActivity.this, sub, dest) + "}"); }
            });
        }

        @JavascriptInterface
        public void callState(final int id) { resolve(id, Telephony.state(MainActivity.this).toString()); }

        /** کنترل تماس سیم‌کارت همین گوشی (اسپیکر/بلوتوث/گوشی/بی‌صدا/قطع) */
        @JavascriptInterface
        public void callControl(final String action, final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    // گفتگوی سه‌نفره فقط از همین گوشی؛ گوشی‌های دیگر از Telephony.control می‌آیند و به آن راه ندارند
                    boolean ok = action.startsWith("conf:") ? "active".equals(Telephony.simState(MainActivity.this).optString("state")) && SipService.conf(action.substring(5))
                            : Telephony.control(MainActivity.this, action);
                    resolve(id, "{\"ok\":" + ok + "}");
                }
            });
        }

        // ---- خط SIP (SipService)

        @JavascriptInterface
        public void sipInfo(final int id) { SimBridge.check(MainActivity.this); resolve(id, SipService.info(MainActivity.this).toString()); }

        @JavascriptInterface
        public void voicemail(final String op, final String arg, final int id) {
            new Thread(new Runnable() { @Override public void run() { resolve(id, VoiceMail.run(MainActivity.this, op, arg)); } }, "voicemail").start();
        }

        @JavascriptInterface
        public void sipRoom(final String op, final String arg, final int id) {
            new Thread(new Runnable() { @Override public void run() { resolve(id, SipService.room(MainActivity.this, op, arg)); } }, "sip-room").start();
        }

        @JavascriptInterface
        public void sipContacts(final int id) {
            new Thread(new Runnable() { @Override public void run() { resolve(id, SipService.contacts(MainActivity.this)); } }, "sip-contacts").start();
        }

        @JavascriptInterface
        public void bridgeSetup() {
            runOnUiThread(new Runnable() { @Override public void run() { SelfAdb.setup(MainActivity.this); } });
        }

        /** {enabled, host, port, user, pass}؛ رمز فقط در تنظیمات خصوصی اپ می‌ماند و به صفحه برنمی‌گردد */
        @JavascriptInterface
        public void sipConfig(final String json, final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    SipService.configure(MainActivity.this, json);
                    resolve(id, SipService.info(MainActivity.this).toString());
                }
            });
        }

        @JavascriptInterface
        public void sipCall(final String number, final String line, final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() { resolve(id, "{\"ok\":" + SipService.call(number, line) + "}"); }
            });
        }

        @JavascriptInterface
        public void sipControl(final String action, final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() { resolve(id, "{\"ok\":" + SipService.control(action) + "}"); }
            });
        }

        /** اجازه میکروفون برای تماس SIP */
        @JavascriptInterface
        public void requestMic(final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (granted(Manifest.permission.RECORD_AUDIO)) { resolve(id, "{\"granted\":true}"); return; }
                    pendingMicCb = id;
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                }
            });
        }

        /** اجازه دوربین برای اسکن کد QR */
        @JavascriptInterface
        public void requestCamera(final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (granted(Manifest.permission.CAMERA)) { resolve(id, "{\"granted\":true}"); return; }
                    pendingCamCb = id;
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
                }
            });
        }

        /** مخاطبین، گزارش تماس، مسدودها، کدها؛ نگاه کنید به PhoneBook.run */
        @JavascriptInterface
        public void book(final String op, final String json, final int id) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    JSONObject a;
                    try { a = new JSONObject(json); } catch (Exception e) { a = new JSONObject(); }
                    resolve(id, PhoneBook.run(MainActivity.this, op, a).toString());
                }
            }, "book").start();
        }

        /** صفحه‌ای از خود اندروید: ویرایش مخاطب، صدای زنگ، تنظیمات اپراتور… */
        @JavascriptInterface
        public void bookScreen(final String what, final String json, final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    boolean ok = false;
                    try { Intent i = PhoneBook.screen(MainActivity.this, what, new JSONObject(json)); if (i != null) { startActivity(i); ok = true; } } catch (Exception ignored) { }
                    resolve(id, "{\"ok\":" + ok + "}");
                }
            });
        }

        @JavascriptInterface
        public void requestBook(final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (Build.VERSION.SDK_INT < 23) { resolve(id, simInfoJson()); return; }
                    pendingBookCb = id;
                    requestPermissions(new String[]{Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG,
                            Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, REQ_BOOK);
                }
            });
        }

        /** صدای کلید شماره‌گیر، مگر در حالت بی‌صدا */
        @JavascriptInterface
        public void keyTone(String k) {
            int n = k.length() == 1 ? "0123456789*#".indexOf(k) : -1;
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (n < 0 || am == null || am.getRingerMode() != android.media.AudioManager.RINGER_MODE_NORMAL) return;
            synchronized (this) {
                try {
                    if (tone == null) tone = new android.media.ToneGenerator(android.media.AudioManager.STREAM_DTMF, 60);
                    tone.startTone(n, 120);      // TONE_DTMF_0…9، S و P پشت سر هم‌اند
                } catch (Exception ignored) { }
            }
        }
        private android.media.ToneGenerator tone;

        /** پرسش سیستم برای «برنامه تلفن پیش‌فرض» */
        @JavascriptInterface
        public void requestPhoneApp() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (Build.VERSION.SDK_INT >= 29) {
                            android.app.role.RoleManager rm = getSystemService(android.app.role.RoleManager.class);
                            startActivityForResult(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_DIALER), 20);
                        } else startActivity(new Intent("android.telecom.action.CHANGE_DEFAULT_DIALER").putExtra("android.telecom.extra.CHANGE_DEFAULT_DIALER_PACKAGE_NAME", getPackageName()));
                    } catch (Exception ignored) { }
                }
            });
        }

        /** تماس دوم: شماره‌گیر باز شود و تماس فعلی بماند */
        @JavascriptInterface
        public void addCall() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    // روی قفل صفحه اول باید باز شود؛ شماره‌گیر کنار پیام‌هاست
                    try { startActivity(new Intent(Intent.ACTION_DIAL).setClass(MainActivity.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
                }
            });
        }

        /** صفحه تماس کنار برود، تماس ادامه دارد */
        @JavascriptInterface
        public void hideCall() { runOnUiThread(new Runnable() { @Override public void run() { if (callPage()) moveTaskToBack(true); } }); }

        @JavascriptInterface
        public void askBattery() {
            if (batteryFree()) return;
            try {
                startActivity(new Intent("android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
                        Uri.fromParts("package", getPackageName(), null)));
            } catch (Exception ignored) { }
        }

        /** خط API روی سرور nsms-inbox؛ op = messages یا send. خروجی: {http, body} یا {error} */
        @JavascriptInterface
        public void api(final String baseUrl, final String key, final String op, final String body, final int id) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    boolean ok = baseUrl.matches("https?://.*") && op.matches("[a-z]+");
                    resolve(id, ok ? apiCall(baseUrl, key, op, body) : "{\"error\":\"bad url\"}");
                }
            }).start();
        }

        /** تنظیمات دریافت پس‌زمینه: {enabled, svcUrl, svcKey, after} */
        @JavascriptInterface
        public void setInboxConfig(String json) {
            InboxJob.configure(MainActivity.this, json);
        }

        @JavascriptInterface
        public boolean notifAllowed() {
            return notifGranted();
        }

        @JavascriptInterface
        public void requestNotifPerm(final int id) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    InboxJob.ensureChannel(MainActivity.this);
                    if (notifGranted()) { resolve(id, "{\"granted\":true}"); return; }
                    pendingNotifCb = id;
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);
                }
            });
        }
    }

    static String apiCall(String baseUrl, String key, String op, String body) {
        return postJson(baseUrl.replaceAll("/+$", "") + "/api/" + op, body, new String[][]{{"Authorization", "Bearer " + key}});
    }

    /** POST JSON؛ خروجی: {http, body} یا {error} */
    static String postJson(String url, String body, String[][] headers) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(25000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json");
            for (String[] h : headers) conn.setRequestProperty(h[0], h[1]);
            OutputStream os = conn.getOutputStream();
            os.write(body.getBytes("UTF-8"));
            os.close();

            int http = conn.getResponseCode();
            InputStream is = http < 400 ? conn.getInputStream() : conn.getErrorStream();
            String text = "";
            if (is != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                is.close();
                text = bos.toString("UTF-8");
            }
            return new JSONObject().put("http", http).put("body", text).toString();
        } catch (Exception e) {
            return "{\"error\":" + JSONObject.quote(String.valueOf(e.getMessage())) + "}";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
