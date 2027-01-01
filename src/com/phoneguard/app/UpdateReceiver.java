package com.phoneguard.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After an app update: reconnects chat reading and tells the user it worked. */
public class UpdateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) return;
        ChatListener.reconnect(c);
        Updater.notify(c, "Phone Guard updated", "You now have version " + Updater.versionName(c));
    }
}
