package com.phoneguard.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Telephony;
import android.telephony.SmsMessage;

public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        long received = SystemClock.elapsedRealtime();
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0) return;
        String from = parts[0].getOriginatingAddress();
        if (from == null) return;
        StringBuilder body = new StringBuilder();
        for (SmsMessage part : parts) body.append(part.getMessageBody());

        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        Runnable done = new Runnable() {
            @Override public void run() { pending.finish(); }
        };
        if (!Guard.handle(app, "SMS", from, body.toString(), System.currentTimeMillis(),
                Guard.smsTo(app, from, intent.getIntExtra("subscription", -1), null), received, 8000, done)) pending.finish();
    }
}
