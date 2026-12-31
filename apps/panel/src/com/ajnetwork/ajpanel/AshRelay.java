package com.ajnetwork.ajpanel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Makes the Zigbee radio independent of network hiccups (0.22.0, BUG-054). The radio (Silicon Labs NCP, ASH protocol, UG101) wants
 * every message confirmed within ~0.4–3 s and gives up after a few misses (ERROR_EXCEEDED_MAXIMUM_ACK_TIMEOUT_COUNT) – then
 * Zigbee2MQTT / ZHA stops. Over Wi-Fi that happens. So the PANEL confirms the radio's messages at once and passes them on; TCP
 * delivers them in order, only later. What Home Assistant sends keeps its numbering, only the "received up to" number is ours.
 *
 * Works per connection, and only after the radio answered a reset (RSTACK): firmware flashing, the bootloader menu and the router
 * command line pass through untouched. No Android classes here (JVM test).
 */
final class AshRelay {
    interface Out { void radio(byte[] b) throws IOException; void host(byte[] b) throws IOException; void log(String s);
        /** coordinator firmware answered; ezsp = its protocol version ("13"), "" = reset seen, version not yet */
        default void firmware(String ezsp) { } }
    private static final int FLAG = 0x7E, ESC = 0x7D, XON = 0x11, XOFF = 0x13, SUB = 0x18, CANCEL = 0x1A, MAX = 400;

    private final Out out;
    private volatile boolean on;
    private int next;                       // number of the next new message from the radio
    private final ByteArrayOutputStream rb = new ByteArrayOutputStream(), hb = new ByteArrayOutputStream();
    // towards Home Assistant: at most WINDOW messages without an answer, the rest waits here (after a hiccup it would drown it)
    private static final int WINDOW = 4, QUEUE = 4000;
    private final Object hl = new Object();
    private final java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
    private int open, radioAck;             // messages Home Assistant has not answered yet · what the radio has received from it
    private final long[] sent = new long[8]; // when a message went to Home Assistant (for the delay statistics)
    private final Object lock = new Object();
    private volatile boolean pause;         // radio said XOFF: its buffer is full
    // statistics: repeats = the radio had to repeat (panel/serial too slow) · lag = Home Assistant's answer (network)
    volatile long messages, repeats, bad, maxLag; private long lastWarn;

    AshRelay(Out o) { out = o; }
    boolean active() { return on; }
    String stats() { return !on ? "passing through" : "confirmed by the panel: " + messages + " messages, " + repeats + " repeated, " + bad + " damaged, slowest answer from Home Assistant " + maxLag + " ms"; }

    // ------------------------------------------------------------ radio → Home Assistant
    void fromRadio(byte[] b, int n) throws IOException {
        ByteArrayOutputStream pass = new ByteArrayOutputStream();
        for (int i = 0; i < n; i++) {
            int c = b[i] & 0xff;
            if (c == XOFF) pause = true; else if (c == XON) pause = false;
            rb.write(c);
            if (!on) pass.write(c);
            if (c == FLAG) {
                byte[] raw = rb.toByteArray(); rb.reset();
                int[] f = decode(raw);
                if (!on) {
                    if (f != null && f[0] == 0xC1) { flush(pass); synchronized (hl) { queue.clear(); open = 0; radioAck = 0; java.util.Arrays.fill(sent, 0); } synchronized (lock) { next = 0; hb.reset(); pause = false; on = true; } versionNext = true; out.firmware(""); }
                } else frame(f, raw);
            } else if (rb.size() > MAX) {
                if (on) { on = false; out.log("radio sends something else than messages – passing through"); out.host(rb.toByteArray()); }
                rb.reset();
            }
        }
        flush(pass);
    }
    private void flush(ByteArrayOutputStream p) throws IOException { if (p.size() > 0) { out.host(p.toByteArray()); p.reset(); } }

    private void frame(int[] f, byte[] raw) throws IOException {
        if (f == null) { if (raw.length > 1) bad++; return; }     // damaged: not confirmed, the radio repeats it
        int c = f[0];
        if ((c & 0x80) == 0) {
            int num = (c >> 4) & 7; boolean fresh;
            synchronized (lock) {
                fresh = num == next;
                if (fresh) next = (next + 1) & 7;
                boolean again = !fresh && (c & 0x08) == 0;        // a gap: ask for it again
                out.radio(encode(new int[]{(again ? 0xA0 : 0x80) | next}, 1));
            }
            if (fresh && versionNext) { versionNext = false; String v = ezsp(f); if (!v.isEmpty()) out.firmware(v); }
            synchronized (hl) {
                radioAck = c & 7;
                if (fresh) { messages++; queue.add(f); if (queue.size() > QUEUE) throw new IOException("Home Assistant does not take the messages any more"); }
                else if ((c & 0x08) != 0) repeats++;
                pump();
                if (!queue.isEmpty() || !fresh) out.host(encode(new int[]{0x80 | radioAck}, 1));     // its confirmation must not wait in the queue
            }
        } else {
            if ((c & 0xC0) == 0x80) synchronized (hl) { radioAck = c & 7; }
            if (c == 0xC1) { versionNext = true; synchronized (hl) { queue.clear(); open = 0; radioAck = 0; } synchronized (lock) { next = 0; } }
            if (c == 0xC2) { on = false; out.log("radio stopped with error code " + (f.length > 2 ? f[2] : -1) + " – " + messages + " messages, " + repeats + " repeated, slowest answer " + maxLag + " ms"); }
            out.host(raw);
        }
    }

