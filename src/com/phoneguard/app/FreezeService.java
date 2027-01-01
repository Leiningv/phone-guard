package com.phoneguard.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;

/**
 * Freeze mode, built on the app's own lock screen (not device admin, so it can never
 * block uninstall). While frozen, the lock screen is kept in front. It always releases
 * on: the code typed on the lock screen, an UNLOCK text, a restart, or after 1 hour.
 */
public class FreezeService extends Service {
    static final long FREEZE_MAX_MS = 60 * 60000;
    private BroadcastReceiver wake;
    private final Handler handler = new Handler(Looper.getMainLooper());

    static boolean frozen(Context c) { return Guard.prefs(c).getBoolean("frozen", false); }

    static void freeze(Context c) {
        Guard.prefs(c).edit().putBoolean("frozen", true).putLong("frozenSince", System.currentTimeMillis()).apply();
        silence(c, true);
        try {
            c.startForegroundService(new Intent(c, FreezeService.class));
        } catch (RuntimeException e) {
            Guard.log(c, "Freeze could not start: " + e.getClass().getSimpleName());
        }
        show(c);
    }

    static void unfreeze(Context c) {
        Guard.prefs(c).edit().putBoolean("frozen", false).apply();
        c.stopService(new Intent(c, FreezeService.class));
        if (LiveService.running) c.stopService(new Intent(c, LiveService.class)); // unlocking stops location
        silence(c, false);
        try { c.sendBroadcast(new Intent("com.phoneguard.UNFROZEN").setPackage(c.getPackageName())); } catch (Exception ignored) {}
    }

    /** Do Not Disturb (total silence) while frozen, so no calls or notifications come through. */
    private static void silence(Context c, boolean on) {
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        try {
            if (nm.isNotificationPolicyAccessGranted())
                nm.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_NONE
                        : NotificationManager.INTERRUPTION_FILTER_ALL);
        } catch (Exception ignored) {
        }
    }

    static void show(Context c) {
        try {
            c.startActivity(new Intent(c, LockScreenActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                            | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } catch (RuntimeException e) {
            Guard.log(c, "Lock screen could not open (allow \"Display over other apps\")");
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        long left = FREEZE_MAX_MS - (System.currentTimeMillis() - Guard.prefs(this).getLong("frozenSince", 0));
        if (!frozen(this) || left <= 0) {
            if (frozen(this)) { unfreeze(this); Guard.log(this, "Freeze released automatically after 1 hour"); }
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("freeze", "Freeze", NotificationManager.IMPORTANCE_LOW));
        startForeground(4, new Notification.Builder(this, "freeze").setSmallIcon(R.drawable.shield)
                .setOngoing(true).setContentTitle("Phone Guard: locked")
                .setContentText("Enter your code or text UNLOCK to reopen.")
                .setContentIntent(PendingIntent.getActivity(this, 4, new Intent(this, LockScreenActivity.class),
                        PendingIntent.FLAG_IMMUTABLE)).build());
        if (wake == null) {
            wake = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { if (frozen(c)) show(c); }
            };
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(wake, f);
        }
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (frozen(FreezeService.this)) { unfreeze(FreezeService.this); Guard.log(FreezeService.this, "Freeze released automatically after 1 hour"); }
            }
        }, left);
        show(this);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (wake != null) {
            try { unregisterReceiver(wake); } catch (IllegalArgumentException ignored) {}
            wake = null;
        }
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
