package com.ajnetwork.ajpanel;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * TEST: serial -> TCP bridge for the panel's built-in Zigbee radio (Judian: /dev/ttyS3, Silicon Labs EZSP v7 NCP).
 * Home Assistant ZHA connects to socket://<panel>:6638, radio type EZSP. Bytes are passed through unchanged.
 * Off by default. Only one client, and only from the allowed address (default: the music server = HA).
 * The Judian gateway app must be disabled first (tools\zigbee_test.bat -on), otherwise two programs share the radio.
 */
public class ZigbeeBridge {
    public static volatile String status = "off";
    public static volatile String client = "";
    public static volatile long rx, tx;   // bytes radio->HA, HA->radio
    /** connections that ended since the app started, and the last one (time · why) */
    static volatile int drops; static volatile String lastDrop = "";
    static volatile String nativeDir = "";  // where Android unpacked libajtty.so

    private final String tty, allow;
    private String serialProblem = "";
    private final int port;
    /** serial speed and RTS/CTS. Normal: 115200 + rtscts (Tuya/EmberZNet NCP). "none" only while flashing new radio
     *  firmware: the Gecko bootloader does not drive RTS/CTS, so with rtscts the panel would never send to it. */
    private final int baud;
    private final boolean rtscts;
    public static volatile String serial = "";   // e.g. "115200 rtscts" – shown in /api/info
    private volatile boolean run;
    private ServerSocket server;
    private volatile Socket cur;
    private final Object clients = new Object();   // guards cur + relay (they change together)
    private FileInputStream in;
    private FileOutputStream out;

    public ZigbeeBridge(String tty, int port, String allow) { this(tty, port, allow, 115200, true); }
    public ZigbeeBridge(String tty, int port, String allow, int baud, boolean rtscts) {
        this.tty = tty; this.port = port; this.allow = allow; this.baud = baud; this.rtscts = rtscts;
    }

    public String sig() { return sig(tty, port, allow, baud, rtscts); }
    static String sig(String tty, int port, String allow, int baud, boolean rtscts) { return tty + port + allow + "|" + baud + (rtscts ? "r" : "n"); }

