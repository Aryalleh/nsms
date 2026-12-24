// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.os.SystemClock;
import android.os.Looper;
import android.os.Handler;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.InCallService;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * این سرویس به ما اجازه می‌دهد خروجی صدا را عوض کنیم (گوشی/اسپیکر/بلوتوث)، بی‌صدا کنیم و تماس را قطع کنیم.
 * سیستم آن را فقط با اجازه MANAGE_ONGOING_CALLS وصل می‌کند (کمک‌کننده صدا یا adb می‌دهد) و صفحه تماس خود گوشی می‌ماند؛ وگرنه self برابر null می‌ماند.
 */
public class CallService extends InCallService {

    static volatile CallService self;
    static volatile Runnable onChange;                 // GatewayService وضعیت را منتشر می‌کند
    private final List<Call> calls = new ArrayList<>();

    private final Call.Callback cb = new Call.Callback() {
        @Override public void onStateChanged(Call c, int s) { changed(); }
        @Override public void onDetailsChanged(Call c, Call.Details d) { changed(); }
    };

    // هر دو سرویس تماس ممکن است هم‌زمان وصل باشند؛ PhoneService مقدم است
    @Override public void onCreate() { super.onCreate(); if (self == null || this instanceof PhoneService) self = this; }
    @Override public void onDestroy() { if (self == this) self = null; super.onDestroy(); }

    @Override public void onCallAdded(Call call) { calls.add(call); call.registerCallback(cb); changed(); }
    @Override public void onCallRemoved(Call call) { call.unregisterCallback(cb); calls.remove(call);
        if (self == this && calls.size() == 1 && calls.get(0).getState() == Call.STATE_HOLDING) calls.get(0).unhold();      // تماس نگه‌داشته‌شده برمی‌گردد
        changed();
    }
    @Override public void onCallAudioStateChanged(CallAudioState s) { changed(); }

    void changed() {
        Telephony.REV.incrementAndGet();
        Runnable r = onChange;
        if (r != null) r.run();
    }

    Call ringing() {
        for (Call c : calls) if (c.getState() == Call.STATE_RINGING) return c;
        return null;
    }

    static String number(Call c) {
        return c == null || c.getDetails() == null || c.getDetails().getHandle() == null ? "" : String.valueOf(c.getDetails().getHandle().getSchemeSpecificPart());
    }

    /** سیم‌هایی که با آن‌ها می‌شود این تماس را گرفت، وقتی سیستم از ما می‌پرسد */
    private List<PhoneAccountHandle> accounts() {
        try { return ((TelecomManager) getSystemService(TELECOM_SERVICE)).getCallCapablePhoneAccounts(); }
        catch (SecurityException e) { return new ArrayList<>(); }
    }

    Call primary() {
        Call active = null, ringing = null, other = null;
        for (Call c : calls) {
            if (c.getParent() != null) continue;      // عضو کنفرانس؛ خود کنفرانس نشان داده می‌شود
            int st = c.getState();
            if (st == Call.STATE_ACTIVE || st == Call.STATE_DIALING || st == Call.STATE_CONNECTING) active = c;
            else if (st == Call.STATE_RINGING) ringing = c;
            else other = c;
        }
        return active != null ? active : ringing != null ? ringing : other;
    }

    static JSONObject state() {
        CallService s = self;
        try {
            if (s == null || s.calls.isEmpty()) return new JSONObject().put("active", false).put("control", s != null);
            Call c = s.primary();
            CallAudioState as = s.getCallAudioState();
            int route = as == null ? CallAudioState.ROUTE_EARPIECE : as.getRoute();
            int mask = as == null ? 0 : as.getSupportedRouteMask();
            JSONArray routes = new JSONArray();
            if ((mask & CallAudioState.ROUTE_EARPIECE) != 0) routes.put("earpiece");
            if ((mask & CallAudioState.ROUTE_SPEAKER) != 0) routes.put("speaker");
            if ((mask & CallAudioState.ROUTE_BLUETOOTH) != 0) routes.put("bluetooth");
            if ((mask & CallAudioState.ROUTE_WIRED_HEADSET) != 0) routes.put("wired");
            String rt = route == CallAudioState.ROUTE_SPEAKER ? "speaker" : route == CallAudioState.ROUTE_BLUETOOTH ? "bluetooth"
                    : route == CallAudioState.ROUTE_WIRED_HEADSET ? "wired" : "earpiece";
            String num = number(c);
            int st = c == null ? Call.STATE_DISCONNECTED : c.getState();
            String sn = st == Call.STATE_SELECT_PHONE_ACCOUNT ? "select" : st == Call.STATE_RINGING ? "ringing" : st == Call.STATE_DIALING || st == Call.STATE_CONNECTING ? "dialing"
                    : st == Call.STATE_HOLDING ? "held" : st == Call.STATE_DISCONNECTED ? "ended" : "active";
            JSONObject o = new JSONObject();
            if (st == Call.STATE_SELECT_PHONE_ACCOUNT) {
                JSONArray l = new JSONArray();
                TelecomManager tm = (TelecomManager) s.getSystemService(TELECOM_SERVICE);
                for (PhoneAccountHandle h : s.accounts()) l.put(tm.getPhoneAccount(h) == null ? "" : String.valueOf(tm.getPhoneAccount(h).getLabel()));
                o.put("accounts", l);
            }
            for (Call x : s.calls) if (x != c && x.getState() != Call.STATE_DISCONNECTED && x.getParent() == null)
                o.put("other", new JSONObject().put("number", number(x)).put("ringing", x.getState() == Call.STATE_RINGING)
                        .put("merge", c != null && c.getConferenceableCalls().contains(x)));
            if (c != null && c.getDetails() != null && c.getDetails().hasProperty(Call.Details.PROPERTY_CONFERENCE)) o.put("conference", c.getChildren().size());
            if (c != null && c.getDetails() != null) o.put("canHold", c.getDetails().can(Call.Details.CAPABILITY_HOLD));
            if (st == Call.STATE_ACTIVE && c.getDetails() != null) o.put("since", c.getDetails().getConnectTimeMillis());
            return o.put("active", true).put("control", true).put("state", sn).put("number", num)
                    .put("route", rt).put("routes", routes).put("muted", as != null && as.isMuted())
                    .put("incoming", st == Call.STATE_RINGING);
        } catch (Exception e) {
            try { return new JSONObject().put("active", false); } catch (Exception x) { return new JSONObject(); }
        }
    }

