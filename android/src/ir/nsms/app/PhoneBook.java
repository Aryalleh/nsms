// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.Manifest;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.BlockedNumberContract.BlockedNumbers;
import android.provider.CallLog.Calls;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.Settings;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.telephony.TelephonyManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/** مخاطبین، گزارش تماس، شماره‌های مسدود و تنظیمات تماس برای رابط کاربری. تماس‌های SIP در گزارش سیستم نیستند و همین‌جا نگه داشته می‌شوند. */
final class PhoneBook {
    static final String PREFS = "phone";
    private static final int MAX_LOG = 1000, MAX_SIP = 300;

    private PhoneBook() { }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** همه درخواست‌های این بخش؛ خارج از نخ اصلی */
    static JSONObject run(Context c, String op, JSONObject a) {
        try {
            switch (op) {
                case "people": return people(c);
                case "log": return log(c);
                case "logSeen": seen(c); return ok(true);
                case "logDelete": return ok(delete(c, a));
                case "star": return ok(star(c, a.getLong("id"), a.getBoolean("on")));
                case "remove": return ok(Telephony.has(c, Manifest.permission.WRITE_CONTACTS) && c.getContentResolver().delete(person(a), null, null) > 0);
                case "blocked": return blocked(c);
                case "block": return ok(block(c, a.getString("number"), a.getBoolean("on")));
                case "update": return Updater.check(c, a.optBoolean("install"), true);
                case "prefs": return prefsJson(c, a);
                case "code": return new JSONObject().put("code", code(c, a.optInt("sub", -1), a.getString("code")));
                default: return ok(false);
            }
        } catch (Exception e) {
            try { return ok(false).put("error", String.valueOf(e.getMessage())); } catch (Exception x) { return new JSONObject(); }
        }
    }

    private static JSONObject ok(boolean v) throws Exception { return new JSONObject().put("ok", v); }

    // ---------------------------------------------------------------- مخاطبین

    private static JSONObject people(Context c) throws Exception {
        if (!Telephony.has(c, Manifest.permission.READ_CONTACTS)) return new JSONObject().put("denied", true);
        Map<Long, JSONObject> m = new LinkedHashMap<>();
        Cursor q = c.getContentResolver().query(Phone.CONTENT_URI, new String[]{Phone.CONTACT_ID, Phone.LOOKUP_KEY, Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.STARRED}, null, null, null);
        if (q != null) try {
            while (q.moveToNext()) {
                JSONObject p = m.get(q.getLong(0));
                if (p == null) {
                    p = new JSONObject().put("id", q.getLong(0)).put("key", q.getString(1)).put("name", q.getString(2) == null ? "" : q.getString(2).trim())
                            .put("star", q.getInt(6) == 1).put("numbers", new JSONArray());
                    m.put(q.getLong(0), p);
                }
                if (q.getString(3) != null) p.getJSONArray("numbers").put(new JSONObject().put("n", q.getString(3)).put("type", q.getInt(4)).put("label", q.getString(5) == null ? "" : q.getString(5)));
            }
        } finally { q.close(); }
        return new JSONObject().put("list", new JSONArray(m.values()));
    }

    private static Uri person(JSONObject a) throws Exception { return ContactsContract.Contacts.getLookupUri(a.getLong("id"), a.getString("key")); }

    private static boolean star(Context c, long id, boolean on) {
        if (!Telephony.has(c, Manifest.permission.WRITE_CONTACTS)) return false;
        ContentValues v = new ContentValues();
        v.put(ContactsContract.Contacts.STARRED, on ? 1 : 0);
        return c.getContentResolver().update(ContactsContract.Contacts.CONTENT_URI, v, "_id=?", new String[]{String.valueOf(id)}) > 0;
    }

    // ---------------------------------------------------------------- گزارش تماس

