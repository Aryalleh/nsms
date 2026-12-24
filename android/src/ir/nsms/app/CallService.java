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

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * برنامه تلفن پیش‌فرض بودن به ما اجازه می‌دهد خروجی صدا را عوض کنیم (گوشی/اسپیکر/بلوتوث)، بی‌صدا کنیم و تماس را قطع کنیم.
 * فقط وقتی کاربر nsms را «برنامه تلفن پیش‌فرض» کند سیستم این سرویس را وصل می‌کند؛ وگرنه self برابر null می‌ماند.
 */
public class CallService extends InCallService {

    static volatile CallService self;
    static volatile Runnable onChange;                 // GatewayService وضعیت را منتشر می‌کند
    private final List<Call> calls = new ArrayList<>();

    private final Call.Callback cb = new Call.Callback() {
        @Override public void onStateChanged(Call c, int s) { changed(); }
        @Override public void onDetailsChanged(Call c, Call.Details d) { changed(); }
    };

    @Override public void onCreate() { super.onCreate(); self = this; }
    @Override public void onDestroy() { self = null; super.onDestroy(); }

    @Override public void onCallAdded(Call call) { calls.add(call); call.registerCallback(cb); changed(); }
    @Override public void onCallRemoved(Call call) { call.unregisterCallback(cb); calls.remove(call); changed(); }
    @Override public void onCallAudioStateChanged(CallAudioState s) { changed(); }

    private void changed() {
        Telephony.REV.incrementAndGet();
        Runnable r = onChange;
        if (r != null) r.run();
    }

    private Call primary() {
        Call active = null, ringing = null, other = null;
        for (Call c : calls) {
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
            String num = "";
            if (c != null && c.getDetails() != null && c.getDetails().getHandle() != null)
                num = c.getDetails().getHandle().getSchemeSpecificPart();
            int st = c == null ? Call.STATE_DISCONNECTED : c.getState();
            String sn = st == Call.STATE_RINGING ? "ringing" : st == Call.STATE_DIALING || st == Call.STATE_CONNECTING ? "dialing"
                    : st == Call.STATE_HOLDING ? "held" : st == Call.STATE_DISCONNECTED ? "ended" : "active";
            return new JSONObject().put("active", true).put("control", true).put("state", sn).put("number", num)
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
            if (action.startsWith("dtmf:")) return action.matches("dtmf:[0-9*#]") && key(c, action.charAt(5));
            int route = "speaker".equals(action) ? CallAudioState.ROUTE_SPEAKER
                    : "bluetooth".equals(action) ? CallAudioState.ROUTE_BLUETOOTH
                    : "wired".equals(action) ? CallAudioState.ROUTE_WIRED_HEADSET : CallAudioState.ROUTE_EARPIECE;
            s.setAudioRoute(route);
            return true;
        } catch (Exception e) { return false; }
    }
}
