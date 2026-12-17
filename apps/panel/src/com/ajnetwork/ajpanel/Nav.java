package com.ajnetwork.ajpanel;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.ajnetwork.ajpanel.Kit.*;

/**
 * The one navigation rail of AJ Panel, used by the dashboard (HomeActivity) and the music screen (MainActivity),
 * so both look and behave like one system: logo · Home · Rooms · Scenes · Climate · Music · Security · Apps · Settings.
 */
public final class Nav {
    private Nav() { }
    public static final int HOME = 0, ROOMS = 1, SCENES = 2, CLIMATE = 3, MUSIC = 4, SECURITY = 5, APPS = 6, CAMERAS = 7, DOOR = 8;
    public interface Go { void page(int p); }

    /** sizes for this screen (1280×800 design units); call before building any dashboard-style view */
    public static void setup(Activity a) {
        android.util.DisplayMetrics m = a.getResources().getDisplayMetrics();
        int w = Math.max(m.widthPixels, 1), h = Math.max(m.heightPixels, 1);
        // 4" panels (480×480 @160 dpi = 480 dp): own compact layout at full size instead of the big layout shrunk to half.
        // Only small screens that are about square (or portrait): a long, low landscape panel (PX30 bar screens) keeps the
        // big layout scaled by its height, as before 0.12.0 (BUG-039).
        Kit.compact = Math.min(w, h) / m.density < 600 && Math.max(w, h) < Math.min(w, h) * 1.4f;
        Kit.k = Kit.compact ? Math.min(w, h) / 480f : Math.min(h / 800f, w / (w >= h * 1.4f ? 1280f : 900f));
    }
    /** look + language for the whole app (dashboard, music, settings) */
    public static Skin skin(Cfg cfg, Ha ha) {
        String sun = ha == null || !ha.connected ? null : ha.stateOf("sun.sun");
        if ("unavailable".equals(sun)) sun = null;
        return Skin.pick(cfg.look(), sun);
    }
    public static void applyLook(Cfg cfg) {
        Lang.ar = "ar".equals(cfg.lang());
        PanelService s = PanelService.instance;
        Kit.skin = skin(cfg, s == null || s.hub == null ? null : s.hub.ha);
        Kit.rtl = Lang.ar;
        Theme.apply(Kit.skin);
        Ui.apply(Kit.skin);
    }

    private static final int[][] ITEMS = {{HOME, Glyph.HOME}, {ROOMS, Glyph.ROOMS}, {SCENES, Glyph.SCENES}, {CLIMATE, Glyph.CLIMATE}, {MUSIC, Glyph.MUSIC},
            {CAMERAS, Glyph.CAMERA}, {DOOR, Glyph.INTERCOM}, {SECURITY, Glyph.SECURITY}, {APPS, Glyph.APPS}};
    private static final String[] KEYS = {"home", "rooms", "scenes", "climate", "music", "cameras", "door", "security", "apps"};
    /** indexes into ITEMS of the pages this panel shows */
    private static List<Integer> pages(Activity a, Dash d) {
        List<Integer> show = new ArrayList<>();
        for (int i = 0; i < ITEMS.length; i++) {
            int pg = ITEMS[i][0];
            if (pg == CLIMATE && d.climate.isEmpty() && !hasTemps(d)) continue;
            if (pg == SECURITY && d.security.isEmpty() && d.openings.isEmpty() && d.safety.isEmpty()) continue;
            if (pg == APPS && launchable(a).isEmpty()) continue;
            if (pg == CAMERAS && d.cameras.isEmpty()) continue;
            if (pg == DOOR && !hasDoor(d)) continue;
            show.add(i);
        }
        return show;
    }
    @SuppressWarnings("unchecked")
    private static void remember(LinearLayout n, int pg, Item it) {
        if (n.getTag() == null) n.setTag(new HashMap<Integer, Item>());
        ((Map<Integer, Item>) n.getTag()).put(pg, it);
    }