    private static JSONObject log(Context c) throws Exception {
        JSONArray l = new JSONArray();
        boolean can = Telephony.has(c, Manifest.permission.READ_CALL_LOG);
        if (can) {
            Cursor q = c.getContentResolver().query(Calls.CONTENT_URI, new String[]{Calls._ID, Calls.NUMBER, Calls.TYPE, Calls.DATE, Calls.DURATION, Calls.PHONE_ACCOUNT_ID}, null, null, Calls.DATE + " DESC");
            if (q != null) try {
                while (q.moveToNext() && l.length() < MAX_LOG)
                    l.put(new JSONObject().put("id", q.getLong(0)).put("n", q.getString(1) == null ? "" : q.getString(1)).put("t", q.getInt(2))
                            .put("d", q.getLong(3)).put("s", q.getLong(4)).put("sub", q.getString(5) == null ? "" : q.getString(5)));
            } finally { q.close(); }
        }
        return new JSONObject().put("denied", !can).put("list", l).put("sip", new JSONArray(prefs(c).getString("sip", "[]")));
    }

    /** یک تماس SIP که تمام شد؛ t مثل CallLog: ۱ ورودی، ۲ خروجی، ۳ بی‌پاسخ، ۵ ردشده */
    static synchronized void sip(Context c, String number, int t, long date, long seconds) {
        try {
            JSONArray old = new JSONArray(prefs(c).getString("sip", "[]")), l = new JSONArray();
            l.put(new JSONObject().put("n", number).put("t", t).put("d", date).put("s", seconds));
            for (int i = 0; i < old.length() && i < MAX_SIP - 1; i++) l.put(old.get(i));
            prefs(c).edit().putString("sip", l.toString()).apply();
        } catch (Exception ignored) { }
    }

    private static void seen(Context c) {
        if (Telephony.has(c, Manifest.permission.WRITE_CALL_LOG)) {
            ContentValues v = new ContentValues();
            v.put(Calls.NEW, 0);
            v.put(Calls.IS_READ, 1);
            c.getContentResolver().update(Calls.CONTENT_URI, v, Calls.NEW + "=1 AND " + Calls.TYPE + "=" + Calls.MISSED_TYPE, null);
        }
        if (Telephony.phoneApp(c)) ((TelecomManager) c.getSystemService(Context.TELECOM_SERVICE)).cancelMissedCallsNotification();
    }

    /** a = {ids:[...], sip:[زمان‌ها]} یا {all:true} */
    private static synchronized boolean delete(Context c, JSONObject a) throws Exception {
        boolean all = a.optBoolean("all", false), can = Telephony.has(c, Manifest.permission.WRITE_CALL_LOG);
        JSONArray ids = a.optJSONArray("ids"), sip = a.optJSONArray("sip");
        if (all && can) c.getContentResolver().delete(Calls.CONTENT_URI, null, null);
        else for (int i = 0; can && ids != null && i < ids.length(); i++) c.getContentResolver().delete(Calls.CONTENT_URI, Calls._ID + "=?", new String[]{String.valueOf(ids.getLong(i))});
        String gone = sip == null ? "" : sip.toString().replace('[', ',').replace(']', ',');
        JSONArray old = new JSONArray(prefs(c).getString("sip", "[]")), l = new JSONArray();
        for (int i = 0; !all && i < old.length(); i++) if (!gone.contains("," + old.getJSONObject(i).getLong("d") + ",")) l.put(old.get(i));
        prefs(c).edit().putString("sip", l.toString()).apply();
        return can || (!all && (ids == null || ids.length() == 0));
    }

    // ---------------------------------------------------------------- مسدودها (فقط وقتی nsms برنامه تلفن است)

    private static JSONObject blocked(Context c) throws Exception {
        JSONArray l = new JSONArray();
        if (Build.VERSION.SDK_INT < 24 || !Telephony.phoneApp(c)) return new JSONObject().put("denied", true).put("list", l);
        Cursor q = c.getContentResolver().query(BlockedNumbers.CONTENT_URI, new String[]{BlockedNumbers.COLUMN_ORIGINAL_NUMBER}, null, null, null);
        if (q != null) try { while (q.moveToNext()) if (q.getString(0) != null) l.put(q.getString(0)); } finally { q.close(); }
        return new JSONObject().put("list", l);
    }

