package com.phoneguard.app;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.app.*;
import android.app.Service; import android.content.*; import android.graphics.*;
import android.location.*; import android.os.*; import android.provider.Settings; import android.service.notification.StatusBarNotification;
import android.telephony.SmsManager; import android.view.View; import java.util.*;
import org.junit.*; import org.junit.runner.RunWith; import org.robolectric.*; import org.robolectric.annotation.*; import org.robolectric.shadows.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 36, shadows = SimTest.Sms.class, qualifiers = "w411dp-h891dp-420dpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SimTest {
    static String to; static List<String> texts = new ArrayList<>(); static boolean down;
    /** Stand-in for the phone network, which the simulator lacks. */
    @Implements(SmsManager.class) public static class Sms extends ShadowSmsManager {
        @Implementation protected ArrayList<String> divideMessage(String t) { if (down) throw new UnsupportedOperationException(); return new ArrayList<>(Arrays.asList(t)); }
        @Implementation protected void sendMultipartTextMessage(String d, String sc, ArrayList<String> p, ArrayList<PendingIntent> s, ArrayList<PendingIntent> dl) {
            to = d; texts.addAll(p); try { s.get(s.size()-1).send(Activity.RESULT_OK); } catch (Exception e) { throw new RuntimeException(e); } }
    }
    Application app; List<String> chat = new ArrayList<>();
    @Before public void setup() {
        to = null; texts.clear(); LiveService.running = false; down = false;
        app = RuntimeEnvironment.getApplication();
        SystemClock.setCurrentTimeMillis(1798786800000L);
        shadowOf(app).grantPermissions("android.permission.RECEIVE_SMS","android.permission.SEND_SMS","android.permission.ACCESS_FINE_LOCATION","android.permission.ACCESS_COARSE_LOCATION","android.permission.ACCESS_BACKGROUND_LOCATION","android.permission.POST_NOTIFICATIONS");
        for (String f : new String[]{"android.hardware.telephony","android.hardware.telephony.messaging"}) shadowOf(app.getPackageManager()).setSystemFeature(f, true);
        app.registerReceiver(new BroadcastReceiver(){ public void onReceive(Context c, Intent i){ Bundle b = RemoteInput.getResultsFromIntent(i); if (b!=null) chat.add(""+b.getCharSequence("key")); }}, new IntentFilter("test.REPLY"), Context.RECEIVER_EXPORTED);
        // state left by the old version: number box still filled in
        Guard.prefs(app).edit().putString("number","+15550001111").putString("code","Tiger4821").putString("log","old").commit();
        shadowOf(app.getSystemService(LocationManager.class)).setProviderEnabled("gps", true);
    }
    void fix() { Location l = new Location("gps"); l.setLatitude(40.7); l.setLongitude(-74.0); l.setAccuracy(12); l.setTime(System.currentTimeMillis()); l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        shadowOf(app.getSystemService(LocationManager.class)).simulateLocation(l); shadowOf(Looper.getMainLooper()).idle(); }
    void post(String title, String body, long time, boolean reply) {
        Intent ri = new Intent("test.REPLY").setPackage(app.getPackageName());
        Notification.Builder b = new Notification.Builder(app,"x").setSmallIcon(R.drawable.shield).setContentTitle(title).setContentText(body)
            .setStyle(new Notification.MessagingStyle(new Person.Builder().setName("Me").build()).addMessage(body, time, new Person.Builder().setName(title).build()));
        if (reply) b.addAction(new Notification.Action.Builder(null,"Reply",PendingIntent.getBroadcast(app,1,ri,PendingIntent.FLAG_MUTABLE)).addRemoteInput(new RemoteInput.Builder("key").build()).build());
        ChatListener l = Robolectric.buildService(ChatListener.class).get();
        l.onNotificationPosted(new StatusBarNotification("com.google.android.apps.messaging","com.google.android.apps.messaging",1,null,1,1,0,b.build(),android.os.Process.myUserHandle(),time));
        shadowOf(Looper.getMainLooper()).idle();
    }
    String log() { return Guard.prefs(app).getString("activity",""); }

    @Test public void rcsFromSavedContact() {
        post("Friend","Find tiger 4821",System.currentTimeMillis(),true); fix();
        System.out.println("CONTACT\n"+log()+"\n"+chat);
        assertTrue(log().contains("Phone locked")); assertEquals(2, chat.size());
        assertTrue(chat.get(0).startsWith("Locked")); assertTrue(chat.get(1).contains("q=40.70000,-74.00000"));
        long t = System.currentTimeMillis(); Guard.prefs(app).edit().putLong("last", t - 120000).commit(); t -= 120000;
        post("Friend","Find tiger 4821",t,true); assertEquals("repost must not fire again", 2, chat.size());
        post("Friend","FINDTIGER4821",System.currentTimeMillis(),true); assertEquals("second command must work", 3, chat.size());
    }
    @Test public void rcsFromUnknownNumber() {
        post("(555) 222-3333","FIND Tiger4821",System.currentTimeMillis(),true); fix();
        assertEquals("5552223333", to); assertEquals(2, texts.size()); assertTrue(texts.get(1).contains("maps.google.com")); assertTrue(log().contains("Reply sent"));
        assertTrue(log().contains("Phone locked"));
    }
    /** Builds a real GSM SMS-DELIVER PDU. */
    Intent sms(String from, String body) {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        o.write(0); o.write(4); o.write(from.length()); o.write(0x81);
        for (int i=0;i<from.length();i+=2) o.write(((i+1<from.length()?from.charAt(i+1)-48:15)<<4)|(from.charAt(i)-48));
        o.write(0); o.write(8); for (int x : new int[]{0x72,0x10,0x10,0x10,0,0,0}) o.write(x);
        byte[] u = body.getBytes(java.nio.charset.StandardCharsets.UTF_16BE); o.write(u.length); o.write(u,0,u.length);
        return new Intent("android.provider.Telephony.SMS_RECEIVED").setPackage(app.getPackageName()).putExtra("pdus", new Object[]{o.toByteArray()}).putExtra("format","3gpp");
    }
    @Test public void plainSms() throws Exception {
        Intent i = sms("5552223333","find tiger4821");
        new SmsReceiver(); app.sendBroadcast(i); shadowOf(Looper.getMainLooper()).idle(); fix();
        System.out.println("SMS\n"+log());
        assertTrue(log().contains("Phone locked")); assertEquals("5552223333", to); assertEquals(2, texts.size()); assertTrue(log().contains("Reply sent"));
    }
    @Test public void smsBlockedFallsBackToChat() {
        down = true;
        post("(555) 222-3333","tiger4821",System.currentTimeMillis(),true); fix(); assertEquals(2, chat.size());
    }
    void move(double lat) { Location l = new Location("gps"); l.setLatitude(lat); l.setLongitude(-74.0); l.setAccuracy(10); l.setTime(System.currentTimeMillis()); l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        shadowOf(app.getSystemService(LocationManager.class)).simulateLocation(l); shadowOf(Looper.getMainLooper()).idle(); }
    void minutes(int m) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(m)); }
    @Test public void liveUpdates() {
        post("Friend","tiger4821",System.currentTimeMillis(),true); fix(); assertEquals(2, chat.size());
        Intent i = null; // freeze service starts first; find the LiveService start
        for (Intent x; (x = shadowOf(app).getNextStartedService()) != null; ) if (x.getComponent().getClassName().equals(LiveService.class.getName())) { i = x; break; }
        assertNotNull("LiveService started", i);
        org.robolectric.android.controller.ServiceController<LiveService> c = Robolectric.buildService(LiveService.class, i).create().startCommand(0,1);
        assertTrue(LiveService.running); assertNotNull(shadowOf(c.get()).getLastForegroundNotification());
        for (int k=1;k<=3;k++) { move(40.7+k*0.01); minutes(2); assertEquals(2+k, chat.size()); }
        assertTrue(chat.get(4).startsWith("Live") && chat.get(4).contains("40.73"));
        minutes(2); minutes(2); assertEquals("quiet while still", 5, chat.size());
        minutes(6); assertEquals(6, chat.size()); assertTrue(chat.get(5).startsWith("Not moving"));
        for (int k=0;k<60;k++) { move(41+k*0.01); minutes(1); }
        assertTrue(chat.get(chat.size()-1).startsWith("Updates ended")); assertTrue(shadowOf(c.get()).isStoppedBySelf());
        System.out.println("LIVE "+chat.size()+" messages in an hour; longest "+chat.stream().mapToInt(String::length).max().getAsInt()+" chars\n"+chat.get(3)+"\n"+log());
        c.destroy(); assertFalse(LiveService.running);
    }
    @Test public void stopByText() {
        LiveService.running = true; post("Friend","Stop tiger4821",System.currentTimeMillis(),true);
        assertEquals(1, chat.size()); assertTrue(chat.get(0).startsWith("Updates stopped")); assertNotNull(shadowOf(app).getNextStoppedService());
    }
    @Test public void offlineTextArrivesHoursLater() { post("Friend","find tiger4821",System.currentTimeMillis()-5*3600000L,true); assertTrue(log().contains("Phone locked")); }
    @Test public void pinOnlyAndGuessLimit() {
        Guard.prefs(app).edit().putString("code","4821").commit(); long t = System.currentTimeMillis() - 60000;
        post("Friend","your bank code is 4821",t,true); post("Friend","4821",t+1,true); assertEquals(0, chat.size());
        for (int k=0;k<10;k++) { post("Guesser","FIND 100"+k,t+10+k,true); post("Guesser","FIND 100"+k,t+10+k,true); }
        post("Guesser","FIND 4821",t+100,true); assertEquals("blocked after 10", 0, chat.size());
        post("Friend","Find 4821",System.currentTimeMillis(),true); fix(); assertEquals("others still work", 2, chat.size());
        System.out.println("PIN\n"+log());
    }
    @Test public void nineWrongStillOk() { long t = System.currentTimeMillis() - 60000;
        for (int k=0;k<9;k++) { post("Friend","FIND 100"+k,t+k,true); post("Friend","FIND 100"+k,t+k,true); }
        post("Friend","Find tiger4821",System.currentTimeMillis(),true); assertEquals(1, chat.size()); }
    byte[] served = "fake new version".getBytes(); String json;
    com.sun.net.httpserver.HttpServer server() throws Exception {
        com.sun.net.httpserver.HttpServer h = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        h.createContext("/", x -> { byte[] b = x.getRequestURI().getPath().endsWith(".json") ? json.getBytes() : served; x.sendResponseHeaders(200,b.length); x.getResponseBody().write(b); x.close(); });
        h.start(); Updater.base = "http://127.0.0.1:"+h.getAddress().getPort()+"/"; return h; }
    String wait(java.util.function.Consumer<Updater.Result> f) throws Exception { String[] m = {null}; f.accept(t -> m[0] = t); for (int i=0;i<100 && m[0]==null;i++) { Thread.sleep(50); shadowOf(Looper.getMainLooper()).idle(); } return m[0]; }
    @Test public void updates() throws Exception {
        com.sun.net.httpserver.HttpServer h = server(); StringBuilder hex = new StringBuilder(); for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(served)) hex.append(String.format("%02x",b));
        int me = Updater.current(app);
        json = "{\"versionCode\":"+me+"}"; assertEquals("You have the newest version", wait(r -> Updater.check(app,r)));
        json = "{\"versionCode\":"+(me+1)+",\"versionName\":\"9.9\",\"notes\":\"Example of what changed.\",\"sha256\":\"bad\"}";
        assertEquals("Update available", wait(r -> Updater.check(app,r))); assertEquals("Update failed: damaged download", wait(r -> Updater.install(app,r)));
        json = json.replace("bad", hex); wait(r -> Updater.check(app,r));
        assertEquals("Installing update", wait(r -> Updater.install(app,r)));
        ready(); shot("update.png"); h.stop(0);
        assertEquals("Could not check for updates", wait(r -> Updater.check(app,r)));
    }
    @Test public void saysWhenUpdated() {
        new UpdateReceiver().onReceive(app, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        Notification n = shadowOf(app.getSystemService(NotificationManager.class)).getNotification(3);
        assertEquals("You now have version " + Updater.versionName(app), n.extras.getString("android.text"));
    }
    @Test public void freezeAndUnlock() {
        Guard.prefs(app).edit().putString("code","Tiger4821").commit();
        post("Friend","find tiger4821",System.currentTimeMillis(),true); fix();
        assertTrue("frozen after FIND", FreezeService.frozen(app));
        org.robolectric.android.controller.ServiceController<FreezeService> svc = Robolectric.buildService(FreezeService.class, new Intent(app, FreezeService.class)).create().startCommand(0,1);
        assertNotNull("freeze runs in foreground", shadowOf(svc.get()).getLastForegroundNotification());
        Intent shown=null; for (Intent x; (x=shadowOf(app).getNextStartedActivity())!=null; ) if (x.getComponent()!=null && x.getComponent().getClassName().equals(LockScreenActivity.class.getName())) shown=x;
        assertNotNull("lock screen shown", shown);
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON)); shadowOf(Looper.getMainLooper()).idle(); // must not crash while frozen
        long t = System.currentTimeMillis()+70000;
        post("Friend","unlock tiger4821",t,true);
        assertFalse("unfrozen after UNLOCK", FreezeService.frozen(app));
        assertTrue(log().contains("Unlocked"));
        assertEquals("stops itself once unfrozen", Service.START_NOT_STICKY, svc.get().onStartCommand(new Intent(app, FreezeService.class),0,2));
    }
    @Test public void bootClearsFreeze() {
        Guard.prefs(app).edit().putString("code","Tiger4821").putBoolean("frozen", true).putLong("frozenSince", System.currentTimeMillis()).commit();
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertFalse("reboot must clear freeze", FreezeService.frozen(app));
        assertTrue(log().contains("Freeze cleared by restart"));
    }
    @Test public void freezeAutoReleases() {
        Guard.prefs(app).edit().putString("code","Tiger4821").putBoolean("frozen", true)
            .putLong("frozenSince", System.currentTimeMillis() - FreezeService.FREEZE_MAX_MS - 1000).commit();
        int r = Robolectric.buildService(FreezeService.class, new Intent(app, FreezeService.class)).create().get()
            .onStartCommand(new Intent(app, FreezeService.class), 0, 1);
        assertEquals(Service.START_NOT_STICKY, r);
        assertFalse("expired freeze releases", FreezeService.frozen(app));
        assertTrue(log().contains("released automatically"));
    }
    private static <T extends android.view.View> T find(android.view.View v, Class<T> k) {
        if (k.isInstance(v)) return k.cast(v);
        if (v instanceof android.view.ViewGroup) { android.view.ViewGroup g=(android.view.ViewGroup)v; for (int i=0;i<g.getChildCount();i++){ T r=find(g.getChildAt(i),k); if(r!=null) return r; } }
        return null;
    }
    @Test public void lockScreenCodeUnlocks() {
        Guard.prefs(app).edit().putString("code","Tiger4821").putBoolean("frozen", true).putLong("frozenSince", System.currentTimeMillis()).commit();
        org.robolectric.android.controller.ActivityController<LockScreenActivity> a = Robolectric.buildActivity(LockScreenActivity.class).setup();
        android.view.View root = a.get().getWindow().getDecorView();
        android.widget.EditText box = find(root, android.widget.EditText.class);
        android.widget.Button go = find(root, android.widget.Button.class);
        assertNotNull(box); assertNotNull(go);
        box.setText("wrong"); go.performClick(); assertTrue("wrong code keeps it frozen", FreezeService.frozen(app));
        LiveService.running = true; // location sharing active
        box.setText("tiger 4821"); go.performClick(); // spaces/caps ignored
        assertFalse("correct code unlocks", FreezeService.frozen(app));
        boolean stopped=false; for (Intent x; (x=shadowOf(app).getNextStoppedService())!=null; ) if (x.getComponent()!=null && x.getComponent().getClassName().equals(LiveService.class.getName())) stopped=true;
        assertTrue("code-unlock stops location", stopped); LiveService.running=false;
        assertTrue(a.get().isFinishing());
        assertTrue(log().contains("Unlocked with the code on the phone"));
    }
    @Test public void textUnlockClosesLockScreen() {
        Guard.prefs(app).edit().putString("code","Tiger4821").putBoolean("frozen", true).putLong("frozenSince", System.currentTimeMillis()).commit();
        org.robolectric.android.controller.ActivityController<LockScreenActivity> a = Robolectric.buildActivity(LockScreenActivity.class).setup();
        assertFalse(a.get().isFinishing());
        post("Friend","unlock tiger4821",System.currentTimeMillis(),true); shadowOf(Looper.getMainLooper()).idle();
        assertFalse(FreezeService.frozen(app));
        assertTrue("UNLOCK text closes the lock screen", a.get().isFinishing());
    }
    @Test public void dndWhileFrozen() {
        android.app.NotificationManager nm = app.getSystemService(android.app.NotificationManager.class);
        shadowOf(nm).setNotificationPolicyAccessGranted(true);
        Guard.prefs(app).edit().putString("code","Tiger4821").commit();
        FreezeService.freeze(app);
        assertEquals(android.app.NotificationManager.INTERRUPTION_FILTER_NONE, nm.getCurrentInterruptionFilter());
        FreezeService.unfreeze(app);
        assertEquals(android.app.NotificationManager.INTERRUPTION_FILTER_ALL, nm.getCurrentInterruptionFilter());
    }
    @Test public void volumeHoldRevealsCodeBox() {
        Guard.prefs(app).edit().putString("code","Tiger4821").putBoolean("frozen", true).putLong("frozenSince", System.currentTimeMillis()).commit();
        LockScreenActivity a = Robolectric.buildActivity(LockScreenActivity.class).setup().get();
        android.widget.LinearLayout panel = find(a.getWindow().getDecorView(), android.widget.LinearLayout.class).findViewById(0); // placeholder
        // the code panel starts hidden; simulate both volume keys held then 6s passing
        a.onKeyDown(android.view.KeyEvent.KEYCODE_VOLUME_UP, new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_VOLUME_UP));
        a.onKeyDown(android.view.KeyEvent.KEYCODE_VOLUME_DOWN, new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_VOLUME_DOWN));
        android.widget.EditText box = find(a.getWindow().getDecorView(), android.widget.EditText.class);
        assertEquals("hidden before hold", android.view.View.INVISIBLE, ((android.view.View)box.getParent()).getVisibility());
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(6));
        assertEquals("revealed after 6s", android.view.View.VISIBLE, ((android.view.View)box.getParent()).getVisibility());
    }
    @Test public void wrongCodeAndNormalTextsDoNothing() {
        post("Friend","FIND tiger4822",System.currentTimeMillis(),true); post("Friend","happy new year",System.currentTimeMillis(),true); fix();
        assertEquals(0, chat.size()); assertFalse(log().contains("locked")); assertTrue(log().contains("didn't match"));
    }
    void shot(String name) throws Exception {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get(); shadowOf(Looper.getMainLooper()).idle();
        View v = a.getWindow().getDecorView(); Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888); v.draw(new Canvas(b));
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(name)) { b.compress(Bitmap.CompressFormat.PNG, 90, o); }
    }
    void ready() { Settings.Secure.putString(app.getContentResolver(),"enabled_notification_listeners","com.phoneguard.app/com.phoneguard.app.ChatListener");
        shadowOf(app.getSystemService(PowerManager.class)).setIgnoringBatteryOptimizations("com.phoneguard.app", true); }
    @Test public void screenReady() throws Exception { ready(); post("Friend","Find tiger 4821",System.currentTimeMillis(),true); fix(); shot("ready.png"); }
    @Test public void screenSetup() throws Exception { shot("setup.png"); }
    @Test public void screenLive() throws Exception { ready(); LiveService.running = true; shot("live.png"); }
    @Test @Config(qualifiers="+night") public void screenDark() throws Exception { ready(); shot("dark.png"); }
}
