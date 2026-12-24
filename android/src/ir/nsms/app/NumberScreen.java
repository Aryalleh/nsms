// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.Manifest;
import android.annotation.TargetApi;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.telecom.Call;
import android.telecom.CallScreeningService;

/**
 * رد شماره‌های پنهان و زنگ نخوردن شماره‌های ناشناس، وقتی nsms برنامه تلفن پیش‌فرض است. هر دو در ابتدا خاموش‌اند.
 * هر خطا یا تردید یعنی «زنگ بخورد»: تماس گم‌شده بدتر از یک تماس مزاحم است.
 */
@TargetApi(24)
public final class NumberScreen extends CallScreeningService {
    @Override
    public void onScreenCall(Call.Details d) {
        CallResponse.Builder r = new CallResponse.Builder();
        try {
            if (Build.VERSION.SDK_INT < 29 || d.getCallDirection() == Call.Details.DIRECTION_INCOMING) {
                String n = d.getHandle() == null ? "" : String.valueOf(d.getHandle().getSchemeSpecificPart());
                if (n.isEmpty()) {
                    if (PhoneBook.prefs(this).getBoolean("rejectHidden", false)) r.setDisallowCall(true).setRejectCall(true).setSkipNotification(true);
                } else if (Build.VERSION.SDK_INT >= 29 && PhoneBook.prefs(this).getBoolean("silenceUnknown", false) && unknown(n)) r.setSilenceCall(true);
            }
        } catch (Exception e) { r = new CallResponse.Builder(); }
        respondToCall(d, r.build());
    }

    private boolean unknown(String n) {
        if (!Telephony.has(this, Manifest.permission.READ_CONTACTS)) return false;
        Cursor c = getContentResolver().query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n)), new String[]{"_id"}, null, null, null);
        if (c == null) return false;
        try { return c.getCount() == 0; } finally { c.close(); }
    }
}
