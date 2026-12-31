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
 * Door station ring popup and calls (INTEGRATION.md C13).
 * <ul>
 * <li><b>DOOR</b>: opens by itself over anything (also YouTube, the screensaver) when {@code sensor.ajnetweb_doorbell}
 *   goes "ringing" and Room Access lets this panel see the door station: station name, live picture (HA camera via
 *   camera_proxy_stream, else the ring snapshot), ring tone, Open per door this panel may open (owner PIN), Close.
 *   <b>Answer</b> (0.11, Intercom 1.10+): {@code /door/call answer} + WebRTC talk with the station ({@code /door/webrtc},
 *   go2rtc in HA does the talk-back); Mute, Hang up. Closes when the ring is over, another screen answered, or after
 *   {@code show_seconds}.</li>
 * <li><b>IN</b> / <b>OUT</b>: room-to-room calls between panels ({@code /intercom/call|answer|hangup}, events from
 *   {@code /events}). Audio both ways (+ the other side's video if it sends one).</li>
 * </ul>
 * Talk runs in a WebView ({@code assets/rtc.html}, Android's built-in WebRTC – no native library); signalling stays
 * here. The add-on gets all ICE candidates in the SDP (no trickle). The panel's music is muted here while talking.
 */
public class CallActivity extends Activity {
    static volatile CallActivity cur;
    static final String DOOR = "door", IN = "in", OUT = "out";
    /** an incoming call's offer (too big for an Intent extra on old Androids) */
    private static volatile JSONObject pendingIncoming;
    private String mode = DOOR, callId = "", peer = "", toId = "";
    private boolean talking, muted, connected;
    /** opened from the Door page (0.14): live picture of the station + Talk, no ring; a real ring turns it into the popup */
    private boolean viewOnly; private String viewStation = "";
    private android.webkit.WebView web;
    private int oldAudioMode = -99; private boolean oldSpeaker;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Cfg cfg;
    private long opened;
    private TextView status;
    private FrameLayout pic;
    private String shownPic = "";
    private Ringer ringer;
    private android.view.ViewGroup buttons;

    /** doorbell rang: show the popup (or refresh it) */
    static void ring(Context c) {
        CallActivity a = cur;
        if (a != null && !a.isFinishing()) {
            if (!DOOR.equals(a.mode)) { Log.i("doorbell: ring while in a room call – not shown"); return; }
            if (a.viewOnly && !a.talking) { a.viewOnly = false; a.shownPic = ""; }
            a.h.post(a::refresh); a.opened = System.currentTimeMillis(); if (a.ringer != null && !a.talking) a.ringer.restart(); return;
        }
        try { c.startActivity(new Intent(c, CallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)); }
        catch (Exception e) { Log.i("doorbell: cannot show popup: " + e.getMessage()); }
    }
    /** events of the Intercom panel route (main thread) */
    static void onDoorEvent(Context c, JSONObject ev) {
        CallActivity a = cur;
        String kind = ev.optString("event"), id = ev.optString("call_id");
        switch (kind) {
            case "door_call":
                if (a != null && DOOR.equals(a.mode)) {
                    if (a.talking && "idle".equals(ev.optString("state"))) a.end(false);   // station hung up / call timed out
                    else a.refresh();
                }
                return;
            case "intercom_incoming_call": {
                DashHub hub = hub(); DoorApi api = hub == null ? null : hub.door;
                if (a != null && (a.talking || !DOOR.equals(a.mode))) {          // busy: tell the caller
                    if (api != null) new Thread(() -> api.hangup(id, "busy"), "call-busy").start();
                    return;
                }
                pendingIncoming = ev;
                Log.i("intercom: incoming call from " + ev.optString("from_name"));
                try { c.startActivity(new Intent(c, CallActivity.class).putExtra("mode", IN).putExtra("call_id", id)
                        .putExtra("peer", ev.optString("from_name")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                catch (Exception e) { Log.i("intercom: cannot show call: " + e.getMessage()); }
                return;
            }
            case "intercom_call_answered":
                if (a != null && OUT.equals(a.mode) && id.equals(a.callId)) a.remoteAnswer(ev.optString("sdp_answer"));
                return;
            case "intercom_call_ended":
                if (a != null && !DOOR.equals(a.mode) && id.equals(a.callId)) { Log.i("intercom: call ended (" + ev.optString("reason") + ")"); a.end(false); }
                return;
            default:
        }
    }
    /** Door page → door station: watch it and talk, without a ring */
    static void view(Context c, String stationId, String name) {
        if (cur != null) return;
        c.startActivity(new Intent(c, CallActivity.class).putExtra("mode", DOOR).putExtra("view", true)
                .putExtra("station_id", stationId).putExtra("peer", name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    /** call another panel (Door page → PANELS → Call) */
    static void callOut(Context c, String toId, String name) {
        if (cur != null) return;
        c.startActivity(new Intent(c, CallActivity.class).putExtra("mode", OUT).putExtra("to_id", toId).putExtra("peer", name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private static DashHub hub() { PanelService s = PanelService.instance; return s == null ? null : s.hub; }
    private static Ha ha() { DashHub d = hub(); return d == null ? null : d.ha; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cfg = new Cfg(this);
        cur = this;
        opened = System.currentTimeMillis();
        Intent in = getIntent();
        if (in.hasExtra("mode")) mode = in.getStringExtra("mode");
        callId = str(in.getStringExtra("call_id")); peer = str(in.getStringExtra("peer")); toId = str(in.getStringExtra("to_id"));
        viewOnly = in.getBooleanExtra("view", false); viewStation = str(in.getStringExtra("station_id"));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN);
        Nav.setup(this);
        Nav.applyLook(cfg);
        build();
        ringer = new Ringer();
        if (!OUT.equals(mode) && !viewOnly) ringer.start();
        h.postDelayed(watch, 1000);
        // ask for the microphone while it rings, so it is there when answered; an outgoing call waits for the answer
        if (OUT.equals(mode)) withMic(this::startTalk); else if (!micGranted()) askMic();
    }

    // ------------------------------------------------------------------ microphone permission (0.13.3, BUG-042)
    private Runnable afterMic; private boolean micAsking;
    private boolean micGranted() {
        return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    private void askMic() {
        if (micAsking) return;
        micAsking = true;
        requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 7);
    }
    /** runs r once Android has answered the microphone question (granted or not: without it the call is listen-only) */
    private void withMic(Runnable r) {
        if (micGranted()) { r.run(); return; }
        afterMic = r; askMic();
    }
    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code != 7) return;
        micAsking = false;
        if (!micGranted()) Log.i("call: microphone not allowed – listen only");
        Runnable r = afterMic; afterMic = null;
        if (r != null && !isFinishing()) r.run();
    }
    private static String str(String s) { return s == null ? "" : s; }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); refresh(); }
    @Override protected void onDestroy() {
        if (cur == this) cur = null;
        h.removeCallbacksAndMessages(null);
        if (ringer != null) ringer.stop();
        stopWeb();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ layout
    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF07080A);
        root.setLayoutDirection(Lang.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        if (Kit.compact) col.setPadding(u(14), u(10), u(14), u(12)); else col.setPadding(u(32), u(24), u(32), u(26));
        // top: bell · station · time · close
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(new Glyph.V(this, Glyph.BELL, 0xFFFF9F43), new LinearLayout.LayoutParams(u(34), u(34)));
        LinearLayout titles = new LinearLayout(this); titles.setOrientation(LinearLayout.VERTICAL); titles.setPaddingRelative(u(16), 0, 0, 0);
        TextView title = tv(this, "", Kit.compact ? 20 : 28, 0xFFF1F2F4, MED); title.setTag("title");
        status = tv(this, "", Kit.compact ? 14 : 16, 0xFF9CA0A8, REG);
        titles.addView(title); titles.addView(status);
        top.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout x = round(Glyph.CLOSE, 0xFF23262C, 0xFFF1F2F4); x.setOnClickListener(v -> close());
        top.addView(x, new LinearLayout.LayoutParams(u(Kit.compact ? 46 : 56), u(Kit.compact ? 46 : 56)));
        col.addView(top, new LinearLayout.LayoutParams(-1, u(Kit.compact ? 52 : 64)));
        // picture
        pic = new FrameLayout(this);
        GradientDrawable pg = new GradientDrawable(); pg.setColor(0xFF000000); pg.setCornerRadius(uf(24)); pic.setBackground(pg);
        pic.setClipToOutline(true);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, 0, 1); pp.topMargin = u(Kit.compact ? 10 : 18); pp.bottomMargin = u(Kit.compact ? 10 : 20);
        col.addView(pic, pp);
        if (Kit.compact) {
            // 480×480: buttons two per row under the picture
            buttons = new Kit.Flow(this, 2, 58, 10);
            col.addView(buttons, new LinearLayout.LayoutParams(-1, -2));
        } else {
            LinearLayout bl = new LinearLayout(this); bl.setGravity(Gravity.CENTER); buttons = bl;
            col.addView(buttons, new LinearLayout.LayoutParams(-1, u(76)));
        }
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
        b.setPadding(u(Kit.compact ? 12 : 26), 0, u(Kit.compact ? 14 : 30), 0);
        if (glyph != 0) b.addView(new Glyph.V(this, glyph, fg), new LinearLayout.LayoutParams(u(Kit.compact ? 22 : 26), u(Kit.compact ? 22 : 26)));
        TextView t = tv(this, text, Kit.compact ? 16 : 20, fg, MED); t.setPaddingRelative(glyph != 0 ? u(Kit.compact ? 8 : 12) : 0, 0, 0, 0);
        b.addView(t);
        b.setClickable(true); Kit.pressable(b);
        b.setOnClickListener(on);
        return b;
    }
    void addButton(View v) {
        if (Kit.compact) { buttons.addView(v, new Kit.Flow.Span(1)); return; }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, u(76)); p.setMarginStart(buttons.getChildCount() > 0 ? u(16) : 0);
        buttons.addView(v, p);
    }

    // ------------------------------------------------------------------ state
    JSONObject bellAttrs() { Ha a = ha(); return a == null ? new JSONObject() : a.attrs(Dash.DOORBELL); }
    String stationId() { return viewOnly ? viewStation : bellAttrs().optString("station_id", ""); }

    void refresh() {
        Ha a = ha();
        JSONObject at = bellAttrs();
        String station = at.optString("station", "");
        TextView title = getWindow().getDecorView().findViewWithTag("title");
        if (!DOOR.equals(mode)) {
            if (title != null) title.setText(IN.equals(mode) && !talking ? peer + " " + Lang.s("incoming_call") : peer);
            if (statusOverride == null) status.setText(talking ? (connected ? Lang.s("talking") : OUT.equals(mode) && !connected ? Lang.s("calling") : Lang.s("connecting_call")) : Lang.s("intercom"));
            if (pic.getChildCount() == 0 || "door".equals(shownPic.split(":")[0])) { shownPic = "call"; pic.removeAllViews(); pic.addView(new Glyph.V(this, Glyph.INTERCOM, 0xFF3A3E46), new FrameLayout.LayoutParams(u(140), u(140), Gravity.CENTER)); }
            buildButtons(at);
            return;
        }
        if (viewOnly) {
            if (title != null) title.setText(peer.isEmpty() ? Lang.s("doorbell") : peer);
            if (statusOverride == null) status.setText(talking ? (connected ? Lang.s("talking") : Lang.s("connecting_call")) : Lang.s(api() != null && api().lastEventOnly(viewStation) ? "last_visitor" : "live"));
            if (!talking && !"view".equals(shownPic)) {
                shownPic = "view"; pic.removeAllViews();
                DoorApi api = api(); String sid = viewStation;
                pic.addView(new Media.Still(this, CallActivity::ha, "door:" + sid, "", api != null && api.lastEventOnly(sid) ? 0 : 1000).radius(24).from(() -> api == null ? null : api.doorSnapshot(sid)),
                        new FrameLayout.LayoutParams(-1, -1));
            }
            buildButtons(at);
            return;
        }
        if (title != null) title.setText(station.isEmpty() ? Lang.s("doorbell") : station + " " + Lang.s("ringing"));
        JSONObject call = at.optJSONObject("call");
        String rang = at.optString("rang_at", "");
        String when = "";
        try { if (!rang.isEmpty()) when = new SimpleDateFormat("HH:mm", Locale.US).format(parseIso(rang)); } catch (Exception ignored) { }
        String st = when;
        if (call != null && "answered".equals(call.optString("state")) && !call.optString("by").isEmpty())
            st = (st.isEmpty() ? "" : st + " · ") + Lang.fs("answered_by", call.optString("by"));
        if (talking) st = connected ? Lang.s("talking") : Lang.s("connecting_call");
        if (statusOverride == null) status.setText(st);
        if (!talking) showPicture(a, at);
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
        if (!DOOR.equals(mode)) {
            if (IN.equals(mode) && !talking) {
                addButton(pill(Glyph.PHONE, Lang.s("answer"), 0xFF1F7A3E, 0xFFFFFFFF, v -> answerRoom()));
                addButton(pill(Glyph.HANGUP, Lang.s("reject"), 0xFFB3261E, 0xFFFFFFFF, v -> end(true)));
            } else {
                if (talking) addButton(pill(muted ? Glyph.MIC_OFF : Glyph.MIC, Lang.s(muted ? "mic_off" : "mute"), 0xFF2A2D33, 0xFFF1F2F4, v -> toggleMute()));
                addButton(pill(Glyph.HANGUP, Lang.s("hang_up"), 0xFFB3261E, 0xFFFFFFFF, v -> end(true)));
            }
            return;
        }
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
        if (talking) {
            addButton(pill(muted ? Glyph.MIC_OFF : Glyph.MIC, Lang.s(muted ? "mic_off" : "mute"), 0xFF2A2D33, 0xFFF1F2F4, v -> toggleMute()));
            addButton(pill(Glyph.HANGUP, Lang.s("hang_up"), 0xFFB3261E, 0xFFFFFFFF, v -> end(true)));
            return;
        }
        if (api != null && api.available && api.canTalk(stationId()))
            addButton(viewOnly ? pill(Glyph.MIC, Lang.s("talk"), 0xFF1F7A3E, 0xFFFFFFFF, v -> { talking = true; refresh(); withMic(this::startTalk); })
                    : pill(Glyph.PHONE, Lang.s("answer"), 0xFF1F7A3E, 0xFFFFFFFF, v -> answerDoor()));
        addButton(pill(Glyph.CLOSE, Lang.s("close_cmd"), 0xFF2A2D33, 0xFFF1F2F4, v -> close()));
    }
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

    // ------------------------------------------------------------------ talking (0.11)
    private DoorApi api() { DashHub hub = hub(); return hub == null ? null : hub.door; }
    static final String ORIGIN_HOST = "ajpanel.invalid";

    /** door station: tell the add-on we answer (other screens close), then WebRTC with the station */
    void answerDoor() {
        DoorApi api = api();
        if (api == null || !api.available) { say(Lang.s("no_talk")); return; }
        if (ringer != null) ringer.stop();
        talking = true; refresh(); say(Lang.s("connecting_call"));
        String sid = stationId();
        new Thread(() -> {
            JSONObject r = api.doorCall("answer", sid);
            boolean ok = r != null && r.optBoolean("ok");
            Log.i("door station: answer → " + (ok ? "ok" : "failed"));
            h.post(() -> { if (ok) withMic(this::startTalk); else { talking = false; say(Lang.s("call_failed")); refresh(); } });
        }, "door-answer").start();
    }
    void answerRoom() {
        if (ringer != null) ringer.stop();
        talking = true; refresh();
        withMic(this::startTalk);
    }
    private void toggleMute() { muted = !muted; js("mute(" + muted + ")"); refresh(); }

    /** loads rtc.html; when ready: door/out → offer, in → answer the pending offer */
    @android.annotation.SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    void startTalk() {
        talking = true;
        PanelService s = PanelService.instance; if (s != null) s.muteForCall(true);
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (oldAudioMode == -99) { oldAudioMode = am.getMode(); oldSpeaker = am.isSpeakerphoneOn(); }
        am.setMode(android.media.AudioManager.MODE_IN_COMMUNICATION); am.setSpeakerphoneOn(true);
        web = new android.webkit.WebView(this);
        android.webkit.WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setAllowFileAccess(false); ws.setAllowContentAccess(false);
        web.setBackgroundColor(0xFF000000);
        web.addJavascriptInterface(new Bridge(), "AJ");
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public void onPermissionRequest(android.webkit.PermissionRequest r) {
                // only our own page runs here (loaded as https://ajpanel.invalid/, nothing goes to the network): microphone ok
                if (r.getOrigin() != null && ORIGIN_HOST.equals(r.getOrigin().getHost())) r.grant(r.getResources()); else r.deny();
            }
        });
        web.setWebViewClient(new android.webkit.WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(android.webkit.WebView v, String url) { return true; }   // never navigate anywhere
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(android.webkit.WebView v, String url) {
                return new android.webkit.WebResourceResponse("text/plain", "utf-8", new java.io.ByteArrayInputStream(new byte[0]));   // no network loads
            }
            @Override public void onPageFinished(android.webkit.WebView v, String url) {
                DoorApi api = api();
                String ice = api == null ? "[]" : api.iceServers().toString();
                if (IN.equals(mode)) {
                    JSONObject ev = pendingIncoming;
                    String sdp = ev == null || !callId.equals(ev.optString("call_id")) ? "" : ev.optString("sdp_offer");
                    if (sdp.isEmpty()) { say(Lang.s("call_failed")); end(true); return; }
                    js("answerOffer(" + JSONObject.quote(ice) + "," + JSONObject.quote(sdp) + ")");
                } else js("offer(" + JSONObject.quote(ice) + "," + DOOR.equals(mode) + ")");
            }
        });
        // door: the station's video fills the picture; room calls: audio, the WebView stays tiny behind the icon
        if (DOOR.equals(mode)) { pic.removeAllViews(); shownPic = "talk"; pic.addView(web, new FrameLayout.LayoutParams(-1, -1)); }
        else pic.addView(web, 0, new FrameLayout.LayoutParams(1, 1));
        // a secure origin is needed for the microphone (getUserMedia); the page comes from the APK, not the network
        String html;
        try (java.io.InputStream in = getAssets().open("rtc.html")) { java.util.Scanner sc = new java.util.Scanner(in, "UTF-8").useDelimiter("\\A"); html = sc.hasNext() ? sc.next() : ""; }
        catch (Exception e) { html = ""; }
        web.loadDataWithBaseURL("https://" + ORIGIN_HOST + "/", html, "text/html", "utf-8", null);
        refresh();
    }

    private void js(String code) { h.post(() -> { if (web != null) web.evaluateJavascript(code, null); }); }

    void remoteAnswer(String sdp) {
        if (sdp == null || !sdp.startsWith("v=")) { say(Lang.s("call_failed")); return; }
        js("remoteAnswer(" + JSONObject.quote(sdp) + ")");
    }

    /** JavaScript → app (WebView's own thread: network calls are fine here) */
    final class Bridge {
        @android.webkit.JavascriptInterface public void offer(String sdp) {
            DoorApi api = api();
            if (api == null) { h.post(() -> { say(Lang.s("call_failed")); end(false); }); return; }
            if (DOOR.equals(mode)) {
                String ans = api.doorWebrtc(stationId(), sdp);
                Log.i("door station: talk " + (ans != null && ans.startsWith("v=") ? "answer received" : "failed: " + (ans == null ? "no answer" : ans.length() > 100 ? ans.substring(0, 100) : ans)));
                h.post(() -> { if (ans != null && ans.startsWith("v=")) remoteAnswer(ans); else { say(Lang.s("call_failed")); } });
            } else if (OUT.equals(mode)) {
                JSONObject r = api.call(toId, "audio", sdp);
                String id = r == null ? "" : r.optString("call_id");
                Log.i("intercom: calling " + peer + " → " + (id.isEmpty() ? "failed " + (r == null ? "" : r.optString("error")) : id));
                h.post(() -> { if (id.isEmpty()) { say(r == null ? Lang.s("call_failed") : r.optString("error", Lang.s("call_failed"))); h.postDelayed(() -> end(false), 2500); } else { callId = id; refresh(); } });
            }
        }
        @android.webkit.JavascriptInterface public void answer(String sdp) {
            DoorApi api = api();
            JSONObject r = api == null ? null : api.answer(callId, sdp);
            boolean ok = r != null && r.optBoolean("ok");
            Log.i("intercom: answered " + peer + " → " + (ok ? "ok" : "failed"));
            if (!ok) h.post(() -> { say(Lang.s("call_failed")); h.postDelayed(() -> end(false), 2500); });
        }
        @android.webkit.JavascriptInterface public void state(String st) {
            h.post(() -> {
                if ("connected".equals(st) || "completed".equals(st)) { if (!connected) { connected = true; statusOverride = null; refresh(); } }
                else if ("failed".equals(st)) { say(Lang.s("call_failed")); h.postDelayed(() -> end(true), 3000); }
                else if ("closed".equals(st) && talking) end(false);
            });
        }
        @android.webkit.JavascriptInterface public void log(String m) { Log.i("talk: " + m); }
    }

    /** hang up: tell the other side when we end it ({@code notify}), stop media, restore audio, close */
    void end(boolean notify) {
        if (isFinishing()) return;
        DoorApi api = api();
        String sid = stationId(), id = callId;
        boolean wasTalking = talking;
        if (notify && api != null) new Thread(() -> {
            if (DOOR.equals(mode)) { if (wasTalking && !viewOnly) api.doorCall("hangup", sid); }
            else if (!id.isEmpty()) api.hangup(id, IN.equals(mode) && !wasTalking ? "rejected" : "user_hangup");
        }, "call-end").start();
        talking = false;
        if (ringer != null) ringer.stop();
        stopWeb();
        finish();
    }
    private void stopWeb() {
        if (web != null) { try { web.evaluateJavascript("hang()", null); } catch (Exception ignored) { } web.destroy(); web = null; }
        if (oldAudioMode != -99) {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            am.setMode(oldAudioMode); am.setSpeakerphoneOn(oldSpeaker); oldAudioMode = -99;
        }
        PanelService s = PanelService.instance; if (s != null) s.muteForCall(false);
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
    boolean inCall() { return talking || !DOOR.equals(mode); }
    private final Runnable watch = new Runnable() { public void run() { check(); h.postDelayed(this, 1000); } };
    private void check() {
        long age0 = System.currentTimeMillis() - opened;
        // room calls: ring 45 s at most; an outgoing call that nobody answers is hung up
        if (!DOOR.equals(mode) && !connected && age0 > 45_000) { Log.i("intercom: no answer"); end(true); return; }
        if (inCall()) return;
        if (viewOnly) { if (age0 > 3 * 60_000L) close(); return; }   // watching: 3 minutes at most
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
    void close() { if (talking || !DOOR.equals(mode)) { end(true); return; } if (ringer != null) ringer.stop(); finish(); }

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
