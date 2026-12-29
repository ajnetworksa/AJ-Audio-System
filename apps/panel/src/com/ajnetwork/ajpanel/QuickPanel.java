package com.ajnetwork.ajpanel;

import static com.ajnetwork.ajpanel.Kit.*;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;

/** our own swipe-down (0.19.0): volume, screen brightness, network, screen off, settings – on the dashboard and the music screen */
final class QuickPanel {
    interface Host { void quickSettings(); void quickScreenOff(); }
    private final Activity a; private final Host host;
    private float x0, y0; private boolean armed;
    private View open;

    QuickPanel(Activity a, Host h) { this.a = a; host = h; }

    /** from dispatchTouchEvent; true = this was our swipe, the page must not get it */
    boolean touch(MotionEvent e) {
        if (open != null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: x0 = e.getX(); y0 = e.getY(); armed = y0 < u(26); return false;
            case MotionEvent.ACTION_MOVE:
                float dy = e.getY() - y0;
                if (armed && dy > u(56) && dy > 1.5f * Math.abs(e.getX() - x0)) { armed = false; show(); return true; }
                return false;
            default: armed = false; return false;
        }
    }

    boolean close() {
        if (open == null) return false;
        ((ViewGroup) open.getParent()).removeView(open); open = null;
        return true;
    }

    private void show() {
        FrameLayout scrim = new FrameLayout(a);
        scrim.setLayoutDirection(Lang.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        scrim.setBackgroundColor(skin.scrim);
        scrim.setOnClickListener(v -> close());
        LinearLayout card = new LinearLayout(a); card.setOrientation(LinearLayout.VERTICAL); card.setClickable(true);
        card.setPadding(u(26), u(20), u(26), u(24));
        GradientDrawable bg = new GradientDrawable(); bg.setColor(skin.sheetBg); bg.setCornerRadius(uf(28)); card.setBackground(bg);

        LinearLayout top = new LinearLayout(a); top.setGravity(Gravity.CENTER_VERTICAL);
        Date d = new Date();
        top.addView(tv(a, new SimpleDateFormat("HH:mm", java.util.Locale.US).format(d), 30, skin.text, MED));
        TextView day = tv(a, new SimpleDateFormat("EEEE, d MMMM", Lang.locale()).format(d), 16, skin.sub, REG); day.setPaddingRelative(u(14), 0, 0, 0);
        top.addView(day, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(tv(a, network(), 15, skin.sub, REG));
        card.addView(top);

        PanelService s = PanelService.instance;
        NowPlaying n = s == null ? null : s.now;
        if (n != null && n.registered && n.volume >= 0)
            row(card, Glyph.MUSIC, n.volume, (v, done) -> { PanelService p = PanelService.instance; if (done && p != null) p.setVolume(v); });
        if (Settings.System.canWrite(a)) {
            int b = Settings.System.getInt(a.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
            row(card, Glyph.SUN, percent(b), (v, done) -> brightness(v));
        }
        LinearLayout bs = new LinearLayout(a); bs.setPadding(0, u(18), 0, 0);
        button(bs, Lang.s("screen_off"), () -> { close(); host.quickScreenOff(); });
        button(bs, Lang.s("settings"), () -> { close(); host.quickSettings(); });
        card.addView(bs);

        ViewGroup content = a.findViewById(android.R.id.content);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(Math.min(u(640), content.getWidth() - u(20)), -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        cp.topMargin = u(12);
        scrim.addView(card, cp);
        content.addView(scrim, new ViewGroup.LayoutParams(-1, -1));
        open = scrim;
        card.setTranslationY(-uf(80)); card.setAlpha(0f); card.animate().alpha(1f).translationY(0).setDuration(170).start();
    }

    private void row(LinearLayout card, int glyph, int value, Kit.OnValue on) {
        LinearLayout r = new LinearLayout(a); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, u(18), 0, 0);
        r.addView(new Glyph.V(a, glyph, skin.text), new LinearLayout.LayoutParams(u(26), u(26)));
        Kit.Fader f = new Kit.Fader(a, glyph == Glyph.SUN ? 0xFFFFB547 : 0xFF6C5CE7, glyph == Glyph.SUN ? 0xFFFFE08A : 0xFFB9A8FF).on(on); f.set(value);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, u(52), 1); p.setMarginStart(u(16));
        r.addView(f, p);
        card.addView(r);
    }
    private void button(LinearLayout row, String label, Runnable act) {
        TextView b = tv(a, label, 17, skin.text, MED); b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable(); g.setColor(skin.dark ? 0xFF33373F : 0xFFEEF1F5); g.setCornerRadius(uf(26)); b.setBackground(g);
        b.setClickable(true); Kit.pressable(b); b.setOnClickListener(v -> act.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, u(52), 1); if (row.getChildCount() > 0) p.setMarginStart(u(10));
        row.addView(b, p);
    }

    /** 0..100 ↔ Android's 0..255; never below 10 so the screen stays readable */
    static int raw(int pct) { return 10 + Math.round(Math.max(0, Math.min(100, pct)) * 245 / 100f); }
    static int percent(int raw) { return Math.max(0, Math.min(100, Math.round((raw - 10) * 100 / 245f))); }
    private void brightness(int pct) {
        try {
            Settings.System.putInt(a.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(a.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, raw(pct));
        } catch (Exception e) { Log.i("brightness: " + e.getMessage()); }
    }
    @SuppressWarnings("deprecation")
    private String network() {
        try {
            NetworkInfo i = ((ConnectivityManager) a.getSystemService(Context.CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
            if (i == null || !i.isConnected()) return Lang.s("no_network");
            return i.getType() == ConnectivityManager.TYPE_ETHERNET ? Lang.s("cable") : "Wi-Fi";
        } catch (Exception e) { return ""; }
    }
}
