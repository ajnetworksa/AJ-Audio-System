package com.ajnetwork.ajpanel;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Small LAN API for the installer app "AJ Setup" (port 8766).
 *  GET  /api/info              public: name, version, player id, connection state
 *  GET  /chime.wav             public: test sound (MA plays it through the sync player = full path test)
 *  GET  /api/log               admin
 *  POST /api/restart           admin: restart the sync player
 *  POST /api/settings          admin: body {"name":…,"latency":…,"overlay":…,"system_volume":…} – JSON body only (0.24.0)
 *  POST /api/update?url=       admin: download an APK and ask to install it (one tap on the panel)
 *  POST /api/install           admin: body = APK file (picked in the Installer app), same confirm on the panel
 *  POST /api/settings  {"host":…,"token":…}  also from an admin of the NEW server while the panel is not connected anywhere (first set-up)
 *  POST /api/settings  {"ha_url":…,"ha_token":…,"look":"auto|graphite|pearl","lang":"en|ar","owner_en":…,"owner_ar":…,"owner_show":…,
 *                       "saver_min":…,"area":…,"pin_owner":…,"pin_installer":…,"dashboard":true|false}   admin (values never logged)
 *  GET  /api/dashboard           admin: generated layout + this panel's and the site's dashboard settings (Installer editor)
 *  POST /api/dashboard           admin: body {"panel":{…},"site":{…}} replaces those settings (saved in Home Assistant too)
 *  POST /api/login               admin: body {"user":"…","pass":"…","which":"both|music|home"} – panel signs in, keeps only tokens
 * "admin" = header "Authorization: Bearer <Music Assistant token>" of an MA user with role admin;
 * the panel checks the token with MA (auth/me) – no extra passwords.
 * Security (0.16.2, review 2026-12-12): no CORS – requests a web page makes (Origin / Sec-Fetch-Site header) are refused
 * (403), so a page opened on a phone at home cannot read /api/info or press /api/locate, /api/repair_aria; a URL typed in
 * the browser still works; GET /art.jpg and /chime.wav stay open (Music Assistant's web UI shows the cover). /api/settings takes its values from a JSON body {"token":…, "ha_token":…} – the query string is
 * ignored since 0.24.0 (tokens in an address end up in logs; Installer ≥ 0.6.0 sends the body). 10 failed admin checks from one address in 5 min → 429 for the rest.
 */
public class PanelHttp {
    public static final int PORT = 8766;
    private final PanelService svc;
    private final Cfg cfg;
    private ServerSocket server;
    private final Map<String, Long> okTokens = new HashMap<>();
    private final long started = System.currentTimeMillis();

    PanelHttp(PanelService svc, Cfg cfg) { this.svc = svc; this.cfg = cfg; }

    void start() {
        Thread t = new Thread(() -> {
            try {
                server = new ServerSocket(PORT, 8, InetAddress.getByName("0.0.0.0"));
                Log.i("setup api on :" + PORT);
                while (!server.isClosed()) {
                    Socket c = server.accept();
                    new Thread(() -> handle(c), "setup-api").start();
                }
            } catch (Exception e) { if (server == null || !server.isClosed()) Log.e("setup api", e); }
        }, "setup-api-server");
        t.setDaemon(true);
        t.start();
    }

    void stop() { try { if (server != null) server.close(); } catch (Exception ignored) { } }

    // ---- failed admin checks per address: 10 in 5 min → 429
    private final Map<String, java.util.ArrayDeque<Long>> fails = new HashMap<>();
    private boolean blocked(String ip) {
        synchronized (fails) {
            java.util.ArrayDeque<Long> q = fails.get(ip); if (q == null) return false;
            long now = System.currentTimeMillis();
            while (!q.isEmpty() && now - q.peekFirst() > 5 * 60_000L) q.pollFirst();
            if (q.isEmpty()) { fails.remove(ip); return false; }
            return q.size() >= 10;
        }
    }
    private void failed(String ip) {
        synchronized (fails) {
            if (fails.size() > 500) fails.clear();
            java.util.ArrayDeque<Long> q = fails.get(ip); if (q == null) fails.put(ip, q = new java.util.ArrayDeque<>());
            q.addLast(System.currentTimeMillis());
        }
        Log.i("setup: refused admin call from " + ip);
    }

    private boolean admin(String auth) {
        if (auth == null || !auth.startsWith("Bearer ")) return false;
        String tok = auth.substring(7).trim();
        synchronized (okTokens) {
            Long t = okTokens.get(tok);
            if (t != null && System.currentTimeMillis() - t < 10 * 60_000L) return true;
        }
        boolean ok = adminOn(cfg.maBase(), tok);
        if (ok) synchronized (okTokens) { okTokens.put(tok, System.currentTimeMillis()); }
        return ok;
    }

    private static boolean adminOn(String base, String tok) {
        try {
            Object me = new Ma(base, tok).cmd("auth/me", null);
            return me instanceof JSONObject && "admin".equals(((JSONObject) me).optString("role"));
        } catch (Exception e) { return false; }
    }

    /** panel has no working connection to its music server (new panel, wrong address, login lost) */
    private boolean unclaimed() {
        NowPlaying n = svc.now;
        return cfg.token().isEmpty() || n == null || !n.serverOk || "login needed".equals(n.error);
    }

    /**
     * First set-up from the Installer app: a panel that is not connected to any music server accepts a new server
     * address when the caller is admin on THAT server. A panel that works only obeys admins of its own server.
     */
    private boolean mayAdopt(String auth, Map<String, String> args) {
        String host = args.get("host");
        if (host == null || host.isEmpty() || auth == null || !auth.startsWith("Bearer ") || !unclaimed()) return false;
        if (!host.matches("[A-Za-z0-9._-]{1,80}")) return false;
        String port = args.containsKey("ma_port") ? args.get("ma_port") : String.valueOf(cfg.maPort());
        return adminOn("http://" + host + ":" + port, auth.substring(7).trim());
    }

    private void handle(Socket c) {
        try (Socket s = c) {
            s.setSoTimeout(15000);
            InputStream in = s.getInputStream();
            StringBuilder head = new StringBuilder();
            int ch;
            while ((ch = in.read()) != -1) { head.append((char) ch); if (head.length() > 3 && head.toString().endsWith("\r\n\r\n")) break; if (head.length() > 16384) break; }
            String[] lines = head.toString().split("\r\n");
            String[] first = lines[0].split(" ");
            if (first.length < 2) return;
            String method = first[0], target = first[1], path = target, query = "";
            int q = target.indexOf('?');
            if (q >= 0) { path = target.substring(0, q); query = target.substring(q + 1); }
            String auth = null, origin = null, fetchSite = null; long bodyLen = 0;
            for (String l : lines) {
                String lc = l.toLowerCase();
                if (lc.startsWith("authorization:")) auth = l.substring(14).trim();
                else if (lc.startsWith("origin:")) origin = l.substring(7).trim();
                else if (lc.startsWith("sec-fetch-site:")) fetchSite = l.substring(15).trim().toLowerCase();
                else if (lc.startsWith("content-length:")) try { bodyLen = Long.parseLong(l.substring(15).trim()); } catch (Exception ignored) { }
            }
            Map<String, String> args = new HashMap<>();
            for (String kv : query.split("&")) {
                int e = kv.indexOf('='); if (e <= 0) continue;
                args.put(kv.substring(0, e), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
            }
            OutputStream o = s.getOutputStream();
            String ip = s.getInetAddress().getHostAddress();
            // web pages may not use this API (our apps and add-ons never send Origin / Sec-Fetch-Site); typed URL = "none"
            boolean fromPage = (origin != null && !origin.isEmpty()) || (fetchSite != null && !fetchSite.equals("none"));
            // cover picture and chime stay open to pages: Music Assistant's web UI shows /art.jpg as the cover of what this panel shares
            boolean publicFile = method.equals("GET") && (path.equals("/art.jpg") || path.equals("/chime.wav"));
            if ((fromPage && !publicFile) || method.equals("OPTIONS")) { reply(o, 403, "text/plain", "not for web pages".getBytes(StandardCharsets.UTF_8)); return; }
            if (blocked(ip)) { reply(o, 429, "text/plain", "too many failed admin checks – wait 5 minutes".getBytes(StandardCharsets.UTF_8)); return; }
            // /api/settings: values (tokens!) only in a JSON body, never in the address
            if (path.equals("/api/settings")) args.clear();
            if (path.equals("/api/settings") && method.equals("POST") && bodyLen > 0 && bodyLen < 65536) {
                byte[] body = new byte[(int) bodyLen]; int got = 0;
                while (got < bodyLen) { int n = in.read(body, got, (int) bodyLen - got); if (n < 0) break; got += n; }
                String b = new String(body, 0, got, StandardCharsets.UTF_8).trim();
                if (b.startsWith("{")) {
                    JSONObject j = new JSONObject(b);
                    for (java.util.Iterator<String> it = j.keys(); it.hasNext(); ) { String k = it.next(); args.put(k, String.valueOf(j.get(k))); }
                }
            }
            switch (path) {
                case "/api/info": reply(o, 200, "application/json; charset=utf-8", info().toString().getBytes(StandardCharsets.UTF_8)); return;
                case "/chime.wav": reply(o, 200, "audio/wav", chime()); return;
                case "/api/locate":
                    // harmless, so no login needed: flash the screen + beep so the installer finds this panel on the wall
                    if ("1".equals(args.get("off"))) Locate.stop();
                    else Locate.start(svc, cfg.name(), s.getLocalAddress().getHostAddress(), !"0".equals(args.get("sound")));
                    ok(o); return;
                case "/art.jpg": { byte[] a = ShareArt.jpeg; if (a == null) reply(o, 404, "text/plain", new byte[0]); else reply(o, 200, "image/jpeg", a); return; }
                case "/api/repair_aria": {
                    // phones ask a panel to unblock AriaCast (only reloads when nobody really shares – see AriaHeal)
                    String r;
                    try { Ma m = new Ma(cfg.maBase(), cfg.token()); r = AriaHeal.repair(cfg, m, AriaHeal.instance(m)); }
                    catch (Exception e) { r = String.valueOf(e.getMessage()); }
                    reply(o, 200, "application/json; charset=utf-8", new JSONObject().put("result", r.isEmpty() ? "repaired" : r).toString().getBytes(StandardCharsets.UTF_8));
                    return;
                }
            }
            boolean isAdmin = admin(auth);
            if (path.equals("/api/settings") && args.containsKey("host") && !isAdmin && mayAdopt(auth, args)) {
                Log.i("setup: adopted by the installer -> server " + args.get("host"));
                applySettings(args);
                ok(o); return;
            }
            if (!isAdmin) { if (auth != null) failed(ip); reply(o, 401, "application/json; charset=utf-8", "{\"error\":\"Music Assistant admin token needed\"}".getBytes(StandardCharsets.UTF_8)); return; }
            switch (path) {
                case "/api/log":
                    String crash = Log.lastCrash();
                    reply(o, 200, "text/plain; charset=utf-8", ("AJ Panel " + version() + " · " + cfg.name() + " · " + cfg.maPlayerId()
                            + " · Android " + Build.VERSION.RELEASE + " · " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                            + info().toString(1) + "\n\n=== APP LOG (newest first) ===\n" + Log.dump()
                            + (crash.isEmpty() ? "" : "\n=== LAST CRASH ===\n" + crash)
                            + "\n=== ANDROID LOG (warnings + AJ Panel) ===\n" + Log.logcat(400)).getBytes(StandardCharsets.UTF_8));
                    return;
                case "/api/restart":
                    Log.i("setup: restart sync player");
                    svc.snap.restart();
                    ok(o); return;
                case "/api/settings":
                    if (args.isEmpty()) { reply(o, 400, "text/plain; charset=utf-8", "send the values as a JSON body".getBytes(StandardCharsets.UTF_8)); return; }
                    applySettings(args);
                    ok(o); return;
                case "/api/install": {
                    // the Installer app uploads an APK file (body) – same confirm dialog on the panel as /api/update
                    long len = -1;
                    for (String l : lines) if (l.toLowerCase().startsWith("content-length:")) len = Long.parseLong(l.substring(15).trim());
                    if (len < 100_000 || len > 300_000_000L) { reply(o, 400, "text/plain", "APK body missing".getBytes()); return; }
                    s.setSoTimeout(60000);
                    String err = install(in, len, "upload");
                    if (err == null) ok(o); else reply(o, 500, "text/plain", err.getBytes(StandardCharsets.UTF_8));
                    return;
                }
                case "/api/dashboard": {
                    DashHub hub = svc.hub;
                    if (hub == null) { reply(o, 503, "text/plain", "starting".getBytes()); return; }
                    if (method.equals("POST")) {
                        long len = 0;
                        for (String l : lines) if (l.toLowerCase().startsWith("content-length:")) len = Long.parseLong(l.substring(15).trim());
                        if (len <= 0 || len > 2_000_000) { reply(o, 400, "text/plain", "JSON body missing".getBytes()); return; }
                        byte[] body = new byte[(int) len]; int got = 0;
                        while (got < len) { int n = in.read(body, got, (int) len - got); if (n < 0) break; got += n; }
                        JSONObject b = new JSONObject(new String(body, 0, got, StandardCharsets.UTF_8));
                        svc.main().post(() -> {
                            if (b.optJSONObject("panel") != null) hub.replacePanel(b.optJSONObject("panel"));
                            if (b.optJSONObject("site") != null) hub.replaceSite(b.optJSONObject("site"));
                        });
                        Log.i("setup: dashboard settings replaced (" + (b.has("panel") ? "panel " : "") + (b.has("site") ? "site" : "") + ")");
                        ok(o); return;
                    }
                    Ha ha = hub.ha;
                    JSONObject r = new JSONObject().put("layout", ha == null ? new JSONObject() : hub.dash.toJson(ha))
                            .put("panel", cfg.panelData()).put("site", cfg.siteData())
                            .put("areas", ha == null ? new org.json.JSONArray() : ha.areas)
                            .put("ha", ha == null ? "not set" : ha.connected ? "connected" : ha.status);
                    reply(o, 200, "application/json; charset=utf-8", r.toString().getBytes(StandardCharsets.UTF_8));
                    return;
                }
                case "/api/login": {
                    long len = 0;
                    for (String l : lines) if (l.toLowerCase().startsWith("content-length:")) len = Long.parseLong(l.substring(15).trim());
                    if (len <= 0 || len > 10_000) { reply(o, 400, "text/plain", "JSON body missing".getBytes()); return; }
                    byte[] body = new byte[(int) len]; int got = 0;
                    while (got < len) { int n = in.read(body, got, (int) len - got); if (n < 0) break; got += n; }
                    JSONObject b = new JSONObject(new String(body, 0, got, StandardCharsets.UTF_8));
                    String user = b.optString("user"), pass = b.optString("pass"), which = b.optString("which", "both");
                    if (user.isEmpty() || pass.isEmpty() || !which.matches("music|home|both")) { reply(o, 400, "text/plain", "user + pass needed".getBytes()); return; }
                    final Object lock = new Object(); final boolean[] fin = {false};
                    svc.login(user, pass, which, () -> { synchronized (lock) { fin[0] = true; lock.notifyAll(); } });
                    synchronized (lock) { long t0 = System.currentTimeMillis(); while (!fin[0] && System.currentTimeMillis() - t0 < 30_000) lock.wait(1000); }
                    reply(o, 200, "application/json; charset=utf-8", new JSONObject().put("result", svc.loginResult).put("ha_user", cfg.haUser()).toString().getBytes(StandardCharsets.UTF_8));
                    return;
                }
                case "/api/zigbee": {
                    // installer: radio role (coordinator / router) and the router's network; ?cmd= runs one router command
                    String cmd = args.get("cmd");
                    JSONObject r = new JSONObject().put("bridge", ZigbeeBridge.status).put("serial", ZigbeeBridge.serial);
                    if (cmd != null && !cmd.isEmpty()) {
                        if (!ZigbeeBridge.ROUTER_CMDS.contains(cmd)) { reply(o, 400, "text/plain", "cmd: version | info | network status | network leave | network steer".getBytes()); return; }
                        Log.i("setup: zigbee router command '" + cmd + "' from " + ip);
                        r.put("cmd", cmd).put("answer", ZigbeeBridge.routerCmd(cmd, 2000));
                    }
                    String[] role = ZigbeeBridge.role();
                    r.put("role", role[0]).put("detail", role[1]);
                    reply(o, 200, "application/json; charset=utf-8", r.toString().getBytes(StandardCharsets.UTF_8));
                    return;
                }
                case "/api/adb_pair":
                    // Judian panels can't use device owner: ask for "Allow debugging" once (tap on the panel)
                    LocalAdb.pair(svc);
                    ok(o); return;
                case "/api/update": {
                    String url = args.get("url");
                    if (url == null || !url.startsWith("http")) { reply(o, 400, "text/plain", "url missing".getBytes()); return; }
                    ok(o);
                    new Thread(() -> update(url), "update").start();
                    return;
                }
                default: reply(o, 404, "text/plain", "not found".getBytes());
            }
        } catch (Exception e) { Log.e("setup api request", e); }
    }

    private void applySettings(Map<String, String> args) {
        android.content.SharedPreferences.Editor ed = cfg.edit();
        if (args.containsKey("name")) ed.putString("name", args.get("name"));
        if (args.containsKey("aj_only")) AjOnly.set(svc, Boolean.parseBoolean(args.get("aj_only")));
        // pair with an IP speaker (C18): speaker_id = Music Assistant player id, "" = unpair
        if (args.containsKey("speaker_id") && Site.validSpeakerId(args.get("speaker_id").trim())) {
            String sid = args.get("speaker_id").trim();
            ed.putString("speaker_id", sid.equals(cfg.ownPlayerId()) ? "" : sid);
            ed.putString("speaker_name", sid.isEmpty() ? "" : args.containsKey("speaker_name") ? args.get("speaker_name") : sid);
        }
        if (args.containsKey("host") && args.get("host").matches("[A-Za-z0-9._-]{1,80}")) ed.putString("host", args.get("host"));
        if (args.containsKey("ma_port")) ed.putInt("ma_port", Integer.parseInt(args.get("ma_port")));
        if (args.containsKey("token") && !args.get("token").isEmpty()) ed.putString("token", args.get("token"));
        if (args.containsKey("repair_token") && !args.get("repair_token").isEmpty()) ed.putString("repair_token", args.get("repair_token"));
        if (args.containsKey("latency")) ed.putInt("latency", Integer.parseInt(args.get("latency")));
        if (args.containsKey("overlay")) ed.putBoolean("overlay", Boolean.parseBoolean(args.get("overlay")));
        if (args.containsKey("system_volume")) ed.putBoolean("system_volume", Boolean.parseBoolean(args.get("system_volume")));
        if (args.containsKey("repo") && args.get("repo").matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) ed.putString("repo", args.get("repo"));
        if (args.containsKey("resample")) ed.putBoolean("resample", Boolean.parseBoolean(args.get("resample")));
        if (args.containsKey("auto_update")) ed.putBoolean("auto_update", Boolean.parseBoolean(args.get("auto_update")));
        if (args.containsKey("update_window") && args.get("update_window").matches("any|([01]?\\d|2[0-3])-([01]?\\d|2[0-4])")) ed.putString("update_window", args.get("update_window"));
        if (args.containsKey("update_delay_h")) ed.putInt("update_delay_h", Math.max(0, Math.min(720, Integer.parseInt(args.get("update_delay_h")))));
        if (args.containsKey("update_days") && args.get("update_days").matches("[1-7]{1,7}")) ed.putString("update_days", args.get("update_days"));
        if (args.containsKey("ha_url")) ed.putString("ha_url", args.get("ha_url").trim());
        if (args.containsKey("ha_token") && !args.get("ha_token").isEmpty()) ed.putString("ha_token", args.get("ha_token").trim());
        if (args.containsKey("dashboard")) ed.putBoolean("dashboard", Boolean.parseBoolean(args.get("dashboard")));
        ed.commit();
        if (args.containsKey("pin_owner")) cfg.setPin(Cfg.OWNER, args.get("pin_owner").replaceAll("\\D", ""));
        if (args.containsKey("pin_installer")) cfg.setPin(Cfg.INSTALLER, args.get("pin_installer").replaceAll("\\D", ""));
        dashSettings(svc, cfg, args);
        java.util.Set<String> keys = new java.util.TreeSet<>(args.keySet());
        Log.i("setup: settings " + keys);          // names only – never values (token)
        synchronized (okTokens) { okTokens.clear(); }
        svc.reloadFromAnyThread();
    }

    /** dashboard keys (panel: look, lang, owner_show, saver_min, area – site: owner_en, owner_ar), shared with BootReceiver */
    static void dashSettings(PanelService svc, Cfg cfg, Map<String, String> args) {
        String[][] keys = {{"look", "p"}, {"lang", "p"}, {"area", "p"}, {"owner_show", "pb"}, {"night_guard", "pb"}, {"home_energy", "pb"}, {"saver_min", "pi"}, {"owner_en", "s"}, {"owner_ar", "s"}};
        java.util.Map<String, Object> sitePatch = new java.util.HashMap<>(), panelPatch = new java.util.HashMap<>();
        DashHub hub = svc == null ? null : svc.hub;
        for (String[] k : keys) {
            if (!args.containsKey(k[0])) continue;
            String v = args.get(k[0]);
            Object val = k[1].equals("pb") ? (Object) Boolean.parseBoolean(v) : k[1].equals("pi") ? (Object) Integer.valueOf(v.replaceAll("\\D", "").isEmpty() ? "0" : v.replaceAll("\\D", "")) : v.trim();
            if (k[0].equals("look") && !v.matches("auto|graphite|pearl")) continue;
            if (k[0].equals("lang") && !v.matches("en|ar")) continue;
            boolean site = k[1].equals("s");
            Object store = val instanceof String && ((String) val).isEmpty() ? null : val;
            if (hub != null) (site ? sitePatch : panelPatch).put(k[0], store);
            else {
                org.json.JSONObject o = site ? cfg.siteData() : cfg.panelData();
                try { if (store == null) o.remove(k[0]); else o.put(k[0], store); } catch (Exception ignored) { }
                cfg.edit().putString(site ? "dash_site" : "dash_panel", o.toString()).commit();
            }
        }
        if (hub != null && (!sitePatch.isEmpty() || !panelPatch.isEmpty())) svc.main().post(() -> hub.setAll(sitePatch, panelPatch));
    }

    private JSONObject info() throws Exception {
        NowPlaying n = svc.now;
        return new JSONObject().put("app", "AJ Panel").put("version", version()).put("name", cfg.name())
                .put("player_id", cfg.ownPlayerId()).put("host_id", cfg.hostId())
                .put("aj_only", AjOnly.on(svc)).put("aj_only_state", AjOnly.state).put("home_app", AjOnly.homeApp(svc))
                .put("speaker_id", cfg.speakerId()).put("speaker_name", cfg.speakerName())
                .put("speaker_ok", cfg.paired() && n != null && n.registered && cfg.speakerId().equals(n.playerId))
                .put("model", Build.MANUFACTURER + " " + Build.MODEL).put("android", Build.VERSION.RELEASE)
                .put("sync_connected", svc.snap != null && svc.snap.connected).put("sync_restarts", svc.snap == null ? 0 : svc.snap.restarts)
                .put("server", cfg.host()).put("logged_in", !cfg.token().isEmpty())
                .put("latency", cfg.latencyMs()).put("overlay", cfg.overlay()).put("system_volume", cfg.systemVolume())
                .put("playing", n != null && n.active() ? n.title : "")
                .put("server_ok", n != null && n.serverOk).put("registered", n != null && n.registered)
                .put("status", n == null ? "starting" : svc.statusLine(n))
                .put("volume", n == null ? -1 : n.volume).put("sdk", Build.VERSION.SDK_INT)
                .put("crashed", !Log.lastCrash().isEmpty())
                .put("crash_info", crashInfo())
                .put("update_available", Updater.availableVersion)
                .put("silent_update", Updater.silent(svc))
                .put("silent_via", AdminReceiver.owner(svc) ? "device owner" : LocalAdb.ok(svc) ? "local adb" : "").put("adb_pair", LocalAdb.state)
                .put("repair_ready", !cfg.repairToken().isEmpty())
                .put("resample", cfg.resample()).put("sync_drops_5min", svc.snap == null ? 0 : svc.snap.syncFailures(5 * 60_000L))
                .put("auto_update", cfg.autoUpdate()).put("update_window", cfg.updateWindow()).put("update_days", cfg.updateDays()).put("update_delay_h", cfg.updateDelayH())
                .put("auto_update_state", Updater.state)
                .put("zigbee_bridge", ZigbeeBridge.status).put("zigbee_serial", ZigbeeBridge.serial).put("zigbee_link", ZigbeeBridge.link()).put("zigbee_drops", ZigbeeBridge.drops).put("zigbee_last_drop", ZigbeeBridge.lastDrop)
                .put("net", NetWatch.now()).put("net_drops", NetWatch.drops).put("net_last_drop", NetWatch.last)
                .put("zigbee_role", ZigbeeBridge.knownRole()).put("zigbee_ezsp", ZigbeeBridge.knownEzsp()).put("zigbee_rx", ZigbeeBridge.rx).put("zigbee_tx", ZigbeeBridge.tx)
                .put("uptime_s", (System.currentTimeMillis() - started) / 1000)
                // panel wall clock + zone: a wrong zone makes every log time look wrong (M20 showed 02:51 at 10:51)
                .put("clock", new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm Z", java.util.Locale.US).format(new java.util.Date()))
                .put("time_zone", java.util.TimeZone.getDefault().getID())
                .put("dashboard", cfg.dashboard()).put("ha", svc.hub == null || svc.hub.ha == null ? "not set" : svc.hub.ha.connected ? "connected" : svc.hub.ha.status)
                .put("ha_url", cfg.haUrl()).put("ha_user", cfg.haUser())
                .put("room_access", svc.hub == null || svc.hub.dash.allowedRooms == null ? "whole home" : String.join(",", svc.hub.dash.allowedRooms)).put("look", cfg.look()).put("lang", cfg.lang()).put("owner_show", cfg.ownerShow())
                .put("pins", new JSONObject().put("owner", cfg.hasPin(Cfg.OWNER)).put("installer", cfg.hasPin(Cfg.INSTALLER)))
                .put("dash_tiles", svc.hub == null ? 0 : svc.hub.dash.tiles.size());
    }

    private String version() {
        try { return svc.getPackageManager().getPackageInfo(svc.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    private static void ok(OutputStream o) throws Exception { reply(o, 200, "application/json; charset=utf-8", "{\"ok\":true}".getBytes()); }

    private static void reply(OutputStream o, int code, String type, byte[] body) throws Exception {
        String h = "HTTP/1.1 " + code + (code == 200 ? " OK" : code == 204 ? " No Content" : " Error") + "\r\n"
                + "Content-Type: " + type + "\r\nContent-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\nConnection: close\r\n\r\n";
        o.write(h.getBytes(StandardCharsets.US_ASCII));
        o.write(body);
        o.flush();
    }

    /** two soft tones (A5 then E6), 44.1 kHz mono 16 bit WAV */
    private static byte[] chime() {
        int rate = 44100;
        double[][] tones = {{880, 0.28}, {1318.5, 0.45}};
        int total = 0; for (double[] t : tones) total += (int) (t[1] * rate);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int dataLen = total * 2;
        writeStr(b, "RIFF"); writeInt(b, 36 + dataLen); writeStr(b, "WAVE");
        writeStr(b, "fmt "); writeInt(b, 16); writeShort(b, 1); writeShort(b, 1); writeInt(b, rate); writeInt(b, rate * 2); writeShort(b, 2); writeShort(b, 16);
        writeStr(b, "data"); writeInt(b, dataLen);
        for (double[] t : tones) {
            int len = (int) (t[1] * rate);
            for (int i = 0; i < len; i++) {
                double env = Math.min(1, i / (rate * 0.01)) * Math.exp(-3.0 * i / len);
                writeShort(b, (int) (Math.sin(2 * Math.PI * t[0] * i / rate) * env * 0.6 * 32767));
            }
        }
        return b.toByteArray();
    }
    private static void writeStr(ByteArrayOutputStream b, String s) { b.write(s.getBytes(StandardCharsets.US_ASCII), 0, 4); }
    private static void writeInt(ByteArrayOutputStream b, int v) { b.write(v); b.write(v >> 8); b.write(v >> 16); b.write(v >> 24); }
    private static void writeShort(ByteArrayOutputStream b, int v) { b.write(v); b.write(v >> 8); }

    private void update(String url) {
        String err = Updater.download(svc, url);
        if (err != null) Log.i("update failed: " + err);
    }

    private String install(InputStream in, long len, String what) { return Updater.install(svc, in, len, what); }

    /**
     * Why the panel last crashed, for AJ Netweb alerts (C1 since 0.13.4): the first 200 characters of the saved crash
     * (time, thread, exception, first stack line) on one line; "" = no crash. Things that look like tokens are blanked.
     */
    static String crashInfo() {
        String c = Log.lastCrash();
        if (c.isEmpty()) return "";
        c = c.replaceAll("(?i)(authorization[\"'=: ]+)(bearer\\s+)?[^\\s\"'&,]+", "$1***")
             .replaceAll("(?i)(bearer\\s+)[^\\s\"'&,*]+", "$1***")
             .replaceAll("(?i)((?:token|password)[\"'=: ]+)[^\\s\"'&,]+", "$1***")
             .trim().replaceAll("\\s*\\n\\s*", " | ");
        return c.length() > 200 ? c.substring(0, 200) : c;
    }
}
