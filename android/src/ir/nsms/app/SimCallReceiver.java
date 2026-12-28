// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.TelephonyManager;

/** زنگ خوردن سیم‌کارت این گوشی؛ اگر پل ورودی روشن باشد به کاربران VoIP هم خبر داده می‌شود. */
public class SimCallReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(i.getAction())
                && TelephonyManager.EXTRA_STATE_RINGING.equals(i.getStringExtra(TelephonyManager.EXTRA_STATE))) { SipService.simRinging(); SimBox.ringing(c); }
    }
}
