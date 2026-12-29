package com.ajnetwork.ajpanel;

import static com.ajnetwork.ajpanel.Kit.*;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Movie;
import android.graphics.SurfaceTexture;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Standby screen with an own file (0.20.0): a video, GIF or picture instead of the clock – logo animation, show room, family
 * photo. The file is copied into the app, so it plays without network. No file = the clock, as before. Always silent: music and
 * the door station are not touched. At night (22–06) and after the chosen time HomeActivity goes back to the dim clock.
 */
final class Standby {
    static final int MAX_MB = 200;
    private static SharedPreferences p(Context c) { return c.getSharedPreferences("ajpanel_standby", Context.MODE_PRIVATE); }
    static File file(Context c) { String n = p(c).getString("file", ""); return n.isEmpty() ? null : new File(dir(c), n); }
    private static File dir(Context c) { File d = new File(c.getFilesDir(), "standby"); d.mkdirs(); return d; }
    static boolean active(Context c) { File f = file(c); return f != null && f.length() > 0; }
    /** the file's own name, "" = clock */
    static String name(Context c) { return active(c) ? p(c).getString("name", "") : ""; }
    static boolean clock(Context c) { return p(c).getBoolean("clock", true); }
    static void clock(Context c, boolean on) { p(c).edit().putBoolean("clock", on).apply(); }
    /** minutes until the clock takes over; 0 = non-stop (show room) */
    static int minutes(Context c) { return p(c).getInt("minutes", 30); }
    static void minutes(Context c, int m) { p(c).edit().putInt("minutes", Math.max(0, Math.min(1440, m))).apply(); }

    static synchronized void clear(Context c) {
        File f = file(c); p(c).edit().remove("file").remove("name").remove("type").commit(); if (f != null) f.delete();
        Log.i("standby: clock only");
    }

