package com.ajnetwork.ajpanel;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.net.wifi.WifiManager;

import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Writes down when the network between this panel and Home Assistant breaks, and on which side (0.25.0). Only looks, changes nothing.
 * Needed because the panel's Zigbee radio serves Home Assistant over the network: "read ETIMEDOUT" in Zigbee2MQTT does not say whether the
 * panel, the router or the server was gone. Every 20 s: does Home Assistant's port answer? If not: does the router answer?
 */
final class NetWatch {
    private static final int EVERY = 20_000;
    private final Context c; private final Cfg cfg;
    private final ConnectivityManager cm;
    private volatile boolean run = true;
    static volatile int drops; static volatile String last = "";
    private static volatile NetWatch me;
    private volatile String kind = "";
    private ConnectivityManager.NetworkCallback cb;

    NetWatch(Context c, Cfg cfg) {
        this.c = c.getApplicationContext(); this.cfg = cfg;
        cm = (ConnectivityManager) this.c.getSystemService(Context.CONNECTIVITY_SERVICE);
        drops = cfg.prefs().getInt("net_drops", 0); last = cfg.prefs().getString("net_last", "");
    }

    void start() {
        me = this;
        cb = new ConnectivityManager.NetworkCallback() {
            @Override public void onLost(Network n) { Log.i("network: connection lost (" + kind + ")"); kind = ""; }
            @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities x) {
                String k = x.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "cable" : x.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi" : "other";
                if (!k.equals(kind)) { kind = k; Log.i("network: connected by " + now()); }
            }
        };
        try { cm.registerDefaultNetworkCallback(cb); } catch (Exception e) { Log.i("network watch: " + e.getMessage()); }
        Thread t = new Thread(this::loop, "net-watch"); t.setDaemon(true); t.start();
    }
    void stop() { run = false; if (me == this) me = null; try { cm.unregisterNetworkCallback(cb); } catch (Exception ignored) { } }

    /** "cable" | "wifi -61 dBm" | "" */
    static String now() {
        NetWatch m = me; if (m == null) return "";
        if (!m.kind.equals("wifi")) return m.kind;
        try { return "wifi " + ((WifiManager) m.c.getSystemService(Context.WIFI_SERVICE)).getConnectionInfo().getRssi() + " dBm"; } catch (Exception e) { return "wifi"; }
    }

    private void loop() {
        long since = 0; int bad = 0; boolean seen = false, router = false; String how = "";
        while (run) {
            try { Thread.sleep(bad > 0 ? 5_000 : EVERY); } catch (InterruptedException e) { return; }
            String url = cfg.haUrl(); if (url.isEmpty()) continue;
            boolean ok;
            try {
                java.net.URI u = java.net.URI.create(Ha.wsUrl(url));      // same address and port the dashboard uses
                ok = open(u.getHost(), u.getPort() > 0 ? u.getPort() : "wss".equals(u.getScheme()) ? 443 : 80);
            } catch (Exception e) { continue; }
            if (ok) {
                if (bad >= 2 && seen) {
                    String t = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(since)) + " · " + (System.currentTimeMillis() - since) / 1000 + " s · "
                            + (router ? "router answered, Home Assistant did not" : "router did not answer either (panel's own connection)") + " · " + how;
                    drops++; last = t;
                    cfg.edit().putInt("net_drops", drops).putString("net_last", t).apply();
                    Log.i("network: back again – " + t);
                }
                bad = 0; seen = true; continue;
            }
            if (bad++ == 0) { since = System.currentTimeMillis(); how = now(); router = false; }
            if (!seen) continue;                                                  // never reached: wrong address, not a drop
            if (bad == 2) { router = ping(gateway()); if (how.isEmpty()) how = "not connected"; Log.i("network: Home Assistant does not answer (" + how + "), router " + (router ? "answers" : "does not answer")); }
        }
    }
    private static boolean open(String host, int port) {
        try (Socket s = new Socket()) { s.connect(new InetSocketAddress(host, port), 4_000); return true; }
        catch (java.net.ConnectException e) { return String.valueOf(e.getMessage()).contains("ECONNREFUSED"); }   // refused = the machine is there (Home Assistant restarts)
        catch (Exception e) { return false; }
    }
    private String gateway() {
        try {
            LinkProperties l = cm.getLinkProperties(cm.getActiveNetwork());
            for (RouteInfo r : l.getRoutes()) if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address) return r.getGateway().getHostAddress();
        } catch (Exception ignored) { }
        return "";
    }
    private static boolean ping(String ip) {
        if (ip.isEmpty()) return false;
        try { return new ProcessBuilder("ping", "-c", "2", "-W", "2", ip).redirectErrorStream(true).redirectOutput(new java.io.File("/dev/null")).start().waitFor() == 0; } catch (Exception e) { return false; }
    }
}
