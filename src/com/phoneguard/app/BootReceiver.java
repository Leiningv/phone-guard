package com.phoneguard.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** A restart is always a way back in: it clears freeze so the phone can never be trapped. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(a)
                || "android.intent.action.QUICKBOOT_POWERON".equals(a)) {
            if (FreezeService.frozen(c)) {
                FreezeService.unfreeze(c);
                Guard.log(c, "Freeze cleared by restart");
            }
        }
    }
}
