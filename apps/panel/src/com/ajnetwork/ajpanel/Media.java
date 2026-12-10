package com.ajnetwork.ajpanel;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextPaint;
import android.view.View;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.ajnetwork.ajpanel.Kit.*;

/**
 * Camera pictures for the dashboard (INTEGRATION.md C12/C13). Everything goes through Home Assistant with the panel's
 * own token – panels never talk to the NVR, never hold camera passwords:
 *  - {@link Still}: a card that shows /api/camera_proxy/&lt;camera&gt; (or any HA path) and refreshes it while on screen;
 *  - {@link Live}: /api/camera_proxy_stream/&lt;camera&gt; (MJPEG, the add-on's sub stream) decoded frame by frame.
 * Old Android 8.1 panels manage this easily: one small JPEG at a time, no video decoder.
 */
public final class Media {
    private Media() { }
    /** a few threads shared by all stills (a grid of 12 cameras must not open 12 sockets at once) */
    static final ExecutorService POOL = Executors.newFixedThreadPool(3, r -> { Thread t = new Thread(r, "cam"); t.setDaemon(true); return t; });

    public interface Source { Ha ha(); }

    static Bitmap decode(byte[] b, int maxW) {
        if (b == null || b.length == 0) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(b, 0, b.length, o);
            int s = 1; while (maxW > 0 && o.outWidth / (s * 2) >= maxW) s *= 2;
            BitmapFactory.Options d = new BitmapFactory.Options(); d.inSampleSize = s; d.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(b, 0, b.length, d);
        } catch (Throwable t) { return null; }
    }

    /** draws a bitmap "cover" style into a rounded rectangle */
    static void cover(Canvas c, Bitmap bm, float W, float H, float rad, Paint p) {
        Rect src = new Rect(0, 0, bm.getWidth(), bm.getHeight());
        float sr = bm.getWidth() / (float) bm.getHeight(), dr = W / H;
        if (sr > dr) { int w = Math.round(bm.getHeight() * dr); src.left = (bm.getWidth() - w) / 2; src.right = src.left + w; }
        else { int h = Math.round(bm.getWidth() / dr); src.top = (bm.getHeight() - h) / 2; src.bottom = src.top + h; }
        c.save();
        android.graphics.Path clip = new android.graphics.Path(); clip.addRoundRect(new RectF(0, 0, W, H), rad, rad, android.graphics.Path.Direction.CW);
        c.clipPath(clip);
        c.drawBitmap(bm, src, new RectF(0, 0, W, H), p);
        c.restore();
    }

    /** camera card / picture: title at the bottom, refreshes every {@code everyMs} while attached and visible */
    public static class Still extends View {
        private final Source src; private String path; private final String title; private final long everyMs;
        private volatile Bitmap bm; private volatile boolean failed, loading, attached;
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), shade = new Paint();
        private final TextPaint t = paint(15, 0xFFFFFFFF, MED), small = paint(12, 0xFFFFFFFF, BOLD);
        private final LinearGradient[] g = new LinearGradient[1];
        private boolean liveDot; private float radius = 22;
        private final Runnable tick = this::load;

        public Still(Context c, Source src, String path, String title, long everyMs) {
            super(c); this.src = src; this.path = path; this.title = title == null ? "" : title; this.everyMs = everyMs;
            setClickable(true); Kit.pressable(this);
        }
        /** pictures that do not come from Home Assistant (door station snapshot from the Intercom panel route) */
        private java.util.function.Supplier<byte[]> fetcher;
        public Still from(java.util.function.Supplier<byte[]> f) { fetcher = f; return this; }
        public Still liveDot(boolean b) { liveDot = b; return this; }
        public Still radius(float r) { radius = r; return this; }
        public void path(String p) { if (p != null && !p.equals(path)) { path = p; load(); } }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); attached = true; load(); }
        @Override protected void onDetachedFromWindow() { attached = false; removeCallbacks(tick); super.onDetachedFromWindow(); }

        private void load() {
            removeCallbacks(tick);
            if (!attached || loading || path == null || path.isEmpty()) return;
            loading = true;
            final String pth = path; final int w = Math.max(getWidth(), u(320));
            POOL.execute(() -> {
                Ha ha = src.ha();
                byte[] b = fetcher != null ? fetcher.get() : ha == null ? null : ha.getBytes(pth, 8000);
                Bitmap n = decode(b, w);
                post(() -> {
                    loading = false;
                    if (n != null) { Bitmap old = bm; bm = n; failed = false; if (old != null && old != n) old.recycle(); }
                    else failed = bm == null;
                    invalidate();
                    if (attached && everyMs > 0 && isShown()) postDelayed(tick, everyMs);
                    else if (attached && everyMs > 0) postDelayed(tick, 3000);
                });
            });
        }

        @Override protected void onDraw(Canvas c) {
            float W = getWidth(), H = getHeight(), rad = uf(radius);
            Bitmap b = bm;
            if (b != null && !b.isRecycled()) {
                cover(c, b, W, H, rad, p);
                if (g[0] == null || g[0] != null && H != lastH) { lastH = H; g[0] = new LinearGradient(0, H * 0.55f, 0, H, 0x00000000, 0xAA000000, android.graphics.Shader.TileMode.CLAMP); }
                shade.setShader(g[0]);
                c.save(); android.graphics.Path clip = new android.graphics.Path(); clip.addRoundRect(new RectF(0, 0, W, H), rad, rad, android.graphics.Path.Direction.CW); c.clipPath(clip);
                c.drawRect(0, H * 0.55f, W, H, shade); c.restore();
            } else {
                card(c, 0, 0, W, H, rad, skin.card0, skin.card1, cardG);
                float d = Math.min(W, H) * 0.22f;
                Glyph.draw(c, Glyph.CAMERA, (W - d) / 2, (H - d) / 2 - uf(8), d, skin.muted);
                if (failed) { TextPaint s = paint(13, skin.muted, REG); String m = Lang.s("camera_offline"); c.drawText(m, (W - s.measureText(m)) / 2, (H + d) / 2 + uf(12), s); }
            }
            if (!title.isEmpty()) text(c, title, W, uf(16), H - uf(16), t, W - uf(32));
            if (liveDot && b != null) {
                String l = Lang.s("live");
                float tw = small.measureText(l), x = Kit.x(W, uf(14), tw + uf(26)), y = uf(14);
                Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG); bg.setColor(0x99000000);
                c.drawRoundRect(new RectF(x, y, x + tw + uf(26), y + uf(24)), uf(12), uf(12), bg);
                bg.setColor(0xFFFF4D4D); c.drawCircle(x + uf(11), y + uf(12), uf(4), bg);
                c.drawText(l, x + uf(19), y + uf(17), small);
            }
        }
        private float lastH; private final LinearGradient[] cardG = new LinearGradient[1];
    }

    /**
     * Live MJPEG view of /api/camera_proxy_stream/&lt;camera&gt; (HA re-serves the add-on's MJPEG sub stream).
     * Reads multipart frames (Content-Length when given, else JPEG SOI/EOI markers), shows the newest one.
     * Falls back to refreshing stills when the stream cannot be opened.
     */
    public static class Live extends View {
        private final Source src; private final String camera;
        private volatile Bitmap bm; private volatile boolean run; private Thread th;
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        private volatile String error = "";

        public Live(Context c, Source src, String camera) { super(c); this.src = src; this.camera = camera; setBackgroundColor(0xFF000000); }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); start(); }
        @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }

        void start() {
            if (run) return;
            run = true;
            th = new Thread(this::loop, "mjpeg"); th.setDaemon(true); th.start();
        }
        void stop() { run = false; if (th != null) th.interrupt(); }

        private void loop() {
            int fails = 0;
            while (run) {
                Ha ha = src.ha();
                HttpURLConnection c = null;
                try {
                    if (ha == null) throw new IOException("no Home Assistant");
                    c = ha.open("/api/camera_proxy_stream/" + camera, 10_000);
                    int code = c.getResponseCode();
                    if (code != 200) throw new IOException("HTTP " + code);
                    try (InputStream in = new BufferedInputStream(c.getInputStream(), 65536)) { frames(in); }
                    fails = 0;
                } catch (Exception e) {
                    if (!run) break;
                    error = e.getMessage() == null ? "stream" : e.getMessage();
                    // stream not possible (old HA / camera without stream): stills once a second
                    byte[] b = ha == null ? null : ha.getBytes("/api/camera_proxy/" + camera, 6000);
                    Bitmap n = decode(b, getWidth());
                    if (n != null) show(n);
                    if (++fails > 3) sleep(1000); else sleep(400);
                } finally { if (c != null) c.disconnect(); }
            }
        }

        private void frames(InputStream in) throws IOException {
            ByteArrayOutputStream f = new ByteArrayOutputStream(200_000);
            int prev = -1, b; boolean inJpeg = false;
            while (run && (b = in.read()) != -1) {
                if (!inJpeg) {
                    if (prev == 0xFF && b == 0xD8) { inJpeg = true; f.reset(); f.write(0xFF); f.write(0xD8); }
                } else {
                    f.write(b);
                    if (prev == 0xFF && b == 0xD9) {
                        inJpeg = false;
                        Bitmap n = decode(f.toByteArray(), getWidth());
                        if (n != null) show(n);
                        if (f.size() > 4 << 20) f = new ByteArrayOutputStream(200_000);
                    } else if (f.size() > 6 << 20) { inJpeg = false; f.reset(); }   // not a JPEG stream
                }
                prev = b;
            }
        }

        private void show(Bitmap n) {
            post(() -> { Bitmap old = bm; bm = n; error = ""; invalidate(); if (old != null && old != n) old.recycle(); });
        }
        private void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }

        @Override protected void onDraw(Canvas c) {
            Bitmap b = bm;
            float W = getWidth(), H = getHeight();
            if (b == null || b.isRecycled()) {
                TextPaint t = paint(16, 0xFF9CA0A8, REG);
                String m = error.isEmpty() ? Lang.s("connecting") : Lang.s("camera_offline");
                c.drawText(m, (W - t.measureText(m)) / 2, H / 2, t);
                return;
            }
            // fit (no crop) – the whole picture of the door / camera matters
            float s = Math.min(W / b.getWidth(), H / b.getHeight());
            float w = b.getWidth() * s, h = b.getHeight() * s;
            c.drawBitmap(b, null, new RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2), p);
        }
    }
}