    private static boolean block(Context c, String n, boolean on) {
        if (Build.VERSION.SDK_INT < 24 || !Telephony.phoneApp(c) || !n.matches("\\+?[0-9*#]{2,20}")) return false;
        if (on) {
            ContentValues v = new ContentValues();
            v.put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, n);
            return c.getContentResolver().insert(BlockedNumbers.CONTENT_URI, v) != null;
        }
        return android.provider.BlockedNumberContract.unblock(c, n) > 0;
    }

    // ---------------------------------------------------------------- تنظیمات

    /** کلیدهای داده‌شده را می‌نویسد و وضعیت کامل را برمی‌گرداند */
    private static JSONObject prefsJson(Context c, JSONObject a) throws Exception {
        SharedPreferences.Editor e = prefs(c).edit();
        for (String k : new String[]{"rejectHidden", "silenceUnknown", "autoUpdate"}) if (a.has(k)) e.putBoolean(k, a.getBoolean(k));
        e.apply();
        boolean full = Build.VERSION.SDK_INT < 34
                || ((android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).canUseFullScreenIntent();
        return new JSONObject().put("rejectHidden", prefs(c).getBoolean("rejectHidden", false)).put("silenceUnknown", prefs(c).getBoolean("silenceUnknown", false))
                .put("autoUpdate", prefs(c).getBoolean("autoUpdate", true)).put("phoneApp", Telephony.phoneApp(c)).put("fullScreen", full)
                .put("version", c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName).put("helper", SimBridge.alive(c));
    }

    /**
     * کد اپراتور مثل ‎*140#‎ یا ‎**21*…#‎، فقط با لمس کاربر روی همین گوشی. عمداً از Telephony.placeCall جداست:
     * آن مسیر از گوشی‌های دیگر و کاربران VoIP هم می‌آید و نباید بتواند انتقال تماس یا اعتبار سیم را عوض کند.
     */
    private static int code(Context c, int sub, String code) {
        if (!code.matches("[*#][0-9*#+]{1,60}")) return -1;
        if (!Telephony.canCall(c)) return -2;
        try {
            TelecomManager tm = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
            if ("*#06#".equals(code)) {
                c.startActivity(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return 0;
            }
            if (code.matches("\\*#\\*#[0-9]+#\\*#\\*")) {
                if (Build.VERSION.SDK_INT < 26 || !Telephony.phoneApp(c)) return -3;
                ((TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE)).sendDialerSpecialCode(code.substring(4, code.length() - 4));
                return 0;
            }
            Bundle ex = new Bundle();
            PhoneAccountHandle h = Telephony.handleForSub(c, tm, sub);
            if (h != null) ex.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, h);
            tm.placeCall(Uri.fromParts("tel", code, null), ex);
            return 0;
        } catch (SecurityException e) { return -2; } catch (Exception e) { return -3; }
    }

    /** صفحه‌های خود اندروید */
    static Intent screen(Context c, String what, JSONObject a) throws Exception {
        String pkg = c.getPackageName();
        switch (what) {
            case "new": return new Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI).putExtra(ContactsContract.Intents.Insert.PHONE, a.optString("number", ""));
            case "append": return new Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE).putExtra(ContactsContract.Intents.Insert.PHONE, a.optString("number", ""));
            case "edit": return new Intent(Intent.ACTION_EDIT).setDataAndType(person(a), ContactsContract.Contacts.CONTENT_ITEM_TYPE).putExtra("finishActivityOnSaveCompleted", true);
            case "share": return Intent.createChooser(new Intent(Intent.ACTION_SEND).setType(ContactsContract.Contacts.CONTENT_VCARD_TYPE)
                    .putExtra(Intent.EXTRA_STREAM, Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, a.getString("key"))).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null);
            case "sound": return new Intent(Settings.ACTION_SOUND_SETTINGS);
            case "operator": return new Intent("android.telecom.action.SHOW_CALL_SETTINGS");
            case "sims": return new Intent("android.telecom.action.CHANGE_PHONE_ACCOUNTS");
            case "network": return new Intent(Settings.ACTION_WIRELESS_SETTINGS);
            case "notif": return new Intent("android.settings.APP_NOTIFICATION_SETTINGS").putExtra("android.provider.extra.APP_PACKAGE", pkg);
            case "fullscreen": return new Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", Uri.fromParts("package", pkg, null));
            default: return null;
        }
    }
}
