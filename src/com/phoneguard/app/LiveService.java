package com.phoneguard.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

/**
 * Sends a new location every 2 minutes for an hour, always with a visible notification.
 * 2 minutes keeps it under Android's limit of 30 texts per 30 minutes per app.
 */
public class LiveService extends Service implements LocationListener {
    static final long EVERY_MS = 2 * 60000, TOTAL_MS = 60 * 60000, STILL_MS = 10 * 60000;
    static boolean running;
    private static Guard.Replier replier;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wake;
    private Location latest, lastSent;
    private long endsAt, sentAt;

    static void start(Context c, Guard.Replier to) {
        replier = to;
        try {
            c.startForegroundService(new Intent(c, LiveService.class));
        } catch (RuntimeException e) {
            Guard.log(c, "Live updates could not start: " + e.getClass().getSimpleName());
        }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = SystemClock.elapsedRealtime();
            if (now >= endsAt) {
                send("Live updates ended after 1 hour. Text the code again for more.");
                stopSelf();
                return;
            }
            boolean moved = latest != null && (lastSent == null || latest.distanceTo(lastSent) > 40);
            if (moved || now - sentAt >= STILL_MS) {
                send(Guard.describe(moved ? "Live" : "Not moving", latest) + " Battery " + Guard.battery(LiveService.this) + "%");
                lastSent = latest;
                sentAt = now;
            }
            handler.postDelayed(this, EVERY_MS);
        }
    };

    private void send(String text) { if (replier != null) replier.send(text); }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("live", "Live location", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "live").setSmallIcon(R.drawable.shield)
                .setContentTitle("Sharing live location").setContentText("Started by a text with your secret code.")
                .setOngoing(true).setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).build();
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(2, n);
        } catch (RuntimeException e) {
            Guard.log(this, "Live updates could not start: " + e.getClass().getSimpleName());
            stopSelf();
            return START_NOT_STICKY;
        }
        endsAt = SystemClock.elapsedRealtime() + TOTAL_MS;
        sentAt = SystemClock.elapsedRealtime();
        if (!running) {
            running = true;
            Guard.log(this, "Live updates started");
            wake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PhoneGuard:live");
            wake.setReferenceCounted(false);
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            for (String p : lm.getProviders(true)) {
                try {
                    lm.requestLocationUpdates(p, 20000, 0, this, Looper.getMainLooper());
                } catch (SecurityException | IllegalArgumentException ignored) {
                }
            }
        }
        wake.acquire(TOTAL_MS + EVERY_MS);
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, EVERY_MS);
        return START_NOT_STICKY;
    }

    @Override
    public void onLocationChanged(Location l) {
        // Keep a precise recent fix instead of replacing it with a rough one.
        if (latest == null || l.getAccuracy() <= latest.getAccuracy() * 1.5f
                || l.getElapsedRealtimeNanos() - latest.getElapsedRealtimeNanos() > 60000000000L) latest = l;
    }
    @Override public void onStatusChanged(String p, int s, Bundle b) {}
    @Override public void onProviderEnabled(String p) {}
    @Override public void onProviderDisabled(String p) {}

    @Override
    public void onDestroy() {
        handler.removeCallbacks(tick);
        ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(this);
        if (wake != null && wake.isHeld()) wake.release();
        if (running) Guard.log(this, "Live updates ended");
        running = false;
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
