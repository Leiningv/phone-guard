package com.phoneguard.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.IBinder;

/**
 * Freeze mode. While the "frozen" flag is set, the phone is forced back to the lock
 * screen every time the screen turns on, so it cannot be used until UNLOCK arrives.
 * The real gate is still the screen-lock PIN; this keeps it locked even past that.
 */
public class LockService extends Service {
    private BroadcastReceiver wake;

    static boolean frozen(Context c) { return Guard.prefs(c).getBoolean("frozen", false); }

    static void freeze(Context c) {
        Guard.prefs(c).edit().putBoolean("frozen", true).apply();
        try {
            c.startForegroundService(new Intent(c, LockService.class));
        } catch (RuntimeException e) {
            Guard.log(c, "Freeze could not start: " + e.getClass().getSimpleName());
        }
    }

    static void unfreeze(Context c) {
        Guard.prefs(c).edit().putBoolean("frozen", false).apply();
        c.stopService(new Intent(c, LockService.class));
    }

    private void relock() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        try {
            if (dpm.isAdminActive(new ComponentName(this, AdminReceiver.class))) dpm.lockNow();
        } catch (SecurityException ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        if (!frozen(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("freeze", "Freeze", NotificationManager.IMPORTANCE_LOW));
        startForeground(4, new Notification.Builder(this, "freeze").setSmallIcon(R.drawable.shield)
                .setOngoing(true).setContentTitle("Phone Guard: frozen")
                .setContentText("Locked until UNLOCK is texted.")
                .setContentIntent(PendingIntent.getActivity(this, 4, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE)).build());
        if (wake == null) {
            wake = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { if (frozen(c)) relock(); }
            };
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(wake, f);
        }
        relock();
        return START_STICKY; // Android should restart it if killed while frozen.
    }

    @Override
    public void onDestroy() {
        if (wake != null) {
            try { unregisterReceiver(wake); } catch (IllegalArgumentException ignored) {}
            wake = null;
        }
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
