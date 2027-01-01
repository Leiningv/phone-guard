package com.phoneguard.app;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Records whether the phone network really accepted the reply. */
public class SentReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Guard.log(c, getResultCode() == Activity.RESULT_OK ? "Reply sent" : "Reply failed: no signal or SMS blocked");
    }
}
