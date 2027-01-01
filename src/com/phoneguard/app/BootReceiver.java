package com.phoneguard.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Re-applies freeze after a restart, so a reboot doesn't clear it. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(a)
                || "android.intent.action.QUICKBOOT_POWERON".equals(a)) {
            if (LockService.frozen(c)) {
                Guard.log(c, "Re-applied freeze after restart");
                LockService.freeze(c);
            }
        }
    }
}
