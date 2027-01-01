package com.phoneguard.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Freeze mode built on a system overlay window (needs "Display over other apps"). The overlay
 * floats above everything — home, recents and the shade just reveal the black lock again, not
 * your content, notifications or settings. It is NOT a device admin, so uninstall always works,
 * and it can never trap you: code, UNLOCK text, restart, or the 1-hour timer all release it.
 *
 * Note: no normally-installed app can make a phone truly impossible to escape; that needs a
 * factory-reset "device owner" setup. This is the strongest containment without that.
 */
public class FreezeService extends Service {
    static final long FREEZE_MAX_MS = 60 * 60000, HOLD_MS = 6000;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private View overlay;
    private LinearLayout panel;
    private boolean volUp, volDown;

    static boolean frozen(Context c) { return Guard.prefs(c).getBoolean("frozen", false); }

    static void freeze(Context c) {
        Guard.prefs(c).edit().putBoolean("frozen", true).putLong("frozenSince", System.currentTimeMillis()).apply();
        silence(c, true);
        try {
            c.startForegroundService(new Intent(c, FreezeService.class));
        } catch (RuntimeException e) {
            Guard.log(c, "Freeze could not start: " + e.getClass().getSimpleName());
        }
    }

    static void unfreeze(Context c) {
        Guard.prefs(c).edit().putBoolean("frozen", false).apply();
        c.stopService(new Intent(c, FreezeService.class));
        if (LiveService.running) c.stopService(new Intent(c, LiveService.class)); // unlocking stops location
        silence(c, false);
    }

    /** Kept for callers elsewhere; the overlay lives in the service, so this just ensures it is running. */
    static void show(Context c) {
        if (frozen(c)) try { c.startForegroundService(new Intent(c, FreezeService.class)); } catch (RuntimeException ignored) {}
    }

    private static void silence(Context c, boolean on) {
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        try {
            if (nm.isNotificationPolicyAccessGranted())
                nm.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_NONE
                        : NotificationManager.INTERRUPTION_FILTER_ALL);
        } catch (Exception ignored) {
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
                .setContentText("Hold Volume Up+Down 6s for the code, or text UNLOCK.")
                .setContentIntent(PendingIntent.getActivity(this, 4, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE)).build());
        addOverlay();
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (frozen(FreezeService.this)) { unfreeze(FreezeService.this); Guard.log(FreezeService.this, "Freeze released automatically after 1 hour"); }
            }
        }, left);
        return START_STICKY;
    }

    private void addOverlay() {
        if (overlay != null) return;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK); // blank: shows nothing
        root.setFocusableInTouchMode(true);

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setVisibility(View.INVISIBLE); // revealed only by the 6s volume hold

        TextView title = new TextView(this);
        title.setText("Enter code");
        title.setTextColor(Color.WHITE);
        title.setTextSize(24);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        panel.addView(title);

        final EditText entry = new EditText(this);
        entry.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        entry.setTextColor(Color.WHITE);
        entry.setHint("Code");
        entry.setHintTextColor(0xFF6A7380);
        entry.setGravity(Gravity.CENTER);
        entry.setTextSize(22);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dp(240), -2);
        elp.topMargin = dp(20);
        panel.addView(entry, elp);

        Button go = new Button(this);
        go.setText("Unlock");
        go.setAllCaps(false);
        go.setTextSize(18);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(240), dp(56));
        glp.topMargin = dp(16);
        go.setLayoutParams(glp);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String code = Guard.prefs(FreezeService.this).getString("code", "");
                if (Command.valid(code) && Command.clean(entry.getText()).equals(Command.clean(code))) {
                    Guard.log(getApplicationContext(), "Unlocked with the code on the phone");
                    unfreeze(getApplicationContext());
                } else {
                    entry.setText("");
                    Toast.makeText(FreezeService.this, "Wrong code", Toast.LENGTH_SHORT).show();
                }
            }
        });
        panel.addView(go);

        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(-2, -2);
        plp.gravity = Gravity.CENTER;
        root.addView(panel, plp);

        root.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int code, KeyEvent e) {
                boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
                if (code == KeyEvent.KEYCODE_VOLUME_UP) volUp = down;
                else if (code == KeyEvent.KEYCODE_VOLUME_DOWN) volDown = down;
                else return code == KeyEvent.KEYCODE_BACK; // swallow Back, ignore the rest
                if (volUp && volDown) handler.postDelayed(reveal, HOLD_MS);
                else handler.removeCallbacks(reveal);
                return true; // swallow volume so no volume UI appears
            }
        });

        int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_SYSTEM_ERROR;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type,
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.screenOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        try {
            wm.addView(root, lp);
            overlay = root;
            root.requestFocus();
        } catch (RuntimeException e) {
            Guard.log(this, "Lock screen could not open — allow \"Display over other apps\"");
            unfreeze(this);
        }
    }

    private final Runnable reveal = new Runnable() {
        @Override public void run() { if (panel != null) panel.setVisibility(View.VISIBLE); }
    };

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (overlay != null && wm != null) { try { wm.removeView(overlay); } catch (Exception ignored) {} overlay = null; }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override public IBinder onBind(Intent i) { return null; }
}
