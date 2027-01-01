package com.phoneguard.app;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.provider.Telephony;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Reads RCS chats, which Android does not give to apps as SMS. Looks only at texting apps. */
public class ChatListener extends NotificationListenerService {
    static boolean connected;

    @Override public void onListenerConnected() { connected = true; }

    /** Android can leave the listener disconnected after an app update. This reconnects it. */
    static void reconnect(Context c) {
        if (connected || !Guard.chatEnabled(c)) return;
        try {
            NotificationListenerService.class.getMethod("requestRebind", android.content.ComponentName.class)
                    .invoke(null, new android.content.ComponentName(c, ChatListener.class));
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        long received = SystemClock.elapsedRealtime();
        String pkg = sbn.getPackageName();
        if (!pkg.equals("com.google.android.apps.messaging") && !pkg.equals("com.samsung.android.messaging")
                && !pkg.equals(Telephony.Sms.getDefaultSmsPackage(this))) return;
        Notification n = sbn.getNotification();
        if (n == null || n.extras == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;

        CharSequence text = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        long time = n.when > 0 ? n.when : sbn.getPostTime();
        Parcelable[] messages = n.extras.getParcelableArray("android.messages");
        // Newest first; stop at a command, so a later message in the same chat cannot hide it.
        String code = Guard.prefs(this).getString("code", "");
        if (messages != null) for (int i = messages.length - 1; i >= 0; i--) {
            if (!(messages[i] instanceof Bundle)) continue;
            Bundle m = (Bundle) messages[i];
            CharSequence t = m.getCharSequence("text");
            if (t == null) continue;
            boolean command = Command.matches(t, code) || Command.stops(t, code);
            if (i == messages.length - 1 || command) {
                text = t;
                if (m.getLong("time") > 0) time = m.getLong("time");
            }
            if (command) break;
        }
        if (text == null) return;

        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        String from = title != null && Command.isNumber(title.toString())
                ? title.toString().replaceAll("[^0-9+]", "") : null;
        Context app = getApplicationContext();
        Guard.Replier replier = from != null ? Guard.smsTo(app, from, -1, replyTo(app, n)) : replyTo(app, n);
        Guard.handle(app, "chat", from != null ? from : String.valueOf(title), text.toString(), time, replier, received, 30000, new Runnable() {
            @Override public void run() {}
        });
    }

    /** Sender is a saved contact, so its number is hidden: answer with the notification's Reply button. */
    private static Guard.Replier replyTo(final Context c, final Notification n) {
        return new Guard.Replier() {
            @Override public void send(String text) {
                if (n.actions != null) for (Notification.Action a : n.actions) {
                    RemoteInput[] inputs = a.getRemoteInputs();
                    if (inputs == null || inputs.length == 0 || a.actionIntent == null) continue;
                    Bundle results = new Bundle();
                    for (RemoteInput input : inputs) results.putCharSequence(input.getResultKey(), text);
                    Intent fill = new Intent();
                    RemoteInput.addResultsToIntent(inputs, fill, results);
                    try {
                        a.actionIntent.send(c, 0, fill);
                        Guard.log(c, "Reply sent");
                        return;
                    } catch (PendingIntent.CanceledException ignored) {
                    }
                }
                Guard.log(c, "Reply failed: no way to answer this chat");
            }
        };
    }
}
