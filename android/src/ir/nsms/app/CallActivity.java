// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;

/** صفحه تماس سیم‌کارت و SIP. روی قفل صفحه هم دیده می‌شود، پس همان رابط کاربری را فقط با بخش تماس باز می‌کند و پیام‌ها در آن نیستند. */
public final class CallActivity extends MainActivity {
    private final Runnable changed = new Runnable() {
        @Override
        public void run() {
            if (!inCall()) finishAndRemoveTask(); else js("window.__nsms && window.__nsms.callChanged && window.__nsms.callChanged()");
        }
    };

    private boolean answerSip;

    private static boolean inCall() { return Telephony.inCall() || SipService.onScreen(); }

    @Override boolean callPage() { return true; }

    @SuppressWarnings("deprecation")
    @Override
    protected void onCreate(Bundle state) {
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        super.onCreate(state);
        if (!inCall()) { finishAndRemoveTask(); return; }
        PhoneService.screen = changed;
        answer(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) { super.onNewIntent(i); answer(i); }

    private void answer(Intent i) {
        if (i != null && i.getBooleanExtra("answer", false)) {
            i.removeExtra("answer");
            if (SipService.ringing()) answerSip = true; else CallService.control("answerRinging");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (answerSip) { answerSip = false; if (SipService.ringing()) SipService.control("answer"); }     // حالا که صفحه باز است میکروفون مجاز است
        if (!inCall()) finishAndRemoveTask();
    }

    @Override public void onBackPressed() { moveTaskToBack(true); }

    @Override
    protected void onDestroy() {
        if (PhoneService.screen == changed) PhoneService.screen = null;
        super.onDestroy();
    }
}
