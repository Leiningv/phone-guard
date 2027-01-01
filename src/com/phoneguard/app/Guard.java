package com.phoneguard.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.telephony.SmsManager;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/** Shared by the SMS receiver and the chat listener. */
final class Guard {
    interface Replier { void send(String text); }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("guard", Context.MODE_PRIVATE);
    }

    /** Activity log shown in the app. Never stores message text. */
    static void log(Context c, String line) {
        String time = new SimpleDateFormat("MMM d, h:mm a", Locale.US).format(new Date());
        String[] old = prefs(c).getString("activity", "").split("\n");
        StringBuilder b = new StringBuilder(time + "\t" + line);
        // A repeat of the newest entry replaces it, so live updates do not push everything else out.
        for (int i = old[0].endsWith("\t" + line) ? 1 : 0; i < old.length && i < 9; i++) if (!old[i].isEmpty()) b.append("\n").append(old[i]);
        prefs(c).edit().putString("activity", b.toString()).apply();
    }

    static boolean chatEnabled(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(c.getPackageName() + "/");
    }

    static final int MAX_WRONG = 10;

    private static SharedPreferences tries(Context c) { return c.getSharedPreferences("tries", Context.MODE_PRIVATE); }

    /** Ten wrong codes from one sender block that sender for an hour. Other phones still work. */
    private static boolean blocked(Context c, String sender) {
        return tries(c).getInt("n:" + sender, 0) >= MAX_WRONG
                && System.currentTimeMillis() - tries(c).getLong("t:" + sender, 0) < 3600000;
    }

    /** Counts a wrong code once, even if its notification is posted again. */
    private static boolean wrong(Context c, String sender, long messageTime) {
        SharedPreferences p = tries(c);
        if (messageTime <= p.getLong("m:" + sender, 0)) return false;
        long now = System.currentTimeMillis();
        int n = now - p.getLong("t:" + sender, 0) < 3600000 ? p.getInt("n:" + sender, 0) : 0;
        p.edit().putInt("n:" + sender, n + 1).putLong("t:" + sender, now).putLong("m:" + sender, messageTime).apply();
        return true;
    }

    /** Checks the message and starts the response. Returns true if it started. */
    static boolean handle(Context c, String how, String sender, String body, long messageTime,
                          Replier replier, long received, long timeout, Runnable done) {
        String code = prefs(c).getString("code", "");
        if (blocked(c, sender)) {
            log(c, "Ignored a text: too many wrong codes from that sender");
            return false;
        }
        if (Command.unlocks(body, code)) {
            boolean was = LiveService.running;
            if (LiveService.running) c.stopService(new Intent(c, LiveService.class));
            log(c, was ? "Location sharing stopped by " + how : "Unlock received (nothing was active)");
            replier.send(was ? "Location sharing stopped. Open the phone with your PIN."
                    : "Nothing active. Open the phone with your PIN.");
            return false;
        }
        if (Command.stops(body, code)) {
            if (LiveService.running) {
                c.stopService(new Intent(c, LiveService.class));
                replier.send("Updates stopped");
            }
            return false;
        }
        if (!Command.matches(body, code)) {
            String t = Command.clean(body);
            boolean cmdWord = t.startsWith("find") || t.startsWith("lock") || t.startsWith("unlock") || t.startsWith("stop");
            if (t.contains("contenthidden")) log(c, "Android hid a text message from the app");
            else if (cmdWord) {
                if (wrong(c, sender, messageTime)) log(c, "A command word arrived, but the code didn't match the saved one");
            } else log(c, how + " message seen, it was not a command");
            return false;
        }
        if (!Command.isNew(messageTime, prefs(c).getLong("last", 0), System.currentTimeMillis())) return false;
        prefs(c).edit().putLong("last", System.currentTimeMillis()).apply();
        log(c, "Command received by " + how);
        boolean locked = lock(c); // Android's real, secure lock screen.
        respond(c, locked, replier, timeout, done);
        LiveService.start(c, replier);
        return true;
    }

    static void run(Context c, Replier replier, long timeout, Runnable done) {
        respond(c, false, replier, timeout, done); // in-app test: locate only, never locks the phone
    }

    /** Locks the phone's real screen via device admin. Returns false if admin isn't granted. */
    private static boolean lock(Context c) {
        android.app.admin.DevicePolicyManager dpm =
                (android.app.admin.DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        android.content.ComponentName admin = new android.content.ComponentName(c, AdminReceiver.class);
        try {
            if (!dpm.isAdminActive(admin)) return false;
            dpm.lockNow();
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }

    private static void respond(Context c, boolean locked, Replier replier, long timeout, Runnable done) {
        log(c, locked ? "Phone locked" : "Could not lock (allow the lock-screen permission)");
        notifyUser(c);
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        // One text: status + the best location we can get (a fresh fix, or the last known if none in time).
        String header = (locked ? "Locked" : "Lock failed") + ", " + battery(c) + "%. ";
        requestFresh(c, lm, replier, header, lastKnown(lm), timeout, done);
    }

    private static Location lastKnown(LocationManager lm) {
        Location best = null;
        for (String provider : lm.getProviders(true)) {
            try {
                Location l = lm.getLastKnownLocation(provider);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            } catch (SecurityException ignored) {
            }
        }
        return best;
    }

    private static void requestFresh(final Context c, final LocationManager lm, final Replier replier,
                                     final String header, final Location fallback, long timeout, final Runnable done) {
        final boolean[] finished = {false};
        final LocationListener listener = new LocationListener() {
            @Override public void onLocationChanged(Location l) {
                if (finished[0]) return;
                finished[0] = true;
                lm.removeUpdates(this);
                log(c, "Current location found");
                replier.send(header + describe("Location", l));
                done.run();
            }
            @Override public void onStatusChanged(String p, int s, Bundle b) {}
            @Override public void onProviderEnabled(String p) {}
            @Override public void onProviderDisabled(String p) {}
        };
        for (String provider : lm.getProviders(true)) {
            if (LocationManager.PASSIVE_PROVIDER.equals(provider)) continue;
            try {
                lm.requestSingleUpdate(provider, listener, Looper.getMainLooper());
            } catch (SecurityException | IllegalArgumentException ignored) {
            }
        }
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                if (finished[0]) return;
                finished[0] = true;
                lm.removeUpdates(listener);
                log(c, fallback != null ? "Sent last known location" : "No location yet");
                replier.send(header + describe("Last seen", fallback));
                done.run();
            }
        }, timeout);
    }

    static String describe(String label, Location l) {
        if (l == null) return label + ": no location yet";
        long minutes = (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 60000000000L;
        return String.format(Locale.US, "%s%s: https://maps.google.com/?q=%.5f,%.5f",
                label, minutes > 0 ? " (" + minutes + " min ago)" : "", l.getLatitude(), l.getLongitude());
    }

    static int battery(Context c) {
        Intent i = c.getApplicationContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return -1;
        return i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
    }

    static Replier smsTo(final Context c, final String to, final int sim, final Replier backup) {
        return new Replier() {
            @Override public void send(String text) {
                try {
                    SmsManager sms = sim >= 0 ? SmsManager.getSmsManagerForSubscriptionId(sim) : SmsManager.getDefault();
                    ArrayList<String> parts = sms.divideMessage(text);
                    ArrayList<PendingIntent> sent = new ArrayList<PendingIntent>();
                    for (int i = 0; i < parts.size(); i++) sent.add(i < parts.size() - 1 ? null
                            : PendingIntent.getBroadcast(c, 0, new Intent(c, SentReceiver.class), 0x04000000));
                    sms.sendMultipartTextMessage(to, null, parts, sent, null);
                } catch (Exception e) {
                    log(c, "SMS reply failed: " + e.getClass().getSimpleName());
                    if (backup != null) backup.send(text);
                }
            }
        };
    }

    /** Every use is shown on the phone, so it cannot track anyone silently. */
    private static void notifyUser(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder b = new Notification.Builder(c)
                .setSmallIcon(R.drawable.shield)
                .setContentTitle("Phone Guard")
                .setContentText("Lock and location command received.");
        try {
            Class<?> k = Class.forName("android.app.NotificationChannel");
            Object channel = k.getConstructor(String.class, CharSequence.class, int.class)
                    .newInstance("alerts", "Alerts", 3);
            NotificationManager.class.getMethod("createNotificationChannel", k).invoke(nm, channel);
            Notification.Builder.class.getMethod("setChannelId", String.class).invoke(b, "alerts");
        } catch (Exception ignored) {
        }
        nm.notify(1, b.build());
    }
}
