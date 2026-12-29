package com.ajnetwork.ajpanel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pairing mode from the panel (0.21.0, INTEGRATION C19): Zigbee2MQTT gives Home Assistant a switch "Permit join" per coordinator;
 * the panel turns the one of ITS OWN radio on. No MQTT and no admin right needed. No Android classes here (JVM test).
 */
final class ZigbeePair {
    static final int SECONDS = 254;   // Zigbee's own maximum

    /** entity id → name of every "Permit join" switch in Home Assistant */
    static Map<String, String> switches(Map<String, JSONObject> states) {
        Map<String, String> m = new TreeMap<>();
        for (Map.Entry<String, JSONObject> e : states.entrySet()) {
            String id = e.getKey();
            if (!id.startsWith("switch.") || !id.contains("permit_join")) continue;
            JSONObject a = e.getValue().optJSONObject("attributes");
            m.put(id, a == null ? id : a.optString("friendly_name", id));
        }
        return m;
    }

    /**
     * which switch belongs to this panel's radio: 1. chosen by the installer, 2. told by AJ Netweb Zigbee
     * (sensor.ajnetweb_zigbee, networks[{panel, pairing_entity}]), 3. there is only one. "" = ask
     */
    static String pick(Map<String, JSONObject> states, String saved, Collection<String> myIps) {
        Map<String, String> all = switches(states);
        if (saved != null && all.containsKey(saved)) return saved;
        JSONObject s = states.get("sensor.ajnetweb_zigbee"), a = s == null ? null : s.optJSONObject("attributes");
        JSONArray n = a == null ? null : a.optJSONArray("networks");
        for (int i = 0; n != null && i < n.length(); i++) {
            JSONObject x = n.optJSONObject(i);
            if (x != null && myIps.contains(x.optString("panel")) && all.containsKey(x.optString("pairing_entity"))) return x.optString("pairing_entity");
        }
        return all.size() == 1 ? all.keySet().iterator().next() : "";
    }

    /** names of devices that are in {@code now} but not in {@code before} (device ids) */
    static List<String> joined(JSONArray now, Collection<String> before) {
        List<String> l = new ArrayList<>();
        for (int i = 0; i < now.length(); i++) {
            JSONObject d = now.optJSONObject(i); if (d == null || before.contains(d.optString("id"))) continue;
            String n = d.isNull("name_by_user") ? "" : d.optString("name_by_user"); if (n.isEmpty()) n = d.isNull("name") ? "" : d.optString("name");
            l.add(n.isEmpty() ? d.optString("id") : n);
        }
        return l;
    }
    static List<String> ids(JSONArray devices) { List<String> l = new ArrayList<>(); for (int i = 0; i < devices.length(); i++) { JSONObject d = devices.optJSONObject(i); if (d != null) l.add(d.optString("id")); } return l; }
}