    private static long nextKey;

    /** کلید وسط تماس سیم‌کارت؛ کلیدهای پشت سر هم روی هم نمی‌افتند */
    private static synchronized boolean key(final Call c, final char k) {
        if (c == null || c.getState() != Call.STATE_ACTIVE) return false;
        Handler h = new Handler(Looper.getMainLooper());
        long now = SystemClock.uptimeMillis(), at = Math.max(now, nextKey);
        if (at - now > 10000) return false;
        nextKey = at + 260;
        h.postAtTime(new Runnable() { @Override public void run() { try { c.playDtmfTone(k); } catch (Exception ignored) { } } }, at);
        h.postAtTime(new Runnable() { @Override public void run() { try { c.stopDtmfTone(); } catch (Exception ignored) { } } }, at + 160);
        return true;
    }

    static boolean control(String action) {
        CallService s = self;
        if (s == null) return false;
        try {
            Call c = s.primary();
            if ("hangup".equals(action)) {
                if (c != null) { if (c.getState() == Call.STATE_RINGING) c.reject(false, null); else c.disconnect(); }
                return true;
            }
            if ("answer".equals(action)) { if (c != null && c.getState() == Call.STATE_RINGING) c.answer(0); return true; }
            if ("mute".equals(action)) { s.setMuted(true); return true; }
            if ("unmute".equals(action)) { s.setMuted(false); return true; }
            if ("answerRinging".equals(action) || "rejectRinging".equals(action)) {
                Call r = s.ringing();
                if (r == null) return false;
                if ("answerRinging".equals(action)) r.answer(0); else r.reject(false, null);
                return true;
            }
            if (action.startsWith("rejectWith:")) {       // رد با پیامک؛ خود سیستم پیامک را می‌فرستد
                Call r = s.ringing();
                if (r == null || action.length() < 12 || action.length() > 300 || !(s instanceof PhoneService)) return false;
                r.reject(true, action.substring(11));
                return true;
            }
            if ("hold".equals(action) || "unhold".equals(action)) {
                if (c == null) return false;
                if ("hold".equals(action)) c.hold(); else c.unhold();
                return true;
            }
            if ("merge".equals(action)) {
                if (c == null || c.getConferenceableCalls().isEmpty()) return false;
                c.conference(c.getConferenceableCalls().get(0));
                return true;
            }
            if ("swap".equals(action)) {
                for (Call x : s.calls) if (x != c && x.getState() == Call.STATE_HOLDING) { x.unhold(); return true; }
                return false;
            }
            if (action.matches("account:[0-9]")) {
                List<PhoneAccountHandle> l = s.accounts();
                int i = action.charAt(8) - '0';
                if (c == null || c.getState() != Call.STATE_SELECT_PHONE_ACCOUNT || i >= l.size()) return false;
                c.phoneAccountSelected(l.get(i), false);
                return true;
            }
            if (action.startsWith("dtmf:")) return action.matches("dtmf:[0-9*#]") && key(c, action.charAt(5));
            int route = "speaker".equals(action) ? CallAudioState.ROUTE_SPEAKER
                    : "bluetooth".equals(action) ? CallAudioState.ROUTE_BLUETOOTH
                    : "wired".equals(action) ? CallAudioState.ROUTE_WIRED_HEADSET : CallAudioState.ROUTE_EARPIECE;
            s.setAudioRoute(route);
            return true;
        } catch (Exception e) { return false; }
    }
}
