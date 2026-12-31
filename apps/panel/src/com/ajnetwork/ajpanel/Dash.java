package com.ajnetwork.ajpanel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The panel dashboard, generated from Home Assistant (areas → rooms, devices/entities → tiles) and then adjusted
 * by the owner's changes. Changes are stored as differences only, so new devices still appear by themselves:
 * <pre>
 * { "area": "living_room",                         this panel's room (default: matched by panel name)
 *   "hide": ["switch.led_indicator"],  "rooms_hide": ["garage"],
 *   "names": {"light.x": "Chandelier"}, "room_names": {"majlis": "Majlis"},
 *   "kinds": {"switch.porch": "light"},           show a switch as a light, …
 *   "order": {"living_room": ["light.a", "cover.b"]}, "rooms_order": ["living_room", "kitchen"],
 *   "favs": ["light.a", "climate.ac", …],         Home tiles (default: picked from this room)
 *   "scenes_order": ["scene.a", …],  "home_energy": true,   Scenes page order; energy card on Home (default off, 0.15)
 *   "styles": {"cover.garage": "slide"},          cover look: shutter / slide (gates), side / down (curtains) – 0.17
 *   "move": {"switch.x": "kitchen"} }             put an entity into another room
 * </pre>
 * Site-wide settings come first, the panel's own settings override them.
 *
 * <p>What a panel may show is set in Home Assistant with labels (Settings → Labels), on entities, devices or areas:
 * <ul><li><b>AJ hide</b> (aj_hide) – never on any panel;</li>
 * <li><b>AJ &lt;panel user&gt;</b> (e.g. "AJ Kitchen" for the HA user "kitchen") – once that label is used anywhere,
 *     the panel signed in as that user shows ONLY what carries it (or <b>AJ all</b>);</li>
 * <li>no AJ label at all – the panel shows everything its user can see.</li></ul>
 * This hides things on the panel; Home Assistant itself does not limit what a normal user may switch.</p>
 *
 * <p><b>AJ Netweb Room Access</b> (add-on "Room &amp; Guest Pass Studio", User Room Matrix) is the main way:
 * it publishes {@code sensor.ajnetweb_room_access} with {@code users = {user_id: {areas: [...], home: area}}}.
 * A panel signed in as a listed (non-admin) user shows only those rooms – their devices, scenes, sensors – and opens
 * on its "device room". Admins and users without ticks see the whole home (same rule as the AJ Netweb dashboard).
 * Smoke / gas / leak alarms stay visible everywhere.</p>
 */
public class Dash {
    public static final String LIGHT = "light", DIMMER = "dimmer", SWITCH = "switch", FAN = "fan", COVER = "cover", CLIMATE = "climate",
            LOCK = "lock", SCENE = "scene", SCRIPT = "script", SENSOR = "sensor", ALARM = "alarm", MEDIA = "media", BUTTON = "button",
            VACUUM = "vacuum", OPENING = "opening", MOTION = "motion", SAFETY = "safety", VALVE = "valve", HEATER = "heater",
            GATE = "gate", CAMERA = "camera";
    /** AJ Netweb Intercom (C13): ring state, doors, last visitors, door call; readable by every HA user */
    public static final String DOORBELL = "sensor.ajnetweb_doorbell";

    /**
     * What this panel's user may see beyond rooms – AJ Netweb Room Access {@code users.<id>.features} (INTEGRATION.md C2).
     * A missing key keeps the default: cameras of the allowed rooms, doorbell on, every door (behind the owner PIN),
     * intercom on, notifications of the allowed rooms. Admin users see everything.
     */
    public static class Features {
        public String cameras = "rooms", notifications = "rooms", scenes = "rooms";
        public Set<String> cameraList, sceneList;   // when cameras / scenes is a list of entity ids
        public boolean doorStation = true, intercom = true;
        public Set<Integer> openDoors;           // null = every door
        static Features from(JSONObject f) {
            Features x = new Features();
            if (f == null) return x;
            Object c = f.opt("cameras");
            if (c instanceof JSONArray) { x.cameras = "list"; x.cameraList = new HashSet<>(); JSONArray a = (JSONArray) c; for (int i = 0; i < a.length(); i++) x.cameraList.add(a.optString(i)); }
            else if (c instanceof String && (c.equals("all") || c.equals("rooms") || c.equals("none"))) x.cameras = (String) c;
            Object sc = f.opt("scenes");
            if (sc instanceof JSONArray) { x.scenes = "list"; x.sceneList = new HashSet<>(); JSONArray a = (JSONArray) sc; for (int i = 0; i < a.length(); i++) x.sceneList.add(a.optString(i)); }
            else if ("all".equals(sc)) x.scenes = "all";
            if (f.has("door_station")) x.doorStation = f.optBoolean("door_station", true);
            if (f.has("intercom")) x.intercom = f.optBoolean("intercom", true);
            JSONArray od = f.optJSONArray("open_doors");
            if (od != null) { x.openDoors = new HashSet<>(); for (int i = 0; i < od.length(); i++) x.openDoors.add(od.optInt(i)); }
            String n = f.optString("notifications", "");
            if (n.equals("all") || n.equals("rooms") || n.equals("none")) x.notifications = n;
            return x;
        }
        public boolean camera(String id, String area, Set<String> rooms) {
            switch (cameras) {
                case "none": return false;
                case "all": return true;
                case "list": return cameraList != null && cameraList.contains(id);
                default: return rooms == null || rooms.contains(area);
            }
        }
        /** DASHBOARD-RULES §4.4: "all" and a list may reach outside the allowed rooms; "rooms" = null (the room rules decide) */
        public Boolean scene(String id) { return scenes.equals("all") ? Boolean.TRUE : scenes.equals("list") ? (Boolean) sceneList.contains(id) : null; }
        public boolean mayOpen(int door) { return doorStation && (openDoors == null || openDoors.contains(door)); }
    }