    /** 0.22.0: the panel confirms the radio's messages itself, so a slow network no longer stops Zigbee2MQTT ({@link AshRelay}) */
    static volatile boolean relayOn = true;
    private volatile AshRelay relay;
    private AshRelay newRelay(final Socket s) throws java.io.IOException {
        final OutputStream host = s.getOutputStream();
        return new AshRelay(new AshRelay.Out() {
            public void radio(byte[] b) throws java.io.IOException { synchronized (ZigbeeBridge.this.out) { out.write(b); out.flush(); } }
            public void host(byte[] b) throws java.io.IOException { host.write(b); }
            public void log(String m) { Log.i("zigbee bridge: " + m); }
            public void firmware(String ezsp) { known("coordinator", ezsp); }
        });
    }
    static String link() { ZigbeeBridge z = current; AshRelay r = z == null ? null : z.relay; return r == null || z.cur == null ? "" : r.stats(); }
    /** the radio waits only parts of a second: screen, video and music must not hold these threads back */
    private static void first() { try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY); } catch (Exception ignored) { } }

    // what the radio is, for /api/info (C1): kept between starts, so asking never disturbs a radio in use
    private static volatile String role = "", ezsp = "";
    static volatile java.util.function.BiConsumer<String, String> save;
    static void remembered(String r, String e) { role = r; ezsp = e; }
    /** ezsp "" = keep the version we know */
    private static void known(String r, String e) {
        String v = r.equals("router") ? "" : e.isEmpty() ? ezsp : e;
        if (r.equals(role) && v.equals(ezsp)) return;
        role = r; ezsp = v;
        Log.i("zigbee radio: " + r + (v.isEmpty() ? "" : ", EZSP " + v));
        java.util.function.BiConsumer<String, String> s = save; if (s != null) s.accept(r, v);
    }
    /** coordinator | router | "" (bridge off or not known yet) */
    static String knownRole() { return current == null ? "" : role; }
    /** EZSP protocol version of a coordinator, "" = not known */
    static String knownEzsp() { return current == null ? "" : ezsp; }
    /** nobody uses the radio 20 s after the start: ask once whether it runs the router firmware */
    private void probe() {
        try { Thread.sleep(20_000); } catch (InterruptedException e) { return; }
        if (run && current == this && cur == null && rtscts) role();
    }

    /** the running bridge (for the installer's Zigbee page and /api/zigbee) */
    static volatile ZigbeeBridge current;

    public void start() {
        run = true; current = this;
        new Thread(this::serve, "zb-bridge").start();
        Thread p = new Thread(this::probe, "zb-probe"); p.setDaemon(true); p.start();
    }

    public void stop() {
        run = false; if (current == this) current = null;
        status = "off"; client = ""; serial = "";
        closeQuiet(cur);
        try { if (server != null) server.close(); } catch (Exception ignored) { }
        try { if (in != null) in.close(); } catch (Exception ignored) { }
        try { if (out != null) out.close(); } catch (Exception ignored) { }
    }

    private void serve() {
        try {
            in = new FileInputStream(tty);
            out = new FileOutputStream(tty);
            serialProblem = configureTty(tty, baud, rtscts);
            serial = baud + (rtscts ? " rtscts" : " none");
            String bad = serialProblem;
            if (!bad.isEmpty()) Log.i("zigbee bridge: WARNING serial flags still wrong: " + bad);
        } catch (Exception e) {
            status = "error: cannot open " + tty + " (" + e.getMessage() + ")";
            Log.i("zigbee bridge: " + status);
            return;
        }
        new Thread(this::radioToClient, "zb-radio").start();
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(port));
            status = "waiting for Home Assistant on port " + port + (allow.isEmpty() ? "" : allow.equals("none") ? " (music server not set – nobody may connect)" : " (only " + allow + ")")
                    + (serialProblem.isEmpty() ? "" : " – WARNING serial flags wrong: " + serialProblem);
            Log.i("zigbee bridge: " + status);
            while (run) {
                Socket s = server.accept();
                String from = s.getInetAddress().getHostAddress();
                if (!allow.isEmpty() && !allow.equals(from)) {
                    Log.i("zigbee bridge: refused " + from + " (allowed: " + allow + ")");
                    closeQuiet(s);
                    continue;
                }
                s.setTcpNoDelay(true);
                s.setKeepAlive(true);
                // one client only – the newest wins. Each connection has its own relay: nothing of the old one reaches the new one
                Socket old;
                if (cur != null) { drops++; lastDrop = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(new java.util.Date()) + " · connected again, the old connection was dead"; }
                synchronized (clients) { old = cur; relay = relayOn ? newRelay(s) : null; cur = s; }
                closeQuiet(old);
                sessRx = 0; sessTx = 0; firstRx.setLength(0); firstTx.setLength(0);
                client = from;
                status = "connected to " + from;
                Log.i("zigbee bridge: " + status);
                AshRelay mine = relay;
                new Thread(() -> clientToRadio(s, mine), "zb-client").start();
            }
        } catch (Exception e) {
            if (run) { status = "error: " + e.getMessage(); Log.i("zigbee bridge: " + status); }
        }
    }

    private void radioToClient() {
        first();
        byte[] b = new byte[512];
        try {
            int n;
            while (run && (n = in.read(b)) >= 0) {
                if (n == 0) continue;
                if (capturing) capture.append(new String(b, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1));
                Socket s; AshRelay r;
                synchronized (clients) { s = cur; r = relay; }
                if (s == null) continue;      // nobody listening: drop (ASH resends)
                try {
                    if (r != null) r.fromRadio(b, n); else s.getOutputStream().write(b, 0, n);
                    rx += n; sessRx += n; hex(firstRx, b, n);
                } catch (Exception e) {
                    if (s == cur) dropped(s, e);
                }
            }
        } catch (Exception e) {
            if (run) { status = "error: radio read " + e.getMessage(); Log.i("zigbee bridge: " + status); }
        }
    }

    private void clientToRadio(Socket s, AshRelay r) {
        first();
        byte[] b = new byte[512];
        try {
            InputStream i = s.getInputStream();
            int n;
            while (run && (n = i.read(b)) >= 0) {
                if (r != null) r.fromHost(b, n); else { out.write(b, 0, n); out.flush(); }
                tx += n; sessTx += n; hex(firstTx, b, n);
            }
            if (s == cur) dropped(s, null);
        } catch (Exception e) {
            if (s == cur) dropped(s, e);
        }
    }

    // ---------------------------------------------------------------- Z3 router firmware command line (0.17.1)
    // A radio with the router firmware (docs/zigbee.md) runs on its own and answers short text commands at 115200:
    // "version", "network status", "network leave", "network steer". Only while no Home Assistant / Zigbee2MQTT client is
    // connected – then the radio is a coordinator in use and gets nothing from us.
    private volatile boolean capturing;
    private final StringBuffer capture = new StringBuffer();
    static final java.util.List<String> ROUTER_CMDS = java.util.Arrays.asList("version", "info", "network status", "network leave", "network steer");

    /** sends one router command and returns its printable answer; error text in brackets */
    public static synchronized String routerCmd(String cmd, long waitMs) {
        ZigbeeBridge z = current;
        if (z == null || !z.run || z.out == null) return "[zigbee bridge is off]";
        if (z.cur != null) return "[radio in use by " + client + "]";
        if (!ROUTER_CMDS.contains(cmd)) return "[unknown command]";
        try {
            z.capture.setLength(0); z.capturing = true;
            z.out.write((cmd + "\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII)); z.out.flush();
            Thread.sleep(waitMs);
        } catch (Exception e) { return "[" + e.getMessage() + "]"; }
        finally { z.capturing = false; }
        StringBuilder t = new StringBuilder();
        for (char c : z.capture.toString().toCharArray()) if (c == '\n' || (c >= 32 && c < 127)) t.append(c);
        String r = t.toString().replace(cmd, "").replaceAll("(?m)^.*Unknown command.*$", "").replaceAll("(?m)^[> ]+", "").replaceAll("(?m)^[>\\s]+$", "").replaceAll("\n{2,}", "\n").trim();
        Log.i("zigbee router: " + cmd + " -> " + r.replace('\n', ' '));
        return r;
    }

    /** what the radio is right now: {role, detail} – role = off | coordinator | router | waiting */
    public static String[] role() {
        ZigbeeBridge z = current;
        if (z == null || !z.run) return new String[]{"off", status};
        if (z.cur != null) return new String[]{"coordinator", "used by " + client};
        String v = routerCmd("version", 1200);
        if (v.toLowerCase().contains("stack ver") || v.toLowerCase().contains("router")) {
            known("router", "");
            String n = routerCmd("network status", 1500);
            return new String[]{"router", (v.split("\n")[0] + "\n" + n).trim()};
        }
        return new String[]{"waiting", "coordinator firmware – waiting for Home Assistant / Zigbee2MQTT (or no answer)"};
    }

    // per-connection diagnostics: how much came back from the radio and the first bytes each way (ASH frames)
    private volatile long sessRx, sessTx;
    private final StringBuffer firstRx = new StringBuffer(), firstTx = new StringBuffer();
    private static void hex(StringBuffer sb, byte[] b, int n) {
        for (int i = 0; i < n && sb.length() < 96; i++) sb.append(String.format("%02x", b[i] & 0xff));
    }

    private void dropped(Socket s, Exception e) {
        AshRelay rl = relay; if (cur == s && rl != null && rl.messages > 0) Log.i("zigbee bridge: " + (rl.active() ? "" : "before: ") + rl.messages + " messages, " + rl.repeats + " repeated by the radio, " + rl.bad + " damaged, slowest answer " + rl.maxLag + " ms");
        if (cur == s) Log.i("zigbee bridge: session ended – HA->radio " + sessTx + " B (" + firstTx + "…), radio->HA " + sessRx + " B (" + firstRx + "…)");
        closeQuiet(s);
        // the client may already be back on a new connection (Wi-Fi drop): then this is old news
        synchronized (clients) { if (cur != s) return; cur = null; client = ""; }
        drops++; lastDrop = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(new java.util.Date()) + " · " + (e == null ? "closed by Home Assistant" : String.valueOf(e.getMessage()));
        if (run) {
            status = "waiting for Home Assistant on port " + port + " (last client left" + (e == null ? "" : ": " + e.getMessage()) + ")";
            Log.i("zigbee bridge: " + status);
        }
    }

    private static void closeQuiet(Socket s) { try { if (s != null) s.close(); } catch (Exception ignored) { } }

    private static String sh(String cmd) {
        try {
            Process p = new ProcessBuilder("sh", "-c", cmd + " 2>&1").start();
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = p.getInputStream().read(buf)) > 0) b.write(buf, 0, n);
            p.waitFor();
            return b.toString("UTF-8");
        } catch (Exception e) { return String.valueOf(e.getMessage()); }
    }

    /*
     * The radio speaks binary ASH frames, so the serial port must pass every byte unchanged.
     * Android's toybox `stty raw` is NOT reliable: on the Judian panels it left istrip/iuclc/inlcr switched ON
     * (0xC1 arrived as 0x61, 0x0A as 0x0D – the radio's reset reply became garbage and ZHA kept retrying),
     * and running it again flipped flags back and forth – which is why ZHA worked once and then stopped.
     * So: never use "raw"; set each flag on its own (one bad/unknown flag can't block the others), then read the
     * settings back and report anything still wrong.
     */
    static final String[] OFF = {"parenb", "cstopb", "ignbrk", "brkint", "ignpar", "parmrk", "inpck", "istrip", "inlcr", "igncr",
            "icrnl", "ixon", "ixoff", "ixany", "iuclc", "imaxbel", "iutf8", "opost", "onlcr", "isig", "icanon", "iexten",
            "echo", "echoe", "echok", "echonl", "echoctl", "echoke"};
    static final String[] ON = {"cs8", "crtscts", "clocal", "cread"};

    static String configureTty(String tty) { return configureTty(tty, 115200, true); }
    static String configureTty(String tty, int baud, boolean rtscts) {
        String[] on = rtscts ? ON : new String[]{"cs8", "clocal", "cread"};
        String[] off = OFF;
        if (!rtscts) { off = java.util.Arrays.copyOf(OFF, OFF.length + 1); off[OFF.length] = "crtscts"; }
        // 1st choice (0.8.7): our own helper sets termios with the kernel ioctl directly – toybox stty on the X8
        // could not clear icrnl/ixon/ixoff/… (0x0D from the radio became 0x0A → broken frames, ZHA gave up after 15 s)
        String helper = nativeDir + "/libajtty.so";
        if (!nativeDir.isEmpty() && new java.io.File(helper).exists()) {
            String r = sh(helper + " " + tty + " " + baud + (rtscts ? " rtscts" : " none")).trim();
            Log.i("zigbee bridge: serial " + tty + " via ajtty: " + r.replace('\n', ' '));
            if (r.contains("\nok ") || r.startsWith("ok ")) return "";
        }
        sh("stty -F " + tty + " " + baud);
        sh("stty -F " + tty + " min 1 time 0");
        // Android 10's toybox stty applies some flags INVERTED ("-iuclc" switched iuclc ON on the X8). So set each flag,
        // read it back, and if it is still wrong send the opposite spelling – whatever ends up correct is kept.
        for (String f : on) fix(tty, f, true);
        for (String f : off) fix(tty, f, false);
        String all = flags(tty);
        StringBuilder bad = new StringBuilder();
        if (!all.contains(String.valueOf(baud))) bad.append("speed ");
        for (String f : on) if (!all.contains(" " + f + " ")) bad.append(f).append("=off ");
        for (String f : off) if (all.contains(" " + f + " ")) bad.append(f).append("=on ");
        Log.i("zigbee bridge: serial " + tty + (bad.length() == 0 ? " ok (" + baud + " 8N1 " + (rtscts ? "RTS/CTS" : "no flow control") + ", binary)" : " problems: " + bad)
                + (inverted.length() == 0 ? "" : " – toybox stty inverted: " + inverted.toString().trim())
                + (sttyErr.isEmpty() ? "" : " – stty said: " + sttyErr));
        return bad.toString().trim();
    }
    private static final StringBuilder inverted = new StringBuilder();
    private static String flags(String tty) { return " " + sh("stty -F " + tty + " -a").replace('\n', ' ').replace(';', ' ') + " "; }
    private static boolean isOn(String all, String f) { return all.contains(" " + f + " "); }
    private static String sttyErr = "";
    private static void fix(String tty, String f, boolean want) {
        String r = sh("stty -F " + tty + " " + (want ? "" : "-") + f).trim();
        if (!r.isEmpty() && sttyErr.isEmpty()) sttyErr = f + ": " + r;
        if (isOn(flags(tty), f) == want) return;
        sh("stty -F " + tty + " " + (want ? "-" : "") + f);       // inverted spelling
        if (isOn(flags(tty), f) == want) { if (inverted.indexOf(f) < 0) inverted.append(f).append(' '); }
    }
}
