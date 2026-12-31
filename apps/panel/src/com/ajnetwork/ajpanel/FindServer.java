package com.ajnetwork.ajpanel;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Finds Music Assistant servers on this panel's own network (every address of its /24 subnets, port 8095),
 * so nobody has to type the server address. Reads only: a short HTTP GET of /info, then of / when /info is missing.
 */
public final class FindServer {
    private FindServer() { }
    public static final int PORT = 8095;

    /** true when the answers come from Music Assistant: /info JSON with a server_id, or its web page */
    static boolean looksLikeMa(String info, String root) {
        if (info != null && info.contains("\"server_id\"") && info.contains("\"server_version\"")) return true;
        return root != null && root.contains("<title>Music Assistant");
    }

    /** the /24 subnets ("192.168.1") of this device's private IPv4 addresses */
    static List<String> prefixes(Collection<String> ips) {
        Set<String> out = new LinkedHashSet<>();
        for (String ip : ips) {
            String[] p = ip.split("\\.");
            if (p.length != 4) continue;
            int a, b;
            try { a = Integer.parseInt(p[0]); b = Integer.parseInt(p[1]); } catch (NumberFormatException e) { continue; }
            boolean priv = a == 10 || (a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31);
            if (priv) out.add(p[0] + "." + p[1] + "." + p[2]);
        }
        return new ArrayList<>(out);
    }

    static Set<String> myIps() {
        Set<String> s = new LinkedHashSet<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) s.add(a.getHostAddress());
        } catch (Exception ignored) { }
        return s;
    }

    private static String get(String url) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(800); c.setReadTimeout(1500); c.setInstanceFollowRedirects(true);
            try {
                if (c.getResponseCode() != 200) return null;
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] buf = new byte[4096]; int n;
                    while ((n = in.read(buf)) > 0 && o.size() < 65536) o.write(buf, 0, n);
                    return new String(o.toByteArray(), StandardCharsets.UTF_8);
                }
            } finally { c.disconnect(); }
        } catch (Exception e) { return null; }
    }

    static boolean probe(String ip) {
        try (Socket s = new Socket()) { s.connect(new InetSocketAddress(ip, PORT), 400); } catch (Exception e) { return false; }
        String base = "http://" + ip + ":" + PORT;
        String info = get(base + "/info");
        return looksLikeMa(info, info != null && info.contains("server_id") ? null : get(base + "/"));
    }

    /** all Music Assistant addresses found (blocking, about 5–10 s – call off the main thread) */
    public static List<String> scan() {
        Set<String> me = myIps();
        List<String> ips = new ArrayList<>();
        for (String p : prefixes(me)) for (int i = 1; i < 255; i++) { String ip = p + "." + i; if (!me.contains(ip)) ips.add(ip); }
        List<String> found = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(32);
        try {
            List<Future<Boolean>> res = new ArrayList<>();
            for (String ip : ips) res.add(pool.submit(() -> probe(ip)));
            for (int i = 0; i < ips.size(); i++) try { if (res.get(i).get(5, TimeUnit.SECONDS)) found.add(ips.get(i)); } catch (Exception ignored) { }
        } finally { pool.shutdownNow(); }
        Log.i("find server: " + (found.isEmpty() ? "none" : String.join(", ", found)) + " (" + ips.size() + " addresses)");
        return found;
    }
}
