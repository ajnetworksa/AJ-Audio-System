package com.ajnetwork.ajpanel;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import static com.ajnetwork.ajpanel.Kit.*;

/**
 * Door station ring popup (INTEGRATION.md C13). Opens by itself over anything (also YouTube, the screensaver) when
 * {@code sensor.ajnetweb_doorbell} goes "ringing" and Room Access lets this panel see the door station:
 * station name, live picture (HA camera via camera_proxy_stream, else the ring snapshot), ring tone,
 * one Open button per door this panel may open (owner PIN when set), Close.
 * Closes when the ring is over (sensor idle), when another screen answered, or after {@code show_seconds}.
 */
public class CallActivity extends Activity {
    static volatile CallActivity cur;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Cfg cfg;
    private long opened;
    private TextView status;
    private FrameLayout pic;
    private String shownPic = "";
    private Ringer ringer;
    private LinearLayout buttons;

    /** doorbell rang: show the popup (or refresh it) */
    static void ring(Context c) {
        CallActivity a = cur;
        if (a != null && !a.isFinishing()) { a.h.post(a::refresh); a.opened = System.currentTimeMillis(); if (a.ringer != null) a.ringer.restart(); return; }
        try { c.startActivity(new Intent(c, CallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)); }
        catch (Exception e) { Log.i("doorbell: cannot show popup: " + e.getMessage()); }
    }
    /** events of the Intercom panel route (main thread) */
    static void onDoorEvent(Context c, JSONObject ev) {
        CallActivity a = cur;
        if (a != null && "door_call".equals(ev.optString("event"))) a.refresh();
    }

