package ir.nsms.app;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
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

    private static final String API_URL = "https://navaphone.com/sms/api/v2/send/pattern";
    private static final int REQ_CONTACTS = 7;

    private WebView web;
    private int pendingContactsCb = -1;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(isDarkMode() ? Color.rgb(14, 16, 22) : Color.rgb(246, 247, 251));
        applyBars(isDarkMode() ? "#0e1016" : "#f6f7fb", !isDarkMode());

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setWebViewClient(new WebViewClient() {
            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !url.startsWith("file:///android_asset/");
            }
        });
        web.addJavascriptInterface(new Bridge(), "NsmsNative");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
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
        web.evaluateJavascript("window.dispatchEvent(new Event('pagehide'))", null);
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

        /** ارسال درخواست به وب‌سرویس؛ خروجی: {http, body} یا {error} */
        @JavascriptInterface
        public void send(final String body, final String auth, final int id) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    HttpURLConnection conn = null;
                    try {
                        conn = (HttpURLConnection) new URL(API_URL).openConnection();
                        conn.setRequestMethod("POST");
                        conn.setConnectTimeout(15000);
                        conn.setReadTimeout(25000);
                        conn.setDoOutput(true);
                        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                        conn.setRequestProperty("Accept", "application/json");
                        conn.setRequestProperty("Authorization", auth);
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
                        resolve(id, new JSONObject().put("http", http).put("body", text).toString());
                    } catch (Exception e) {
                        resolve(id, "{\"error\":" + JSONObject.quote(String.valueOf(e.getMessage())) + "}");
                    } finally {
                        if (conn != null) conn.disconnect();
                    }
                }
            }).start();
        }
    }
}
