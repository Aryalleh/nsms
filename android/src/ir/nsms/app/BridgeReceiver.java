// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** توکن و پورت ShellBridge؛ مجوز DUMP در مانیفست یعنی فقط shell و سیستم می‌توانند بفرستند. */
public class BridgeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String t = i.getStringExtra("token");
        int port = i.getIntExtra("port", 0);
        if (t == null || !t.matches("[0-9a-f]{48}") || port <= 0 || port > 65535) return;
        SipService.prefs(c).edit().putString("bridgeToken", t).putInt("bridgePort", port).putInt("bridgeVer", SelfAdb.version(c)).apply();
        SimBridge.check(c);
    }
}
