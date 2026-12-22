// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.telephony.SmsManager;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** ارسال پیامک با سیم‌کارت همین گوشی؛ نتیجه پس از تأیید شبکه برگردانده می‌شود. */
final class SmsSender {

    interface Callback { void done(int code, String error); } // code 0 = ارسال شد

    static final int TIMEOUT = -100, NO_PERMISSION = -101, EXCEPTION = -102;
    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() & 0x3fffff));

    private SmsSender() { }

    static void send(final Context c, final int subId, final String dest, final String text, final Callback cb) {
        final Context ctx = c.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        main.post(new Runnable() {
            @Override
            public void run() { sendOnMain(ctx, main, subId, dest, text, cb); }
        });
    }

    private static void sendOnMain(final Context ctx, final Handler main, int subId, String dest, String text, final Callback cb) {
        final int[] state = {1, 0, 0}; // remaining, firstError, done
        final BroadcastReceiver[] holder = new BroadcastReceiver[1];
        final Runnable timeout = new Runnable() {
            @Override
            public void run() {
                if (state[2] == 1) return;
                state[2] = 1;
                try { ctx.unregisterReceiver(holder[0]); } catch (Exception ignored) { }
                cb.done(TIMEOUT, null);
            }
        };
        try {
            SmsManager sm = (subId >= 0 && Build.VERSION.SDK_INT >= 22)
                    ? SmsManager.getSmsManagerForSubscriptionId(subId) : SmsManager.getDefault();
            ArrayList<String> parts = sm.divideMessage(text);
            state[0] = parts.size();
            int seq = SEQ.incrementAndGet() & 0x7fffff;
            String action = ctx.getPackageName() + ".SMS_SENT." + seq + "." + System.currentTimeMillis();
            holder[0] = new BroadcastReceiver() {
                @Override
                public void onReceive(Context x, Intent intent) {
                    int rc = getResultCode();
                    if (rc != Activity.RESULT_OK && state[1] == 0) state[1] = rc;
                    if (--state[0] > 0 || state[2] == 1) return;
                    state[2] = 1;
                    main.removeCallbacks(timeout);
                    try { ctx.unregisterReceiver(this); } catch (Exception ignored) { }
                    cb.done(state[1], null);
                }
            };
            ctx.registerReceiver(holder[0], new IntentFilter(action));
            ArrayList<PendingIntent> sent = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                Intent in = new Intent(action).setPackage(ctx.getPackageName());
                sent.add(PendingIntent.getBroadcast(ctx, (seq << 8) + i, in,
                        PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE));
            }
            main.postDelayed(timeout, 90000);
            if (parts.size() > 1) sm.sendMultipartTextMessage(dest, null, parts, sent, null);
            else sm.sendTextMessage(dest, null, text, sent.get(0), null);
        } catch (Exception e) {
            if (state[2] == 1) return;
            state[2] = 1;
            main.removeCallbacks(timeout);
            if (holder[0] != null) try { ctx.unregisterReceiver(holder[0]); } catch (Exception ignored) { }
            cb.done(EXCEPTION, String.valueOf(e.getMessage()));
        }
    }
}