    /** the rail (big panels) or, on compact panels, the bottom bar – callers add {@link #holder} of the result */
    public static LinearLayout build(Activity a, int selected, Dash d, Go go, Runnable settings) {
        if (Kit.compact) return buildBar(a, selected, d, go, settings);
        LinearLayout n = new LinearLayout(a); n.setOrientation(LinearLayout.VERTICAL); n.setGravity(Gravity.CENTER_HORIZONTAL);
        n.setPadding(0, u(26), 0, u(20));
        View logo = new LogoMark(a);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u(52), u(52)); lp.bottomMargin = u(16);
        n.addView(logo, lp);
        logo.setOnClickListener(v -> go.page(HOME));
        float hU = a.getResources().getDisplayMetrics().heightPixels / Kit.k;
        boolean small = hU < 760;
        List<Integer> show = pages(a, d);
        // up to 9 pages: items shrink so logo, pages and Settings always fit the rail
        int itemH = Math.max(54, Math.min(small ? 70 : 76, (int) ((hU - 46 - 68 - 76) / Math.max(1, show.size())) - 6));
        for (int i : show) {
            int pg = ITEMS[i][0];
            Item it = new Item(a, ITEMS[i][1], Lang.s(KEYS[i]));
            it.sel(pg == selected);
            it.setOnClickListener(v -> go.page(pg));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(u(88), u(itemH)); p.bottomMargin = u(6);
            n.addView(it, p);
            remember(n, pg, it);
        }
        n.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));
        Item set = new Item(a, Glyph.GEAR, Lang.s("settings"));
        set.setOnClickListener(v -> settings.run());
        n.addView(set, new LinearLayout.LayoutParams(u(88), u(70)));
        return n;
    }

    /** compact panels: one row of pages along the bottom (scrolls sideways when there are many), Settings last */
    static LinearLayout buildBar(Activity a, int selected, Dash d, Go go, Runnable settings) {
        LinearLayout n = new LinearLayout(a); n.setOrientation(LinearLayout.HORIZONTAL); n.setGravity(Gravity.CENTER_VERTICAL);
        n.setPadding(u(6), 0, u(6), 0);
        List<Integer> show = pages(a, d);
        int count = show.size() + 1;
        float wU = a.getResources().getDisplayMetrics().widthPixels / Kit.k;
        int itemW = (int) Math.max(62, Math.min(86, (wU - 12) / Math.min(count, 6f)));
        for (int i : show) {
            int pg = ITEMS[i][0];
            Item it = new Item(a, ITEMS[i][1], Lang.s(KEYS[i])).small();
            it.sel(pg == selected);
            it.setOnClickListener(v -> go.page(pg));
            n.addView(it, new LinearLayout.LayoutParams(u(itemW), u(BAR_H - 6)));
            remember(n, pg, it);
        }
        Item set = new Item(a, Glyph.GEAR, Lang.s("settings")).small();
        set.setOnClickListener(v -> settings.run());
        n.addView(set, new LinearLayout.LayoutParams(u(itemW), u(BAR_H - 6)));
        return n;
    }
    /** height of the compact bottom bar (design units) */
    public static final int BAR_H = 64;
    /** the view to add to the layout for a nav made by {@link #build}: the rail itself, or the bar inside a sideways scroller */
    public static View holder(LinearLayout nav) {
        if (!Kit.compact) return nav;
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(nav.getContext());
        hs.setHorizontalScrollBarEnabled(false); hs.setOverScrollMode(View.OVER_SCROLL_NEVER); hs.setFillViewport(true);
        hs.addView(nav, new android.widget.FrameLayout.LayoutParams(-2, -1));
        return hs;
    }

    /** highlight one page in a rail made by {@link #build} */
    @SuppressWarnings("unchecked")
    public static void select(LinearLayout nav, int page) {
        if (nav == null || !(nav.getTag() instanceof Map)) return;
        for (Map.Entry<Integer, Item> e : ((Map<Integer, Item>) nav.getTag()).entrySet()) e.getValue().sel(e.getKey() == page);
    }

    static boolean hasTemps(Dash d) { for (Dash.Room r : d.rooms) if (!r.temps.isEmpty()) return true; return false; }
    /** Door page: the AJ Netweb door station is there and this panel may see it, or room calls are possible */
    static boolean hasDoor(Dash d) {
        PanelService s = PanelService.instance;
        DashHub hub = s == null ? null : s.hub;
        Ha ha = hub == null ? null : hub.ha;
        boolean bell = ha != null && ha.state(Dash.DOORBELL) != null && d.feat.doorStation;
        DoorApi api = hub == null ? null : hub.door;
        boolean talk = api != null && api.available && d.feat.intercom && api.allows("intercom");
        return bell || talk || !HomeActivity.gates(d).isEmpty();
    }

    /** apps for the Apps page: everything with a launcher icon except Android's own tools (YouTube first) */
    private static final java.util.Set<String> ANDROID_TOOLS = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.android.settings", "com.android.documentsui", "com.android.packageinstaller", "com.android.contacts",
            "com.android.dialer", "com.android.mms", "com.android.messaging", "com.android.calendar", "com.android.deskclock",
            "com.android.calculator2", "com.android.email", "com.android.quicksearchbox", "com.android.stk",
            "com.android.providers.downloads.ui", "com.android.launcher3", "com.android.camera2", "com.android.soundrecorder",
            "com.android.music", "com.android.fmradio", "com.android.inputmethod.latin", "com.android.traceur",
            "com.android.development", "com.android.devicediagnostics"));
    public static List<ResolveInfo> launchable(Context c) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> l = new ArrayList<>();
        try {
            for (ResolveInfo r : c.getPackageManager().queryIntentActivities(i, 0)) {
                String p = r.activityInfo.packageName;
                if (p.equals(c.getPackageName())) continue;
                // Android's own tools only – not every "com.android." app (Chrome is com.android.chrome, 0.17.5)
                if (ANDROID_TOOLS.contains(p)) continue;
                l.add(r);
            }
        } catch (Exception ignored) { }
        java.util.Collections.sort(l, (x, y) -> {
            boolean ax = x.activityInfo.packageName.contains("youtube"), ay = y.activityInfo.packageName.contains("youtube");
            return ax != ay ? (ax ? -1 : 1) : 0;
        });
        return l;
    }

    static class Item extends View {
        private final int glyph; private final String label; private boolean sel;
        private final TextPaint t = paint(13, 0, MED); private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Item(Context c, int g, String l) { super(c); glyph = g; label = l; setContentDescription(l); setClickable(true); Kit.pressable(this); }
        private boolean small;
        Item small() { small = true; t.setTextSize(uf(11)); return this; }
        void sel(boolean s) { if (s != sel) { sel = s; invalidate(); } }
        @Override protected void onDraw(Canvas c) {
            float W = getWidth(), H = getHeight();
            if (sel) {
                p.setShader(new LinearGradient(0, 0, W * 0.3f, H, skin.accentBg0, skin.accentBg1, Shader.TileMode.CLAMP));
                c.drawRoundRect(0, 0, W, H, uf(20), uf(20), p); p.setShader(null);
            }
            int col = sel ? skin.accent : skin.sub;
            float g = Math.min(uf(small ? 24 : 28), H * 0.37f);
            Glyph.draw(c, glyph, (W - g) / 2, H * 0.5f - g + uf(2), g, col);
            t.setColor(col); t.setTypeface(sel ? BOLD : MED);
            CharSequence s = android.text.TextUtils.ellipsize(label, t, W - uf(6), android.text.TextUtils.TruncateAt.END);
            c.drawText(s, 0, s.length(), (W - t.measureText(s, 0, s.length())) / 2, Math.min(H * 0.5f + uf(small ? 18 : 22), H - uf(6)), t);
        }
    }

    /** the green AJ mark */
    static class LogoMark extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG); private final TextPaint t = paint(17, 0xFF0F1A0B, BOLD);
        LogoMark(Context c) { super(c); setClickable(true); setContentDescription("AJ"); }
        @Override protected void onDraw(Canvas c) {
            float W = getWidth(), H = getHeight();
            p.setShader(new RadialGradient(W / 2, H * 0.6f, W * 0.75f, 0x556EC850, 0x006EC850, Shader.TileMode.CLAMP)); c.drawCircle(W / 2, H * 0.6f, W * 0.75f, p);
            p.setShader(new LinearGradient(0, 0, W, H, skin.logo0, skin.logo1, Shader.TileMode.CLAMP));
            c.drawRoundRect(0, 0, W, H, uf(16), uf(16), p); p.setShader(null);
            c.drawText("AJ", (W - t.measureText("AJ")) / 2, H / 2 + t.getTextSize() * 0.36f, t);
        }
    }

    /** dashboard background: radial graphite / soft pearl + faint sheen */
    public static class Backdrop extends View {
        private final Paint p = new Paint(), s = new Paint();
        public Backdrop(Context c) { super(c); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            Skin k = skin;
            if (k.dark) p.setShader(new RadialGradient(w * (rtl ? 0.88f : 0.12f), 0, Math.max(w, h) * 0.9f, new int[]{k.bg0, k.bg1, k.bg2}, new float[]{0, .42f, 1}, Shader.TileMode.CLAMP));
            else p.setShader(new LinearGradient(0, 0, w, h, new int[]{k.bg0, k.bg1, k.bg2}, new float[]{0, .55f, 1}, Shader.TileMode.CLAMP));
            s.setShader(new LinearGradient(w * 0.45f, 0, w * 0.75f, h * 0.6f, new int[]{0, k.sheen, 0}, new float[]{0, .5f, 1}, Shader.TileMode.CLAMP));
        }
        @Override protected void onDraw(Canvas c) { c.drawRect(0, 0, getWidth(), getHeight(), p); c.drawRect(0, 0, getWidth(), getHeight(), s); }
    }

    /** open a dashboard page from anywhere (music screen, settings) */
    public static void open(Activity a, int page) {
        a.startActivity(new Intent(a, HomeActivity.class).putExtra("page", page).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }
}
