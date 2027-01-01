package com.phoneguard.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The app's own lock screen. By default it is a blank black screen that shows nothing.
 * Holding Volume Up + Volume Down together for 6 seconds reveals the code box.
 * The owner reopens by the code here, or by texting UNLOCK. It can never trap the owner:
 * the code always works, a restart clears it, and it is not a device admin (uninstall works).
 */
public class LockScreenActivity extends Activity {
    private static final long HOLD_MS = 6000;
    private android.content.BroadcastReceiver unfrozen;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout panel;
    private EditText entry;
    private boolean volUp, volDown;

    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideBars();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.BLACK); // blank by default — nothing shown
        root.setPadding(dp(32), dp(32), dp(32), dp(32));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setVisibility(View.INVISIBLE); // revealed only by the volume hold

        TextView title = new TextView(this);
        title.setText("Enter code");
        title.setTextColor(Color.WHITE);
        title.setTextSize(24);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        panel.addView(title);

        entry = new EditText(this);
        entry.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        entry.setTextColor(Color.WHITE);
        entry.setHintTextColor(0xFF6A7380);
        entry.setHint("Code");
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
            @Override public void onClick(View v) { tryCode(); }
        });
        panel.addView(go);
        root.addView(panel);
        setContentView(root);

        unfrozen = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, android.content.Intent i) { finish(); }
        };
        registerReceiver(unfrozen, new android.content.IntentFilter("com.phoneguard.UNFROZEN"),
                Build.VERSION.SDK_INT >= 33 ? 2 /* RECEIVER_NOT_EXPORTED */ : 0);

        // Fallback so a text UNLOCK always closes this, even if the broadcast is missed.
        handler.post(new Runnable() {
            @Override public void run() {
                if (!FreezeService.frozen(LockScreenActivity.this)) { finish(); return; }
                handler.postDelayed(this, 1000);
            }
        });
    }

    private void tryCode() {
        String code = Guard.prefs(this).getString("code", "");
        if (Command.valid(code) && Command.clean(entry.getText()).equals(Command.clean(code))) {
            FreezeService.unfreeze(getApplicationContext());
            Guard.log(getApplicationContext(), "Unlocked with the code on the phone");
            finish();
        } else {
            entry.setText("");
            Toast.makeText(this, "Wrong code", Toast.LENGTH_SHORT).show();
        }
    }

    // Volume Up + Down held together for 6s reveals the code box. Keys are swallowed so no volume UI shows.
    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_VOLUME_UP) volUp = true;
        else if (code == KeyEvent.KEYCODE_VOLUME_DOWN) volDown = true;
        else return super.onKeyDown(code, e);
        if (volUp && volDown) handler.postDelayed(reveal, HOLD_MS);
        return true;
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_VOLUME_UP) volUp = false;
        else if (code == KeyEvent.KEYCODE_VOLUME_DOWN) volDown = false;
        else return super.onKeyUp(code, e);
        if (!(volUp && volDown)) handler.removeCallbacks(reveal);
        return true;
    }

    private final Runnable reveal = new Runnable() {
        @Override public void run() { panel.setVisibility(View.VISIBLE); }
    };

    @Override protected void onResume() { super.onResume(); if (!FreezeService.frozen(this)) finish(); }

    @Override public void onBackPressed() { /* stay */ }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideBars();
        else if (FreezeService.frozen(this)) {
            try { sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_CLOSE_SYSTEM_DIALOGS)); } catch (Exception ignored) {}
            FreezeService.show(getApplicationContext());
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        if (unfrozen != null) { try { unregisterReceiver(unfrozen); } catch (Exception ignored) {} }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
