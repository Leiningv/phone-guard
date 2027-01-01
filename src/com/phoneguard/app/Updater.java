package com.phoneguard.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import org.json.JSONObject;

/**
 * Updates from the public repo. Sends nothing about the user.
 * Android itself refuses any update not signed with this app's key.
 */
public class Updater extends JobService {
    static String base = "https://raw.githubusercontent.com/Leiningv/phone-guard/main/";

    interface Result { void done(String message); }

    static int current(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return Integer.MAX_VALUE;
        }
    }

    static String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    static void notify(Context c, String title, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("updates", "Updates", NotificationManager.IMPORTANCE_DEFAULT));
        nm.notify(3, new Notification.Builder(c, "updates").setSmallIcon(R.drawable.shield).setAutoCancel(true)
                .setContentTitle(title).setContentText(text)
                .setContentIntent(PendingIntent.getActivity(c, 3, new Intent(c, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE)).build());
    }

    /** The newer release found by the last check, or null. */
    static JSONObject available(Context c) {
        try {
            JSONObject j = new JSONObject(Guard.prefs(c).getString("release", "{}"));
            return j.optInt("versionCode") > current(c) ? j : null;
        } catch (org.json.JSONException e) {
            return null;
        }
    }

    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js.getPendingJob(1) == null) js.schedule(new JobInfo.Builder(1, new ComponentName(c, Updater.class))
                .setPeriodic(24 * 3600000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
    }

    static void check(final Context c, final Result r) {
        new Thread() {
            @Override public void run() {
                String m;
                try {
                    JSONObject j = new JSONObject(new String(get(base + "latest.json?t=" + System.currentTimeMillis(), 65536), "UTF-8"));
                    Guard.prefs(c).edit().putString("release", j.toString()).apply();
                    m = available(c) == null ? "You have the newest version" : "Update available";
                } catch (Exception e) {
                    m = "Could not check for updates";
                }
                finish(r, m);
            }
        }.start();
    }

    static void install(final Context c, final Result r) {
        final JSONObject j = available(c);
        if (j == null) return;
        new Thread() {
            @Override public void run() {
                try {
                    byte[] apk = get(base + "PhoneGuard.apk?v=" + j.getInt("versionCode"), 50 << 20);
                    StringBuilder hex = new StringBuilder();
                    for (byte b : MessageDigest.getInstance("SHA-256").digest(apk)) hex.append(String.format("%02x", b));
                    if (!hex.toString().equals(j.getString("sha256"))) throw new IOException("damaged download");
                    PackageInstaller pi = c.getPackageManager().getPackageInstaller();
                    PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                    p.setAppPackageName(c.getPackageName());
                    try { // Android 12+: skip the question when the phone allows it.
                        p.getClass().getMethod("setRequireUserAction", int.class).invoke(p, 2);
                    } catch (Exception ignored) {
                    }
                    int id = pi.createSession(p);
                    PackageInstaller.Session s = pi.openSession(id);
                    OutputStream o = s.openWrite("app", 0, apk.length);
                    o.write(apk);
                    s.fsync(o);
                    o.close();
                    s.commit(PendingIntent.getBroadcast(c, 0, new Intent(c, Status.class),
                            PendingIntent.FLAG_UPDATE_CURRENT | 0x02000000 /* mutable: Android adds the result */).getIntentSender());
                    s.close();
                    finish(r, "Installing update");
                } catch (Exception e) {
                    finish(r, "Update failed: " + e.getMessage());
                }
            }
        }.start();
    }

    private static void finish(final Result r, final String m) {
        new Handler(Looper.getMainLooper()).post(new Runnable() { @Override public void run() { r.done(m); } });
    }

    private static byte[] get(String url, int max) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setUseCaches(false);
        try {
            if (h.getResponseCode() != 200) throw new IOException("server said " + h.getResponseCode());
            InputStream in = h.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > max) throw new IOException("file too large");
            }
            return out.toByteArray();
        } finally {
            h.disconnect();
        }
    }

    /** Daily check: shows a notification when there is an update. */
    @Override
    public boolean onStartJob(final JobParameters job) {
        check(this, new Result() {
            @Override public void done(String m) {
                JSONObject j = available(Updater.this);
                if (j != null) Updater.notify(Updater.this, "Phone Guard update", "Tap to get version " + j.optString("versionName"));
                jobFinished(job, false);
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters job) { return false; }

    /** Result of an install. Opens Android's confirmation when it is needed. */
    public static class Status extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            int s = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (s == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (s != PackageInstaller.STATUS_SUCCESS) {
                Toast.makeText(c, s == PackageInstaller.STATUS_FAILURE_ABORTED ? "Update cancelled"
                        : "Update blocked. Turn off Auto Blocker in Settings, then try again.", Toast.LENGTH_LONG).show();
            }
        }
    }
}
