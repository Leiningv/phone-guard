package com.phoneguard.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The app's own lock screen. It covers the phone while frozen. The owner reopens it by
 * typing the code here, or by texting UNLOCK. It can never trap the owner: the code on
 * this screen always works, and the app can still be uninstalled (it is not a device admin).
 */
public class LockScreenActivity extends Activity {
    private android.content.BroadcastReceiver unfrozen;

    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideBars();
        // Close the moment it is unfrozen by text.
        unfrozen = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, android.content.Intent i) { finish(); }
        };
        registerReceiver(unfrozen, new android.content.IntentFilter("com.phoneguard.UNFROZEN"),
                Build.VERSION.SDK_INT >= 33 ? 2 /* RECEIVER_NOT_EXPORTED */ : 0);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(0xFF0B0D10);
        root.setPadding(dp(32), dp(32), dp(32), dp(32));

        TextView title = new TextView(this);
        title.setText("Phone locked");
        title.setTextColor(Color.WHITE);
        title.setTextSize(28);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("This phone is protected by Phone Guard. Enter the code to unlock.");
        sub.setTextColor(0xFFAAB2BD);
        sub.setTextSize(16);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(12), 0, dp(28));
        root.addView(sub);

        final EditText entry = new EditText(this);
        entry.setHint("Code");
        entry.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        entry.setTextColor(Color.WHITE);
        entry.setHintTextColor(0xFF6A7380);
        entry.setGravity(Gravity.CENTER);
        entry.setTextSize(22);
        root.addView(entry, lp(dp(260), -2));

        Button go = new Button(this);
        go.setText("Unlock");
        go.setAllCaps(false);
        go.setTextSize(18);
        LinearLayout.LayoutParams glp = lp(dp(260), dp(56));
        glp.topMargin = dp(20);
        go.setLayoutParams(glp);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (Command.valid(Guard.prefs(LockScreenActivity.this).getString("code", ""))
                        && Command.clean(entry.getText()).equals(Command.clean(Guard.prefs(LockScreenActivity.this).getString("code", "")))) {
                    FreezeService.unfreeze(getApplicationContext());
                    Guard.log(getApplicationContext(), "Unlocked with the code on the phone");
                    finish();
                } else {
                    entry.setText("");
                    Toast.makeText(LockScreenActivity.this, "Wrong code", Toast.LENGTH_SHORT).show();
                }
            }
        });
        root.addView(go);
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!FreezeService.frozen(this)) finish(); // unlocked elsewhere (by text) -> let it go
    }

    /** Block Back and Home/Recents from leaving the lock. */
    @Override public void onBackPressed() { /* stay */ }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideBars();
        // If the user pulls the shade or switches away while frozen, come back to the front.
        else if (FreezeService.frozen(this)) {
            try { sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_CLOSE_SYSTEM_DIALOGS)); } catch (Exception ignored) {}
            FreezeService.show(getApplicationContext());
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (unfrozen != null) { try { unregisterReceiver(unfrozen); } catch (Exception ignored) {} }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
}