    /** copy + check a new file (not on the main thread); null = fine, else what is wrong – the old file stays then */
    static synchronized String set(Context c, InputStream in, String name) {
        File tmp = new File(dir(c), "new.tmp");
        try {
            long n = 0; byte[] b = new byte[64 * 1024]; int k;
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                while ((k = in.read(b)) > 0) {
                    n += k; if (n > MAX_MB * 1024L * 1024L) return "File is larger than " + MAX_MB + " MB";
                    if (dir(c).getUsableSpace() < 200L * 1024 * 1024) return "Not enough free space on this panel";
                    o.write(b, 0, k);
                }
            }
            String[] t = type(tmp);
            if (t[0].isEmpty()) return t[1];
            File old = file(c), neu = new File(dir(c), "standby_" + System.currentTimeMillis());
            if (!tmp.renameTo(neu)) return "Cannot save the file";
            p(c).edit().putString("file", neu.getName()).putString("type", t[0]).putString("name", name == null || name.isEmpty() ? t[0] : name).commit();
            if (old != null) old.delete();
            Log.i("standby: " + t[0] + " '" + name + "' " + n / 1024 + " kB " + t[1]);
            return null;
        } catch (Exception e) { return "Cannot read this file: " + e.getMessage(); }
        finally { tmp.delete(); try { in.close(); } catch (IOException ignored) { } }
    }

    /** {video|gif|image, size} or {"", problem} */
    private static String[] type(File f) {
        byte[] h = new byte[6];
        try (FileInputStream i = new FileInputStream(f)) { if (i.read(h) < 6) return new String[]{"", "The file is empty"}; } catch (IOException e) { return new String[]{"", "Cannot read this file"}; }
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth > 0) return new String[]{h[0] == 'G' && h[1] == 'I' && h[2] == 'F' ? "gif" : "image", o.outWidth + "x" + o.outHeight};
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getPath());
            if (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != null) {
                int w = Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)), hh = Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                if (Math.max(w, hh) > 1920 || Math.min(w, hh) > 1088) return new String[]{"", "Video is " + w + "×" + hh + " – use 1920×1080 or smaller (best: this panel's own size)"};
                return new String[]{"video", w + "x" + hh};
            }
        } catch (Exception ignored) { } finally { try { r.release(); } catch (Exception ignored) { } }
        return new String[]{"", "Not a picture, GIF or video this panel can play (use MP4 H.264, GIF, PNG, JPG)"};
    }

    // ------------------------------------------------------------------ the screen
    static final class V extends FrameLayout {
        final long since = SystemClock.elapsedRealtime();
        private TextView time;
        V(Context c, Runnable failed) {
            super(c);
            setBackgroundColor(0xFF000000);
            File f = file(c); String t = p(c).getString("type", "");
            View m = null;
            try { m = "video".equals(t) ? new Video(c, f, failed) : "gif".equals(t) ? new Gif(c, f) : still(c, f); }
            catch (Throwable e) { Log.i("standby: " + e); }
            if (m == null) { post(failed); return; }
            addView(m, new LayoutParams(-1, -1));
            if (clock(c)) {
                time = tv(c, "", 26, 0xFFFFFFFF, MED);
                android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(); g.setColor(0x73000000); g.setCornerRadius(uf(22));
                time.setBackground(g); time.setPadding(u(16), u(6), u(16), u(6));
                LayoutParams lp = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT); lp.setMargins(0, 0, u(20), u(18));
                addView(time, lp); minute();
            }
        }
        /** every minute */
        void minute() { if (time != null) time.setText(new SimpleDateFormat("HH:mm", Locale.US).format(new Date())); }

        private View still(Context c, File f) {
            android.util.DisplayMetrics d = c.getResources().getDisplayMetrics();
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true; BitmapFactory.decodeFile(f.getPath(), o);
            int s = 1; while (o.outWidth / (s * 2) >= d.widthPixels && o.outHeight / (s * 2) >= d.heightPixels || o.outWidth / s > 2560 || o.outHeight / s > 2560) s *= 2;
            o = new BitmapFactory.Options(); o.inSampleSize = s;
            Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
            if (b == null) return null;
            int bg = plain(b);
            ImageView v = new ImageView(c); v.setImageBitmap(b);
            float a = 1f, z = 1.08f; int ms = 20_000;
            if (bg != 0) { setBackgroundColor(bg); v.setScaleType(ImageView.ScaleType.FIT_CENTER); a = 0.78f; z = 0.84f; ms = 5_000; }   // a logo: whole, gently breathing
            else v.setScaleType(ImageView.ScaleType.CENTER_CROP);                                                                          // a photo: fills the screen, slow zoom
            ObjectAnimator an = ObjectAnimator.ofPropertyValuesHolder(v, PropertyValuesHolder.ofFloat(View.SCALE_X, a, z), PropertyValuesHolder.ofFloat(View.SCALE_Y, a, z));
            an.setDuration(ms); an.setRepeatCount(ValueAnimator.INFINITE); an.setRepeatMode(ValueAnimator.REVERSE);
            v.addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View x) { an.start(); }
                public void onViewDetachedFromWindow(View x) { an.cancel(); }
            });
            return v;
        }
        /** background colour of a logo (same colour in all corners, or transparent), 0 = a photo */
        private static int plain(Bitmap b) {
            int w = b.getWidth() - 1, h = b.getHeight() - 1; int[] k = {b.getPixel(0, 0), b.getPixel(w, 0), b.getPixel(0, h), b.getPixel(w, h)};
            boolean clear = true; for (int x : k) clear &= Color.alpha(x) < 16;
            if (clear) {   // transparent: white behind dark logos, dark behind white ones
                long sum = 0; int n = 0;
                for (int y = 0; y <= h; y += Math.max(1, h / 40)) for (int x = 0; x <= w; x += Math.max(1, w / 40)) { int c = b.getPixel(x, y); if (Color.alpha(c) > 128) { sum += (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10; n++; } }
                return n > 0 && sum / n > 190 ? 0xFF121316 : 0xFFFFFFFF;
            }
            for (int x : k) if (Math.abs(Color.red(x) - Color.red(k[0])) + Math.abs(Color.green(x) - Color.green(k[0])) + Math.abs(Color.blue(x) - Color.blue(k[0])) > 24) return 0;
            return k[0] | 0xFF000000;
        }
    }

    /** silent looping video; the player lives exactly as long as the surface (a door call on top frees the decoder) */
    private static final class Video extends TextureView implements TextureView.SurfaceTextureListener {
        private final File f; private final Runnable failed; private MediaPlayer mp; private Surface sf; private int vw, vh;
        Video(Context c, File f, Runnable failed) { super(c); this.f = f; this.failed = failed; setSurfaceTextureListener(this); setOpaque(false); }
        @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
            try (FileInputStream in = new FileInputStream(f)) {
                mp = new MediaPlayer(); sf = new Surface(st);
                mp.setDataSource(in.getFD()); mp.setSurface(sf); mp.setVolume(0, 0); mp.setLooping(true);
                mp.setOnVideoSizeChangedListener((m, x, y) -> { vw = x; vh = y; fit(); });
                mp.setOnPreparedListener(MediaPlayer::start);
                mp.setOnErrorListener((m, a, b) -> { Log.i("standby: video error " + a + "/" + b); post(failed); return true; });
                mp.prepareAsync();
            } catch (Exception e) { Log.i("standby: " + e); post(failed); }
        }
        /** almost the same shape = fill the screen, else show it whole */
        private void fit() {
            float w = getWidth(), h = getHeight(); if (vw <= 0 || vh <= 0 || w <= 0 || h <= 0) return;
            float r = (vw / (float) vh) / (w / h);
            boolean fill = r > 0.88f && r < 1.14f;
            float sx = fill == r > 1 ? r : 1, sy = fill == r > 1 ? 1 : 1 / r;
            Matrix m = new Matrix(); m.setScale(sx, sy, w / 2, h / 2); setTransform(m);
        }
        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { fit(); }
        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
            if (mp != null) { mp.setOnErrorListener(null); try { mp.release(); } catch (Exception ignored) { } mp = null; }
            if (sf != null) { sf.release(); sf = null; }
            return true;
        }
        @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { }
    }

    @SuppressWarnings("deprecation")
    private static final class Gif extends View {
        private final Movie m; private final long t0 = SystemClock.uptimeMillis();
        Gif(Context c, File f) { super(c); m = Movie.decodeFile(f.getPath()); if (m == null || m.width() <= 0) throw new IllegalStateException("gif"); setLayerType(LAYER_TYPE_SOFTWARE, null); }
        @Override protected void onDraw(Canvas c) {
            float s = Math.min(getWidth() / (float) m.width(), getHeight() / (float) m.height());
            m.setTime(m.duration() <= 0 ? 0 : (int) ((SystemClock.uptimeMillis() - t0) % m.duration()));
            c.translate((getWidth() - m.width() * s) / 2, (getHeight() - m.height() * s) / 2); c.scale(s, s); m.draw(c, 0, 0);
            postInvalidateDelayed(40);
        }
    }
}