    private static DashHub hub() { PanelService s = PanelService.instance; return s == null ? null : s.hub; }
    private static Ha ha() { DashHub d = hub(); return d == null ? null : d.ha; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cfg = new Cfg(this);
        cur = this;
        opened = System.currentTimeMillis();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN);
        Nav.setup(this);
        Nav.applyLook(cfg);
        build();
        ringer = new Ringer(); ringer.start();
        h.postDelayed(watch, 1000);
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); refresh(); }
    @Override protected void onDestroy() {
        if (cur == this) cur = null;
        h.removeCallbacksAndMessages(null);
        if (ringer != null) ringer.stop();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ layout
    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF07080A);
        root.setLayoutDirection(Lang.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(u(32), u(24), u(32), u(26));
        // top: bell · station · time · close
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(new Glyph.V(this, Glyph.BELL, 0xFFFF9F43), new LinearLayout.LayoutParams(u(34), u(34)));
        LinearLayout titles = new LinearLayout(this); titles.setOrientation(LinearLayout.VERTICAL); titles.setPaddingRelative(u(16), 0, 0, 0);
        TextView title = tv(this, "", 28, 0xFFF1F2F4, MED); title.setTag("title");
        status = tv(this, "", 16, 0xFF9CA0A8, REG);
        titles.addView(title); titles.addView(status);
        top.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout x = round(Glyph.CLOSE, 0xFF23262C, 0xFFF1F2F4); x.setOnClickListener(v -> close());
        top.addView(x, new LinearLayout.LayoutParams(u(56), u(56)));
        col.addView(top, new LinearLayout.LayoutParams(-1, u(64)));
        // picture
        pic = new FrameLayout(this);
        GradientDrawable pg = new GradientDrawable(); pg.setColor(0xFF000000); pg.setCornerRadius(uf(24)); pic.setBackground(pg);
        pic.setClipToOutline(true);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, 0, 1); pp.topMargin = u(18); pp.bottomMargin = u(20);
        col.addView(pic, pp);
        buttons = new LinearLayout(this); buttons.setGravity(Gravity.CENTER);
        col.addView(buttons, new LinearLayout.LayoutParams(-1, u(76)));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        refresh();
    }

    private FrameLayout round(int glyph, int bg, int fg) {
        FrameLayout f = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable(); g.setColor(bg); g.setCornerRadius(uf(40)); f.setBackground(g);
        f.addView(new Glyph.V(this, glyph, fg), new FrameLayout.LayoutParams(u(26), u(26), Gravity.CENTER));
        f.setClickable(true); Kit.pressable(f);
        return f;
    }
    /** wide pill button with icon + text */
    View pill(int glyph, String text, int bg, int fg, View.OnClickListener on) {
        LinearLayout b = new LinearLayout(this); b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable(); g.setColor(bg); g.setCornerRadius(uf(38)); b.setBackground(g);
        b.setPadding(u(26), 0, u(30), 0);
        if (glyph != 0) b.addView(new Glyph.V(this, glyph, fg), new LinearLayout.LayoutParams(u(26), u(26)));
        TextView t = tv(this, text, 20, fg, MED); t.setPaddingRelative(glyph != 0 ? u(12) : 0, 0, 0, 0);
        b.addView(t);
        b.setClickable(true); Kit.pressable(b);
        b.setOnClickListener(on);
        return b;
    }
    void addButton(View v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, u(76)); p.setMarginStart(buttons.getChildCount() > 0 ? u(16) : 0);
        buttons.addView(v, p);
    }

    // ------------------------------------------------------------------ state
    JSONObject bellAttrs() { Ha a = ha(); return a == null ? new JSONObject() : a.attrs(Dash.DOORBELL); }
    String stationId() { return bellAttrs().optString("station_id", ""); }

    void refresh() {
        Ha a = ha();
        JSONObject at = bellAttrs();
        String station = at.optString("station", "");
        TextView title = getWindow().getDecorView().findViewWithTag("title");
        if (title != null) title.setText(station.isEmpty() ? Lang.s("doorbell") : station + " " + Lang.s("ringing"));
        JSONObject call = at.optJSONObject("call");
        String rang = at.optString("rang_at", "");
        String when = "";
        try { if (!rang.isEmpty()) when = new SimpleDateFormat("HH:mm", Locale.US).format(parseIso(rang)); } catch (Exception ignored) { }
        String st = when;
        if (call != null && "answered".equals(call.optString("state")) && !call.optString("by").isEmpty())
            st = (st.isEmpty() ? "" : st + " · ") + Lang.fs("answered_by", call.optString("by"));
        if (statusOverride == null) status.setText(st);
        showPicture(a, at);
        buildButtons(at);
    }
    String statusOverride;
    void say(String s) { statusOverride = s; status.setText(s); h.removeCallbacks(clearSay); h.postDelayed(clearSay, 5000); }
    private final Runnable clearSay = () -> { statusOverride = null; refresh(); };

    static Date parseIso(String s) throws Exception {
        String t = s.length() > 19 ? s.substring(0, 19) : s;
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone(s.endsWith("Z") || s.contains("+00:00") ? "UTC" : java.util.TimeZone.getDefault().getID()));
        return f.parse(t);
    }

    /** HA camera of the station (live MJPEG) > ring snapshot (/local/…) > the add-on's door snapshot */
    void showPicture(Ha a, JSONObject at) {
        String cam = at.optString("camera", "");
        Media.Source src = CallActivity::ha;
        String want;
        if (a != null && cam.startsWith("camera.") && a.state(cam) != null) want = "live:" + cam;
        else if (!at.optString("snapshot", "").isEmpty()) want = "snap:" + at.optString("snapshot");
        else want = "none";
        if (want.equals(shownPic)) return;
        shownPic = want;
        pic.removeAllViews();
        if (want.startsWith("live:")) pic.addView(new Media.Live(this, src, cam), new FrameLayout.LayoutParams(-1, -1));
        else if (want.startsWith("snap:")) pic.addView(new Media.Still(this, src, at.optString("snapshot"), "", 0).radius(24), new FrameLayout.LayoutParams(-1, -1));
        else pic.addView(new Glyph.V(this, Glyph.DOOR, 0xFF3A3E46), new FrameLayout.LayoutParams(u(120), u(120), Gravity.CENTER));
    }

    /** Open per door this panel may open (Room Access open_doors + the add-on's own answer) + Close */
    void buildButtons(JSONObject at) {
        buttons.removeAllViews();
        DashHub hub = hub();
        Dash d = hub == null ? new Dash() : hub.dash;
        DoorApi api = hub == null ? null : hub.door;
        JSONArray doors = at.optJSONArray("doors");
        for (int i = 0; doors != null && i < doors.length(); i++) {
            JSONObject dr = doors.optJSONObject(i); if (dr == null) continue;
            int n = dr.optInt("door", 1);
            if (!d.feat.mayOpen(n) || !apiAllowsDoor(api, n)) continue;
            String name = dr.optString("name", "Door " + n), button = dr.optString("button", "");
            addButton(pill(Glyph.UNLOCK, Lang.fs("open_door", name), 0xFF1F7A3E, 0xFFFFFFFF, v -> withPin(() -> open(n, name, button))));
        }
        extraButtons();
        addButton(pill(Glyph.CLOSE, Lang.s("close_cmd"), 0xFF2A2D33, 0xFFF1F2F4, v -> close()));
    }
    /** 0.11: Answer / Hang up */
    void extraButtons() { }
    static boolean apiAllowsDoor(DoorApi api, int n) {
        if (api == null || !api.available || api.info == null) return true;
        JSONObject al = api.info.optJSONObject("allow");
        JSONArray od = al == null ? null : al.optJSONArray("open_doors");
        if (od == null) return true;
        for (int i = 0; i < od.length(); i++) if (od.optInt(i) == n) return true;
        return false;
    }

    void open(int door, String name, String button) {
        say(Lang.s("connecting"));
        openDoor(door, button, ok -> { say(ok ? Lang.fs("door_opened", name) : Lang.s("door_failed")); if (ok && ringer != null) ringer.stop(); });
    }

    /**
     * Opens a door: through the Intercom panel route when there (checks open_doors on the add-on side too), else by
     * pressing the add-on's helper input_button.ajnetweb_open_door_&lt;n&gt; in Home Assistant. {@code done} on the main thread.
     */
    static void openDoor(int door, String button, java.util.function.Consumer<Boolean> done) {
        DashHub hub = hub();
        DoorApi api = hub == null ? null : hub.door;
        Ha a = ha();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            boolean ok;
            if (api != null && api.available) { JSONObject r = api.openDoor(door); ok = r != null && r.optBoolean("ok"); }
            else if (a != null && button != null && !button.isEmpty()) {
                final boolean[] res = {false}; final java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
                a.call("input_button", "press", button, null, (o, r, e) -> { res[0] = o; l.countDown(); });
                try { l.await(5, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                ok = res[0];
            } else ok = false;
            Log.i("door station: open door " + door + " → " + (ok ? "ok" : "failed"));
            main.post(() -> done.accept(ok));
        }, "door-open").start();
    }

    // ------------------------------------------------------------------ PIN (owner PIN of this panel, if set)
    void withPin(Runnable ok) {
        if (!cfg.hasPin(Cfg.OWNER) && !cfg.hasPin(Cfg.INSTALLER)) { ok.run(); return; }
        android.widget.EditText e = new android.widget.EditText(this);
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setGravity(Gravity.CENTER); e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, uf(28));
        android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(Lang.s("enter_pin")).setView(e)
                .setPositiveButton("OK", (di, w) -> { if (cfg.checkPin(Cfg.OWNER, e.getText().toString())) ok.run(); else say(Lang.s("wrong_pin")); })
                .setNegativeButton(Lang.s("cancel"), null).create();
        dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dlg.show();
    }

    // ------------------------------------------------------------------ closing
    boolean inCall() { return false; }
    private final Runnable watch = new Runnable() { public void run() { check(); h.postDelayed(this, 1000); } };
    private void check() {
        if (inCall()) return;
        JSONObject at = bellAttrs();
        Ha a = ha();
        String st = a == null ? "idle" : a.stateOf(Dash.DOORBELL);
        JSONObject call = at.optJSONObject("call");
        String cs = call == null ? "" : call.optString("state");
        long age = System.currentTimeMillis() - opened;
        int show = Math.max(20, at.optInt("show_seconds", 60));
        if (age > show * 1000L) { close(); return; }
        // ring over or answered on another screen (a few seconds grace so a late "idle" does not flash the popup away)
        if (age > 4000 && !"ringing".equals(st) && !"ringing".equals(cs)) { if (ringer != null) ringer.stop(); if (age > 8000) close(); }
    }
    void close() { if (ringer != null) ringer.stop(); finish(); }

    @Override public void onBackPressed() { close(); }

    // ------------------------------------------------------------------ ring tone
    /** two-tone chime every 2.5 s for up to 30 s, on the notification stream */
    static final class Ringer {
        private volatile boolean run; private Thread t; private long until;
        void start() { until = System.currentTimeMillis() + 30_000; if (run) return; run = true; t = new Thread(this::loop, "ring"); t.setDaemon(true); t.start(); }
        void restart() { until = System.currentTimeMillis() + 30_000; if (!run) start(); }
        void stop() { run = false; if (t != null) t.interrupt(); }
        private void loop() {
            short[] pcm = chime();
            AudioTrack tr = null;
            try {
                tr = new AudioTrack(AudioManager.STREAM_NOTIFICATION, 44100, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, pcm.length * 2, AudioTrack.MODE_STATIC);
                tr.write(pcm, 0, pcm.length);
                while (run && System.currentTimeMillis() < until) {
                    tr.stop(); tr.reloadStaticData(); tr.play();
                    Thread.sleep(2500);
                }
            } catch (InterruptedException ignored) {
            } catch (Exception e) { Log.i("doorbell: ring tone failed: " + e.getMessage());
            } finally { if (tr != null) try { tr.stop(); tr.release(); } catch (Exception ignored) { } run = false; }
        }
        static short[] chime() {
            int rate = 44100; double[][] tones = {{988, 0.30}, {784, 0.55}};
            int total = 0; for (double[] t : tones) total += (int) (t[1] * rate);
            short[] o = new short[total]; int k = 0;
            for (double[] t : tones) {
                int len = (int) (t[1] * rate);
                for (int i = 0; i < len; i++) {
                    double env = Math.min(1, i / (rate * 0.01)) * Math.exp(-2.6 * i / len);
                    o[k++] = (short) (Math.sin(2 * Math.PI * t[0] * i / rate) * env * 0.7 * 32767);
                }
            }
            return o;
        }
    }
}