    public static class Tile {
        public final String id, kind;
        public String name, area = "";
        /** how a cover is drawn (0.17): SHUTTER / SLIDE for gates and garage doors, SIDE / DOWN for curtains; "" = not a cover */
        public String style = "";
        Tile(String id, String kind, String name) { this.id = id; this.kind = kind; this.name = name; }
        public String domain() { int i = id.indexOf('.'); return i < 0 ? id : id.substring(0, i); }
        @Override public String toString() { return kind + ":" + id; }
    }

    public static class Room {
        public final String id;
        public String name;
        public final List<Tile> tiles = new ArrayList<>();
        /** temperature / humidity sensors and door/window/motion sensors of this room (header and status, not tiles) */
        public final List<String> temps = new ArrayList<>(), hums = new ArrayList<>(), openings = new ArrayList<>(), motions = new ArrayList<>(),
                safety = new ArrayList<>();
        /** HA camera entities of this room (CCTV & NVR Studio 1.5+ creates them, C12) */
        public final List<Tile> cameras = new ArrayList<>();
        Room(String id, String name) { this.id = id; this.name = name; }
    }

    /** HA label "AJ show": a scene / script without a room still shows on the panels' Scenes page */
    public static final String SHOW_LABEL = "aj_show";
    public final List<Room> rooms = new ArrayList<>();
    public final Map<String, Room> byId = new HashMap<>();
    public final List<Tile> scenes = new ArrayList<>(), climate = new ArrayList<>(), security = new ArrayList<>(), favs = new ArrayList<>(),
            cameras = new ArrayList<>();
    public Features feat = new Features();
    public final Map<String, Tile> tiles = new HashMap<>();
    /** door/window/garage, smoke/leak/gas sensors anywhere (live alerts in the header) */
    public final List<String> openings = new ArrayList<>(), safety = new ArrayList<>();
    public Room mine;
    /** every entity id looked at in this build (a state for an id NOT in here = a new entity → rebuild) */
    public final Set<String> seen = new HashSet<>();
    public String weather;
    /** this panel's own entities (AJ Panel players etc.) and other noise never become tiles */
    private static final Set<String> SKIP_PLATFORMS = new HashSet<>(java.util.Arrays.asList(
            "music_assistant", "snapcast", "dlna_dmr", "cast", "hassio", "backup", "sun", "updater", "hacs", "mobile_app", "person", "zone"));

    static String s(JSONObject o, String k) { return o == null || o.isNull(k) ? "" : o.optString(k, ""); }
    private static List<String> list(JSONObject o, String k) {
        List<String> l = new ArrayList<>();
        JSONArray a = o == null ? null : o.optJSONArray(k);
        for (int i = 0; a != null && i < a.length(); i++) l.add(a.optString(i));
        return l;
    }
    private static String map(JSONObject o, String m, String k) { JSONObject x = o == null ? null : o.optJSONObject(m); return x == null ? "" : s(x, k); }

    /** site + panel settings, panel wins (key by key; maps merged one level) */
    public static JSONObject merge(JSONObject site, JSONObject panel) {
        JSONObject r = new JSONObject();
        try {
            for (JSONObject src : new JSONObject[]{site, panel}) {
                if (src == null) continue;
                for (java.util.Iterator<String> it = src.keys(); it.hasNext(); ) {
                    String k = it.next(); Object v = src.get(k);
                    if (v instanceof JSONObject && r.opt(k) instanceof JSONObject) {
                        JSONObject into = r.getJSONObject(k), from = (JSONObject) v;
                        for (java.util.Iterator<String> i2 = from.keys(); i2.hasNext(); ) { String k2 = i2.next(); into.put(k2, from.get(k2)); }
                    } else r.put(k, v);
                }
            }
        } catch (Exception ignored) { }
        return r;
    }