    /** hold hl */
    private void pump() throws IOException {
        while (open < WINDOW && !queue.isEmpty()) {
            int[] f = queue.poll(); f[0] = (f[0] & 0x70) | radioAck;      // number stays; newest confirmation; no "repeated" mark
            sent[(f[0] >> 4) & 7] = System.nanoTime(); open++;
            out.host(encode(f, f.length));
        }
    }

    // ------------------------------------------------------------ Home Assistant → radio
    void fromHost(byte[] b, int n) throws IOException {
        if (!on) { byte[] x = new byte[n]; System.arraycopy(b, 0, x, 0, n); out.radio(x); return; }
        for (int i = 0; i < n; i++) {
            hb.write(b[i]);
            if ((b[i] & 0xff) != FLAG && hb.size() <= MAX) continue;
            byte[] raw = hb.toByteArray(); hb.reset();
            int[] f = decode(raw);
            if (f == null) { if (raw.length > 1) out.radio(raw); continue; }
            int c = f[0];
            if (c == 0xC0) { on = false; pause = false; out.radio(raw); }                       // new start: the radio answers with RSTACK
            else if ((c & 0x80) == 0) {
                answered(c & 7);
                for (int k = 0; pause && k < 50; k++) try { Thread.sleep(20); } catch (InterruptedException e) { break; }
                pause = false;
                synchronized (lock) { f[0] = (c & 0xF8) | next; out.radio(encode(f, f.length)); }
            } else if ((c & 0xE0) == 0x80) answered(c & 7);                                      // confirmation: the panel did that already
            else if ((c & 0xE0) == 0xA0) { bad++; out.log("Home Assistant missed a message (NAK " + (c & 7) + ")"); }
            else out.radio(raw);
        }
    }
    /** Home Assistant has everything before number {@code ack} */
    private void answered(int ack) throws IOException {
        long now = System.nanoTime(), late = 0;
        synchronized (hl) {
            for (int k = (ack + 7) & 7, i = 0; i < 8 && sent[k] != 0; i++, k = (k + 7) & 7) { late = Math.max(late, now - sent[k]); sent[k] = 0; open--; }
            if (open < 0) open = 0;
            pump();
        }
        long ms = late / 1_000_000L;
        if (ms > maxLag) maxLag = ms;
        if (ms > 1500 && (lastWarn == 0 || now - lastWarn > 60_000_000_000L)) { lastWarn = now; out.log("slow network: Home Assistant answered after " + ms + " ms (the radio was not disturbed)"); }
    }

    private boolean versionNext;            // the first message after a reset answers the "version" command
    /** EZSP protocol version from the answer to the version command: [seq, control, 0, version, stack type, stack lo, hi] ("" = something else) */
    static String ezsp(int[] f) {
        int[] d = new int[f.length - 1]; int r = 0x42;                                     // the data part is scrambled (UG101 §4.3)
        for (int i = 0; i < d.length; i++) { d[i] = f[i + 1] ^ r; r = (r & 1) != 0 ? (r >> 1) ^ 0xB8 : r >> 1; }
        int v = d.length == 7 && d[2] == 0 ? d[3] : d.length == 9 && d[3] == 0 && d[4] == 0 ? d[5] : -1;   // old / new (v8+) frame format
        return v >= 4 && v < 64 ? String.valueOf(v) : "";
    }

    // ------------------------------------------------------------ ASH frame format
    static int crc(int[] d, int n) { int c = 0xFFFF; for (int i = 0; i < n; i++) { c ^= d[i] << 8; for (int k = 0; k < 8; k++) c = (c & 0x8000) != 0 ? ((c << 1) ^ 0x1021) & 0xFFFF : (c << 1) & 0xFFFF; } return c; }
    static byte[] encode(int[] d, int n) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); int c = crc(d, n);
        for (int i = 0; i < n + 2; i++) {
            int x = i < n ? d[i] : i == n ? c >> 8 : c & 255;
            if (x == FLAG || x == ESC || x == XON || x == XOFF || x == SUB || x == CANCEL) { o.write(ESC); o.write(x ^ 0x20); } else o.write(x);
        }
        o.write(FLAG); return o.toByteArray();
    }
    /** content without checksum; null = damaged or not a frame */
    static int[] decode(byte[] raw) {
        int[] d = new int[raw.length]; int n = 0; boolean esc = false;
        for (byte b : raw) {
            int x = b & 0xff;
            if (x == FLAG) break;
            if (x == CANCEL) { n = 0; esc = false; continue; }
            if (x == XON || x == XOFF) continue;
            if (x == SUB) return null;
            if (x == ESC) { esc = true; continue; }
            d[n++] = esc ? x ^ 0x20 : x; esc = false;
        }
        if (n < 3 || crc(d, n - 2) != (d[n - 2] << 8 | d[n - 1])) return null;
        return java.util.Arrays.copyOf(d, n - 2);
    }
}
