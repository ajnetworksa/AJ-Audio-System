package com.ajnetwork.ajpanel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Wall-panel route of the AJ Netweb Intercom & Door Station add-on (INTEGRATION.md C13, Intercom 1.10+):
 * {@code http://<HA host>:8091/api/panel/*} with {@code Authorization: Bearer <this panel's own HA token>}.
 * The add-on checks the token with Home Assistant and applies Room Access {@code features} (door_station, intercom,
 * open_doors). Panels never get station addresses, passwords or RTSP links.
 *
 * Keeps {@code GET /events} (server-sent events) open while running: that also lists this panel as an intercom
 * display ("panel_&lt;user id&gt;") so other panels can call it. Reconnects by itself (2 s … 60 s).
 * Older add-ons (no /api/panel) → {@link #available} stays false and the panel falls back to the HA helpers.
 * All calls block: never on the main thread.
 */
public class DoorApi {
    public interface Listener { void onDoorEvent(JSONObject ev); }

    private final String base, token;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile boolean run;
    private volatile HttpURLConnection sse;
    /** /info answered: {api, user, display_id, allow{door_station, intercom, open_doors}, doors, stations, call, ice_servers} */
    public volatile JSONObject info;
    public volatile boolean available, connected;
    public volatile String status = "starting";
    /** last list of intercom displays (from /intercom/displays or display_updated events) */
    public volatile JSONArray displays = new JSONArray();

    public DoorApi(String haHost, String token) { this.base = "http://" + haHost + ":8091/api/panel"; this.token = token; }

    public String sig() { return base + "|" + token.hashCode(); }
    public void addListener(Listener l) { listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    public synchronized void start() {
        if (run) return;
        run = true;
        Thread t = new Thread(this::loop, "door-sse"); t.setDaemon(true); t.start();
    }
    public synchronized void stop() {
        run = false; connected = false;
        HttpURLConnection c = sse; if (c != null) try { c.disconnect(); } catch (Exception ignored) { }
    }

    private void loop() {
        int backoff = 2;
        while (run) {
            long t0 = System.currentTimeMillis();
            try {
                JSONObject i = getJson("/info");
                if (i == null || !i.optBoolean("ok", false)) throw new Exception(status);
                info = i; available = true;
                Log.i("door station: panel route OK (user " + i.optJSONObject("user").optString("name") + ", allow " + i.optJSONObject("allow") + ")");
                refreshDisplays();
                events();
            } catch (Exception e) {
                if (!run) return;
                connected = false;
                if (System.currentTimeMillis() - t0 > 30_000) backoff = 2;
            }
            if (!run) return;
            try { Thread.sleep(backoff * 1000L); } catch (InterruptedException e) { return; }
            backoff = Math.min(60, backoff * 2);
        }
    }

    /** blocking SSE reader: "data: {json}" lines; ": ping" every 25 s keeps it alive */
    private void events() throws Exception {
        HttpURLConnection c = conn("/events", "GET");
        c.setReadTimeout(70_000);
        c.setRequestProperty("Accept", "text/event-stream");
        sse = c;
        int code = c.getResponseCode();
        if (code != 200) { status = "events HTTP " + code; throw new Exception(status); }
        connected = true; status = "connected";
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            String line; StringBuilder data = new StringBuilder();
            while (run && (line = r.readLine()) != null) {
                if (line.startsWith("data:")) data.append(line.substring(5).trim());
                else if (line.isEmpty() && data.length() > 0) {
                    try { dispatch(new JSONObject(data.toString())); } catch (Exception e) { Log.i("door station: bad event " + e.getMessage()); }
                    data.setLength(0);
                }
            }
        } finally { connected = false; c.disconnect(); }
        status = "events closed";
    }

    private void dispatch(JSONObject ev) {
        String kind = ev.optString("event");
        if ("hello".equals(kind) && info != null) try { info.put("allow", ev.optJSONObject("allow")); } catch (Exception ignored) { }
        if ("intercom_display_updated".equals(kind) && ev.optJSONArray("displays") != null) {
            JSONArray all = ev.optJSONArray("displays"), mine = new JSONArray();
            String me = info == null ? "" : info.optString("display_id");
            for (int i = 0; i < all.length(); i++) { JSONObject d = all.optJSONObject(i); if (d != null && !me.equals(d.optString("id"))) mine.put(d); }
            displays = mine;
        }
        for (Listener l : listeners) try { l.onDoorEvent(ev); } catch (Exception e) { Log.e("door event", e); }
    }

    // ------------------------------------------------------------------ calls
    public boolean allows(String what) { JSONObject i = info; JSONObject a = i == null ? null : i.optJSONObject("allow"); return a != null && a.optBoolean(what, false); }
    /** this station can talk back (go2rtc in HA + a station that supports it) */
    public boolean canTalk(String stationId) {
        JSONObject i = info; JSONArray s = i == null ? null : i.optJSONArray("stations");
        for (int k = 0; s != null && k < s.length(); k++) {
            JSONObject st = s.optJSONObject(k);
            if (st != null && (stationId == null || stationId.isEmpty() || stationId.equals(st.optString("id")))) return st.optBoolean("talk", false);
        }
        return false;
    }
    /** smart stations have no still of now, only the picture of the last visitor ({@code snapshot: "last_event"}, O20) */
    public boolean lastEventOnly(String stationId) {
        JSONObject i = info; JSONArray s = i == null ? null : i.optJSONArray("stations");
        for (int k = 0; s != null && k < s.length(); k++) { JSONObject st = s.optJSONObject(k); if (st != null && String.valueOf(stationId).equals(st.optString("id"))) return "last_event".equals(st.optString("snapshot")); }
        return false;
    }
    public JSONArray iceServers() { JSONObject i = info; JSONArray a = i == null ? null : i.optJSONArray("ice_servers"); return a == null ? new JSONArray() : a; }
    public String displayId() { JSONObject i = info; return i == null ? "" : i.optString("display_id"); }

    public void refreshDisplays() {
        JSONObject r = getJson("/intercom/displays");
        if (r != null && r.optJSONArray("displays") != null) displays = r.optJSONArray("displays");
    }
    public JSONObject doorCall(String action, String stationId) {
        return postJson("/door/call", new Ha.JSONObjectX().put("action", action).put("station_id", stationId == null ? JSONObject.NULL : stationId).o);
    }
    public JSONObject openDoor(int door) { return postJson("/door/open", new Ha.JSONObjectX().put("door", door).o); }
    /** WebRTC with the door station: offer SDP (all candidates gathered) → answer SDP, or null */
    public String doorWebrtc(String stationId, String offer) {
        String q = stationId == null || stationId.isEmpty() ? "" : "?station_id=" + java.net.URLEncoder.encode(stationId);
        return post("/door/webrtc" + q, "application/sdp", offer);
    }
    public byte[] doorSnapshot(String stationId) {
        String q = stationId == null || stationId.isEmpty() ? "" : "?station_id=" + java.net.URLEncoder.encode(stationId);
        return getBytes("/door/snapshot" + q);
    }
    public JSONObject status(String name, String room, String st) {
        return postJson("/intercom/status", new Ha.JSONObjectX().put("name", name).put("room", room).put("status", st).o);
    }
    public JSONObject call(String toId, String type, String sdp) {
        return postJson("/intercom/call", new Ha.JSONObjectX().put("to_id", toId).put("call_type", type).put("sdp_offer", sdp).o);
    }
    public JSONObject answer(String callId, String sdp) { return postJson("/intercom/answer", new Ha.JSONObjectX().put("call_id", callId).put("sdp_answer", sdp).o); }
    public JSONObject hangup(String callId, String reason) { return postJson("/intercom/hangup", new Ha.JSONObjectX().put("call_id", callId).put("reason", reason).o); }

    // ------------------------------------------------------------------ HTTP
    private HttpURLConnection conn(String path, String method) throws java.io.IOException {
        if (Ha.tokenRejected) throw new java.io.IOException("token rejected");   // the add-on checks it with HA = failed login
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(6000); c.setReadTimeout(15_000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        return c;
    }
    private static String read(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) { b.write(buf, 0, n); if (b.size() > 1 << 20) break; }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
    JSONObject getJson(String path) {
        HttpURLConnection c = null;
        try {
            c = conn(path, "GET");
            int code = c.getResponseCode();
            if (code == 404) { status = "no panel route (Intercom add-on older than 1.10?)"; available = false; return null; }
            if (code == 401) { status = "token not accepted"; return null; }
            if (code == 403) { status = "not allowed"; }
            String t = read(code < 400 ? c.getInputStream() : c.getErrorStream());
            return new JSONObject(t);
        } catch (java.net.ConnectException e) { status = "Intercom add-on not reachable"; available = false; return null;
        } catch (Exception e) { status = "error: " + e.getMessage(); return null;
        } finally { if (c != null) c.disconnect(); }
    }
    private byte[] getBytes(String path) {
        HttpURLConnection c = null;
        try {
            c = conn(path, "GET");
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                return b.toByteArray();
            }
        } catch (Exception e) { return null; } finally { if (c != null) c.disconnect(); }
    }
    JSONObject postJson(String path, JSONObject body) {
        String r = post(path, "application/json", body.toString());
        try { return r == null ? null : new JSONObject(r); } catch (Exception e) { return null; }
    }
    /** POST; body text in, body text out (also for 4xx, so callers can show the add-on's "error") */
    String post(String path, String type, String body) {
        HttpURLConnection c = null;
        try {
            c = conn(path, "POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", type);
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(b.length);
            try (OutputStream o = c.getOutputStream()) { o.write(b); }
            int code = c.getResponseCode();
            InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
            String r = in == null ? "" : read(in);
            if (code >= 400) Log.i("door station: POST " + path + " → " + code + " " + (r.length() > 120 ? r.substring(0, 120) : r));
            return code < 400 || r.startsWith("{") ? r : null;
        } catch (Exception e) { Log.i("door station: POST " + path + " failed: " + e.getMessage()); return null;
        } finally { if (c != null) c.disconnect(); }
    }
}