    static String norm(String n) { return n.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", ""); }

    /** room for this panel: setting, else the area whose name matches the panel name ("Living room" → living_room) */
    static String matchArea(JSONArray areas, String panelName) {
        String p = norm(panelName == null ? "" : panelName);
        if (p.isEmpty()) return "";
        String contains = "";
        for (int i = 0; i < areas.length(); i++) {
            JSONObject a = areas.optJSONObject(i);
            String n = norm(s(a, "name")), id = s(a, "area_id");
            if (n.isEmpty()) continue;
            if (n.equals(p) || norm(id).equals(p)) return id;
            if (contains.isEmpty() && (p.contains(n) || n.contains(p))) contains = id;
        }
        return contains;
    }

    // ---- same rules as the AJ Netweb dashboard (aj-netweb-addon/ajnetweb-ui/src/core/model.js: ACCESS_WORDS,
    //      LIGHT_WORDS, NOISE, classify()) – see AJ/INTEGRATION.md C3. Change both together.
    static final String[] ACCESS_WORDS = {"gate", "door_relay", "door relay", "strike", "barrier", "door_lock", "door lock", "unlock", "doorbell_door", "turnstile"};
    static final String[] LIGHT_WORDS = {"light", "lamp", "spot", "led", "chandelier", "sconce", "bulb", "downlight", "strip", "pendant", "lighting"};
    static final String[] NOISE = {"backlight", "motor_reversal", "calibration", "permit_join", "learn_ir", "ir_code", "child_lock", "countdown",
            "power_on_behavior", "indicator", "switch_mode", "switch_type", "isapi_request", "bridge_state", "identify", "do_not_disturb", "led_enable",
            "firmware", "restart", "reboot", "ping", "rssi", "linkquality", "last_seen", "uptime", "_ip_address", "wifi_signal"};
    private static boolean any(String low, String[] words) { for (String w : words) if (low.contains(w)) return true; return false; }
    /** config-ish entities nobody wants as a tile ("LED indicator", zigbee "0x00158d…" names) */
    static boolean isNoise(String id, String name) {
        String low = (id + " " + name).toLowerCase(Locale.ROOT);
        return low.matches("(?s).*0x[0-9a-f]{8,}.*") || any(low, NOISE);
    }

    /** cover looks (0.17): roll-up shutter or sliding gate; curtain that opens sideways or a blind that rolls up/down */
    public static final String SHUTTER = "shutter", SLIDE = "slide", SIDE = "side", DOWN = "down";
    private static final String[] SLIDE_WORDS = {"slid", "gate", "بوابة"}, DOWN_WORDS = {"blind", "shade", "roller", "shutter", "awning", "رول", "شتر"};
    /** automatic look from HA's device_class and the name; the owner can change it per panel (Edit → Look, key "styles") */
    static String coverStyle(String kind, String dc, String name) {
        String low = name.toLowerCase(Locale.ROOT);
        if (kind.equals(GATE)) {
            if (low.contains("slid") || low.contains("منزلق")) return SLIDE;
            if (dc.equals("garage") || low.contains("garage") || low.contains("shutter") || low.contains("roll")) return SHUTTER;
            if (dc.equals("gate") || any(low, SLIDE_WORDS)) return SLIDE;
            return SHUTTER;
        }
        if (dc.equals("curtain")) return SIDE;
        if (dc.equals("blind") || dc.equals("shade") || dc.equals("shutter") || dc.equals("awning") || dc.equals("window")) return DOWN;
        return any(low, DOWN_WORDS) && !low.contains("curtain") ? DOWN : SIDE;
    }

    /** tile kind for one entity, "" = not a tile (sensors etc. are used elsewhere) */
    static String kindOf(String id, JSONObject attrs) { return kindOf(id, attrs, s(attrs, "friendly_name")); }
    static String kindOf(String id, JSONObject attrs, String name) {
        String d = id.substring(0, id.indexOf('.'));
        String dc = s(attrs, "device_class");
        String low = (id + " " + name).toLowerCase(Locale.ROOT);
        switch (d) {
            case "cover": return dc.equals("gate") || dc.equals("garage") || low.contains("gate") || low.contains("garage") ? GATE : COVER;
            case "switch": case "button":
                if (any(low, ACCESS_WORDS)) return GATE;
                if (d.equals("button")) return "";
                if (!dc.equals("outlet") && any(low, LIGHT_WORDS)) return LIGHT;
                return SWITCH;
        }
        switch (d) {
            case "light": {
                JSONArray m = attrs.optJSONArray("supported_color_modes");
                if (m != null) for (int i = 0; i < m.length(); i++) if (!"onoff".equals(m.optString(i))) return DIMMER;
                if (attrs.has("brightness")) return DIMMER;
                return LIGHT;
            }
            case "fan": return FAN;
            case "climate": return CLIMATE;
            case "water_heater": return HEATER;
            case "humidifier": return FAN;
            case "lock": return LOCK;
            case "scene": return SCENE;
            case "script": return SCRIPT;
            case "alarm_control_panel": return ALARM;
            case "vacuum": case "lawn_mower": return VACUUM;
            case "valve": return VALVE;
            // input_boolean / input_button are helpers, never tiles (DASHBOARD-RULES §3, D2)
            case "media_player": return MEDIA;
            default: return "";
        }
    }

    static boolean isOpening(String dc) { return dc.equals("door") || dc.equals("window") || dc.equals("garage_door") || dc.equals("opening"); }
    static boolean isMotion(String dc) { return dc.equals("motion") || dc.equals("occupancy") || dc.equals("presence"); }
    static boolean isSafety(String dc) { return dc.equals("smoke") || dc.equals("gas") || dc.equals("moisture") || dc.equals("carbon_monoxide") || dc.equals("safety") || dc.equals("tamper"); }

    /** order of the groups inside a room = GROUPS in model.js (DASHBOARD-RULES §7) */
    private static final String[][] ORDER = {{GATE, LOCK}, {LIGHT, DIMMER}, {CLIMATE, HEATER}, {FAN}, {COVER}, {SWITCH}, {VACUUM}, {ALARM}, {VALVE}, {SCENE}, {SCRIPT}};
    static int group(Tile t) {
        String k = t.id.startsWith("humidifier.") ? CLIMATE : t.kind;      // drawn like a fan, but belongs to the climate group (§3)
        for (int i = 0; i < ORDER.length; i++) for (String x : ORDER[i]) if (x.equals(k)) return i;
        return ORDER.length;
    }

    public static Dash build(Ha ha, JSONObject ov, String panelName, String myHostId) { return build(ha, ov, panelName, myHostId, ""); }

    /** HA's slugify for label ids: "AJ Kitchen" → aj_kitchen */
    static String slug(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", ""); }
    private static void labelsOf(JSONObject o, Set<String> into) { JSONArray a = o == null ? null : o.optJSONArray("labels"); for (int i = 0; a != null && i < a.length(); i++) into.add(a.optString(i)); }

    /** label id that limits a panel signed in as {@code haUser} ("" = none) */
    public String label = "";
    /** true = this panel shows only what carries its label (or AJ all) */
    public boolean restricted;
    public static final String ROOM_ACCESS = "sensor.ajnetweb_room_access";
    /** rooms allowed by AJ Netweb Room Access for this panel's user (null = whole home) and its device room */
    public Set<String> allowedRooms; public String homeRoom = "";

    /** Room Access entry of the signed-in user, or null (admin / not listed / add-on not installed) */
    static JSONObject roomAccess(Ha ha) {
        if (ha.userId.isEmpty() || ha.userAdmin) return null;
        // Studio option room_access under the sensor: per user the sensor wins (C2, §4.1)
        JSONObject u = new JSONObject();
        for (JSONObject src : new JSONObject[]{ha.studio.optJSONObject("room_access"), ha.attrs(ROOM_ACCESS).optJSONObject("users")})
            for (java.util.Iterator<String> it = src == null ? Collections.<String>emptyIterator() : src.keys(); it.hasNext(); ) { String k = it.next(); try { u.put(k, src.get(k)); } catch (Exception ignored) { } }
        // keyed by HA user id; the dashboard strategy also accepts the display name – so do we
        JSONObject me = u.optJSONObject(ha.userId);
        if (me == null && !ha.userName.isEmpty())
            for (java.util.Iterator<String> it = u.keys(); it.hasNext(); ) { String k = it.next(); if (k.trim().equalsIgnoreCase(ha.userName.trim())) { me = u.optJSONObject(k); break; } }
        if (me == null) return null;
        JSONArray a = me.optJSONArray("areas");
        // Room & Guest Pass 1.5+: an entry may hold only "features" (whole home, limited features)
        return (a == null || a.length() == 0) && me.optJSONObject("features") == null ? null : me;
    }

    public static Dash build(Ha ha, JSONObject ov, String panelName, String myHostId, String haUser) {
        Dash d = new Dash();
        if (ov == null) ov = new JSONObject();
        Set<String> hide = new HashSet<>(list(ov, "hide")), roomsHide = new HashSet<>(list(ov, "rooms_hide"));
        // registries → lookups
        Map<String, String> areaName = new LinkedHashMap<>();
        for (int i = 0; i < ha.areas.length(); i++) { JSONObject a = ha.areas.optJSONObject(i); if (a != null) areaName.put(s(a, "area_id"), s(a, "name")); }
        Map<String, JSONObject> dev = new HashMap<>();
        for (int i = 0; i < ha.devices.length(); i++) { JSONObject x = ha.devices.optJSONObject(i); if (x != null) dev.put(s(x, "id"), x); }
        Map<String, JSONObject> reg = new HashMap<>();
        for (int i = 0; i < ha.entities.length(); i++) { JSONObject x = ha.entities.optJSONObject(i); if (x != null) reg.put(s(x, "entity_id"), x); }

        // HA labels: aj_hide everywhere; aj_<user> = allow-list for the panel signed in as <user>
        Map<String, JSONObject> areaObj = new HashMap<>();
        for (int i = 0; i < ha.areas.length(); i++) { JSONObject a = ha.areas.optJSONObject(i); if (a != null) areaObj.put(s(a, "area_id"), a); }
        // (§1.2, D12) an admin is never limited, even when a label carries the admin's own name
        String mine = ha.userAdmin || haUser == null || slug(haUser).isEmpty() ? "" : "aj_" + slug(haUser);
        d.label = mine;
        if (!mine.isEmpty()) {
            Set<String> all = new HashSet<>();
            for (JSONObject x : reg.values()) labelsOf(x, all);
            for (JSONObject x : dev.values()) labelsOf(x, all);
            for (JSONObject x : areaObj.values()) labelsOf(x, all);
            d.restricted = all.contains(mine);
        }

        JSONObject access = roomAccess(ha);
        if (access != null) {
            List<String> ar = list(access, "areas");
            ar.retainAll(areaName.keySet());                                  // rooms that no longer exist are dropped
            d.homeRoom = s(access, "home"); if (!areaName.containsKey(d.homeRoom)) d.homeRoom = "";
            if (!ar.isEmpty()) { d.allowedRooms = new HashSet<>(ar); if (!d.homeRoom.isEmpty()) d.allowedRooms.add(d.homeRoom); }
            d.feat = Features.from(access.optJSONObject("features"));
        }

        String myArea = s(ov, "area");
        if ((myArea.isEmpty() || !areaName.containsKey(myArea)) && !d.homeRoom.isEmpty() && areaName.containsKey(d.homeRoom)) myArea = d.homeRoom;
        if (myArea.isEmpty() || !areaName.containsKey(myArea)) myArea = matchArea(ha.areas, panelName);
        if (d.allowedRooms != null && !d.allowedRooms.contains(myArea)) myArea = d.homeRoom;

        // what the AJ Netweb Studio hides on the dashboard is hidden here too (§2.7, O4)
        Set<String> exclude = new HashSet<>(list(ha.studio, "exclude_entities")), hiddenAreas = new HashSet<>(list(ha.studio, "hidden_areas"));

        List<String> ids = new ArrayList<>(ha.states.keySet());
        Collections.sort(ids);
        d.seen.addAll(ids);
        for (String id : ids) {
            JSONObject st = ha.states.get(id);
            if (st == null || id.indexOf('.') < 0) continue;
            JSONObject attrs = st.optJSONObject("attributes"); if (attrs == null) attrs = new JSONObject();
            JSONObject r = reg.get(id);
            if (r != null && (!s(r, "hidden_by").isEmpty() || !s(r, "disabled_by").isEmpty() || !s(r, "entity_category").isEmpty())) continue;
            if (r != null && SKIP_PLATFORMS.contains(s(r, "platform"))) continue;
            if (hide.contains(id) || exclude.contains(id)) continue;
            String domain = id.substring(0, id.indexOf('.'));
            JSONObject device = r == null ? null : dev.get(s(r, "device_id"));
            // never show this panel's own player or other AJ panels' players
            if (id.contains("ajpanel") || (myHostId != null && !myHostId.isEmpty() && id.contains(myHostId))) continue;
            String area = map(ov, "move", id);
            if (area.isEmpty() && r != null) area = s(r, "area_id");
            if (area.isEmpty() && device != null) area = s(device, "area_id");
            if (!area.isEmpty() && !areaName.containsKey(area)) area = "";
            String dc = s(attrs, "device_class");
            // area hidden in the Studio: nothing of it – but a smoke / gas / leak alarm still reaches the header (§4.5)
            String realArea = r != null && !s(r, "area_id").isEmpty() ? s(r, "area_id") : device == null ? "" : s(device, "area_id");
            Set<String> lb = new HashSet<>();
            if (hiddenAreas.contains(area) || hiddenAreas.contains(realArea)) {
                labelsOf(r, lb); labelsOf(device, lb); labelsOf(areaObj.get(realArea), lb);
                if (domain.equals("binary_sensor") && isSafety(dc) && !lb.contains("aj_hide")) d.safety.add(id);
                continue;
            }
            if (!domain.equals("weather")) {
                labelsOf(r, lb); labelsOf(device, lb); labelsOf(areaObj.get(area), lb);
                if (lb.contains("aj_hide")) continue;
                if (d.restricted && !lb.contains(d.label) && !lb.contains("aj_all")) {
                    if (domain.equals("binary_sensor") && isSafety(dc)) d.safety.add(id);     // smoke, gas, leak: everyone (§4.5, D13)
                    continue;
                }
                // cameras (C12): own rule – "all" / a list may reach beyond the allowed rooms
                if (domain.equals("camera")) {
                    if (!d.feat.camera(id, area, d.allowedRooms) || roomsHide.contains(area)) continue;
                    String cn = map(ov, "names", id);
                    if (cn.isEmpty()) cn = cleanName(s(attrs, "friendly_name"), area.isEmpty() ? "" : areaName.get(area), id);
                    Tile ct = new Tile(id, CAMERA, cn); ct.area = area;
                    d.cameras.add(ct);
                    if (!area.isEmpty() && (d.allowedRooms == null || d.allowedRooms.contains(area))) d.room(area, areaName.get(area)).cameras.add(ct);
                    continue;
                }
                // scenes (§4.4): a list = exactly these, "all" = every one – both also outside the allowed rooms
                Boolean sc = domain.equals("scene") || domain.equals("script") ? d.feat.scene(id) : null;
                if (Boolean.FALSE.equals(sc)) continue;
                if (Boolean.TRUE.equals(sc) && d.allowedRooms != null && !d.allowedRooms.contains(area)) {
                    if (isNoise(id, s(attrs, "friendly_name")) || hasFields(attrs)) continue;
                    String sn = map(ov, "names", id);
                    Tile t = new Tile(id, domain.equals("scene") ? SCENE : SCRIPT, sn.isEmpty() ? cleanName(s(attrs, "friendly_name"), area.isEmpty() ? "" : areaName.get(area), id) : sn);
                    t.area = area; d.tiles.put(id, t); d.scenes.add(t);
                    continue;
                }
                // Room Access: only the allowed rooms (life-safety alarms stay, for the header alert)
                if (d.allowedRooms != null && !d.allowedRooms.contains(area)) {
                    if (domain.equals("binary_sensor") && isSafety(dc)) d.safety.add(id);
                    continue;
                }
            }

            if (domain.equals("weather")) { if (d.weather == null) d.weather = id; continue; }
            if (domain.equals("sensor") || domain.equals("binary_sensor")) {
                if (area.isEmpty() || roomsHide.contains(area)) {
                    if (domain.equals("binary_sensor") && isSafety(dc)) d.safety.add(id);
                    if (domain.equals("binary_sensor") && isOpening(dc)) d.openings.add(id);
                    continue;
                }
                Room room = d.room(area, areaName.get(area));
                if (domain.equals("sensor") && dc.equals("temperature")) room.temps.add(id);
                else if (domain.equals("sensor") && dc.equals("humidity")) room.hums.add(id);
                else if (domain.equals("binary_sensor") && isOpening(dc)) { room.openings.add(id); d.openings.add(id); }
                else if (domain.equals("binary_sensor") && isMotion(dc)) room.motions.add(id);
                else if (domain.equals("binary_sensor") && isSafety(dc)) { room.safety.add(id); d.safety.add(id); }
                continue;
            }
            if (isNoise(id, s(attrs, "friendly_name"))) continue;
            String kind = kindOf(id, attrs), own = map(ov, "kinds", id);
            if (kind.isEmpty()) continue;                // the owner may change how it looks, not show what the rules hide (§9)
            if (!own.isEmpty()) kind = own;
            if (kind.equals(MEDIA)) continue;            // music is AJ Panel's own page; TVs etc. come later
            if (kind.equals(SCRIPT) && hasFields(attrs)) continue;
            String name = map(ov, "names", id);
            if (name.isEmpty()) name = cleanName(s(attrs, "friendly_name"), area.isEmpty() ? "" : areaName.get(area), id);
            Tile t = new Tile(id, kind, name);
            t.area = area;
            if (domain.equals("cover")) { String cs = map(ov, "styles", id); t.style = cs.isEmpty() ? coverStyle(kind, dc, id + " " + s(attrs, "friendly_name")) : cs; }
            d.tiles.put(id, t);
            // Scenes page (0.14): scenes/scripts of a room, plus ones with the HA label "AJ show" (aj_show) – not every
            // scene of the house; restricted panels: also the ones labelled for this panel's user
            if (kind.equals(SCENE) || kind.equals(SCRIPT)) {
                boolean inRoom = !area.isEmpty() && !roomsHide.contains(area);
                if (inRoom || d.feat.scene(id) != null || lb.contains(SHOW_LABEL) || (d.restricted && lb.contains(d.label))) d.scenes.add(t);
            }
            if (kind.equals(CLIMATE) || kind.equals(HEATER)) d.climate.add(t);
            if (kind.equals(LOCK) || kind.equals(ALARM) || kind.equals(GATE)) d.security.add(t);
            if (area.isEmpty() || roomsHide.contains(area)) { if (!kind.equals(SCENE) && !kind.equals(SCRIPT)) d.room("", "").tiles.add(t); continue; }
            d.room(area, areaName.get(area)).tiles.add(t);
        }
        // names, order
        JSONObject roomNames = ov.optJSONObject("room_names");
        for (Room r : d.rooms) {
            if (roomNames != null && !s(roomNames, r.id).isEmpty()) r.name = s(roomNames, r.id);
            List<String> order = list(ov.optJSONObject("order"), r.id);
            Collections.sort(r.tiles, (a, b) -> {
                int ia = order.indexOf(a.id), ib = order.indexOf(b.id);
                if (ia >= 0 || ib >= 0) return ia < 0 ? 1 : ib < 0 ? -1 : ia - ib;
                int ka = group(a), kb = group(b);
                return ka != kb ? ka - kb : a.name.compareToIgnoreCase(b.name);
            });
        }
        // room order (DASHBOARD-RULES §5): General last · the user's home room first · the owner's rooms_order · floor level,
        // floor name (rooms without a floor after all floors) · name. Empty rooms dropped.
        List<String> ro = list(ov, "rooms_order");
        List<JSONObject> fl = new ArrayList<>();
        for (int i = 0; i < ha.floors.length(); i++) { JSONObject f = ha.floors.optJSONObject(i); if (f != null) fl.add(f); }
        Collections.sort(fl, (a, b) -> { int la = level(a), lb = level(b); return la != lb ? la - lb : s(a, "name").compareToIgnoreCase(s(b, "name")); });
        Map<String, Integer> floorAt = new HashMap<>();
        for (int i = 0; i < fl.size(); i++) floorAt.put(s(fl.get(i), "floor_id"), i);
        final String first = d.homeRoom;
        Collections.sort(d.rooms, (a, b) -> {
            if (a.id.isEmpty() != b.id.isEmpty()) return a.id.isEmpty() ? 1 : -1;
            if (!first.isEmpty() && (first.equals(a.id) != first.equals(b.id))) return first.equals(a.id) ? -1 : 1;
            int ia = ro.indexOf(a.id), ib = ro.indexOf(b.id);
            if (ia >= 0 || ib >= 0) return ia < 0 ? 1 : ib < 0 ? -1 : ia - ib;
            Integer fa = floorAt.get(s(areaObj.get(a.id), "floor_id")), fb = floorAt.get(s(areaObj.get(b.id), "floor_id"));
            int la = fa == null ? 999 : fa, lb = fb == null ? 999 : fb;
            return la != lb ? la - lb : a.name.compareToIgnoreCase(b.name);
        });
        for (java.util.Iterator<Room> it = d.rooms.iterator(); it.hasNext(); ) {
            Room r = it.next();
            // a room is shown when there is anything to see in it (§5, D6): a tile, a camera or any room sensor
            boolean empty = r.tiles.isEmpty() && r.cameras.isEmpty() && r.temps.isEmpty() && r.hums.isEmpty() && r.openings.isEmpty() && r.motions.isEmpty() && r.safety.isEmpty();
            if (roomsHide.contains(r.id) || empty) { it.remove(); d.byId.remove(r.id); }
        }
        Collections.sort(d.cameras, (a, b) -> a.name.compareToIgnoreCase(b.name));
        // Scenes page order: the owner's (edit mode, 0.15), else by name
        List<String> so = list(ov, "scenes_order");
        Collections.sort(d.scenes, (a, b) -> {
            int ia = so.indexOf(a.id), ib = so.indexOf(b.id);
            if (ia >= 0 || ib >= 0) return ia < 0 ? 1 : ib < 0 ? -1 : ia - ib;
            return a.name.compareToIgnoreCase(b.name);
        });
        d.mine = myArea.isEmpty() ? null : d.byId.get(myArea);
        // Home tiles: owner's choice, else this room first, then the rest of the home
        List<String> fav = list(ov, "favs");
        if (!fav.isEmpty()) { for (String f : fav) { Tile t = d.tiles.get(f); if (t != null) d.favs.add(t); } }
        else d.autoFavs();
        return d;
    }

    private static int level(JSONObject f) { return f.isNull("level") ? 99 : f.optInt("level", 99); }
    private static boolean hasFields(JSONObject attrs) { JSONObject f = attrs.optJSONObject("fields"); return f != null && f.length() > 0; }

    private Room room(String id, String name) {
        Room r = byId.get(id);
        if (r == null) { r = new Room(id, name == null ? "" : name); byId.put(id, r); rooms.add(r); }
        return r;
    }

    /**
     * "Living Room Ceiling Light" in room "Living Room" → "Ceiling Light" – only at the end of a word: "Kitchenette light" in
     * "Kitchen" stays (DASHBOARD-RULES §6.2, D4). Nothing left → the full name.
     */
    static String cleanName(String friendly, String room, String id) {
        String n = friendly == null || friendly.trim().isEmpty() ? id.substring(id.indexOf('.') + 1).replace('_', ' ') : friendly.trim();
        if (n.matches("[a-z0-9]+([_-][a-z0-9]+)+")) n = n.replaceAll("[_-]+", " ");    // "bullet_cam", a name nobody typed (niceName in model.js)
        if (room != null && !room.isEmpty() && n.length() > room.length() && n.toLowerCase(Locale.ROOT).startsWith(room.toLowerCase(Locale.ROOT))
                && " -_:·|".indexOf(n.charAt(room.length())) >= 0) {
            String rest = n.substring(room.length()).replaceAll("^[\\s\\-_:·|]+", "").trim();   // "Backyard_2 L1" → "2 L1"
            if (!rest.isEmpty()) n = rest;
        }
        n = Character.toUpperCase(n.charAt(0)) + n.substring(1);
        return n;
    }

    /** up to 8: this room's lights, climate, covers, a scene, a lock; then the same kinds from the rest of the home */
    private void autoFavs() {
        List<Tile> pool = new ArrayList<>();
        if (mine != null) pool.addAll(mine.tiles);
        for (Tile s : scenes) if (mine != null && mine.id.equals(s.area)) pool.add(s);
        for (Room r : rooms) if (r != mine) pool.addAll(r.tiles);
        pool.addAll(scenes);
        String[][] want = {{CLIMATE, HEATER}, {DIMMER, LIGHT}, {SCENE}, {COVER}, {LOCK}, {DIMMER, LIGHT}, {FAN, SWITCH}, {SCENE, SCRIPT}};
        Set<String> used = new HashSet<>();
        for (String[] w : want) {
            for (Tile t : pool) {
                if (used.contains(t.id)) continue;
                boolean ok = false; for (String k : w) if (k.equals(t.kind)) ok = true;
                if (ok) { favs.add(t); used.add(t.id); break; }
            }
        }
        for (Tile t : pool) { if (favs.size() >= 8) break; if (used.add(t.id) && !t.kind.equals(BUTTON)) favs.add(t); }
    }

    // ------------------------------------------------------------------ live state helpers (used by the UI)
    public static boolean isOn(Ha ha, Tile t) {
        String s = ha.stateOf(t.id);
        switch (t.kind) {
            case COVER: return s.equals("open") || s.equals("opening");
            case LOCK: return s.equals("locked");
            case CLIMATE: case HEATER: return !s.equals("off") && !s.equals("unavailable");
            case ALARM: return s.startsWith("armed");
            case VACUUM: return s.equals("cleaning");
            default: return s.equals("on") || s.equals("open");
        }
    }
    public static boolean unavailable(Ha ha, Tile t) { String s = ha.stateOf(t.id); return s.equals("unavailable") || s.equals("unknown") && !t.kind.equals(SCENE) && !t.kind.equals(BUTTON); }

    /** lights on in a room / in the home */
    public int lightsOn(Ha ha, Room r) {
        int n = 0;
        for (Tile t : r == null ? new ArrayList<>(tiles.values()) : r.tiles)
            if ((t.kind.equals(LIGHT) || t.kind.equals(DIMMER)) && "on".equals(ha.stateOf(t.id))) n++;
        return n;
    }
    /**
     * Which cover buttons make sense now (0.16.1): {open, stop, close}. Open not when fully open or already opening,
     * Close not when fully closed or already closing, Stop only while it moves.
     */
    public static boolean[] coverAllowed(Ha ha, Tile t) {
        String st = ha.stateOf(t.id);
        JSONObject a = ha.attrs(t.id);
        int pos = a.has("current_position") && !a.isNull("current_position") ? a.optInt("current_position", -1) : -1;
        boolean opening = st.equals("opening"), closing = st.equals("closing"), moving = opening || closing;
        boolean fullyOpen = pos >= 0 ? pos >= 100 : st.equals("open");
        boolean fullyClosed = pos >= 0 ? pos <= 0 : st.equals("closed");
        if (st.equals("unavailable") || st.equals("unknown")) return new boolean[]{true, true, true};
        return new boolean[]{!opening && !fullyOpen, moving, !closing && !fullyClosed};
    }
    /** light supports colour (hs / rgb / xy …) or colour temperature (HA supported_color_modes) */
    public static boolean hasColor(JSONObject a) { return modes(a).matches(".*\\b(hs|rgb|rgbw|rgbww|xy)\\b.*"); }
    public static boolean hasWhiteTemp(JSONObject a) { return modes(a).contains("color_temp"); }
    private static String modes(JSONObject a) { JSONArray m = a.optJSONArray("supported_color_modes"); return m == null ? "" : m.toString().replace("\"", " ").replace(",", " "); }
    /** the light's colour now (rgb_color), else warm white */
    public static int lightColor(JSONObject a) {
        JSONArray c = a.optJSONArray("rgb_color");
        if (c != null && c.length() == 3) return 0xFF000000 | (c.optInt(0) << 16) | (c.optInt(1) << 8) | c.optInt(2);
        return 0xFFFFC53D;
    }
    /** room temperature: its temperature sensor, else what its AC / heater measures (0.15) */
    public static String roomTemp(Ha ha, Room r) {
        String v = firstValue(ha, r.temps);
        if (!v.isEmpty()) return v;
        for (Tile t : r.tiles) if (t.kind.equals(CLIMATE) || t.kind.equals(HEATER)) {
            JSONObject a = ha.attrs(t.id);
            if (a.has("current_temperature") && !a.isNull("current_temperature")) return String.valueOf(a.optDouble("current_temperature"));
        }
        return "";
    }
    public static String firstValue(Ha ha, List<String> ids) {
        for (String id : ids) { String v = ha.stateOf(id); if (!v.equals("unavailable") && !v.equals("unknown")) return v; }
        return "";
    }
    /** open doors/windows/garage (on) */
    public List<String> openNow(Ha ha) { List<String> l = new ArrayList<>(); for (String id : openings) if ("on".equals(ha.stateOf(id))) l.add(id); return l; }
    public List<String> alarmsNow(Ha ha) { List<String> l = new ArrayList<>(); for (String id : safety) if ("on".equals(ha.stateOf(id))) l.add(id); return l; }

    /** the layout as JSON for the Installer editor (GET /api/dashboard) */
    public JSONObject toJson(Ha ha) {
        JSONObject o = new JSONObject();
        try {
            JSONArray rs = new JSONArray();
            for (Room r : rooms) {
                JSONArray ts = new JSONArray();
                for (Tile t : r.tiles) ts.put(new JSONObject().put("id", t.id).put("kind", t.kind).put("name", t.name));
                rs.put(new JSONObject().put("id", r.id).put("name", r.name).put("tiles", ts));
            }
            JSONArray fv = new JSONArray(); for (Tile t : favs) fv.put(t.id);
            JSONArray sc = new JSONArray(); for (Tile t : scenes) sc.put(new JSONObject().put("id", t.id).put("name", t.name).put("area", t.area));
            o.put("rooms", rs).put("favs", fv).put("scenes", sc).put("area", mine == null ? "" : mine.id).put("weather", weather == null ? "" : weather);
        } catch (Exception ignored) { }
        return o;
    }
}
