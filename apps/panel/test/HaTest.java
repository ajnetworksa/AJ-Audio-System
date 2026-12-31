package com.ajnetwork.ajpanel;
import com.ajnetwork.ajpanel.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** JVM test: Ha (WebSocket + HA protocol) against a mock Home Assistant, Dash generation, Skin/Lang. */
public class HaTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static void waitFor(java.util.function.BooleanSupplier c, int ms) throws Exception { long t = System.currentTimeMillis(); while (!c.getAsBoolean() && System.currentTimeMillis() - t < ms) Thread.sleep(20); }

    // ------------------------------------------------------------------ mock HA
    static class Mock {
        final ServerSocket ss; final String token;
        final List<JSONObject> calls = new CopyOnWriteArrayList<>();
        final Map<String, Object> userData = new ConcurrentHashMap<>();
        volatile Socket current; volatile int connections;
        JSONArray states, areas, devices, entities;
        Mock(String token) throws Exception { ss = new ServerSocket(0); this.token = token; fixtures(); new Thread(this::accept).start(); }
        int port() { return ss.getLocalPort(); }
        void accept() { try { while (true) { Socket s = ss.accept(); new Thread(() -> serve(s)).start(); } } catch (Exception e) { } }
        static JSONObject o(Object... kv) throws Exception { JSONObject j = new JSONObject(); for (int i = 0; i < kv.length; i += 2) j.put((String) kv[i], kv[i + 1]); return j; }
        static JSONArray a(Object... v) { JSONArray j = new JSONArray(); for (Object x : v) j.put(x); return j; }
        void fixtures() throws Exception {
            areas = a(o("area_id", "living_room", "name", "Living Room"), o("area_id", "kitchen", "name", "Kitchen"), o("area_id", "majlis", "name", "Majlis"), o("area_id", "garage", "name", "Garage"));
            devices = a(o("id", "d1", "area_id", "living_room", "name", "Dimmer"), o("id", "d2", "area_id", "kitchen", "name", "Kettle plug"));
            entities = a(
                o("entity_id", "light.living_room_ceiling", "device_id", "d1", "area_id", JSONObject.NULL, "platform", "zha"),
                o("entity_id", "light.kitchen", "area_id", "kitchen", "platform", "zha"),
                o("entity_id", "switch.kitchen_kettle", "device_id", "d2", "platform", "zha"),
                o("entity_id", "switch.led_indicator", "device_id", "d2", "entity_category", "config", "platform", "zha"),
                o("entity_id", "light.hidden", "area_id", "kitchen", "hidden_by", "user", "platform", "zha"),
                o("entity_id", "cover.living_room_curtain", "area_id", "living_room", "platform", "zha"),
                o("entity_id", "climate.living_ac", "area_id", "living_room", "platform", "tuya"),
                o("entity_id", "scene.movie", "area_id", "living_room", "platform", "homeassistant"),
                o("entity_id", "scene.welcome", "platform", "homeassistant", "labels", a("aj_show")),
                o("entity_id", "sensor.living_temp", "area_id", "living_room", "platform", "zha"),
                o("entity_id", "sensor.living_humidity", "area_id", "living_room", "platform", "zha"),
                o("entity_id", "binary_sensor.garage_door", "area_id", "garage", "platform", "zha"),
                o("entity_id", "binary_sensor.kitchen_motion", "area_id", "kitchen", "platform", "zha"),
                o("entity_id", "media_player.ajpanel_aabbccddeeff", "platform", "music_assistant"));
            states = a(
                st("light.living_room_ceiling", "on", o("friendly_name", "Living Room Ceiling", "brightness", 204, "supported_color_modes", a("brightness"))),
                st("light.kitchen", "off", o("friendly_name", "Kitchen Light", "supported_color_modes", a("onoff"))),
                st("light.hidden", "off", o("friendly_name", "Hidden")),
                st("switch.kitchen_kettle", "off", o("friendly_name", "Kettle")),
                st("switch.led_indicator", "on", o("friendly_name", "LED")),
                st("cover.living_room_curtain", "open", o("friendly_name", "Living Room Curtain", "current_position", 60, "supported_features", 15)),
                st("climate.living_ac", "cool", o("friendly_name", "AC", "temperature", 23, "current_temperature", 25, "hvac_action", "cooling", "hvac_modes", a("off", "cool", "fan_only"), "target_temp_step", 1)),
                st("lock.front_door", "locked", o("friendly_name", "Front Door")),
                st("scene.movie", "unknown", o("friendly_name", "Movie", "entity_id", a("light.living_room_ceiling", "cover.living_room_curtain"))),
                st("scene.welcome", "unknown", o("friendly_name", "Welcome")),
                st("script.goodnight", "off", o("friendly_name", "Good night")),
                st("script.with_fields", "off", o("friendly_name", "Ask", "fields", o("x", o()))),
                st("sensor.living_temp", "24.5", o("friendly_name", "Temp", "device_class", "temperature")),
                st("sensor.living_humidity", "41", o("friendly_name", "Hum", "device_class", "humidity")),
                st("binary_sensor.garage_door", "on", o("friendly_name", "Garage Door", "device_class", "garage_door")),
                st("binary_sensor.kitchen_motion", "off", o("friendly_name", "Kitchen Motion", "device_class", "motion")),
                st("binary_sensor.smoke", "off", o("friendly_name", "Smoke", "device_class", "smoke")),
                st("media_player.ajpanel_aabbccddeeff", "playing", o("friendly_name", "Panel")),
                st("weather.home", "sunny", o("friendly_name", "Home", "temperature", 31, "humidity", 22)),
                st("sun.sun", "above_horizon", o()),
                st("switch.garden_gate", "off", o("friendly_name", "Garden Gate")),
                st("switch.spot_lights", "off", o("friendly_name", "Spots")),
                st("switch.0x00158d0001a2b3c4_led", "on", o("friendly_name", "0x00158d0001a2b3c4 LED")),
                st("button.panel_restart", "unknown", o("friendly_name", "Panel restart")),
                st("cover.garage", "closed", o("friendly_name", "Garage", "device_class", "garage")),
                st("sensor.energy_total", "1234.5", o("device_class", "energy", "state_class", "total_increasing")));
            // filler: make get_states > 64 KB (127-length frames)
            StringBuilder pad = new StringBuilder(); for (int i = 0; i < 300; i++) pad.append("x");
            for (int i = 0; i < 400; i++) states.put(st("sensor.filler_" + i, "1", o("friendly_name", "F" + i, "note", pad.toString() + "ü")));
        }
        static JSONObject st(String id, String s, JSONObject attrs) throws Exception { return o("entity_id", id, "state", s, "attributes", attrs); }

        void serve(Socket s) {
            try {
                current = s; connections++;
                InputStream in = new BufferedInputStream(s.getInputStream()); OutputStream out = s.getOutputStream();
                String key = null; String line; String first = readLine(in); int clen = 0;
                while (!(line = readLine(in)).isEmpty()) {
                    if (line.toLowerCase().startsWith("sec-websocket-key:")) key = line.substring(18).trim();
                    if (line.toLowerCase().startsWith("content-length:")) clen = Integer.parseInt(line.substring(15).trim());
                }
                if (key == null) { http(first, in, out, clen); s.close(); return; }
                String acc = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes()));
                out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + acc + "\r\n\r\n").getBytes()); out.flush();
                send(out, o("type", "auth_required", "ha_version", "2026.11.0").toString(), false);
                JSONObject auth = new JSONObject(read(in));
                if (!token.equals(auth.optString("access_token")) && !"acc1".equals(auth.optString("access_token"))) { send(out, o("type", "auth_invalid", "message", "bad").toString(), false); s.close(); return; }
                send(out, o("type", "auth_ok").toString(), false);
                int stateSub = -1;
                String msg;
                while ((msg = read(in)) != null) {
                    JSONObject m = new JSONObject(msg); int id = m.optInt("id"); String t = m.optString("type");
                    Object res = null; boolean ok = true; boolean frag = false;
                    switch (t) {
                        case "subscribe_events": if ("state_changed".equals(m.optString("event_type"))) stateSub = id; break;
                        case "get_config": res = o("location_name", "Riyadh", "version", "2026.11.0"); break;
                        case "get_states": res = states; frag = true; break;
                        case "config/area_registry/list": res = areas; break;
                        case "config/device_registry/list": res = devices; break;
                        case "config/entity_registry/list": res = entities; break;
                        case "frontend/get_user_data": res = o("value", userData.containsKey(m.optString("key")) ? userData.get(m.optString("key")) : JSONObject.NULL); break;
                        case "frontend/set_user_data": userData.put(m.optString("key"), m.opt("value")); break;
                        case "ping": send(out, o("id", id, "type", "pong").toString(), false); continue;
                        case "auth/current_user": res = o("id", "u1", "name", "Kitchen panel", "is_owner", false, "is_admin", false); break;
                        case "auth/long_lived_access_token": lastTokenName = m.optString("client_name"); res = "llat-new"; break;
                        case "auth/refresh_tokens": res = a(o("id", "old1", "client_name", "AJ Panel · Kitchen · eeff00 · 2026-01-01 10:00", "type", "long_lived_access_token"),
                                o("id", "other", "client_name", "Phone", "type", "long_lived_access_token")); break;
                        case "auth/delete_refresh_token": deleted.add(m.optString("refresh_token_id")); break;
                        case "energy/get_prefs": res = o("energy_sources", a(o("type", "grid", "flow_from", a(o("stat_energy_from", "sensor.energy_total"))))); break;
                        case "recorder/statistics_during_period": res = o("sensor.energy_total", a(o("change", 1.5), o("change", 2.0), o("change", 0.5))); break;
                        case "recorder/statistic_during_period": res = o("change", 16.0); break;
                        case "call_service": {
                            calls.add(m);
                            if (m.optBoolean("return_response")) { res = o("response", o("weather.home", o("forecast", a(o("datetime", "2026-11-24T22:00:00+03:00", "temperature", 29, "condition", "clear-night"), o("datetime", "2026-11-24T23:00:00+03:00", "temperature", 28, "condition", "sunny"))))); break; }
                            String eid = m.optJSONObject("target") == null ? "" : m.optJSONObject("target").optString("entity_id");
                            res = o("context", o("id", "c1"));
                            send(out, o("id", id, "type", "result", "success", true, "result", res).toString(), false);
                            if (stateSub > 0 && eid.equals("light.living_room_ceiling")) {
                                JSONObject ns = st(eid, "on", o("friendly_name", "Living Room Ceiling", "brightness", 102, "supported_color_modes", a("brightness")));
                                send(out, o("id", stateSub, "type", "event", "event", o("event_type", "state_changed", "data", o("entity_id", eid, "new_state", ns))).toString(), false);
                            }
                            continue;
                        }
                        default: ok = false;
                    }
                    JSONObject r = o("id", id, "type", "result", "success", ok);
                    if (ok) r.put("result", res == null ? JSONObject.NULL : res); else r.put("error", o("code", "unknown_command", "message", "Unknown command."));
                    send(out, r.toString(), frag);
                }
            } catch (Exception e) { }
        }
        static String readLine(InputStream in) throws IOException { StringBuilder b = new StringBuilder(); int c; while ((c = in.read()) != -1 && c != '\n') if (c != '\r') b.append((char) c); return b.toString(); }
        static String read(InputStream in) throws IOException {
            int b0 = in.read(), b1 = in.read(); if (b0 < 0) return null;
            if ((b0 & 0x0F) == 8) return null;
            if ((b1 & 0x80) == 0) throw new IOException("client frame not masked");
            long len = b1 & 0x7F;
            if (len == 126) len = (in.read() << 8) | in.read(); else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | in.read(); }
            byte[] mk = new byte[4]; new DataInputStream(in).readFully(mk);
            byte[] p = new byte[(int) len]; new DataInputStream(in).readFully(p);
            for (int i = 0; i < p.length; i++) p[i] ^= mk[i & 3];
            int op = b0 & 0x0F;
            if (op == 9 || op == 10) return read(in);
            return new String(p, StandardCharsets.UTF_8);
        }
        static synchronized void send(OutputStream out, String s, boolean fragment) throws IOException {
            byte[] p = s.getBytes(StandardCharsets.UTF_8);
            if (!fragment || p.length < 3000) { frame(out, 0x81, p, 0, p.length); }
            else {
                int a = p.length / 3, b = 2 * p.length / 3;
                frame(out, 0x01, p, 0, a); frame(out, 0x89, new byte[0], 0, 0); frame(out, 0x00, p, a, b - a); frame(out, 0x80, p, b, p.length - b);
            }
            out.flush();
        }
        static void frame(OutputStream out, int b0, byte[] p, int off, int len) throws IOException {
            out.write(b0);
            if (len < 126) out.write(len); else if (len < 65536) { out.write(126); out.write(len >> 8); out.write(len); } else { out.write(127); for (int i = 7; i >= 0; i--) out.write((int) ((long) len >> (8 * i))); }
            out.write(p, off, len);
        }
        final List<String> deleted = new CopyOnWriteArrayList<>();
        volatile String lastTokenName = "";
        /** HA auth endpoints: login flow (user "kitchen" / "secret"), token, revoke */
        void http(String first, InputStream in, OutputStream out, int clen) throws Exception {
            byte[] b = new byte[clen]; new DataInputStream(in).readFully(b);
            String body = new String(b, StandardCharsets.UTF_8), path = first.split(" ")[1];
            JSONObject r;
            if (path.equals("/auth/login_flow")) r = o("type", "form", "flow_id", "f1", "step_id", "init");
            else if (path.equals("/auth/login_flow/f1")) {
                JSONObject j = new JSONObject(body);
                r = "kitchen".equals(j.optString("username")) && "secret".equals(j.optString("password")) && j.optString("client_id").startsWith("https://")
                        ? o("type", "create_entry", "result", "code123") : o("type", "form", "flow_id", "f1", "step_id", "init", "errors", o("base", "invalid_auth"));
            } else if (path.equals("/auth/token")) r = body.contains("code=code123") ? o("access_token", "acc1", "refresh_token", "ref1", "token_type", "Bearer") : o("error", "invalid_request");
            else r = o();
            byte[] rb = r.toString().getBytes(StandardCharsets.UTF_8);
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + rb.length + "\r\nConnection: close\r\n\r\n").getBytes()); out.write(rb); out.flush();
        }
        void drop() { try { current.close(); } catch (Exception e) { } }
    }

    public static void main(String[] args) throws Exception {
        Mock mock = new Mock("tok123");
        List<String> events = new CopyOnWriteArrayList<>();
        Ha ha = new Ha("http://127.0.0.1:" + mock.port(), "tok123", "ajpanel_aabbccddeeff", Runnable::run);
        ha.addListener((w, id) -> events.add(w + ":" + id));
        ha.start();
        waitFor(() -> ha.connected && ha.entities.length() > 0 && ha.dataLoaded, 6000);
        Thread.sleep(300);
        check(ha.connected, "connects + authenticates");
        check(ha.states.size() == 426, "get_states (fragmented, >64 KB, ping between fragments): " + ha.states.size());
        check(ha.areas.length() == 4 && ha.devices.length() == 2 && ha.entities.length() == 14, "registries loaded");
        check("Riyadh".equals(ha.config.optString("location_name")), "get_config");
        check(ha.attrs("sensor.filler_3").optString("note").endsWith("ü"), "UTF-8 across frames");
        check(events.contains("status:null") && events.contains("states:null") && events.contains("registry:null") && events.contains("data:null"), "listener events " + events);

        Dash d = Dash.build(ha, Dash.merge(null, null), "Living room", "ajpanel_aabbccddeeff");
        List<String> roomIds = new ArrayList<>(); for (Dash.Room r : d.rooms) roomIds.add(r.id);
        check(roomIds.equals(Arrays.asList("kitchen", "living_room", "")), "rooms by floor then name (like the AJ Netweb dashboard), empty dropped, General last: " + roomIds);
        check(Dash.GATE.equals(d.tiles.get("switch.garden_gate").kind) && Dash.GATE.equals(d.tiles.get("cover.garage").kind) && d.security.contains(d.tiles.get("cover.garage")), "gates (relay switch, garage cover) = GATE, on the Security page");
        check(Dash.LIGHT.equals(d.tiles.get("switch.spot_lights").kind), "switch named like a light = LIGHT");
        check(!d.tiles.containsKey("switch.0x00158d0001a2b3c4_led") && !d.tiles.containsKey("button.panel_restart"), "noise + non-gate buttons skipped (same rules as model.js)");
        check(d.mine != null && d.mine.id.equals("living_room"), "panel room matched by name");
        List<String> lt = new ArrayList<>(); for (Dash.Tile t : d.byId.get("living_room").tiles) lt.add(t.kind + ":" + t.name);
        check(lt.equals(Arrays.asList("dimmer:Ceiling", "cover:Curtain", "climate:AC", "scene:Movie")), "living room tiles (device area, kind order, names cleaned): " + lt);
        List<String> kt = new ArrayList<>(); for (Dash.Tile t : d.byId.get("kitchen").tiles) kt.add(t.id);
        check(kt.equals(Arrays.asList("light.kitchen", "switch.kitchen_kettle")), "kitchen: config/hidden skipped, plain light: " + kt);
        check(d.tiles.get("light.kitchen").kind.equals(Dash.LIGHT), "on/off light = LIGHT");
        check(!d.tiles.containsKey("media_player.ajpanel_aabbccddeeff") && !d.tiles.containsKey("script.with_fields"), "own player + scripts with fields skipped");
        check(d.byId.get("living_room").temps.contains("sensor.living_temp") && d.byId.get("living_room").hums.contains("sensor.living_humidity"), "room sensors");
        check(d.openNow(ha).equals(Collections.singletonList("binary_sensor.garage_door")) && d.alarmsNow(ha).isEmpty(), "open garage alert, smoke ok");
        check("weather.home".equals(d.weather), "weather entity");
        List<String> fv = new ArrayList<>(); for (Dash.Tile t : d.favs) fv.add(t.id);
        System.out.println("favs " + fv);
        check(fv.size() == 8 && fv.get(0).equals("climate.living_ac") && fv.get(1).equals("light.living_room_ceiling") && fv.get(2).equals("scene.movie") && fv.get(3).equals("cover.living_room_curtain") && fv.get(4).equals("lock.front_door"), "auto Home tiles");
        // 0.14: only scenes of a room + ones labelled "AJ show" (scene.welcome); script.goodnight has neither
        check(d.scenes.size() == 2 && d.tiles.containsKey("script.goodnight") && !d.scenes.contains(d.tiles.get("script.goodnight")), "scenes page: rooms + AJ show label only: " + d.scenes);
        check(Dash.isOn(ha, d.tiles.get("climate.living_ac")) && Dash.isOn(ha, d.tiles.get("lock.front_door")), "isOn climate/lock");

        // overrides
        JSONObject ov = new JSONObject("{\"hide\":[\"scene.movie\"],\"names\":{\"light.living_room_ceiling\":\"Chandelier\"},\"favs\":[\"switch.kitchen_kettle\",\"nope.x\"],\"rooms_order\":[\"kitchen\"],\"move\":{\"switch.kitchen_kettle\":\"majlis\"},\"room_names\":{\"kitchen\":\"Matbakh\"}}");
        Dash d2 = Dash.build(ha, Dash.merge(new JSONObject("{\"owner_en\":\"Al Rashid\",\"names\":{\"light.kitchen\":\"Spots\"}}"), ov), "Living room", "x");
        List<String> r2 = new ArrayList<>(); for (Dash.Room r : d2.rooms) r2.add(r.id + "=" + r.name);
        check(r2.get(0).equals("kitchen=Matbakh") && r2.contains("majlis=Majlis"), "rooms_order + room_names + move: " + r2);
        check(d2.tiles.get("light.living_room_ceiling").name.equals("Chandelier") && d2.tiles.get("light.kitchen").name.equals("Spots"), "names (panel + site merged)");
        check(!d2.tiles.containsKey("scene.movie"), "hide");
        check(d2.favs.size() == 1 && d2.favs.get(0).id.equals("switch.kitchen_kettle"), "favs override");

        // service call + live state
        events.clear();
        ha.call("light", "turn_on", "light.living_room_ceiling", new JSONObject().put("brightness_pct", 40));
        waitFor(() -> ha.attrs("light.living_room_ceiling").optInt("brightness") == 102, 3000);
        JSONObject call = mock.calls.get(mock.calls.size() - 1);
        check(call.optString("domain").equals("light") && call.optJSONObject("service_data").optInt("brightness_pct") == 40 && call.optJSONObject("target").optString("entity_id").equals("light.living_room_ceiling"), "call_service message");
        check(ha.attrs("light.living_room_ceiling").optInt("brightness") == 102 && events.contains("state:light.living_room_ceiling"), "state_changed event applied");

        // extras
        ha.refreshExtras();
        waitFor(() -> ha.forecast.length() == 2 && ha.energyToday > 0 && ha.energyYesterday > 0, 3000);
        check(ha.forecast.length() == 2, "weather.get_forecasts with return_response");
        check(Math.abs(ha.energyToday - 4.0) < 1e-9 && ha.energyHours.length == 3 && ha.energyYesterday == 16.0, "energy today from statistics: " + ha.energyToday);

        // settings stored in HA, survive reconnect
        ha.savePanelData(new JSONObject("{\"area\":\"kitchen\",\"look\":\"pearl\"}"), null);
        ha.saveSiteData(new JSONObject("{\"owner_en\":\"Al Rashid\",\"owner_ar\":\"آل راشد\"}"), null);
        Thread.sleep(300);
        int before = mock.connections;
        ha.panelData = null; ha.siteData = null;
        mock.drop();
        waitFor(() -> mock.connections > before && ha.connected && ha.panelData != null, 8000);
        check(mock.connections > before && ha.connected, "reconnects after drop");
        check(ha.panelData != null && "kitchen".equals(ha.panelData.optString("area")) && ha.siteData != null && "آل راشد".equals(ha.siteData.optString("owner_ar")), "panel + site data read back from HA (Arabic intact)");
        ha.stop();

        // bad token
        Ha bad = new Ha("127.0.0.1:" + mock.port(), "wrong", "p", Runnable::run);
        bad.start();
        waitFor(() -> bad.status.startsWith("token"), 4000);
        check(bad.status.startsWith("token rejected") && !bad.connected && Ha.tokenRejected, "bad token -> 'token rejected', not tried again (BUG-051)");
        bad.stop();

        // BUG-036: listeners run on Android's main thread; anything they send (save settings, tile taps, weather)
        // must not be written there – the panel caught NetworkOnMainThreadException and dropped the connection
        java.util.concurrent.ExecutorService main = java.util.concurrent.Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "main"); Ws.forbidden = t; return t; });
        main.submit(() -> { }).get();
        Ha hm = new Ha("http://127.0.0.1:" + mock.port(), "tok123", "ajpanel_main", main);
        hm.addListener((w, id) -> {
            if (Ha.DATA.equals(w)) hm.savePanelData(new JSONObject(), null);          // DashHub.takeData does this
            if (Ha.STATES.equals(w)) { hm.call("light", "toggle", "light.kitchen", null); hm.refreshExtras(); }
        });
        int conn0 = mock.connections;
        hm.start();
        waitFor(() -> hm.connected, 6000);
        Thread.sleep(1500);
        check(hm.connected && mock.connections == conn0 + 1 && hm.status.equals("connected"), "sending from the UI thread keeps the connection (status " + hm.status + ", connections " + (mock.connections - conn0) + ")");
        hm.stop(); main.shutdownNow(); Ws.forbidden = null;

        // panel sign-in with username + password -> long-lived token, old token of this panel removed
        HaLogin.Result lr = HaLogin.login("http://127.0.0.1:" + mock.port(), "kitchen", "secret", "Kitchen", "ajpanel_aabbcceeff00");
        Thread.sleep(200);
        check("llat-new".equals(lr.token) && lr.error == null, "username/password login -> long-lived token (" + lr.error + ")");
        check(mock.lastTokenName.startsWith("AJ Panel · Kitchen · eeff00 ·") && mock.deleted.equals(Collections.singletonList("old1")), "token named per panel, older one deleted: " + mock.deleted);
        HaLogin.Result bad2 = HaLogin.login("http://127.0.0.1:" + mock.port(), "kitchen", "nope", "Kitchen", "x");
        check(bad2.token == null && "wrong username or password".equals(bad2.error), "wrong password reported");

        // labels: aj_hide hides; aj_<user> = allow-list for that panel user
        ha.entities.optJSONObject(1).put("labels", Mock.a("aj_hide"));                    // light.kitchen hidden everywhere
        ha.devices.optJSONObject(0).put("labels", Mock.a("aj_kitchen"));                   // living dimmer device for 'kitchen' panel
        ha.entities.optJSONObject(2).put("labels", Mock.a("aj_all"));                      // kettle on all panels
        Dash l1 = Dash.build(ha, null, "Living room", "x", "");
        check(!l1.tiles.containsKey("light.kitchen") && l1.tiles.containsKey("cover.living_room_curtain") && !l1.restricted, "aj_hide; no user = everything else");
        Dash l2 = Dash.build(ha, null, "Living room", "x", "Kitchen");
        check(l2.restricted && l2.tiles.keySet().equals(new HashSet<>(Arrays.asList("light.living_room_ceiling", "switch.kitchen_kettle"))), "user label = only its devices + AJ all: " + l2.tiles.keySet());
        Dash l3 = Dash.build(ha, null, "Living room", "x", "majlis");
        check(!l3.restricted && l3.tiles.containsKey("cover.living_room_curtain"), "user without a label sees everything");

        // AJ Netweb Room Access (sensor.ajnetweb_room_access): only the user's rooms, opens on its device room
        check("u1".equals(ha.userId) && !ha.userAdmin, "auth/current_user read");
        ha.states.put("sensor.ajnetweb_room_access", Mock.st("sensor.ajnetweb_room_access", "1", Mock.o("users", Mock.o("u1", Mock.o("areas", Mock.a("kitchen", "garage"), "home", "kitchen")))));
        ha.entities.optJSONObject(1).put("labels", Mock.a());
        Dash ra = Dash.build(ha, null, "Living room", "x", "");
        List<String> rr = new ArrayList<>(); for (Dash.Room r : ra.rooms) rr.add(r.id);
        JSONObject byName = Mock.o("users", Mock.o("kitchen panel", Mock.o("areas", Mock.a("living_room"))));
        ha.states.put("sensor.ajnetweb_room_access", Mock.st("sensor.ajnetweb_room_access", "1", byName));
        Dash rn = Dash.build(ha, null, "x", "x", "");
        check(rn.allowedRooms != null && rn.allowedRooms.contains("living_room"), "room access keyed by display name works too (like the dashboard strategy)");
        ha.states.put("sensor.ajnetweb_room_access", Mock.st("sensor.ajnetweb_room_access", "1", Mock.o("users", Mock.o("u1", Mock.o("areas", Mock.a("kitchen", "garage"), "home", "kitchen")))));
        check(ra.allowedRooms != null && rr.equals(Collections.singletonList("kitchen")) && ra.mine != null && ra.mine.id.equals("kitchen"), "room access: only kitchen (+garage sensors), opens on kitchen: " + rr);
        check(!ra.tiles.containsKey("lock.front_door") && !ra.tiles.containsKey("scene.welcome") && ra.openNow(ha).contains("binary_sensor.garage_door") && ra.safety.contains("binary_sensor.smoke"), "other rooms / no-room items hidden, garage alert kept (allowed), smoke kept");
        ha.userAdmin = true;
        check(Dash.build(ha, null, "Living room", "x", "").allowedRooms == null, "admin sees the whole home");
        ha.userAdmin = false;

        // cameras (C12) + per-panel features (C2, Room & Guest Pass 1.5): camera.* entities with areas, features filter
        ha.entities.put(Mock.o("entity_id", "camera.kitchen_cam", "area_id", "kitchen", "platform", "mjpeg"));
        ha.entities.put(Mock.o("entity_id", "camera.garden", "area_id", "living_room", "platform", "mjpeg"));
        ha.entities.put(Mock.o("entity_id", "camera.hidden_cam", "area_id", "kitchen", "platform", "mjpeg", "labels", Mock.a("aj_hide")));
        ha.states.put("camera.kitchen_cam", Mock.st("camera.kitchen_cam", "idle", Mock.o("friendly_name", "Kitchen Cam")));
        ha.states.put("camera.garden", Mock.st("camera.garden", "idle", Mock.o("friendly_name", "Garden")));
        ha.states.put("camera.hidden_cam", Mock.st("camera.hidden_cam", "idle", Mock.o("friendly_name", "Hidden")));
        Dash c0 = Dash.build(ha, null, "Living room", "x", "");          // room access u1 = kitchen + garage
        List<String> cs = new ArrayList<>(); for (Dash.Tile t : c0.cameras) cs.add(t.id + "=" + t.name);
        check(cs.equals(Collections.singletonList("camera.kitchen_cam=Cam")) && c0.byId.get("kitchen").cameras.size() == 1, "cameras of the allowed rooms only, aj_hide respected, room name dropped: " + cs);
        check(c0.feat.doorStation && c0.feat.intercom && c0.feat.mayOpen(2) && "rooms".equals(c0.feat.notifications), "no features key = defaults");
        ha.states.put("sensor.ajnetweb_room_access", Mock.st("sensor.ajnetweb_room_access", "1", Mock.o("users", Mock.o("u1", Mock.o("areas", Mock.a("kitchen"), "home", "kitchen",
                "features", Mock.o("cameras", "all", "door_station", true, "open_doors", Mock.a(1), "intercom", false, "notifications", "none"))))));
        Dash c1 = Dash.build(ha, null, "Living room", "x", "");
        List<String> cs1 = new ArrayList<>(); for (Dash.Tile t : c1.cameras) cs1.add(t.id);
        check(cs1.equals(Arrays.asList("camera.kitchen_cam", "camera.garden")) && c1.byId.get("living_room") == null, "cameras: all = beyond the allowed rooms (but no room page for them): " + cs1);
        check(c1.feat.mayOpen(1) && !c1.feat.mayOpen(2) && !c1.feat.intercom && "none".equals(c1.feat.notifications), "features: open_doors, intercom, notifications");
        ha.states.put("sensor.ajnetweb_room_access", Mock.st("sensor.ajnetweb_room_access", "1", Mock.o("users", Mock.o("u1", Mock.o(
                "features", Mock.o("cameras", Mock.a("camera.garden"), "door_station", false))))));
        Dash c2 = Dash.build(ha, null, "Living room", "x", "");
        List<String> cs2 = new ArrayList<>(); for (Dash.Tile t : c2.cameras) cs2.add(t.id);
        check(c2.allowedRooms == null && cs2.equals(Collections.singletonList("camera.garden")) && !c2.feat.doorStation && !c2.feat.mayOpen(1), "features without areas = whole home, camera list, no door station: " + cs2);
        ha.states.put("sensor.ajnetweb_room_access", Mock.st("sensor.ajnetweb_room_access", "1", Mock.o("users", Mock.o("u1", Mock.o("features", Mock.o("cameras", "none"))))));
        check(Dash.build(ha, null, "Living room", "x", "").cameras.isEmpty(), "cameras none");
        ha.states.remove("sensor.ajnetweb_room_access");

        // misc
        check(Ha.wsUrl("http://192.168.8.5:8123/").equals("ws://192.168.8.5:8123/api/websocket") && Ha.wsUrl("192.168.8.5").equals("ws://192.168.8.5:8123/api/websocket") && Ha.wsUrl("https://ha.example.com").equals("wss://ha.example.com/api/websocket"), "wsUrl");
        // BUG-040: Home Assistant OS installed since 2026.8 listens on port 80
        check(Ha.hostWithoutPort("http://192.168.8.9").equals("192.168.8.9") && Ha.hostWithoutPort("http://192.168.8.9:8123") == null
                && Ha.hostWithoutPort("https://ha.example.com") == null, "address without a port is recognised");
        Ha.rememberPort("192.168.8.9", 80);
        check(Ha.wsUrl("http://192.168.8.9").equals("ws://192.168.8.9:80/api/websocket")
                && Ha.wsUrl("http://192.168.8.9:8123").equals("ws://192.168.8.9:8123/api/websocket"), "detected port 80 is used, an explicit port wins");
        check(Ha.httpWithPort("192.168.8.9/").equals("http://192.168.8.9:80"), "sign-in address gets the detected port");
        com.sun.net.httpserver.HttpServer fake = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        fake.createContext("/api/", ex -> { ex.getResponseHeaders().add("Server", "Python/3.13 aiohttp/3.11.0"); byte[] b = "401: Unauthorized".getBytes();
            ex.sendResponseHeaders(401, b.length); ex.getResponseBody().write(b); ex.close(); });
        fake.start();
        com.sun.net.httpserver.HttpServer other = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        other.createContext("/", ex -> { ex.getResponseHeaders().add("Server", "nginx"); ex.sendResponseHeaders(401, -1); ex.close(); });
        other.start();
        check(Ha.looksLikeHa("127.0.0.1", fake.getAddress().getPort()) && !Ha.looksLikeHa("127.0.0.1", other.getAddress().getPort())
                && !Ha.looksLikeHa("127.0.0.1", 1), "Home Assistant recognised by its answer, not any web server");
        fake.stop(0); other.stop(0);
        check(Skin.pick("auto", "above_horizon") == Skin.PEARL && Skin.pick("auto", "below_horizon") == Skin.GRAPHITE && Skin.pick("graphite", "above_horizon") == Skin.GRAPHITE && Skin.pick("pearl", null) == Skin.PEARL, "Skin.pick");
        Lang.ar = true; check(Lang.s("home").equals("الرئيسية") && Lang.f("lights_on", 3).startsWith("3 "), "Arabic strings"); Lang.ar = false;
        check(Dash.cleanName("Living Room Ceiling Light", "Living Room", "light.x").equals("Ceiling Light") && Dash.cleanName("Living Room", "Living Room", "light.x").equals("Living Room"), "cleanName");
        check(Dash.matchArea(ha.areas, "AJ Kitchen panel").equals("kitchen") && Dash.matchArea(ha.areas, "majlis").equals("majlis"), "matchArea");
        // ---- YouTube links → Music Assistant (C16)
        check("ytmusic://track/dQw4w9WgXcQ".equals(String.valueOf(YouTube.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s"))), "youtube watch link");
        check("ytmusic://track/dQw4w9WgXcQ".equals(String.valueOf(YouTube.parse("Look at this! https://youtu.be/dQw4w9WgXcQ?si=abc"))), "youtu.be inside shared text");
        check("ytmusic://track/dQw4w9WgXcQ".equals(String.valueOf(YouTube.parse("https://m.youtube.com/shorts/dQw4w9WgXcQ"))), "shorts link");
        check("ytmusic://track/dQw4w9WgXcQ".equals(String.valueOf(YouTube.parse("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVM"))), "youtube music link (video wins over mix)");
        check("ytmusic://playlist/PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG".equals(String.valueOf(YouTube.parse("https://www.youtube.com/playlist?list=PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG"))), "playlist link");
        check("ytmusic://album/OLAK5uy_kq2hUuq6dO1sN0Tf7J2xWdJ7SpJEhbXLk".equals(String.valueOf(YouTube.parse("https://music.youtube.com/playlist?list=OLAK5uy_kq2hUuq6dO1sN0Tf7J2xWdJ7SpJEhbXLk"))), "album link");
        check(YouTube.parse("https://example.com/watch?v=dQw4w9WgXcQ") == null && YouTube.parse("hello") == null && YouTube.parse("https://notyoutube.com/watch?v=dQw4w9WgXcQ") == null, "other links ignored");
        check(YouTube.parse("https://www.youtube.com/watch?v=short") == null, "bad video id ignored");

        // 0.17: cover looks
        check(Dash.SHUTTER.equals(Dash.coverStyle(Dash.GATE, "garage", "Garage Door")), "garage door → roll-up shutter");
        check(Dash.SLIDE.equals(Dash.coverStyle(Dash.GATE, "gate", "Main Gate")), "gate → sliding");
        check(Dash.SLIDE.equals(Dash.coverStyle(Dash.GATE, "", "Sliding garage door")), "sliding in the name wins");
        check(Dash.SHUTTER.equals(Dash.coverStyle(Dash.GATE, "", "Garage")), "garage without class → shutter");
        check(Dash.SIDE.equals(Dash.coverStyle(Dash.COVER, "curtain", "Bedroom Curtain")), "curtain → sideways");
        check(Dash.DOWN.equals(Dash.coverStyle(Dash.COVER, "blind", "Office Blind")), "blind → up/down");
        check(Dash.DOWN.equals(Dash.coverStyle(Dash.COVER, "", "Kitchen Roller")), "roller in the name → up/down");
        check(Dash.SIDE.equals(Dash.coverStyle(Dash.COVER, "", "Majlis")), "unknown cover → curtain");

        // 0.18: IP speakers (C18) – who can play in sync with whom, as Music Assistant reports it
        Ma fakeMa = new Ma("http://x", "") { @Override public Object cmd(String c, JSONObject a) throws Exception { return new JSONArray((
            "[{'player_id':'up_lithe1','name':'Majlis','type':'player','available':true,'can_group_with':['up_lithe2']},"
            + "{'player_id':'up_lithe2','name':'Kitchen','type':'player','available':true,'can_group_with':['up_lithe1']},"
            + "{'player_id':'up_lithe3','name':'Busy','type':'player','available':true,'playback_state':'playing','can_group_with':[]},"
            + "{'player_id':'up_dlna','name':'Old TV','type':'player','available':true,'can_group_with':[]},"
            + "{'player_id':'ma_ajpanel_1','name':'Hidden panel','type':'player','available':true,'hide_in_ui':true},"
            + "{'player_id':'ma_ajpanel_2','name':'Hall','type':'player','available':true,'can_group_with':['ma_ajpanel_3']},"
            + "{'player_id':'ma_ajpanel_3','name':'Office','type':'player','available':true}]").replace('\'', '"')); } };
        Site site = Site.fetch(fakeMa);
        Site.Room lithe = site.room("up_lithe1"), hall = site.room("ma_ajpanel_2");
        check(site.room("ma_ajpanel_1") == null, "a paired panel's own hidden player is not a room");
        check(Site.canJoin(lithe, site.room("up_lithe2")), "speaker + speaker");
        check(Site.canJoin(lithe, site.room("up_lithe3")), "a speaker that is only busy stays selectable");
        check(!Site.canJoin(lithe, site.room("up_dlna")), "speaker + a player MA cannot sync");
        check(!Site.canJoin(lithe, hall) && !Site.canJoin(hall, lithe), "speaker + panel amplifier: not in sync");
        check(Site.canJoin(hall, site.room("ma_ajpanel_3")), "panel + panel as before");
        check(Site.validSpeakerId("") && Site.validSpeakerId("up_a4c138d4a6b0") && !Site.validSpeakerId("a b") && !Site.validSpeakerId("x\ny"), "speaker id check");

        // 0.21: which "Permit join" switch belongs to this panel (C19)
        Map<String, JSONObject> zs = new HashMap<>();
        zs.put("switch.kitchen", new JSONObject()); zs.put("switch.zigbee2mqtt_bridge_permit_join", new JSONObject("{\"attributes\":{\"friendly_name\":\"Zigbee2MQTT Bridge Permit join\"}}"));
        List<String> ips = Arrays.asList("192.168.8.20");
        check(ZigbeePair.pick(zs, "", ips).equals("switch.zigbee2mqtt_bridge_permit_join"), "pairing: only one Zigbee2MQTT = that one");
        zs.put("switch.zigbee2mqtt_bridge_permit_join_2", new JSONObject());
        check(ZigbeePair.pick(zs, "", ips).isEmpty(), "pairing: two Zigbee2MQTT = ask, never guess");
        check(ZigbeePair.pick(zs, "switch.zigbee2mqtt_bridge_permit_join_2", ips).endsWith("_2"), "pairing: the installer's choice");
        zs.put("sensor.ajnetweb_zigbee", new JSONObject("{\"attributes\":{\"networks\":[{\"panel\":\"192.168.8.21\",\"pairing_entity\":\"switch.zigbee2mqtt_bridge_permit_join\"},{\"panel\":\"192.168.8.20\",\"pairing_entity\":\"switch.zigbee2mqtt_bridge_permit_join_2\"}]}}"));
        check(ZigbeePair.pick(zs, "", ips).endsWith("_2"), "pairing: AJ Netweb Zigbee tells which one by the panel's address");
        check(ZigbeePair.joined(new JSONArray("[{\"id\":\"a\",\"name\":\"Old\"},{\"id\":\"b\",\"name\":\"Door sensor\",\"name_by_user\":null}]"), Arrays.asList("a")).toString().equals("[Door sensor]"), "pairing: shows the new device");

        // 0.22: the panel confirms the radio's messages itself (BUG-054)
        final java.io.ByteArrayOutputStream toRadio = new java.io.ByteArrayOutputStream(), toHost = new java.io.ByteArrayOutputStream();
        AshRelay ar = new AshRelay(new AshRelay.Out() { public void radio(byte[] b) { toRadio.write(b, 0, b.length); } public void host(byte[] b) { toHost.write(b, 0, b.length); } public void log(String s) { } });
        byte[] txt = "Gecko Bootloader v1.8 menu > 123 and more".getBytes("US-ASCII"); ar.fromRadio(txt, txt.length); ar.fromHost(txt, txt.length);
        check(Arrays.equals(txt, toHost.toByteArray()) && Arrays.equals(txt, toRadio.toByteArray()), "zigbee relay: bootloader / flashing passes through untouched");
        toHost.reset(); byte[] rst = {0x1a, (byte) 0xc1, 0x02, 0x0b, 0x0a, 0x52, 0x7e};   // as sent by the real P8 radio
        ar.fromRadio(rst, rst.length);
        check(ar.active() && Arrays.equals(rst, toHost.toByteArray()), "zigbee relay: on after the radio's reset answer");
        toHost.reset(); toRadio.reset(); byte[] d0 = AshRelay.encode(new int[]{0x00, 0x7E, 0x11, 5}, 4); ar.fromRadio(d0, d0.length);
        check(Arrays.equals(AshRelay.encode(new int[]{0x81}, 1), toRadio.toByteArray()) && Arrays.equals(d0, toHost.toByteArray()), "zigbee relay: confirmed at once and passed on");
        byte[] rep = AshRelay.encode(new int[]{0x08, 0x7E, 0x11, 5}, 4); toHost.reset(); ar.fromRadio(rep, rep.length);
        check(ar.repeats == 1 && Arrays.equals(AshRelay.encode(new int[]{0x80}, 1), toHost.toByteArray()), "zigbee relay: a repeated message is not passed on twice");
        toRadio.reset(); byte[] cmd = AshRelay.encode(new int[]{0x00, 1, 2, 3}, 4); ar.fromHost(cmd, cmd.length);
        check(Arrays.equals(AshRelay.encode(new int[]{0x01, 1, 2, 3}, 4), toRadio.toByteArray()), "zigbee relay: commands carry the panel's confirmation number");

        // 0.23: find the music server on the network instead of a fixed address
        check(FindServer.looksLikeMa("{\"server_id\":\"abc\",\"server_version\":\"2.10.9\",\"base_url\":\"http://x:8095\"}", null), "find server: /info of Music Assistant");
        check(FindServer.looksLikeMa(null, "<!DOCTYPE html><html><head><title>Music Assistant</title>"), "find server: its web page");
        check(!FindServer.looksLikeMa("{\"app\":\"AJ Panel\"}", "<title>Home Assistant</title>"), "find server: other devices are not taken");
        check(FindServer.prefixes(Arrays.asList("192.168.1.23", "10.0.0.5", "8.8.8.8", "172.20.1.2", "172.40.1.2", "x")).equals(Arrays.asList("192.168.1", "10.0.0", "172.20.1")), "find server: only private subnets");

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
