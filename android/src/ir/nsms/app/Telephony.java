// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * تماس صوتی: شماره‌گیری با سیم‌کارت انتخابی و وضعیت تماس. کنترل کامل خروجی (گوشی/اسپیکر/بلوتوث، قطع) از CallService
 * می‌آید و فقط با اجازه MANAGE_ONGOING_CALLS کار می‌کند؛ وگرنه فقط روشن/خاموش کردن اسپیکر به‌صورت تقریبی ممکن است.
 */
final class Telephony {

    static final AtomicLong REV = new AtomicLong();
    static volatile String dialed = "";
    static volatile String monState = "idle";          // از CallMonitor در GatewayService

    private Telephony() { }

    static boolean has(Context c, String p) {
        return Build.VERSION.SDK_INT < 23 || c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean canCall(Context c) { return Build.VERSION.SDK_INT >= 23 && has(c, Manifest.permission.CALL_PHONE); }

    static PhoneAccountHandle handleForSub(Context c, TelecomManager tm, int sub) {
        try {
            if (sub < 0) return null;
            for (PhoneAccountHandle h : tm.getCallCapablePhoneAccounts())
                if (String.valueOf(sub).equals(h.getId())) return h;
        } catch (Exception ignored) { }
        return null;
    }

    /** 0 = در حال شماره‌گیری؛ منفی = خطا (‑1 شماره بد، ‑2 بدون اجازه تماس، ‑3 خطای دیگر) */
    static int placeCall(Context c, int sub, String dest) {
        if (dest == null || !dest.matches("\\+?[0-9]{2,15}")) return -1;
        if (!canCall(c)) return -2;
        try {
            TelecomManager tm = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
            Bundle ex = new Bundle();
            PhoneAccountHandle h = handleForSub(c, tm, sub);
            if (h != null) ex.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, h);
            dialed = dest;
            REV.incrementAndGet();
            tm.placeCall(Uri.fromParts("tel", dest, null), ex);
            return 0;
        } catch (SecurityException e) { return -2; } catch (Exception e) { return -3; }
    }

    /** وضعیت تماس سیم، همراه وضعیت انتقالش به داخلی‌ها */
    static JSONObject state(Context c) {
        JSONObject s = simState(c);
        try {
            if (s.optBoolean("active") && SimBox.on) s.put("mailbox", true);
            else if (s.optBoolean("active")) s.put("canXfer", "active".equals(s.optString("state")) && SipService.canGive()).put("xfer", SipService.given());
        } catch (Exception ignored) { }
        return s;
    }

    static JSONObject simState(Context c) {
        try {
            if (CallService.self != null) {
                JSONObject s = CallService.state();
                if (s.optBoolean("active")) return s;
            }
            JSONObject o = new JSONObject().put("control", CallService.self != null);
            if ("idle".equals(monState)) return o.put("active", false);
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            boolean spk = am != null && am.isSpeakerphoneOn();
            return o.put("active", true).put("state", "ringing".equals(monState) ? "ringing" : "active")
                    .put("number", dialed).put("route", spk ? "speaker" : "earpiece")
                    .put("routes", new JSONArray().put("earpiece").put("speaker"))
                    .put("muted", am != null && am.isMicrophoneMute()).put("incoming", "ringing".equals(monState));
        } catch (Exception e) {
            try { return new JSONObject().put("active", false); } catch (Exception x) { return new JSONObject(); }
        }
    }

    static boolean control(Context c, String action) {
        if (action.startsWith("transfer:")) {
            JSONObject s = simState(c);
            return "active".equals(s.optString("state")) && SipService.give(action, s.optString("number"));
        }
        if (CallService.self != null) return CallService.control(action);
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            if ("speaker".equals(action)) { am.setSpeakerphoneOn(true); return true; }
            if ("earpiece".equals(action)) { am.setSpeakerphoneOn(false); return true; }
            if ("mute".equals(action)) { am.setMicrophoneMute(true); return true; }
            if ("unmute".equals(action)) { am.setMicrophoneMute(false); return true; }
            return false;    // قطع، پاسخ و بلوتوث فقط با CallService
        } catch (Exception e) { return false; }
    }

    /** اجازه کنترل تماس‌های سیم (MANAGE_ONGOING_CALLS)؛ با آن سیستم هنگام هر تماس CallService را وصل می‌کند */
    static boolean controlled(Context c) {
        if (Build.VERSION.SDK_INT < 31) return false;
        try {
            android.app.AppOpsManager ops = (android.app.AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            return ops.unsafeCheckOpNoThrow("android:manage_ongoing_calls", android.os.Process.myUid(), c.getPackageName()) == android.app.AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) { return false; }
    }

    /** nsms برنامه تلفن پیش‌فرض گوشی است؟ */
    static boolean phoneApp(Context c) {
        if (Build.VERSION.SDK_INT < 23) return false;
        TelecomManager tm = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
        return tm != null && c.getPackageName().equals(tm.getDefaultDialerPackage());
    }

    static boolean inCall() { return CallService.self != null && CallService.state().optBoolean("active"); }

    static JSONObject caps(Context c) {
        try { return new JSONObject().put("call", canCall(c)).put("control", CallService.self != null || controlled(c) || phoneApp(c)); }
        catch (Exception e) { return new JSONObject(); }
    }
}
