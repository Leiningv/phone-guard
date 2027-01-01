package com.phoneguard.app;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final String BACKGROUND = "android.permission.ACCESS_BACKGROUND_LOCATION";
    private static final int BLUE = 0xFF1B66E5, GREEN = 0xFF1A7F4B, AMBER = 0xFFB25E00;
    private static final String[] STEPS = {"Choose your PIN or code", "Allow texts and location",
            "Allow location all the time", "Show lock screen over apps", "Allow reading chat texts",
            "Keep running in background", "Silence calls & notifications when locked"};
    private int bg, card, text, muted, accent;
    private LinearLayout page;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bg = dark ? 0xFF101216 : 0xFFF3F5F9;
        card = dark ? 0xFF1C1F26 : 0xFFFFFFFF;
        text = dark ? 0xFFF1F3F6 : 0xFF14171C;
        muted = dark ? 0xFFA9B0BC : 0xFF5A6270;
        accent = dark ? 0xFF8AB4FF : BLUE;
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        if (!dark) getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10 /* light navigation bar */);

        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(14), dp(16), dp(20));
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setFitsSystemWindows(true);
        scroll.addView(page);
        setContentView(scroll);
        Updater.schedule(this);
        Updater.check(getApplicationContext(), new Updater.Result() {
            @Override public void done(String m) { if (!isDestroyed()) render(); }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        ChatListener.reconnect(this);
        render();
    }

    private boolean stepDone(int i) {
        switch (i) {
            case 0: return Command.valid(code());
            case 1: return granted(Manifest.permission.RECEIVE_SMS) && granted(Manifest.permission.SEND_SMS)
                    && granted(Manifest.permission.ACCESS_FINE_LOCATION);
            case 2: return granted(BACKGROUND);
            case 3: return Settings.canDrawOverlays(this);
            case 4: return Guard.chatEnabled(this);
            case 5: return ((PowerManager) getSystemService(POWER_SERVICE))
                    .isIgnoringBatteryOptimizations(getPackageName());
            default: return ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                    .isNotificationPolicyAccessGranted();
        }
    }

    private void doStep(int i) {
        switch (i) {
            case 0: editCode(); break;
            case 1: requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS,
                    Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
                    "android.permission.POST_NOTIFICATIONS"}, 1); break;
            case 2:
                if (stepDone(1)) requestPermissions(new String[]{BACKGROUND}, 2); else doStep(1);
                break;
            case 3: toast("Turn on \u201cAllow display over other apps\u201d for Phone Guard");
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); break;
            case 4: toast("Turn on Phone Guard in this list");
                startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); break;
            case 5: startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()))); break;
            default: toast("Allow Phone Guard to turn on Do Not Disturb");
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        render();
        if (stepDone(request)) return;
        new AlertDialog.Builder(this).setTitle("Permission needed")
                .setMessage("Phone Guard can't work without this. Open its settings and tap Permissions.\n\n"
                        + "If a switch is grey, tap \u22ee at the top right, then \u201cAllow restricted settings\u201d.")
                .setNegativeButton("Not now", null)
                .setPositiveButton("Open settings", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName())));
                    }
                }).show();
    }

    private void render() {
        page.removeAllViews();
        int left = 0, next = -1;
        for (int i = STEPS.length - 1; i >= 0; i--) if (!stepDone(i)) { left++; next = i; }
        final int nextStep = next;

        label(page, "Phone Guard", 28, text, true, 0);

        final JSONObject update = Updater.available(this);
        if (update != null) {
            LinearLayout up = card(card);
            label(up, "Update available: " + update.optString("versionName"), 18, text, true, 0);
            label(up, update.optString("notes"), 15, muted, false, 6);
            button(up, "Update now", BLUE, 0xFFFFFFFF, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (!getPackageManager().canRequestPackageInstalls()) {
                        toast("Turn this on, go back, then tap Update now again");
                        startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                        return;
                    }
                    ((TextView) v).setText("Downloading\u2026");
                    v.setEnabled(false);
                    Updater.install(getApplicationContext(), new Updater.Result() {
                        @Override public void done(String m) { toast(m); if (!isDestroyed()) render(); }
                    });
                }
            });
        }

        LinearLayout hero = card(left == 0 ? GREEN : AMBER);
        ImageView shield = new ImageView(this);
        shield.setImageResource(R.drawable.shield);
        hero.addView(shield, new LinearLayout.LayoutParams(dp(40), dp(40)));
        label(hero, left == 0 ? "Ready" : "Setup not finished", 24, 0xFFFFFFFF, true, 12);
        label(hero, left == 0 ? "Your phone will lock and send its location when it gets your code."
                : left + (left == 1 ? " step left" : " steps left"), 16, 0xFFFFFFFF, false, 4);
        if (left > 0) button(hero, "Continue setup", 0xFFFFFFFF, AMBER, new View.OnClickListener() {
            @Override public void onClick(View v) { doStep(nextStep); }
        });

        if (FreezeService.frozen(this)) {
            LinearLayout fz = card(AMBER);
            label(fz, "Frozen", 22, 0xFFFFFFFF, true, 0);
            label(fz, "The phone keeps locking. Text UNLOCK " + code() + " to unfreeze, or just restart the phone. It also unfreezes on its own after 1 hour.", 15, 0xFFFFFFFF, false, 6);
            button(fz, "Unfreeze now", 0xFFFFFFFF, AMBER, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    FreezeService.unfreeze(getApplicationContext());
                    page.postDelayed(new Runnable() { @Override public void run() { render(); } }, 300);
                }
            });
        }

        if (LiveService.running) {
            LinearLayout live = card(card);
            label(live, "Sharing live location", 18, text, true, 0);
            label(live, "Sending a new location every 2 minutes.", 15, muted, false, 6);
            button(live, "Stop sharing", BLUE, 0xFFFFFFFF, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    stopService(new Intent(MainActivity.this, LiveService.class));
                    page.postDelayed(new Runnable() { @Override public void run() { render(); } }, 300);
                }
            });
        }

        if (stepDone(0)) {
            LinearLayout how = card(card);
            label(how, "If your phone is missing", 18, text, true, 0);
            label(how, "Text this to your number from any phone:", 15, muted, false, 6);
            TextView command = label(how, "LOCK " + code(), 22, accent, true, 10);
            command.setTextIsSelectable(true);
            label(how, "Locks & freezes the phone and texts its location. Get back in: text UNLOCK " + code() + ", type the code, or restart.", 13, muted, false, 6);
            LinearLayout links = new LinearLayout(this);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2); links.setLayoutParams(llp);
            how.addView(links);
            linkIn(links, "Change code", new View.OnClickListener() {
                @Override public void onClick(View v) { editCode(); }
            });
            if (left == 0) linkIn(links, "Test", new View.OnClickListener() {
                @Override public void onClick(View v) { runTest(); }
            });
        }

        if (left > 0) {
            LinearLayout steps = card(card);
            label(steps, "Setup", 16, text, true, 0);
            for (int i = 0; i < STEPS.length; i++) {
                final int step = i;
                boolean done = stepDone(i);
                TextView row = label(steps, (done ? "\u2713  " : "\u25CB  ") + STEPS[i], 15, done ? muted : text, !done, 0);
                row.setMinHeight(dp(40));
                row.setGravity(Gravity.CENTER_VERTICAL);
                if (!done) row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { doStep(step); }
                });
            }
        }

        LinearLayout log = card(card);
        label(log, "Recent activity", 16, text, true, 0);
        String entries = Guard.prefs(this).getString("activity", "");
        if (entries.isEmpty()) label(log, "Nothing yet", 14, muted, false, 6);
        else {
            String[] all = entries.split("\n");
            for (int i = 0; i < all.length && i < 3; i++) {
                String[] p = all[i].split("\t", 2);
                label(log, p[p.length - 1], 14, text, false, 8);
                if (p.length == 2) label(log, p[0], 12, muted, false, 0);
            }
        }
        footer();
    }

    private void linkIn(LinearLayout row, String s, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(s); b.setTextSize(15); b.setTextColor(accent);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setMinHeight(dp(44)); b.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(28); lp.topMargin = dp(4);
        row.addView(b, lp); b.setOnClickListener(l);
    }

    private void footer() {
        label(page, "Version " + Updater.versionName(this), 14, muted, false, 24).setGravity(Gravity.CENTER);
        TextView check = link(page, "Check for updates", new View.OnClickListener() {
            @Override public void onClick(View view) {
                Updater.check(getApplicationContext(), new Updater.Result() {
                    @Override public void done(String m) { toast(m); if (!isDestroyed()) render(); }
                });
            }
        });
        check.setGravity(Gravity.CENTER);
    }

    private void runTest() {
        final Context app = getApplicationContext();
        Guard.log(app, "Test started");
        Guard.run(app, new Guard.Replier() {
            @Override public void send(String t) {}
        }, 30000, new Runnable() { @Override public void run() {} });
    }

    private void editCode() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        input.setText(code());
        input.setSelection(input.length());
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));
        final AlertDialog d = new AlertDialog.Builder(this).setTitle("Your PIN or code")
                .setMessage("Numbers, letters or both. Use 4 or more. Longer is harder to guess: 6 numbers is a good choice.")
                .setView(box).setNegativeButton("Cancel", null).setPositiveButton("Save", null).show();
        d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String c = input.getText().toString().trim();
                if (!Command.valid(c)) {
                    input.setError("Use 4 or more numbers or letters");
                    return;
                }
                getSharedPreferences("tries", MODE_PRIVATE).edit().clear().apply();
                Guard.prefs(MainActivity.this).edit().remove("number").remove("last").putString("code", c).apply();
                d.dismiss();
                toast("Saved");
                render();
            }
        });
    }

    private String code() { return Guard.prefs(this).getString("code", ""); }

    private boolean granted(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private LinearLayout card(int color) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(round(color, 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        page.addView(c, lp);
        return c;
    }

    private TextView label(ViewGroup parent, String s, int sp, int color, boolean bold, int top) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        parent.addView(t, lp);
        return t;
    }

    private void button(ViewGroup parent, String s, int fill, int color, View.OnClickListener l) {
        TextView b = label(parent, s, 16, color, true, 16);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(52));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000), round(fill, 26), null));
        b.setOnClickListener(l);
    }

    private TextView link(ViewGroup parent, String s, View.OnClickListener l) {
        TextView b = label(parent, s, 16, accent, true, 4);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setMinHeight(dp(48));
        b.setOnClickListener(l);
        return b;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
