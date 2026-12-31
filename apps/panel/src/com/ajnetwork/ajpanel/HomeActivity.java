package com.ajnetwork.ajpanel;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.ajnetwork.ajpanel.Kit.*;

/**
 * AJ Panel home screen (system plan, v4 look): the smart-home dashboard generated from Home Assistant.
 *  nav     Home · Rooms · Scenes · Climate · Music · Security · Apps · (Settings)
 *  HOME    clock + weather · now playing · this room's tiles / owner's favourites · energy today
 *  ROOMS   every HA area as a card → room page with all its devices
 *  …       Scenes, Climate, Security, Apps (YouTube etc.)
 * Graphite / pearl look (auto by sun), English / Arabic (RTL), owner name, PINs, screensaver.
 * Everything is drawn by a few custom Views; a state change redraws only the tiles of that entity.
 */
public class HomeActivity extends Activity implements DashHub.L, PanelService.Listener, Tiles.Host, Tiles.WeatherSource, Media.Source {
    private static final int HOME = 0, ROOMS = 1, SCENES = 2, CLIMATE = 3, MUSIC = 4, SECURITY = 5, APPS = 6, CAMERAS = 7, DOOR = 8, ROOM = 10;
    private int page = HOME; private String roomId = ""; private boolean scenesAll;
    private Cfg cfg;
    private final Handler h = new Handler(Looper.getMainLooper());
    private FrameLayout root, content, overlay;
    private LinearLayout nav;
    private TextView hTitle, hOwner, hStatus; private LinearLayout hChips;
    private final Map<String, List<View>> views = new HashMap<>();
    private Tiles.MusicCard music; private Tiles.ClockCard clock; private View energy;
    private final List<View> roomCards = new ArrayList<>();
    private NowPlaying now; private Bitmap art;
    private Skin builtSkin; private boolean builtAr; private float wU, hU;
    private long lastTouch = System.currentTimeMillis();
    private View saver; private boolean firstStart = true;
    private Runnable sheetRefresh;
    /** the dashboard is in front (floating card / share button stay hidden) */
    static volatile boolean visible;

    private final QuickPanel quick = new QuickPanel(this, new QuickPanel.Host() {
        public void quickSettings() { withPin(Cfg.OWNER, () -> startActivity(new Intent(HomeActivity.this, SettingsActivity.class))); }
        public void quickScreenOff() { if (saver == null) showSaver(); }
    });

    private DashHub hub() { PanelService s = PanelService.instance; return s == null ? null : s.hub; }
    @Override public Ha ha() { DashHub d = hub(); Ha a = d == null ? null : d.ha; return a == null ? EMPTY : a; }
    private Dash dash() { DashHub d = hub(); return d == null ? new Dash() : d.dash; }
    @Override public String weatherId() { return dash().weather; }
    /** stand-in while there is no HA connection (everything reads as unavailable) */
    private static final Ha EMPTY = new Ha("http://127.0.0.1:1", "", "none", Runnable::run);

    private final Runnable tick = new Runnable() { public void run() { onTick(); h.postDelayed(this, 1000); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cfg = new Cfg(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        immersive();
        PanelService.start(this);
        if (!cfg.dashboard()) { startActivity(new Intent(this, MainActivity.class)); finish(); return; }
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        int w = Math.max(m.widthPixels, 1), hh = Math.max(m.heightPixels, 1);
        // design is 1280×800; wide screens scale by height, squarer/portrait screens get a compact layout
        Nav.setup(this);
        wU = w / Kit.k; hU = hh / Kit.k;
        Log.i("home: screen " + w + "x" + hh + " -> " + Math.round(wU) + "x" + Math.round(hU) + " units (k " + String.format(Locale.US, "%.2f", Kit.k) + ")");
        root = new FrameLayout(this);
        setContentView(root);
        int p0 = getIntent().getIntExtra("page", HOME); if (p0 != MUSIC) page = p0;
        build();
        root.post(() -> { if (!isFinishing()) fromMusic(getIntent()); });
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override protected void onResume() {
        super.onResume(); immersive(); visible = true;
        PanelService.addListener(this);
        DashHub d = hub(); attached = d; if (d != null) d.addListener(this);
        h.removeCallbacks(tick); h.post(tick);
        lastTouch = System.currentTimeMillis();
        if (needsRebuild()) build(); else showPage(page);
    }
    @Override protected void onPause() {
        visible = false;
        PanelService.removeListener(this);
        if (attached != null) attached.removeListener(this); attached = null;
        h.removeCallbacks(tick);
        super.onPause();
    }
    @Override public void onBackPressed() {
        if (quick.close()) return;
        if (overlay.getChildCount() > 0) { closeSheet(); return; }
        if (page == ROOM) { showPage(ROOMS); return; }
        if (page != HOME) { showPage(HOME); return; }
        // the panel's home screen stays; as a normal app (vendor home still on) back leaves to the vendor screen
        if (!isDefaultHome()) moveTaskToBack(true);
    }
    private boolean isDefaultHome() {
        try {
            ResolveInfo r = getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
            return r != null && r.activityInfo != null && getPackageName().equals(r.activityInfo.packageName);
        } catch (Exception e) { return false; }
    }
    /** the music screen asks for "screen off" or the settings (behind the PIN) */
    private boolean fromMusic(Intent i) {
        boolean off = i.getBooleanExtra("screen_off", false), set = i.getBooleanExtra("settings", false);
        if (i.getBooleanExtra("standby_preview", false) && Standby.active(this)) {   // Settings → Standby screen → Preview (also at night)
            i.removeExtra("standby_preview"); hideSaver(); preview = true; showSaver(true); return true;
        }
        i.removeExtra("screen_off"); i.removeExtra("settings");
        if (off) showSaver();
        else if (set) withPin(Cfg.OWNER, () -> startActivity(new Intent(this, SettingsActivity.class)));
        return off || set;
    }
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i); quick.close(); closeSheet(); hideSaver();
        if (fromMusic(i)) return;
        int p = i.getIntExtra("page", HOME);
        if (p == MUSIC) p = HOME;
        if (page != p) showPage(p);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        lastTouch = System.currentTimeMillis();
        if (saver != null) { if (e.getActionMasked() == MotionEvent.ACTION_UP) hideSaver(); return true; }
        if (quick.touch(e)) { MotionEvent x = MotionEvent.obtain(e); x.setAction(MotionEvent.ACTION_CANCEL); super.dispatchTouchEvent(x); x.recycle(); return true; }
        return super.dispatchTouchEvent(e);
    }

    // =================================================================================== look + structure
    private Skin wantSkin() { Ha a = ha(); return Nav.skin(cfg, a == EMPTY ? null : a); }
    private boolean needsRebuild() { DashHub d = hub(); if (d != null) d.applyLang(); return builtSkin != wantSkin() || builtAr != Lang.ar; }

    private void build() {
        Nav.applyLook(cfg);
        builtSkin = Kit.skin; builtAr = Lang.ar;
        root.removeAllViews();
        root.setLayoutDirection(Lang.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        root.addView(new Nav.Backdrop(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout row = new LinearLayout(this);
        nav = buildNav();
        LinearLayout main = new LinearLayout(this); main.setOrientation(LinearLayout.VERTICAL);
        content = new FrameLayout(this);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, 0, 1);
        if (Kit.compact) {
            // 4" panel: header · page · bottom bar, everything full size
            row.setOrientation(LinearLayout.VERTICAL);
            main.setPaddingRelative(u(14), u(10), u(14), u(6));
            main.addView(buildHeader(), new LinearLayout.LayoutParams(-1, u(44)));
            cp.topMargin = u(10);
            main.addView(content, cp);
            row.addView(main, new LinearLayout.LayoutParams(-1, 0, 1));
            View bar = Nav.holder(nav);
            GradientDrawable bb = new GradientDrawable(); bb.setColor(skin.dark ? 0xCC15171B : 0xE6FFFFFF); bar.setBackground(bb);
            row.addView(bar, new LinearLayout.LayoutParams(-1, u(Nav.BAR_H)));
        } else {
            row.addView(nav, new LinearLayout.LayoutParams(u(116), -1));
            main.setPaddingRelative(0, u(22), u(28), u(24));
            main.addView(buildHeader(), new LinearLayout.LayoutParams(-1, u(44)));
            cp.topMargin = u(16);
            main.addView(content, cp);
            row.addView(main, new LinearLayout.LayoutParams(0, -1, 1));
        }
        root.addView(row, new FrameLayout.LayoutParams(-1, -1));
        overlay = new FrameLayout(this);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        saver = null;
        showPage(page);
        if (firstStart) { firstStart = false; splash(); }
    }

    // ------------------------------------------------------------------ navigation (shared with the music screen)
    private LinearLayout buildNav() {
        return Nav.build(this, page == ROOM ? ROOMS : page, dash(), pg -> { if (pg == MUSIC) openMusic(); else showPage(pg); },
                () -> withPin(Cfg.OWNER, () -> startActivity(new Intent(this, SettingsActivity.class))));
    }
    private void markNav() { Nav.select(nav, page == ROOM ? ROOMS : page); }

    // ------------------------------------------------------------------ header
    private View buildHeader() {
        LinearLayout hd = new LinearLayout(this); hd.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this); titles.setOrientation(LinearLayout.VERTICAL); titles.setGravity(Gravity.CENTER_VERTICAL);
        hOwner = tv(this, "", 12, skin.accent, BOLD); hOwner.setLetterSpacing(Lang.ar ? 0 : 0.14f);
        titles.addView(hOwner);
        LinearLayout tr = new LinearLayout(this); tr.setGravity(Gravity.BOTTOM);
        hTitle = tv(this, "", Kit.compact ? 22 : 26, skin.text, MED);
        hStatus = tv(this, "", 15, skin.sub, REG); hStatus.setPaddingRelative(u(14), 0, 0, u(3));
        if (Kit.compact) { hStatus.setVisibility(View.GONE); hOwner.setVisibility(View.GONE); }
        tr.addView(hTitle); tr.addView(hStatus, new LinearLayout.LayoutParams(0, -2, 1));
        titles.addView(tr);
        hd.addView(titles, new LinearLayout.LayoutParams(0, -1, 1));
        hChips = new LinearLayout(this); hChips.setGravity(Gravity.CENTER_VERTICAL);
        hd.addView(hChips, new LinearLayout.LayoutParams(-2, -1));
        FrameLayout menu = new FrameLayout(this);
        GradientDrawable mb = new GradientDrawable(); mb.setColor(skin.chip); mb.setCornerRadius(uf(22)); menu.setBackground(mb);
        menu.addView(new Glyph.V(this, Glyph.MENU, skin.text), new FrameLayout.LayoutParams(u(22), u(22), Gravity.CENTER));
        menu.setContentDescription(Lang.s("settings"));
        menu.setOnClickListener(v -> withPin(Cfg.OWNER, this::panelMenu));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(u(44), u(44)); mp.setMarginStart(u(12));
        hd.addView(menu, mp);
        return hd;
    }

    private void updateHeader() {
        if (hTitle == null) return;
        Ha a = ha(); Dash d = dash();
        String owner = cfg.ownerShow() ? cfg.owner() : "";
        String title, status = "";
        switch (page) {
            case ROOM: { Dash.Room r = d.byId.get(roomId); title = r == null ? Lang.s("rooms") : r.name.isEmpty() ? Lang.s("other") : r.name; status = roomStatus(a, d, r); break; }
            case ROOMS: title = Lang.s("rooms"); break;
            case SCENES: title = Lang.s("scenes"); break;
            case CLIMATE: title = Lang.s("climate"); break;
            case SECURITY: title = Lang.s("security"); break;
            case APPS: title = Lang.s("apps"); break;
            case CAMERAS: title = Lang.s("cameras"); status = d.cameras.size() + ""; break;
            case DOOR: title = Lang.s("door_station"); break;
            default: {
                title = d.mine != null ? d.mine.name : !owner.isEmpty() ? owner : Lang.s("home");
                if (d.mine == null && !owner.isEmpty()) owner = "";
                status = roomStatus(a, d, d.mine);
                if (now != null && "playing".equals(now.state)) status += (status.isEmpty() ? "" : " · ") + Lang.s("music_playing");
            }
        }
        hTitle.setText(title);
        hOwner.setText(Lang.ar ? owner : owner.toUpperCase(Locale.ROOT));
        hOwner.setVisibility(owner.isEmpty() || Kit.compact ? View.GONE : View.VISIBLE);
        hStatus.setText(status);
        // chips: alarms / open doors / HA connection / Zigbee
        hChips.removeAllViews();
        DashHub hub = hub();
        if (hub == null || hub.ha == null) addChip(Glyph.ALERT, Lang.s("connect_ha"), skin.dangerBg, skin.danger).setOnClickListener(v -> withPin(Cfg.OWNER, this::signIn));
        else if (!hub.ha.connected) {
            boolean bad = hub.ha.status.startsWith("token");
            View c = addChip(Glyph.ALERT, bad ? Lang.s("ha_token_bad") : Lang.s("ha_offline"), skin.dangerBg, skin.danger);
            if (bad) c.setOnClickListener(v -> withPin(Cfg.OWNER, this::signIn));
        }
        else {
            List<String> al = d.alarmsNow(a), op = d.openNow(a);
            if (!al.isEmpty()) addChip(Glyph.ALERT, Lang.s("alarm_chip") + " · " + nameOf(a, al.get(0)), skin.dangerBg, skin.danger);
            if (op.size() == 1) addChip(Glyph.ALERT, nameOf(a, op.get(0)) + " · " + Lang.s("open"), skin.dangerBg, skin.danger);
            else if (op.size() > 1) addChip(Glyph.ALERT, Lang.f("open_n", op.size()), skin.dangerBg, skin.danger);
        }
        if (hub != null && hub.ha != null && hub.ha.connected && !"none".equals(d.feat.notifications)) {
            int n = unreadNotes();
            View b = addChip(Glyph.BELL, n > 0 ? String.valueOf(n) : "", n > 0 ? skin.accentBg0 : skin.chip, n > 0 ? skin.accent : skin.chipText);
            b.setContentDescription(Lang.s("notifications"));
            b.setOnClickListener(v -> notesSheet());
        }
        if (cfg.zigbeeBridge()) {
            boolean ok = ZigbeeBridge.status.startsWith("connected");
            addChip(Glyph.SIGNAL, "ZIGBEE", ok ? skin.chip : skin.dangerBg, ok ? skin.chipText : skin.danger);
        }
    }
    private View addChip(int g, String t, int bg, int fg) {
        if (Kit.compact && t.length() > 14) t = t.substring(0, 13) + "…";
        LinearLayout c = chip(this, g, t, bg, fg, 38);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, u(38)); p.setMarginStart(u(Kit.compact ? 6 : 10));
        hChips.addView(c, p);
        return c;
    }
    private static String nameOf(Ha a, String id) { String n = a.attrs(id).optString("friendly_name", id); return n.length() > 22 ? n.substring(0, 21) + "…" : n; }

    private String roomStatus(Ha a, Dash d, Dash.Room r) {
        if (r == null) { int n = d.lightsOn(a, null); return n == 0 ? "" : n == 1 ? Lang.s("light_on") : Lang.f("lights_on", n); }
        StringBuilder b = new StringBuilder();
        int n = d.lightsOn(a, r);
        b.append(n == 0 ? Lang.s("all_off") : n == 1 ? Lang.s("light_on") : Lang.f("lights_on", n));
        String t = Dash.roomTemp(a, r), hu = Dash.firstValue(a, r.hums);
        if (!t.isEmpty()) try { b.append(" · ").append(Tiles.num(Double.parseDouble(t))).append("°"); } catch (Exception ignored) { }
        if (!hu.isEmpty()) try { b.append(" · ").append(Tiles.num(Double.parseDouble(hu))).append("%"); } catch (Exception ignored) { }
        return b.toString();
    }

    // =================================================================================== pages
    private void showPage(int p) {
        if (content == null) return;
        if (p == MUSIC) { openMusic(); return; }
        page = p;
        content.removeAllViews(); views.clear(); roomCards.clear(); music = null; clock = null; energy = null;
        switch (p) {
            case ROOMS: buildRooms(); break;
            case ROOM: buildRoom(); break;
            case SCENES: buildScenes(); break;
            case CLIMATE: buildClimate(); break;
            case SECURITY: buildSecurity(); break;
            case APPS: buildApps(); break;
            case CAMERAS: buildCameras(); break;
            case DOOR: buildDoor(); break;
            default: page = HOME; buildHome();
        }
        markNav();
        updateHeader();
    }

    private void track(String id, View v) { List<View> l = views.get(id); if (l == null) views.put(id, l = new ArrayList<>()); l.add(v); }
    private Tiles.TileView tile(Dash.Tile t) { Tiles.TileView v = new Tiles.TileView(this, t, this); track(t.id, v); return v; }

    private boolean wide() { return !Kit.compact && wU - 116 - 28 >= 1000; }
    /** columns / row height for a page grid: compact panels get at most 2 columns and shorter tiles */
    private int cols(int normal) { return Kit.compact ? Math.min(normal, 2) : normal; }
    private int rowH(int normal) { return Kit.compact ? Math.min(normal, 150) : normal; }

    private void buildHome() {
        DashHub hub = hub();
        Dash d = dash();
        music = new Tiles.MusicCard(this, this::openMusic, this::musicCmd);
        if (now != null) music.set(now, art);
        clock = new Tiles.ClockCard(this, this).onWeather(() -> { if (d.weather != null) showWeather(d.weather); });
        boolean noHa = hub == null || hub.ha == null;
        Ha a = ha();
        // energy card: off by default (0.15), the owner adds it in Edit Home
        boolean hasEnergy = a.energyToday >= 0 && homeEnergy();
        if (Kit.compact) {
            LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
            col.addView(clock, new LinearLayout.LayoutParams(-1, u(150)));
            LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, u(128)); mp.topMargin = u(10);
            col.addView(music, mp);
            if (noHa) { LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2); sp.topMargin = u(10); col.addView(setupCard(), sp); }
            else {
                Flow f = new Flow(this, 2, 140, 10);
                for (Dash.Tile t : d.favs) f.addView(tile(t), new Flow.Span(1));
                if (hasEnergy) { energy = new Tiles.EnergyCard(this, a); f.addView(energy, new Flow.Span(2)); }
                LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2); fp.topMargin = u(10);
                col.addView(f, fp);
            }
            content.addView(scroll(col));
            return;
        }
        if (wide()) {
            Grid g = new Grid(this, 4, 3, 360, 14);
            g.addView(clock, new Grid.Cell(0, 0, 1, 3));
            g.addView(music, new Grid.Cell(1, 0, 2, 1));
            if (noHa) { g.addView(setupCard(), new Grid.Cell(1, 1, 3, 2)); content.addView(g); return; }
            int[][] slots = hasEnergy ? new int[][]{{3, 0}, {1, 1}, {2, 1}, {3, 1}, {3, 2}} : new int[][]{{3, 0}, {1, 1}, {2, 1}, {3, 1}, {1, 2}, {2, 2}, {3, 2}};
            for (int i = 0; i < slots.length && i < d.favs.size(); i++) g.addView(tile(d.favs.get(i)), new Grid.Cell(slots[i][0], slots[i][1], 1, 1));
            if (hasEnergy) { energy = new Tiles.EnergyCard(this, a); g.addView(energy, new Grid.Cell(1, 2, 2, 1)); }
            content.addView(g);
        } else {
            int cols = wU - 116 - 28 >= 700 ? 3 : 2;
            Flow f = new Flow(this, cols, 220, 14);
            f.addView(clock, new Flow.Span(cols));
            f.addView(music, new Flow.Span(cols));
            if (noHa) f.addView(setupCard(), new Flow.Span(cols));
            else {
                for (Dash.Tile t : d.favs) f.addView(tile(t), new Flow.Span(1));
                if (hasEnergy) { energy = new Tiles.EnergyCard(this, a); f.addView(energy, new Flow.Span(cols)); }
            }
            content.addView(scroll(f));
        }
    }

    private View setupCard() {
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(u(34), u(26), u(34), u(26));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{skin.card0, skin.card1}); bg.setCornerRadius(uf(26)); c.setBackground(bg);
        c.addView(new Glyph.V(this, Glyph.HOME, skin.accent), new LinearLayout.LayoutParams(u(48), u(48)));
        TextView t = tv(this, Lang.s("connect_ha"), 26, skin.text, MED); t.setPadding(0, u(16), 0, 0); c.addView(t);
        TextView s = tv(this, Lang.s("connect_ha_sub"), 16, skin.sub, REG); s.setSingleLine(false); s.setMaxLines(3); s.setPadding(0, u(8), 0, 0); c.addView(s);
        c.setOnClickListener(v -> withPin(Cfg.OWNER, this::signIn));
        return c;
    }

    /** sign-in right on the dashboard: this panel's HA user + password (also Music Assistant); only tokens are kept */
    private void signIn() {
        LinearLayout card = sheetCard(Lang.s("sign_in_title"));
        TextView hint = tv(this, Lang.s("sign_in_hint"), 15, skin.sub, REG); hint.setSingleLine(false); hint.setMaxLines(4); hint.setPadding(0, u(4), 0, u(10));
        card.addView(hint);
        android.widget.EditText addr = field(Lang.s("ha_address"), cfg.haUrl(), false);
        android.widget.EditText user = field(Lang.s("username"), cfg.haUser(), false);
        android.widget.EditText pass = field(Lang.s("password"), "", true);
        for (View f : new View[]{addr, user, pass}) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, u(56)); p.topMargin = u(8); card.addView(f, p); }
        android.widget.CheckBox music = new android.widget.CheckBox(this);
        music.setText(Lang.s("also_music")); music.setTextColor(skin.text); music.setChecked(true);
        music.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, uf(15));
        card.addView(music);
        TextView result = tv(this, "", 15, skin.sub, MED); result.setSingleLine(false); result.setMaxLines(3); result.setPadding(0, u(8), 0, 0);
        card.addView(result);
        View btns = buttons(new String[]{Lang.s("sign_in")}, i -> {
            String u = user.getText().toString().trim(), pw = pass.getText().toString(), a = addr.getText().toString().trim();
            PanelService s = PanelService.instance;
            if (u.isEmpty() || pw.isEmpty() || s == null) return;
            cfg.edit().putString("ha_url", a.equals("http://" + cfg.host()) || a.equals("http://" + cfg.host() + ":8123") ? "" : a).commit();
            result.setTextColor(skin.sub); result.setText(Lang.s("signing_in"));
            s.login(u, pw, music.isChecked() ? "both" : "home", () -> {
                String r = s.loginResult;
                boolean ok = r.contains("Home: signed in");
                result.setTextColor(ok ? skin.ok : skin.danger); result.setText(r);
                if (ok) h.postDelayed(this::closeSheet, 1800);
            });
            pass.setText("");
        });
        card.addView(btns);
        openSheet(card, null, true);
        user.requestFocus();
    }

    private android.widget.EditText field(String hint, String value, boolean secret) {
        android.widget.EditText e = new android.widget.EditText(this);
        e.setHint(hint); e.setText(value); e.setSingleLine(true);
        e.setTextColor(skin.text); e.setHintTextColor(skin.muted);
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, uf(18));
        e.setPadding(u(16), 0, u(16), 0);
        GradientDrawable g = new GradientDrawable(); g.setColor(skin.dark ? 0xFF2A2D33 : 0xFFF1F3F6); g.setCornerRadius(uf(14)); e.setBackground(g);
        e.setInputType(secret ? android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                : android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        return e;
    }

    private ScrollView scroll(View v) {
        ScrollView s = new ScrollView(this); s.setVerticalScrollBarEnabled(false); s.setOverScrollMode(View.OVER_SCROLL_NEVER);
        s.setClipToPadding(false); s.addView(v); return s;
    }
    private TextView emptyText(String key) { TextView t = tv(this, Lang.s(key), 18, skin.sub, REG); t.setGravity(Gravity.CENTER); t.setSingleLine(false); return t; }
    private boolean haMissing() { DashHub d = hub(); return d == null || d.ha == null || (!d.ha.connected && d.dash.tiles.isEmpty()); }
    /** an empty page: the sign-in card (centred) while Home Assistant is not connected, else a centred line */
    private void showEmpty(String key) {
        if (haMissing()) {
            View c = setupCard();
            content.addView(c, new FrameLayout.LayoutParams(Math.min(u(680), content.getWidth() > 0 ? content.getWidth() : u(680)), -2, Gravity.CENTER));
        } else content.addView(emptyText(key), new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
    }

    private void buildRooms() {
        Dash d = dash();
        if (d.rooms.isEmpty()) { showEmpty("no_devices"); return; }
        int cols = wide() ? 3 : 2;
        Flow f = new Flow(this, cols, rowH(180), Kit.compact ? 10 : 14);
        for (Dash.Room r : d.rooms) {
            Tiles.RoomCard c = new Tiles.RoomCard(this, d, r, this, () -> { roomId = r.id; showPage(ROOM); }).onEdit(() -> withPin(Cfg.OWNER, () -> editRoom(r)));
            roomCards.add(c);
            f.addView(c, new Flow.Span(1));
        }
        content.addView(scroll(f));
    }

    private void buildRoom() {
        Dash d = dash(); Dash.Room r = d.byId.get(roomId);
        if (r == null) { showPage(ROOMS); return; }
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(this); bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout back = chip(this, Glyph.BACK, Lang.s("rooms"), skin.chip, skin.chipText, 44);
        back.setOnClickListener(v -> showPage(ROOMS));
        bar.addView(back, new LinearLayout.LayoutParams(-2, u(44)));
        col.addView(bar, new LinearLayout.LayoutParams(-1, u(44)));
        int cols = cols(wide() ? 4 : 3);
        Flow f = new Flow(this, cols, rowH(210), Kit.compact ? 10 : 14);
        for (Dash.Tile c : r.cameras) f.addView(cameraCard(c), new Flow.Span(2));
        for (Dash.Tile t : r.tiles) f.addView(tile(t), new Flow.Span(t.kind.equals(Dash.CLIMATE) && cols >= 4 ? 1 : 1));
        if (r.tiles.isEmpty() && r.cameras.isEmpty()) {          // a room with sensors only (shown since 0.24): what they say
            Ha a = ha(); String t = Dash.roomTemp(a, r), hu = Dash.firstValue(a, r.hums);
            List<String> z = concat(concat(r.openings, r.safety), r.motions);
            if (!t.isEmpty()) col.addView(line(Lang.s("temperature") + "  ·  " + t + "°"));
            if (!hu.isEmpty()) col.addView(line(Lang.s("humidity") + "  ·  " + hu + "%"));
            if (!z.isEmpty()) { Flow zf = new Flow(this, cols, rowH(210), Kit.compact ? 10 : 14); zf.addView(zone(r.name, z, a), new Flow.Span(1)); LinearLayout.LayoutParams zp = new LinearLayout.LayoutParams(-1, -2); zp.topMargin = u(14); col.addView(zf, zp); }
            if (!t.isEmpty() || !hu.isEmpty() || !z.isEmpty()) { content.addView(scroll(col)); return; }
        }
        if (r.tiles.isEmpty() && r.cameras.isEmpty()) { col.addView(emptyText("no_devices"), new LinearLayout.LayoutParams(-1, -1)); content.addView(col); return; }
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, 0, 1); fp.topMargin = u(14);
        col.addView(scroll(f), fp);
        content.addView(col);
    }

    private void buildScenes() {
        Dash d = dash();
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        boolean hasMine = false;
        if (d.mine != null) for (Dash.Tile t : d.scenes) if (d.mine.id.equals(t.area)) hasMine = true;
        boolean all = scenesAll || !hasMine;
        if (hasMine) {
            LinearLayout bar = new LinearLayout(this);
            LinearLayout a = chip(this, 0, Lang.s("this_room"), !all ? skin.text : skin.chip, !all ? (skin.dark ? 0xFF17191E : 0xFFFFFFFF) : skin.chipText, 44);
            LinearLayout b = chip(this, 0, Lang.s("whole_home"), all ? skin.text : skin.chip, all ? (skin.dark ? 0xFF17191E : 0xFFFFFFFF) : skin.chipText, 44);
            a.setOnClickListener(v -> { scenesAll = false; showPage(SCENES); }); b.setOnClickListener(v -> { scenesAll = true; showPage(SCENES); });
            bar.addView(a, new LinearLayout.LayoutParams(-2, u(44)));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, u(44)); bp.setMarginStart(u(10)); bar.addView(b, bp);
            col.addView(bar, new LinearLayout.LayoutParams(-1, u(44)));
        }
        Flow f = new Flow(this, cols(wide() ? 4 : 3), rowH(200), Kit.compact ? 10 : 14);
        int n = 0;
        for (Dash.Tile t : d.scenes) if (all || d.mine.id.equals(t.area)) { f.addView(tile(t), new Flow.Span(1)); n++; }
        if (n == 0) { showEmpty("no_scenes"); return; }
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, 0, 1); if (hasMine) fp.topMargin = u(14);
        col.addView(scroll(f), fp);
        content.addView(col);
    }

    private void buildClimate() {
        Dash d = dash(); Ha a = ha();
        int cols = cols(wide() ? 4 : 3);
        Flow f = new Flow(this, cols, rowH(210), Kit.compact ? 10 : 14);
        for (Dash.Tile t : d.climate) f.addView(tile(t), new Flow.Span(1));
        for (Dash.Room r : d.rooms) {
            if (r.temps.isEmpty() && r.hums.isEmpty()) continue;
            String title = r.name.isEmpty() ? Lang.s("other") : r.name;
            Tiles.InfoTile it = new Tiles.InfoTile(this, Glyph.THERMO, title, () -> {
                String t = Dash.firstValue(a, r.temps), hu = Dash.firstValue(a, r.hums);
                String s = "";
                try { if (!t.isEmpty()) s = Tiles.num(Double.parseDouble(t)) + "°"; } catch (Exception ignored) { }
                try { if (!hu.isEmpty()) s += (s.isEmpty() ? "" : "  ") + Tiles.num(Double.parseDouble(hu)) + "%"; } catch (Exception ignored) { }
                return s.isEmpty() ? "—" : s;
            }, null);
            for (String id : r.temps) track(id, it);
            for (String id : r.hums) track(id, it);
            f.addView(it, new Flow.Span(1));
        }
        content.addView(scroll(f));
    }

    /**
     * Security (0.14): like an alarm keypad – the alarm system on top (state + Arm away / home / night / Disarm, code pad
     * when Home Assistant asks for one), then ALERTS (open doors/windows, smoke, gas, leak), LOCKS, and one line per AREA
     * with its doors, windows, motion and smoke sensors. Garage doors and gate relays are on the Door page.
     */
    private void buildSecurity() {
        Dash d = dash(); Ha a = ha();
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        List<Dash.Tile> alarms = new ArrayList<>(), locks = new ArrayList<>();
        for (Dash.Tile t : d.security) { if (t.kind.equals(Dash.ALARM)) alarms.add(t); else if (t.kind.equals(Dash.LOCK)) locks.add(t); }
        // alarm system(s)
        if (alarms.isEmpty()) col.addView(alarmBar(null, a, d), new LinearLayout.LayoutParams(-1, -2));
        for (Dash.Tile t : alarms) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); if (col.getChildCount() > 0) p.topMargin = u(12); col.addView(alarmBar(t, a, d), p); }
        // alerts now
        List<String> alerts = new ArrayList<>();
        for (String id : new java.util.LinkedHashSet<>(concat(d.safety, d.openings))) if ("on".equals(a.stateOf(id))) alerts.add(id);
        col.addView(label(Lang.s("alerts")));
        if (alerts.isEmpty()) col.addView(line(Lang.s("all_quiet")));
        else {
            Flow f = new Flow(this, cols(wide() ? 4 : 3), Kit.compact ? 96 : 120, Kit.compact ? 10 : 14);
            for (String id : alerts) {
                String dc = a.attrs(id).optString("device_class");
                boolean safety = Dash.isSafety(dc);
                Tiles.InfoTile it = new Tiles.InfoTile(this, safety ? Glyph.ALERT : Glyph.DOOR, nameOf(a, id),
                        () -> Lang.s(safety ? "alarm_chip" : "open"), () -> "on".equals(a.stateOf(id)));
                track(id, it); f.addView(it, new Flow.Span(1));
            }
            col.addView(f);
        }
        // locks
        if (!locks.isEmpty()) {
            col.addView(label(Lang.s("locks")));
            Flow f = new Flow(this, cols(wide() ? 4 : 3), rowH(170), Kit.compact ? 10 : 14);
            for (Dash.Tile t : locks) f.addView(tile(t), new Flow.Span(1));
            col.addView(f);
        }
        // areas
        List<Dash.Room> zones = new ArrayList<>();
        for (Dash.Room r : d.rooms) if (!r.openings.isEmpty() || !r.motions.isEmpty() || !r.safety.isEmpty()) zones.add(r);
        List<String> other = new ArrayList<>();
        for (String id : concat(d.safety, d.openings)) { boolean inRoom = false; for (Dash.Room r : zones) if (r.openings.contains(id) || r.safety.contains(id)) inRoom = true; if (!inRoom && !other.contains(id)) other.add(id); }
        if (!zones.isEmpty() || !other.isEmpty()) {
            col.addView(label(Lang.s("areas")));
            Flow f = new Flow(this, cols(wide() ? 2 : 1), Kit.compact ? 84 : 92, Kit.compact ? 10 : 12);
            for (Dash.Room r : zones) f.addView(zone(r.name.isEmpty() ? Lang.s("other") : r.name, concat(concat(r.openings, r.safety), r.motions), a), new Flow.Span(1));
            if (!other.isEmpty()) f.addView(zone(Lang.s("other"), other, a), new Flow.Span(1));
            col.addView(f);
        }
        content.addView(scroll(col));
    }
    private static List<String> concat(List<String> x, List<String> y) { List<String> l = new ArrayList<>(x); for (String s : y) if (!l.contains(s)) l.add(s); return l; }

    /** one area: "3 doors closed · motion" – red when something is open or alarming; tap = its sensors */
    private View zone(String name, List<String> ids, Ha a) {
        Tiles.ZoneTile z = new Tiles.ZoneTile(this, name, () -> {
            int doors = 0, open = 0, alarm = 0, motion = 0, safety = 0;
            for (String id : ids) {
                String dc = a.attrs(id).optString("device_class"); boolean on = "on".equals(a.stateOf(id));
                if (Dash.isMotion(dc)) { if (on) motion++; }
                else if (Dash.isSafety(dc)) { safety++; if (on) alarm++; }
                else { doors++; if (on) open++; }
            }
            StringBuilder sb = new StringBuilder();
            if (alarm > 0) sb.append(Lang.s("alarm_chip"));
            if (doors > 0) sb.append(sb.length() > 0 ? " · " : "").append(open > 0 ? Lang.f("n_open", open) + " / " + doors : Lang.f("n_closed", doors));
            if (motion > 0) sb.append(sb.length() > 0 ? " · " : "").append(Lang.s("detected"));
            if (safety > 0 && alarm == 0) sb.append(sb.length() > 0 ? " · " : "").append(Lang.s("smoke_ok"));
            return new Object[]{sb.toString(), alarm > 0 || open > 0};
        });
        for (String id : ids) track(id, z);
        z.setOnClickListener(v -> {
            LinearLayout card = sheetCard(name);
            for (String id : ids) {
                String dc = a.attrs(id).optString("device_class"); boolean on = "on".equals(a.stateOf(id));
                String st = Dash.isMotion(dc) ? Lang.s(on ? "detected" : "clear") : Dash.isSafety(dc) ? Lang.s(on ? "alarm_chip" : "ok") : Lang.s(on ? "open" : "closed");
                TextView t = line(nameOf(a, id) + "  ·  " + st);
                if (on && !Dash.isMotion(dc)) t.setTextColor(skin.danger);
                card.addView(t);
            }
            openSheet(card, null);
        });
        return z;
    }

    /** alarm system bar: state + the arm/disarm buttons the alarm supports; t = null → summary only (no alarm in HA) */
    private View alarmBar(Dash.Tile t, Ha a, Dash d) {
        LinearLayout bar = new LinearLayout(this); bar.setOrientation(LinearLayout.VERTICAL);
        String st = t == null ? "" : a.stateOf(t.id);
        boolean armed = st.startsWith("armed"), alarm = st.equals("triggered"), busy = st.equals("arming") || st.equals("pending");
        int bg = alarm ? skin.dangerBg : armed ? (skin.dark ? 0xFF173A2A : 0xFFDDF3E6) : skin.card0;
        GradientDrawable g = new GradientDrawable(); g.setColor(bg); g.setCornerRadius(uf(26)); bar.setBackground(g);
        bar.setPadding(u(Kit.compact ? 16 : 24), u(Kit.compact ? 14 : 20), u(Kit.compact ? 16 : 24), u(Kit.compact ? 14 : 20));
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        int fg = alarm ? skin.danger : armed ? (skin.dark ? 0xFF7FD45A : 0xFF2E7D4F) : skin.text;
        top.addView(new Glyph.V(this, Glyph.SHIELD, fg), new LinearLayout.LayoutParams(u(Kit.compact ? 34 : 44), u(Kit.compact ? 34 : 44)));
        LinearLayout txt = new LinearLayout(this); txt.setOrientation(LinearLayout.VERTICAL); txt.setPaddingRelative(u(14), 0, 0, 0);
        int openNow = 0; for (String id : d.openings) if ("on".equals(a.stateOf(id))) openNow++;
        String head = t == null ? (openNow > 0 ? Lang.f("n_open", openNow) : Lang.s("all_quiet")) : Lang.state(st).toUpperCase(Lang.locale());
        txt.addView(tv(this, head, Kit.compact ? 22 : 28, fg, MED));
        String sub = t == null ? Lang.s("no_alarm") : t.name + (openNow > 0 ? " · " + Lang.f("n_open", openNow) : "");
        TextView sv = tv(this, sub, 14, skin.sub, REG); sv.setSingleLine(false); txt.addView(sv);
        top.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(top);
        if (t != null) {
            JSONObject at = a.attrs(t.id);
            int sf = at.optInt("supported_features", 3);
            List<String> labels = new ArrayList<>(), svc = new ArrayList<>();
            if (armed || alarm || busy) { labels.add(Lang.s("disarm")); svc.add("alarm_disarm"); }
            else {
                if ((sf & 2) != 0) { labels.add(Lang.s("arm_away")); svc.add("alarm_arm_away"); }
                if ((sf & 1) != 0) { labels.add(Lang.s("arm_home")); svc.add("alarm_arm_home"); }
                if ((sf & 4) != 0) { labels.add(Lang.s("arm_night")); svc.add("alarm_arm_night"); }
            }
            if (!labels.isEmpty()) bar.addView(buttons(labels.toArray(new String[0]), i -> alarmCmd(t, svc.get(i))));
        }
        return bar;
    }
    /** arm / disarm; asks for the alarm's code when Home Assistant wants one */
    private void alarmCmd(Dash.Tile t, String service) {
        Ha a = ha(); JSONObject at = a.attrs(t.id);
        boolean needCode = !at.isNull("code_format") && at.has("code_format") && (service.equals("alarm_disarm") || at.optBoolean("code_arm_required", true));
        java.util.function.Consumer<String> run = code -> {
            JSONObject data = new JSONObject();
            try { if (code != null && !code.isEmpty()) data.put("code", code); } catch (Exception ignored) { }
            a.call("alarm_control_panel", service, t.id, data);
            Log.i("security: " + service + " " + t.id);
        };
        if (!needCode) { withPin(Cfg.OWNER, () -> run.accept(null)); return; }
        keypad(Lang.s("alarm_code"), code -> !code.isEmpty(), run);
    }

    // =================================================================================== apps (0.14)
    /** vendor / system apps hidden by default (by label, case-insensitive); the owner can show them again */
    private static final java.util.Set<String> HIDE_BY_DEFAULT = new java.util.HashSet<>(java.util.Arrays.asList(
            "factory test", "upgrade", "jdsmart", "jdskin", "bmlauncher", "apps", "smart gateway", "smart access", "ais",
            "controlx bridge", "airplay server", "family album"));
    private boolean showHiddenApps;
    private java.util.Set<String> appSet(String key) { return new java.util.HashSet<>(cfg.prefs().getStringSet(key, new java.util.HashSet<>())); }
    private boolean appHidden(String pkg, String label) {
        if (appSet("apps_hidden").contains(pkg)) return true;
        return HIDE_BY_DEFAULT.contains(label.trim().toLowerCase(java.util.Locale.ROOT)) && !appSet("apps_shown").contains(pkg);
    }
    /** AJ-only mode: apps that came with the panel are hidden too (YouTube and Chrome stay; "Show app" brings one back) */
    private boolean stockApp(String pkg, ResolveInfo r) {
        return AjOnly.on(this) && (r.activityInfo.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                && !pkg.contains("youtube") && !pkg.equals("com.android.chrome") && !appSet("apps_shown").contains(pkg);
    }
    private void setAppHidden(String pkg, boolean hide) {
        java.util.Set<String> h = appSet("apps_hidden"), sh = appSet("apps_shown");
        if (hide) { h.add(pkg); sh.remove(pkg); } else { h.remove(pkg); sh.add(pkg); }
        cfg.prefs().edit().putStringSet("apps_hidden", h).putStringSet("apps_shown", sh).apply();
    }

    private void buildApps() {
        List<ResolveInfo> l = Nav.launchable(this);
        if (l.isEmpty()) { content.addView(emptyText("no_apps"), new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)); return; }
        PackageManager pm = getPackageManager();
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        Flow f = new Flow(this, wide() ? 5 : 3, Kit.compact ? 130 : 190, Kit.compact ? 10 : 14);
        int hiddenN = 0;
        for (ResolveInfo r : l) {
            String pkg = r.activityInfo.packageName, cls = r.activityInfo.name, label = String.valueOf(r.loadLabel(pm));
            boolean hidden = appHidden(pkg, label) || stockApp(pkg, r);
            if (hidden) hiddenN++;
            if (hidden && !showHiddenApps) continue;
            Runnable open = () -> {
                try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(pkg, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                catch (Exception e) { Log.i("apps: cannot open " + pkg + ": " + e.getMessage()); }
            };
            boolean system = (r.activityInfo.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
            f.addView(new Tiles.AppTile(this, r.loadIcon(pm), label, open).more(() -> appMenu(pkg, label, hidden, system, open), hidden), new Flow.Span(1));
        }
        // "Show hidden apps (n)" behind the owner PIN
        if (hiddenN > 0 || showHiddenApps) {
            LinearLayout bar = new LinearLayout(this);
            LinearLayout ch = chip(this, Glyph.APPS, showHiddenApps ? Lang.s("hide_hidden") : Lang.f("show_hidden", hiddenN), skin.chip, skin.chipText, 44);
            ch.setOnClickListener(v -> { if (showHiddenApps) { showHiddenApps = false; showPage(APPS); } else withPin(Cfg.OWNER, () -> { showHiddenApps = true; showPage(APPS); }); });
            bar.addView(ch, new LinearLayout.LayoutParams(-2, u(44)));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, u(44)); bp.bottomMargin = u(14);
            col.addView(bar, bp);
        }
        col.addView(f);
        content.addView(scroll(col));
    }

    /** long press on an app: Open · Hide/Show · App info · Uninstall (owner PIN for all but Open) */
    private void appMenu(String pkg, String label, boolean hidden, boolean system, Runnable open) {
        LinearLayout card = sheetCard(label);
        List<String> labels = new ArrayList<>(); List<Runnable> acts = new ArrayList<>();
        labels.add(Lang.s("open_app")); acts.add(() -> { closeSheet(); open.run(); });
        labels.add(Lang.s(hidden ? "show_app" : "hide_app")); acts.add(() -> withPin(Cfg.OWNER, () -> { setAppHidden(pkg, !hidden); closeSheet(); showPage(APPS); }));
        labels.add(Lang.s("app_info")); acts.add(() -> withPin(Cfg.OWNER, () -> {
            closeSheet();
            try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception e) { Log.i("apps: no app info screen: " + e.getMessage()); }
        }));
        if (!system) { labels.add(Lang.s("uninstall")); acts.add(() -> withPin(Cfg.OWNER, () -> {
            closeSheet();
            try { startActivity(new Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception e) { Log.i("apps: cannot uninstall " + pkg + ": " + e.getMessage()); }
        })); }
        for (int i = 0; i < labels.size(); i += 2) {
            String[] row = labels.subList(i, Math.min(i + 2, labels.size())).toArray(new String[0]);
            final int base = i;
            card.addView(buttons(row, k -> acts.get(base + k).run()));
        }
        if (system) { TextView t = tv(this, Lang.s("system_app"), 14, skin.sub, REG); t.setPadding(0, u(14), 0, 0); t.setSingleLine(false); card.addView(t); }
        openSheet(card, null);
    }

    private void openMusic() { startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); }
    private void musicCmd(String c) {
        PanelService s = PanelService.instance; if (s == null) return;
        if (c.equals("play_pause")) s.playPause(); else s.groupCmd(c);
    }

    // =================================================================================== cameras (C12) + door station (C13)
    private View cameraCard(Dash.Tile c) {
        Media.Still v = new Media.Still(this, this, "/api/camera_proxy/" + c.id, c.name, 5_000).liveDot(false);
        v.setOnClickListener(x -> openLive(c.id, c.name));
        return v;
    }

    private void buildCameras() {
        Dash d = dash();
        if (d.cameras.isEmpty()) { showEmpty("no_cameras"); return; }
        int cols = d.cameras.size() == 1 || Kit.compact ? 1 : wide() ? 3 : 2;
        Flow f = new Flow(this, cols, Kit.compact ? 250 : d.cameras.size() == 1 ? 560 : cols == 3 ? 230 : 260, Kit.compact ? 10 : 14);
        for (Dash.Tile c : d.cameras) f.addView(cameraCard(c), new Flow.Span(1));
        content.addView(scroll(f));
    }

    /** full-screen live picture of one HA camera (MJPEG through camera_proxy_stream, with this panel's token) */
    private void openLive(String camera, String title) {
        overlay.removeAllViews();
        FrameLayout full = new FrameLayout(this);
        full.setBackgroundColor(0xFF000000); full.setClickable(true);
        full.addView(new Media.Live(this, this, camera), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout bar = new LinearLayout(this); bar.setGravity(Gravity.CENTER_VERTICAL); bar.setPadding(u(28), u(20), u(28), 0);
        TextView t = tv(this, title, 22, 0xFFFFFFFF, MED); t.setShadowLayer(uf(6), 0, 0, 0xAA000000);
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout x = roundBtn(Glyph.CLOSE); x.setOnClickListener(v -> closeSheet());
        bar.addView(x, new LinearLayout.LayoutParams(u(56), u(56)));
        full.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        overlay.addView(full, new FrameLayout.LayoutParams(-1, -1));
        sheetRefresh = null;
    }

    private void buildDoor() {
        Ha a = ha(); Dash d = dash();
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        boolean any = false;
        // gates and garage doors (0.14: moved here from Security)
        List<Dash.Tile> gates = gates(d);
        if (!gates.isEmpty()) {
            any = true;
            col.addView(label(Lang.s("gates")));
            Flow gf = new Flow(this, cols(wide() ? 4 : 3), rowH(190), Kit.compact ? 10 : 14);
            for (Dash.Tile t : gates) gf.addView(tile(t), new Flow.Span(1));
            col.addView(gf);
        }
        if (a.state(Dash.DOORBELL) != null && d.feat.doorStation) {
            any = true;
            JSONObject at = a.attrs(Dash.DOORBELL);
            DashHub hub = hub(); DoorApi api = hub == null ? null : hub.door;
            // the door station itself: picture any time, tap = live view + talk (before 0.14 only when it rang)
            JSONArray stations = api == null || !api.available || api.info == null || !api.allows("door_station") ? null : api.info.optJSONArray("stations");
            if (stations != null && stations.length() > 0) {
                col.addView(label(Lang.s("door_station")));
                Flow sf = new Flow(this, cols(wide() ? 3 : 2), rowH(220), Kit.compact ? 10 : 14);
                for (int i = 0; i < stations.length(); i++) {
                    JSONObject stn = stations.optJSONObject(i); if (stn == null) continue;
                    String sid = stn.optString("id"), sname = stn.optString("name", Lang.s("doorbell"));
                    boolean last = api.lastEventOnly(sid);     // a stored picture: say so, and don't ask for it every 5 s
                    Media.Still v = new Media.Still(this, this, "door:" + sid, sname + "  ·  " + Lang.s(last ? "last_visitor" : "view_talk"), last ? 0 : 5000).from(() -> api.doorSnapshot(sid));
                    if (last) v.liveDot(false);
                    v.setOnClickListener(x -> CallActivity.view(this, sid, sname));
                    sf.addView(v, new Flow.Span(1));
                }
                col.addView(sf);
            }
            JSONArray doors = at.optJSONArray("doors");
            List<String> names = new ArrayList<>(); List<int[]> nums = new ArrayList<>(); List<String> btns = new ArrayList<>();
            for (int i = 0; doors != null && i < doors.length(); i++) {
                JSONObject dr = doors.optJSONObject(i); if (dr == null) continue;
                int n = dr.optInt("door", 1);
                if (!d.feat.mayOpen(n) || !CallActivity.apiAllowsDoor(api, n)) continue;
                names.add(dr.optString("name", "Door " + n)); nums.add(new int[]{n}); btns.add(dr.optString("button"));
            }
            if (!names.isEmpty()) {
                col.addView(label(Lang.s("doors")));
                String[] lab = new String[names.size()]; for (int i = 0; i < lab.length; i++) lab[i] = Lang.fs("open_door", names.get(i));
                TextView res = tv(this, "", 15, skin.sub, MED);
                View row = buttons(lab, i -> withPin(Cfg.OWNER, () -> {
                    res.setTextColor(skin.sub); res.setText(Lang.s("connecting"));
                    CallActivity.openDoor(nums.get(i)[0], btns.get(i), ok -> { res.setTextColor(ok ? skin.ok : skin.danger); res.setText(ok ? Lang.fs("door_opened", names.get(i)) : Lang.s("door_failed")); });
                }));
                row.setPadding(0, 0, 0, 0);
                col.addView(row, new LinearLayout.LayoutParams(-1, -2));
                res.setPadding(0, u(10), 0, 0);
                col.addView(res);
            }
            col.addView(label(Lang.s("last_visitors")));
            JSONArray lv = at.optJSONArray("last_visitors");
            if (lv == null || lv.length() == 0) col.addView(line(Lang.s("no_visitors")));
            else {
                Flow f = new Flow(this, cols(wide() ? 4 : 3), rowH(190), Kit.compact ? 10 : 14);
                for (int i = 0; i < lv.length() && i < 12; i++) {
                    JSONObject v = lv.optJSONObject(i); if (v == null) continue;
                    String when = ago(v.optString("at"));
                    String tl = v.optString("station", Lang.s("doorbell")) + (when.isEmpty() ? "" : " · " + when);
                    f.addView(new Media.Still(this, this, v.optString("snapshot"), tl, 0), new Flow.Span(1));
                }
                col.addView(f);
            }
        }
        any |= intercomSection(col);
        if (!any) { showEmpty("no_devices"); return; }
        content.addView(scroll(col));
    }
    /** gates, garage doors, door relays of the allowed rooms (Dash kind GATE) */
    static List<Dash.Tile> gates(Dash d) { List<Dash.Tile> l = new ArrayList<>(); for (Dash.Tile t : d.security) if (t.kind.equals(Dash.GATE)) l.add(t); return l; }
    /** other AJ panels (intercom displays) this panel may call – Intercom 1.10 panel route, Room Access "intercom" */
    private long displaysAt;
    private boolean intercomSection(LinearLayout col) {
        DashHub hub = hub(); DoorApi api = hub == null ? null : hub.door;
        if (api == null || !api.available || !dash().feat.intercom || !api.allows("intercom")) return false;
        if (System.currentTimeMillis() - displaysAt > 15_000) {
            displaysAt = System.currentTimeMillis();
            new Thread(() -> { api.refreshDisplays(); h.post(() -> { if (page == DOOR && overlay.getChildCount() == 0) showPage(DOOR); }); }, "displays").start();
        }
        col.addView(label(Lang.s("panels")));
        JSONArray ds = api.displays;
        int n = 0;
        for (int i = 0; ds != null && i < ds.length(); i++) {
            JSONObject d = ds.optJSONObject(i);
            if (d == null || !d.optBoolean("can_call", true)) continue;
            n++;
            String id = d.optString("id"), name = d.optString("name", id), room = d.optString("room", ""), st = d.optString("status", "available");
            LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(u(18), u(10), u(10), u(10));
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{skin.card0, skin.card1}); bg.setCornerRadius(uf(20)); row.setBackground(bg);
            row.addView(new Glyph.V(this, Glyph.INTERCOM, skin.sub), new LinearLayout.LayoutParams(u(28), u(28)));
            LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL); tx.setPaddingRelative(u(14), 0, 0, 0);
            tx.addView(tv(this, name, 18, skin.text, MED));
            String sub = (room.isEmpty() || room.equals(name) ? "" : room + " · ") + Lang.s(st.equals("busy") ? "busy" : st.equals("dnd") ? "dnd" : "available");
            tx.addView(tv(this, sub, 14, st.equals("available") ? skin.sub : skin.danger, REG));
            row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            if ("available".equals(st)) {
                LinearLayout c = chip(this, Glyph.PHONE, Lang.s("call"), skin.okBg, skin.ok, 46);
                c.setOnClickListener(v -> CallActivity.callOut(this, id, name));
                row.addView(c, new LinearLayout.LayoutParams(-2, u(46)));
            }
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, u(76)); rp.bottomMargin = u(10);
            col.addView(row, rp);
        }
        if (n == 0) col.addView(line(Lang.s("no_displays")));
        return true;
    }

    /** "5 min ago" for an ISO time from Home Assistant */
    private static String ago(String iso) {
        try {
            long t = CallActivity.parseIso(iso).getTime(), d = (System.currentTimeMillis() - t) / 60_000;
            if (d < 1) return Lang.s("just_now");
            if (d < 60) return Lang.f("min_ago", (int) d);
            if (d < 24 * 60) return Lang.f("h_ago", (int) (d / 60));
            return new SimpleDateFormat("d MMM HH:mm", Lang.locale()).format(new Date(t));
        } catch (Exception e) { return ""; }
    }

    // =================================================================================== notifications (bell, C14)
    /** one line of the bell list */
    private static final class Note {
        final long at; final int glyph; final String title, text; final boolean alarm;
        Note(long at, int glyph, String title, String text, boolean alarm) { this.at = at; this.glyph = glyph; this.title = title; this.text = text; this.alarm = alarm; }
    }
    private List<Note> notes() {
        Ha a = ha(); Dash d = dash();
        List<Note> l = new ArrayList<>();
        for (String id : d.alarmsNow(a)) l.add(new Note(System.currentTimeMillis(), Glyph.ALERT, Lang.s("alarm_chip"), nameOf(a, id), true));
        for (JSONObject n : a.notes.values()) {
            long t = 0; try { t = CallActivity.parseIso(n.optString("created_at")).getTime(); } catch (Exception ignored) { }
            l.add(new Note(t, Glyph.BELL, plain(n.optString("title", "")), plain(n.optString("message", "")), false));
        }
        if (d.feat.doorStation) {
            JSONArray lv = a.attrs(Dash.DOORBELL).optJSONArray("last_visitors");
            for (int i = 0; lv != null && i < lv.length() && i < 10; i++) {
                JSONObject v = lv.optJSONObject(i); if (v == null) continue;
                long t = 0; try { t = CallActivity.parseIso(v.optString("at")).getTime(); } catch (Exception ignored) { }
                l.add(new Note(t, Glyph.INTERCOM, Lang.s("doorbell"), v.optString("station", ""), false));
            }
        }
        java.util.Collections.sort(l, (x, y) -> x.alarm != y.alarm ? (x.alarm ? -1 : 1) : Long.compare(y.at, x.at));
        return l.size() > 50 ? l.subList(0, 50) : l;
    }
    private int unreadNotes() {
        long seen = cfg.prefs().getLong("notes_seen", 0); int n = 0;
        for (Note x : notes()) if (x.alarm || x.at > seen) n++;
        return n;
    }
    /** HA notification text is Markdown – show it plain */
    private static String plain(String s) {
        return s.replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1").replaceAll("[*_`#>]+", "").replaceAll("\\s+", " ").trim();
    }
    private void notesSheet() {
        LinearLayout card = sheetCard(Lang.s("notifications"));
        List<Note> l = notes();
        long seen = cfg.prefs().getLong("notes_seen", 0);
        LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        if (l.isEmpty()) list.addView(line(Lang.s("no_notifications")));
        for (Note n : l) {
            LinearLayout row = new LinearLayout(this); row.setPadding(0, u(12), 0, u(12));
            boolean fresh = n.alarm || n.at > seen;
            row.addView(new Glyph.V(this, n.glyph, n.alarm ? skin.danger : fresh ? skin.accent : skin.sub), new LinearLayout.LayoutParams(u(26), u(26)));
            LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL); tx.setPaddingRelative(u(14), 0, 0, 0);
            TextView t1 = tv(this, n.title.isEmpty() ? Lang.s("notifications") : n.title, 17, n.alarm ? skin.danger : skin.text, fresh ? MED : REG);
            t1.setSingleLine(false); t1.setMaxLines(2); tx.addView(t1);
            if (!n.text.isEmpty()) { TextView t2 = tv(this, n.text, 15, skin.sub, REG); t2.setSingleLine(false); t2.setMaxLines(3); tx.addView(t2); }
            if (n.at > 0 && !n.alarm) { TextView t3 = tv(this, ago(new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(new Date(n.at))), 13, skin.muted, REG); tx.addView(t3); }
            row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            list.addView(row);
        }
        ScrollView sv = scroll(list);
        card.addView(sv, new LinearLayout.LayoutParams(-1, Math.min(u(420), Math.max(u(80), l.size() * u(78)))));
        card.addView(buttons(new String[]{Lang.s("mark_read")}, i -> { cfg.edit().putLong("notes_seen", System.currentTimeMillis()).apply(); closeSheet(); updateHeader(); }));
        openSheet(card, null);
    }

    // =================================================================================== live updates
    @Override public void onDash(String what, String id) {
        if (content == null) return;
        switch (what) {
            case Ha.STATE: {
                if (saver != null && (dash().openings.contains(id) || dash().safety.contains(id))) saver.invalidate();   // night security view
                // security page: an alarm arming / a door opening changes the page's sections → rebuild it
                if (page == SECURITY && overlay.getChildCount() == 0 && (id.startsWith("alarm_control_panel.") || dash().openings.contains(id) || dash().safety.contains(id))) { showPage(SECURITY); return; }
                List<View> l = views.get(id);
                if (l != null) for (View v : l) { if (v instanceof Tiles.TileView) ((Tiles.TileView) v).refresh(); else v.invalidate(); }
                if (page == ROOMS) for (View v : roomCards) v.invalidate();
                if (sheetRefresh != null && sheetFor != null && sheetFor.equals(id)) sheetRefresh.run();
                if ("sun.sun".equals(id) && needsRebuild()) { build(); return; }
                if (id != null && headerCares(id)) updateHeaderSoon();
                if (id != null && id.equals(dash().weather) && clock != null) clock.invalidate();
                if (Dash.DOORBELL.equals(id)) { updateHeaderSoon(); if (page == DOOR && overlay.getChildCount() == 0) showPage(DOOR); }
                return;
            }
            case DashHub.REBUILT: case Ha.DATA:
                if (needsRebuild()) build();
                else { rebuildNav(); showPage(page); }
                return;
            case "door":
                if ("hello".equals(id) || "intercom_display_updated".equals(id)) rebuildNav();
                if (page == DOOR && overlay.getChildCount() == 0) showPage(DOOR);
                return;
            case Ha.EXTRA:
                if (clock != null) clock.invalidate();
                if (page == HOME && energy == null && ha().energyToday >= 0 && homeEnergy()) showPage(HOME);
                else if (energy != null) energy.invalidate();
                return;
            default: updateHeader();
        }
    }
    private void rebuildNav() {
        if (nav == null) return;
        LinearLayout n = buildNav();
        ViewGroupHelper.replace(nav, n);
        nav = n;
    }
    /** only states the header shows (lights on, open doors, alarms, room temperature) – not every power sensor */
    private boolean headerCares(String id) {
        Dash d = dash();
        if (id.startsWith("light.")) return true;
        if (d.openings.contains(id) || d.safety.contains(id)) return true;
        Dash.Room r = page == ROOM ? d.byId.get(roomId) : d.mine;
        return r != null && (r.temps.contains(id) || r.hums.contains(id));
    }
    private final Runnable headerLater = this::updateHeader;
    private void updateHeaderSoon() { h.removeCallbacks(headerLater); h.postDelayed(headerLater, 300); }

    @Override public void onUpdate(NowPlaying n, Bitmap a) {
        runOnUiThread(() -> {
            boolean changed = now == null || !now.key().equals(n.key()) || a != art;
            now = n; art = a;
            if (music != null && changed) music.set(n, a);
            if (changed && page == HOME) updateHeader();
            if (saver instanceof Saver) saver.invalidate();
        });
    }

    private int lastMinute = -1;
    private DashHub attached;
    private void onTick() {
        // the service (and with it the HA connection) may start after this screen: attach as soon as it exists
        DashHub hb = hub();
        if (hb != attached) { if (attached != null) attached.removeListener(this); attached = hb; if (hb != null) { hb.addListener(this); if (needsRebuild()) build(); else { rebuildNav(); showPage(page); } } }
        Calendar c = Calendar.getInstance();
        int m = c.get(Calendar.MINUTE);
        if (clock != null && c.get(Calendar.SECOND) % 10 == 0) clock.invalidate();
        if (m != lastMinute) {
            lastMinute = m;
            saverMinute();
            if (needsRebuild() && overlay.getChildCount() == 0 && saver == null) { build(); return; }
            Ha a = ha(); if (a != EMPTY) a.refreshExtras();
        }
        int idle = cfg.saverMin();
        if (idle > 0 && saver == null && overlay.getChildCount() == 0 && System.currentTimeMillis() - lastTouch > idle * 60_000L) showSaver();
    }

    // =================================================================================== actions + sheets
    @Override public void act(Dash.Tile t, String action, double value) {
        DashHub d = hub(); if (d == null) return;
        if (action.equals("unlock") && cfg.hasPin(Cfg.OWNER)) { withPin(Cfg.OWNER, () -> d.act(t, action, value)); return; }
        d.act(t, action, value);
    }

    private String sheetFor;
    @Override public void detail(Dash.Tile t) {
        Ha a = ha();
        LinearLayout card = sheetCard(t.name);
        sheetFor = t.id;
        JSONObject at = a.attrs(t.id);
        boolean un = Dash.unavailable(a, t);
        if (un) { card.addView(line(Lang.s("unavailable"))); openSheet(card, null); return; }
        Runnable refresh = null;
        switch (t.kind) {
            case Dash.DIMMER: case Dash.LIGHT: {
                if (t.kind.equals(Dash.DIMMER)) {
                    Kit.Fader f = new Kit.Fader(this, 0xFFFFB547, 0xFFFFE08A).on((v, done) -> { if (done) act(t, v == 0 ? "off" : "brightness", Math.max(1, v)); });
                    int b = "on".equals(a.stateOf(t.id)) ? Math.max(1, Tiles.pct(at, "brightness", 255)) : 0; f.set(b);
                    card.addView(label(Lang.s("brightness")));
                    card.addView(f, new LinearLayout.LayoutParams(-1, u(76)));
                    refresh = () -> f.set("on".equals(a.stateOf(t.id)) ? Math.max(1, Tiles.pct(a.attrs(t.id), "brightness", 255)) : 0);
                }
                card.addView(buttons(new String[]{Lang.s("on"), Lang.s("off")}, i -> act(t, i == 0 ? "on" : "off", 0)));
                // colour lights (0.16): colour bar + quick colours; white lights: warm ↔ cool
                if (Dash.hasColor(at)) {
                    card.addView(label(Lang.s("colour")));
                    card.addView(new Tiles.ColorBar(this, true, 0, 0, (v, done) -> { if (done) act(t, "hue", v); }), new LinearLayout.LayoutParams(-1, u(52)));
                    int[] hues = {0, 30, 55, 120, 185, 230, 280, 320};
                    LinearLayout sw = new LinearLayout(this); sw.setPadding(0, u(12), 0, 0);
                    for (int h : hues) {
                        View dot = new View(this);
                        GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(android.graphics.Color.HSVToColor(new float[]{h, 1f, 1f})); dot.setBackground(g);
                        dot.setClickable(true); Kit.pressable(dot); dot.setOnClickListener(v -> act(t, "hue", h));
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, u(40), 1); lp.setMargins(u(5), 0, u(5), 0);
                        sw.addView(dot, lp);
                    }
                    card.addView(sw, new LinearLayout.LayoutParams(-1, -2));
                }
                if (Dash.hasWhiteTemp(at)) {
                    int kMin = at.optInt("min_color_temp_kelvin", 2700), kMax = at.optInt("max_color_temp_kelvin", 6500);
                    card.addView(label(Lang.s("white")));
                    card.addView(new Tiles.ColorBar(this, false, kMin, kMax, (v, done) -> { if (done) act(t, "kelvin", v); }), new LinearLayout.LayoutParams(-1, u(52)));
                }
                break;
            }
            case Dash.COVER: {
                if ((at.optInt("supported_features") & 4) != 0) {
                    Kit.Fader f = new Kit.Fader(this, 0xFF2CB8C8, 0xFF7FE6D2).on((v, done) -> { if (done) act(t, "position", v); });
                    f.set(at.optInt("current_position", 0));
                    card.addView(label(Lang.s("position")));
                    card.addView(f, new LinearLayout.LayoutParams(-1, u(76)));
                    refresh = () -> f.set(a.attrs(t.id).optInt("current_position", 0));
                }
                View cb = buttons(new String[]{Lang.s("open_cmd"), Lang.s("stop"), Lang.s("close_cmd")}, i -> { if (Dash.coverAllowed(ha(), t)[i]) act(t, i == 0 ? "open" : i == 1 ? "stop" : "close", 0); });
                card.addView(cb);
                // open / stop / close only when they make sense (0.16.1): greyed otherwise, updated live
                Runnable grey = () -> { boolean[] ok = Dash.coverAllowed(ha(), t); for (int i = 0; i < 3 && i < ((LinearLayout) cb).getChildCount(); i++) ((LinearLayout) cb).getChildAt(i).setAlpha(ok[i] ? 1f : 0.35f); };
                grey.run();
                Runnable prev = refresh;
                refresh = () -> { if (prev != null) prev.run(); grey.run(); };
                break;
            }
            case Dash.CLIMATE: case Dash.HEATER: {
                TextView big = tv(this, "", 72, skin.text, LIGHT); big.setGravity(Gravity.CENTER);
                Runnable show = () -> { double tt = a.attrs(t.id).optDouble("temperature", Double.NaN); big.setText(Double.isNaN(tt) ? Lang.state(a.stateOf(t.id)) : Tiles.num(tt) + "°"); };
                show.run(); refresh = show;
                LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER);
                FrameLayout minus = roundBtn(Glyph.MINUS), plus = roundBtn(Glyph.PLUS);
                minus.setOnClickListener(v -> step(t, -1)); plus.setOnClickListener(v -> step(t, 1));
                row.addView(minus, new LinearLayout.LayoutParams(u(64), u(64)));
                row.addView(big, new LinearLayout.LayoutParams(u(220), -2));
                row.addView(plus, new LinearLayout.LayoutParams(u(64), u(64)));
                card.addView(row, new LinearLayout.LayoutParams(-1, u(110)));
                JSONArray modes = at.optJSONArray("hvac_modes");
                if (modes != null && modes.length() > 0) {
                    card.addView(label(Lang.s("mode")));
                    String[] ms = new String[modes.length()]; String[] lab = new String[ms.length];
                    for (int i = 0; i < ms.length; i++) { ms[i] = modes.optString(i); lab[i] = Lang.state(ms[i].equals("heat_cool") ? "auto" : ms[i]); }
                    card.addView(buttons(lab, i -> act(t, "hvac:" + ms[i], 0)));
                }
                break;
            }
            case Dash.LOCK:
                card.addView(line(Lang.state(a.stateOf(t.id))));
                card.addView(buttons(new String[]{Lang.s("lock_cmd"), Lang.s("unlock_cmd")}, i -> { closeSheet(); act(t, i == 0 ? "lock" : "unlock", 0); }));
                break;
            case Dash.FAN: {
                if (at.has("percentage")) {
                    Kit.Fader f = new Kit.Fader(this, 0xFF6C5CE7, 0xFFB9A8FF).on((v, done) -> { if (done) act(t, v == 0 ? "off" : "percentage", v); });
                    f.set(at.optInt("percentage", 0)); refresh = () -> f.set(a.attrs(t.id).optInt("percentage", 0));
                    card.addView(f, new LinearLayout.LayoutParams(-1, u(76)));
                }
                card.addView(buttons(new String[]{Lang.s("on"), Lang.s("off")}, i -> act(t, i == 0 ? "on" : "off", 0)));
                break;
            }
            case Dash.SCENE: case Dash.SCRIPT: case Dash.BUTTON:
                card.addView(buttons(new String[]{Lang.s("run")}, i -> { act(t, "run", 0); closeSheet(); }));
                break;
            case Dash.ALARM:
                card.addView(line(Lang.state(a.stateOf(t.id))));
                break;
            default:
                card.addView(line(Lang.state(a.stateOf(t.id))));
                card.addView(buttons(new String[]{Lang.s("on"), Lang.s("off")}, i -> act(t, i == 0 ? "on" : "off", 0)));
        }
        // edit mode (0.15): Home / order / hide for this panel, behind the owner PIN
        TextView ed = tv(this, "✎  " + Lang.s("edit"), 16, skin.sub, MED); ed.setGravity(Gravity.CENTER); ed.setPadding(0, u(16), 0, u(2));
        ed.setClickable(true); Kit.pressable(ed);
        int ctx = page;
        ed.setOnClickListener(v -> withPin(Cfg.OWNER, () -> editTile(t, ctx)));
        card.addView(ed, new LinearLayout.LayoutParams(-1, -2));
        openSheet(card, refresh);
    }

    private void step(Dash.Tile t, int dir) {
        JSONObject at = ha().attrs(t.id);
        double cur = at.optDouble("temperature", Double.NaN);
        if (Double.isNaN(cur)) return;
        act(t, "temp", cur + dir * at.optDouble("target_temp_step", 0.5));
    }

    // =================================================================================== weather sheet
    /** weather: now, the details the weather service gives, the next hours and the next days (BUG-039) */
    private void showWeather(String id) {
        Ha a = ha(); JSONObject at = a.attrs(id);
        String cond = a.stateOf(id);
        String place = a.config.optString("location_name", "");
        LinearLayout card = sheetCard(place.isEmpty() ? Lang.s("weather") : place);
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);

        // now: icon, temperature, condition · high / low of today
        String tu = at.optString("temperature_unit", "°");
        tu = tu.startsWith("°") ? "°" : " " + tu;
        LinearLayout now = new LinearLayout(this); now.setGravity(Gravity.CENTER_VERTICAL); now.setPadding(0, u(6), 0, u(4));
        now.addView(new Glyph.V(this, Glyph.weather(cond), weatherTint(cond)), new LinearLayout.LayoutParams(u(Kit.compact ? 52 : 64), u(Kit.compact ? 52 : 64)));
        LinearLayout nt = new LinearLayout(this); nt.setOrientation(LinearLayout.VERTICAL); nt.setPaddingRelative(u(16), 0, 0, 0);
        nt.addView(tv(this, at.has("temperature") ? Tiles.num(at.optDouble("temperature")) + tu : "—", Kit.compact ? 40 : 48, skin.text, LIGHT));
        String sub = Lang.state(cond.replace("-", "_"));
        double[] hl = highLow(a.forecastDaily.length() > 0 ? a.forecastDaily : a.forecast, a.forecastDaily.length() > 0 ? 1 : 24);
        if (hl != null) sub += "  ·  H " + Tiles.num(hl[0]) + "°  L " + Tiles.num(hl[1]) + "°";
        TextView st = tv(this, sub, 17, skin.sub, REG); st.setPadding(0, u(4), 0, 0); nt.addView(st);
        now.addView(nt, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(now);

        // details: only what the weather service gives
        List<String[]> det = new ArrayList<>();
        if (at.has("apparent_temperature")) det.add(new String[]{Lang.s("feels_like"), Tiles.num(at.optDouble("apparent_temperature")) + tu});
        if (at.has("humidity")) det.add(new String[]{Lang.s("humidity"), Tiles.num(at.optDouble("humidity")) + "%"});
        if (at.has("wind_speed")) det.add(new String[]{Lang.s("wind"), Tiles.num(at.optDouble("wind_speed")) + " " + at.optString("wind_speed_unit", "km/h")
                + (at.has("wind_bearing") ? " " + compass(at.optDouble("wind_bearing")) : "")});
        if (at.has("uv_index")) det.add(new String[]{Lang.s("uv_index"), Tiles.num(at.optDouble("uv_index"))});
        if (at.has("pressure")) det.add(new String[]{Lang.s("pressure"), Tiles.num(at.optDouble("pressure")) + " " + at.optString("pressure_unit", "hPa")});
        if (at.has("visibility")) det.add(new String[]{Lang.s("visibility"), Tiles.num(at.optDouble("visibility")) + " " + at.optString("visibility_unit", "km")});
        if (at.has("cloud_coverage")) det.add(new String[]{Lang.s("clouds"), Tiles.num(at.optDouble("cloud_coverage")) + "%"});
        if (at.has("dew_point")) det.add(new String[]{Lang.s("dew_point"), Tiles.num(at.optDouble("dew_point")) + tu});
        int per = Kit.compact ? 2 : 3;
        for (int i = 0; i < det.size(); i += per) {
            LinearLayout row = new LinearLayout(this); row.setPadding(0, u(i == 0 ? 14 : 8), 0, 0);
            for (int j = 0; j < per; j++) {
                LinearLayout cell = new LinearLayout(this); cell.setOrientation(LinearLayout.VERTICAL);
                if (i + j < det.size()) {
                    cell.setPadding(u(14), u(10), u(14), u(10));
                    GradientDrawable g = new GradientDrawable(); g.setColor(skin.dark ? 0xFF2A2E35 : 0xFFF1F4F8); g.setCornerRadius(uf(16)); cell.setBackground(g);
                    cell.addView(tv(this, det.get(i + j)[0], 13, skin.sub, REG));
                    TextView v = tv(this, det.get(i + j)[1], 19, skin.text, MED); v.setPadding(0, u(4), 0, 0); cell.addView(v);
                }
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); if (j > 0) p.setMarginStart(u(8));
                row.addView(cell, p);
            }
            body.addView(row);
        }

        // next hours (sideways)
        List<JSONObject> hours = upcoming(a.forecast, 12, 3600_000L);
        if (!hours.isEmpty()) {
            body.addView(label(Lang.s("next_hours")));
            LinearLayout strip = new LinearLayout(this);
            for (int i = 0; i < hours.size(); i++) {
                JSONObject e = hours.get(i);
                LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER_HORIZONTAL);
                col.setPadding(u(6), u(10), u(6), u(10));
                if (i == 0) { GradientDrawable g = new GradientDrawable(); g.setColor(skin.dark ? 0xFF2A2E35 : 0xFFF1F4F8); g.setCornerRadius(uf(16)); col.setBackground(g); }
                TextView hh = tv(this, i == 0 ? Lang.s("hour_now") : fmt(e.optString("datetime"), "HH:mm"), 13, skin.sub, REG); hh.setGravity(Gravity.CENTER);
                col.addView(hh, new LinearLayout.LayoutParams(-1, -2));
                String ec = e.optString("condition");
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(u(28), u(28)); ip.topMargin = u(8); ip.bottomMargin = u(8);
                col.addView(new Glyph.V(this, Glyph.weather(ec), weatherTint(ec)), ip);
                TextView tt = tv(this, e.has("temperature") ? Tiles.num(e.optDouble("temperature")) + "°" : "—", 17, skin.text, MED); tt.setGravity(Gravity.CENTER);
                col.addView(tt, new LinearLayout.LayoutParams(-1, -2));
                double pp = e.optDouble("precipitation_probability", 0);
                TextView rain = tv(this, pp >= 10 ? Tiles.num(pp) + "%" : " ", 12, 0xFF4FA8FF, MED); rain.setGravity(Gravity.CENTER); rain.setPadding(0, u(4), 0, 0);
                col.addView(rain, new LinearLayout.LayoutParams(-1, -2));
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(u(66), -2); if (i > 0) cp.setMarginStart(u(4));
                strip.addView(col, cp);
            }
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false); hs.setOverScrollMode(View.OVER_SCROLL_NEVER); hs.addView(strip);
            body.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        }

        // next days: day · icon · rain · low ── high
        List<JSONObject> days = upcoming(a.forecastDaily, 7, 24 * 3600_000L);
        if (!days.isEmpty()) {
            body.addView(label(Lang.s("next_days")));
            double wLo = 999, wHi = -999;
            for (JSONObject e : days) { wHi = Math.max(wHi, e.optDouble("temperature", wHi)); wLo = Math.min(wLo, e.optDouble("templow", e.optDouble("temperature", wLo))); }
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            for (JSONObject e : days) {
                LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(0, u(6), 0, u(6));
                String dt = e.optString("datetime");
                String name = fmt(dt, "yyyy-MM-dd").equals(today) ? Lang.s("today") : fmt(dt, "EEEE");
                row.addView(tv(this, name, 17, skin.text, REG), new LinearLayout.LayoutParams(u(Kit.compact ? 92 : 130), -2));
                String ec = e.optString("condition");
                row.addView(new Glyph.V(this, Glyph.weather(ec), weatherTint(ec)), new LinearLayout.LayoutParams(u(26), u(26)));
                double pp = e.optDouble("precipitation_probability", 0);
                TextView rain = tv(this, pp >= 10 ? Tiles.num(pp) + "%" : "", 13, 0xFF4FA8FF, MED); rain.setPaddingRelative(u(8), 0, 0, 0);
                row.addView(rain, new LinearLayout.LayoutParams(u(52), -2));
                double lo = e.optDouble("templow", Double.NaN), hi = e.optDouble("temperature", Double.NaN);
                TextView l = tv(this, Double.isNaN(lo) ? "" : Tiles.num(lo) + "°", 16, skin.sub, REG); l.setGravity(Gravity.END);
                row.addView(l, new LinearLayout.LayoutParams(u(48), -2));
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, u(8), 1); bp.setMarginStart(u(10)); bp.setMarginEnd(u(10));
                row.addView(new RangeBar(this, wLo, wHi, Double.isNaN(lo) ? hi : lo, hi), bp);
                row.addView(tv(this, Double.isNaN(hi) ? "" : Tiles.num(hi) + "°", 16, skin.text, MED), new LinearLayout.LayoutParams(u(48), -2));
                body.addView(row);
            }
        }

        MaxScroll sv = new MaxScroll(this, Math.max(u(200), root.getHeight() - u(Kit.compact ? 110 : 170)));
        sv.setVerticalScrollBarEnabled(false); sv.setOverScrollMode(View.OVER_SCROLL_NEVER); sv.addView(body);
        card.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        sheetFor = id;
        openSheet(card, null);
    }

    private int weatherTint(String cond) {
        if (cond == null) return skin.sub;
        if (cond.startsWith("sunny")) return 0xFFFF9F1A;
        if (cond.contains("rain") || cond.contains("pour") || cond.contains("lightning") || cond.contains("hail")) return 0xFF4FA8FF;
        return skin.dark ? 0xFFC9D4E2 : 0xFF6B7C93;
    }
    private static String compass(double deg) {
        String[] en = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"}, ar = {"ش", "ش.ق", "ق", "ج.ق", "ج", "ج.غ", "غ", "ش.غ"};
        int i = (int) Math.round(((deg % 360) + 360) % 360 / 45.0) % 8;
        return Lang.ar ? ar[i] : en[i];
    }
    private static Date parseTime(String iso) {
        if (iso == null || iso.length() < 10) return null;
        String s = iso.replaceAll("\\.\\d+", "");                       // drop fractions of a second
        try { return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).parse(s); } catch (Exception ignored) { }
        try { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(s.substring(0, 10)); } catch (Exception ignored) { }
        return null;
    }
    private static String fmt(String iso, String pattern) {
        Date d = parseTime(iso);
        return d == null ? "" : new SimpleDateFormat(pattern, pattern.startsWith("EEE") ? Lang.locale() : Locale.US).format(d);
    }
    /** forecast entries from the current hour / day on, at most {@code max} */
    private static List<JSONObject> upcoming(JSONArray f, int max, long step) {
        List<JSONObject> out = new ArrayList<>();
        long from = System.currentTimeMillis() - step;
        for (int i = 0; f != null && i < f.length() && out.size() < max; i++) {
            JSONObject e = f.optJSONObject(i); if (e == null) continue;
            Date d = parseTime(e.optString("datetime"));
            if (d == null || d.getTime() > from) out.add(e);
        }
        return out;
    }
    /** high / low over the first {@code n} entries (daily: today's entry) */
    private static double[] highLow(JSONArray f, int n) {
        double hi = -999, lo = 999;
        for (int i = 0; f != null && i < Math.min(n, f.length()); i++) {
            JSONObject e = f.optJSONObject(i); if (e == null) continue;
            double t = e.optDouble("temperature", Double.NaN), l = e.optDouble("templow", t);
            if (!Double.isNaN(t)) hi = Math.max(hi, t);
            if (!Double.isNaN(l)) lo = Math.min(lo, l);
        }
        return hi > -999 && lo < 999 ? new double[]{hi, lo} : null;
    }

    /** a day's low–high on the scale of the whole week */
    private final class RangeBar extends View {
        private final double min, max, lo, hi;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        RangeBar(android.content.Context c, double min, double max, double lo, double hi) { super(c); this.min = min; this.max = max; this.lo = lo; this.hi = hi; }
        @Override protected void onDraw(Canvas c) {
            float W = getWidth(), H = getHeight(), r = H / 2;
            p.setShader(null); p.setColor(skin.dark ? 0xFF33373F : 0xFFE3E8EF);
            c.drawRoundRect(0, 0, W, H, r, r, p);
            if (Double.isNaN(lo) || Double.isNaN(hi) || max <= min) return;
            float a = (float) ((lo - min) / (max - min)) * W, b = (float) ((hi - min) / (max - min)) * W;
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) { float t = W - b; b = W - a; a = t; }
            b = Math.max(b, a + H);
            p.setShader(new LinearGradient(0, 0, W, 0, 0xFF4FA8FF, 0xFFFF9F1A, Shader.TileMode.CLAMP));
            c.drawRoundRect(a, 0, Math.min(W, b), H, r, r, p);
        }
    }

    /** a scroll view that is only as tall as its content, up to {@code max} */
    private static final class MaxScroll extends ScrollView {
        private final int max;
        MaxScroll(android.content.Context c, int max) { super(c); this.max = max; }
        @Override protected void onMeasure(int w, int h) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST)); }
    }

    private LinearLayout sheetCard(String title) {
        LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
        if (Kit.compact) card.setPadding(u(18), u(14), u(18), u(18)); else card.setPadding(u(30), u(24), u(30), u(28));
        GradientDrawable bg = new GradientDrawable(); bg.setColor(skin.sheetBg); bg.setCornerRadius(uf(28)); card.setBackground(bg);
        card.setClickable(true);
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(tv(this, title, 24, skin.text, MED), new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout x = roundBtn(Glyph.CLOSE); x.setOnClickListener(v -> closeSheet());
        top.addView(x, new LinearLayout.LayoutParams(u(48), u(48)));
        card.addView(top, new LinearLayout.LayoutParams(-1, u(52)));
        return card;
    }
    private TextView label(String s) { TextView t = tv(this, s, 14, skin.sub, MED); t.setPadding(0, u(16), 0, u(10)); return t; }
    private TextView line(String s) { TextView t = tv(this, s, 20, skin.text, REG); t.setPadding(0, u(14), 0, u(6)); t.setSingleLine(false); return t; }
    private FrameLayout roundBtn(int glyph) {
        FrameLayout f = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable(); g.setColor(skin.chip == 0xFFFFFFFF ? 0xFFEEF1F5 : skin.chip); g.setCornerRadius(uf(32)); f.setBackground(g);
        f.addView(new Glyph.V(this, glyph, skin.text), new FrameLayout.LayoutParams(u(24), u(24), Gravity.CENTER));
        f.setClickable(true); Kit.pressable(f);
        return f;
    }
    interface OnIndex { void pick(int i); }
    private View buttons(String[] labels, OnIndex on) {
        LinearLayout row = new LinearLayout(this); row.setPadding(0, u(18), 0, 0);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView b = tv(this, labels[i], 17, skin.text, MED); b.setGravity(Gravity.CENTER);
            GradientDrawable g = new GradientDrawable(); g.setColor(skin.dark ? 0xFF33373F : 0xFFEEF1F5); g.setCornerRadius(uf(26)); b.setBackground(g);
            b.setClickable(true); Kit.pressable(b);
            b.setOnClickListener(v -> on.pick(idx));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, u(52), 1); if (i > 0) p.setMarginStart(u(10));
            row.addView(b, p);
        }
        return row;
    }

    private void openSheet(View card, Runnable refresh) { openSheet(card, refresh, false); }
    /** atTop = sheet with text fields: sits at the top so the on-screen keyboard does not cover it */
    private void openSheet(View card, Runnable refresh, boolean atTop) {
        overlay.removeAllViews();
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(skin.scrim);
        scrim.setOnClickListener(v -> closeSheet());
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(Math.min(u(640), root.getWidth() - u(Kit.compact ? 20 : 60)), -2, atTop ? Gravity.TOP | Gravity.CENTER_HORIZONTAL : Gravity.CENTER);
        if (atTop) cp.topMargin = u(24);
        scrim.addView(card, cp);
        overlay.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        card.setAlpha(0f); card.setTranslationY(uf(30)); card.animate().alpha(1f).translationY(0).setDuration(160).start();
        sheetRefresh = refresh;
    }
    private void closeSheet() { if (overlay != null) overlay.removeAllViews(); sheetRefresh = null; sheetFor = null; }

    // =================================================================================== edit mode (0.15)
    private boolean homeEnergy() { return cfg.panelData().optBoolean("home_energy", cfg.siteData().optBoolean("home_energy", false)); }
    private boolean nightGuard() { return cfg.panelData().optBoolean("night_guard", true); }
    private void setPanel(String key, Object v) { DashHub h = hub(); if (h != null) h.set(false, key, v); }
    private static JSONArray arr(List<String> l) { JSONArray a = new JSONArray(); for (String x : l) a.put(x); return a; }
    private static List<String> strs(JSONArray a) { List<String> l = new ArrayList<>(); for (int i = 0; a != null && i < a.length(); i++) l.add(a.optString(i)); return l; }
    private List<String> favIds() { List<String> l = new ArrayList<>(); for (Dash.Tile t : dash().favs) l.add(t.id); return l; }
    private static void move(List<String> l, String id, int dir) {
        int i = l.indexOf(id), j = i + dir;
        if (i < 0 || j < 0 || j >= l.size()) return;
        l.set(i, l.get(j)); l.set(j, id);
    }

    /** ≡ in the header: Edit Home · Hidden on this panel · Settings */
    private void panelMenu() {
        LinearLayout card = sheetCard(Lang.s("panel_menu"));
        card.addView(buttons(new String[]{Lang.s("edit_home"), Lang.s("hidden_items")}, i -> { closeSheet(); if (i == 0) editHome(); else hiddenItems(); }));
        card.addView(buttons(new String[]{Lang.s("settings")}, i -> { closeSheet(); startActivity(new Intent(this, SettingsActivity.class)); }));
        TextView tip = tv(this, Lang.s("edit_tip"), 14, skin.sub, REG); tip.setSingleLine(false); tip.setPadding(0, u(14), 0, 0);
        card.addView(tip);
        openSheet(card, null);
    }

    /** Home: energy card on/off, the Home tiles (order, remove), add a tile, back to automatic */
    private void editHome() {
        Dash d = dash();
        LinearLayout card = sheetCard(Lang.s("edit_home"));
        boolean en = homeEnergy();
        card.addView(buttons(new String[]{Lang.s("energy_card") + ": " + Lang.s(en ? "on" : "off")}, i -> { setPanel("home_energy", !en); closeSheet(); editHome(); }));
        card.addView(label(Lang.s("home_tiles")));
        LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        List<String> ids = favIds();
        for (String id : ids) {
            Dash.Tile t = d.tiles.get(id); if (t == null) continue;
            list.addView(editLine(t.name, new String[]{"▲", "▼", "✕"}, k -> {
                List<String> l = favIds();
                if (k == 2) l.remove(id); else move(l, id, k == 0 ? -1 : 1);
                setPanel("favs", arr(l)); closeSheet(); editHome();
            }));
        }
        ScrollView sv = new ScrollView(this); sv.addView(list);
        card.addView(sv, new LinearLayout.LayoutParams(-1, Math.min(u(Kit.compact ? 200 : 300), u(56) * Math.max(1, ids.size()))));
        card.addView(buttons(new String[]{"+ " + Lang.s("add_tile"), Lang.s("automatic")}, i -> {
            closeSheet();
            if (i == 1) { setPanel("favs", null); return; }
            pickTile(t -> { List<String> l = favIds(); if (!l.contains(t.id)) l.add(t.id); setPanel("favs", arr(l)); editHome(); });
        }));
        openSheet(card, null);
    }

    /** every tile of this panel, by room, and the scenes – tap = pick */
    private void pickTile(java.util.function.Consumer<Dash.Tile> on) {
        Dash d = dash();
        LinearLayout card = sheetCard(Lang.s("add_tile"));
        LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        List<String> have = favIds();
        for (Dash.Room r : d.rooms) {
            boolean head = false;
            for (Dash.Tile t : r.tiles) {
                if (have.contains(t.id)) continue;
                if (!head) { list.addView(label(r.name.isEmpty() ? Lang.s("other") : r.name)); head = true; }
                list.addView(editLine(t.name, new String[]{"+"}, k -> { closeSheet(); on.accept(t); }));
            }
        }
        boolean head = false;
        for (Dash.Tile t : d.scenes) {
            if (have.contains(t.id)) continue;
            if (!head) { list.addView(label(Lang.s("scenes"))); head = true; }
            list.addView(editLine(t.name, new String[]{"+"}, k -> { closeSheet(); on.accept(t); }));
        }
        ScrollView sv = new ScrollView(this); sv.addView(list);
        card.addView(sv, new LinearLayout.LayoutParams(-1, u(Kit.compact ? 300 : 420)));
        openSheet(card, null);
    }

    /** long press → Edit: on Home or not, earlier / later (on the page it was opened from), hide on this panel */
    private void editTile(Dash.Tile t, int ctx) {
        Dash d = dash();
        LinearLayout card = sheetCard(t.name);
        boolean fav = favIds().contains(t.id);
        boolean scene = t.kind.equals(Dash.SCENE) || t.kind.equals(Dash.SCRIPT);
        // opened on Home: only Remove from Home (hiding there took the device out of its room too – confusing);
        // on a room / other page: Add to / Remove from Home + Hide everywhere on this panel
        String homeBtn = (fav ? "★ " : "☆ ") + Lang.s(fav ? "remove_home" : "add_home");
        String[] top = ctx == HOME ? new String[]{homeBtn} : new String[]{homeBtn, Lang.s("hide_tile")};
        card.addView(buttons(top, i -> {
            closeSheet();
            if (i == 0) { List<String> l = favIds(); if (fav) l.remove(t.id); else if (!l.contains(t.id)) l.add(t.id);
                if (l.isEmpty()) l.add("-");   // last tile removed: keep Home empty instead of going back to Automatic
                setPanel("favs", arr(l)); }
            else { List<String> h = strs(cfg.panelData().optJSONArray("hide")); if (!h.contains(t.id)) h.add(t.id); setPanel("hide", arr(h)); }
        }));
        // garage door / gate: roll-up shutter or sliding; curtain: opens sideways or rolls up/down (0.17, key "styles")
        if (!t.style.isEmpty()) {
            boolean gate = t.kind.equals(Dash.GATE);
            String[] ids = gate ? new String[]{Dash.SHUTTER, Dash.SLIDE} : new String[]{Dash.SIDE, Dash.DOWN};
            String[] labs = new String[2];
            for (int i = 0; i < 2; i++) labs[i] = (ids[i].equals(t.style) ? "✓ " : "") + Lang.s("look_" + ids[i]);
            card.addView(label(Lang.s("look_cover")));
            card.addView(buttons(labs, i -> {
                closeSheet();
                JSONObject o = cfg.panelData().optJSONObject("styles"); if (o == null) o = new JSONObject();
                try { o.put(t.id, ids[i]); } catch (Exception ignored) { }
                setPanel("styles", o);
            }));
        }
        card.addView(buttons(new String[]{Lang.s("earlier"), Lang.s("later")}, i -> {
            int dir = i == 0 ? -1 : 1;
            if (ctx == HOME) { List<String> l = favIds(); move(l, t.id, dir); setPanel("favs", arr(l)); return; }
            if (scene && ctx == SCENES) {
                List<String> l = new ArrayList<>(); for (Dash.Tile x : d.scenes) l.add(x.id);
                move(l, t.id, dir); setPanel("scenes_order", arr(l)); return;
            }
            Dash.Room r = d.byId.get(t.area == null ? "" : t.area); if (r == null) return;
            List<String> l = new ArrayList<>(); for (Dash.Tile x : r.tiles) l.add(x.id);
            move(l, t.id, dir);
            JSONObject o = cfg.panelData().optJSONObject("order"); if (o == null) o = new JSONObject();
            try { o.put(r.id, arr(l)); } catch (Exception ignored) { }
            setPanel("order", o);
        }));
        openSheet(card, null);
    }

    /** long press on a room card: earlier / later, hide this room on this panel */
    private void editRoom(Dash.Room r) {
        Dash d = dash();
        LinearLayout card = sheetCard(r.name.isEmpty() ? Lang.s("other") : r.name);
        card.addView(buttons(new String[]{Lang.s("earlier"), Lang.s("later")}, i -> {
            List<String> l = new ArrayList<>(); for (Dash.Room x : dash().rooms) l.add(x.id);
            move(l, r.id, i == 0 ? -1 : 1);
            setPanel("rooms_order", arr(l));
        }));
        card.addView(buttons(new String[]{Lang.s("hide_here")}, i -> {
            closeSheet();
            List<String> h = strs(cfg.panelData().optJSONArray("rooms_hide")); if (!h.contains(r.id)) h.add(r.id); setPanel("rooms_hide", arr(h));
        }));
        openSheet(card, null);
    }

    /** what was hidden on this panel – Show brings it back */
    private void hiddenItems() {
        Ha a = ha();
        LinearLayout card = sheetCard(Lang.s("hidden_items"));
        LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        List<String> h = strs(cfg.panelData().optJSONArray("hide")), rh = strs(cfg.panelData().optJSONArray("rooms_hide"));
        java.util.Map<String, String> areaNames = new java.util.HashMap<>();
        for (int i = 0; i < a.areas.length(); i++) { JSONObject x = a.areas.optJSONObject(i); if (x != null) areaNames.put(x.optString("area_id"), x.optString("name")); }
        for (String id : rh) list.addView(editLine(areaNames.containsKey(id) ? areaNames.get(id) : id, new String[]{Lang.s("show_app")}, k -> {
            List<String> l = strs(cfg.panelData().optJSONArray("rooms_hide")); l.remove(id); setPanel("rooms_hide", arr(l)); closeSheet(); hiddenItems(); }));
        for (String id : h) list.addView(editLine(a.attrs(id).optString("friendly_name", id), new String[]{Lang.s("show_app")}, k -> {
            List<String> l = strs(cfg.panelData().optJSONArray("hide")); l.remove(id); setPanel("hide", arr(l)); closeSheet(); hiddenItems(); }));
        if (h.isEmpty() && rh.isEmpty()) list.addView(line(Lang.s("nothing_hidden")));
        ScrollView sv = new ScrollView(this); sv.addView(list);
        card.addView(sv, new LinearLayout.LayoutParams(-1, Math.min(u(Kit.compact ? 300 : 420), u(60) * Math.max(1, h.size() + rh.size()))));
        openSheet(card, null);
    }

    /** "name ........ [b1] [b2]" line for the edit sheets */
    private View editLine(String name, String[] btns, OnIndex on) {
        LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, u(4), 0, u(4));
        r.addView(tv(this, name, 17, skin.text, REG), new LinearLayout.LayoutParams(0, -2, 1));
        for (int i = 0; i < btns.length; i++) {
            final int k = i;
            TextView b = tv(this, btns[i], 16, skin.text, MED); b.setGravity(Gravity.CENTER);
            GradientDrawable g = new GradientDrawable(); g.setColor(skin.dark ? 0xFF33373F : 0xFFEEF1F5); g.setCornerRadius(uf(22)); b.setBackground(g);
            b.setClickable(true); Kit.pressable(b); b.setOnClickListener(v -> on.pick(k));
            b.setPadding(u(12), 0, u(12), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(btns[i].length() <= 2 ? u(48) : -2, u(44)); lp.setMarginStart(u(8));
            r.addView(b, lp);
        }
        return r;
    }

    // =================================================================================== PIN
    /** runs {@code ok} at once when no PIN is set, else after the owner (or installer) PIN */
    private void withPin(String which, Runnable ok) {
        if (!cfg.hasPin(which) && !cfg.hasPin(Cfg.INSTALLER)) { Cfg.installerSignedIn(false); ok.run(); return; }
        keypad(Lang.s("enter_pin"), pin -> cfg.checkPin(which, pin), pin -> { Cfg.installerSignedIn(cfg.isInstallerPin(pin)); ok.run(); });
    }
    /** number pad sheet: {@code accept} false = "wrong PIN", pad stays open; else the pad closes and {@code then} runs */
    private void keypad(String title, java.util.function.Predicate<String> accept, java.util.function.Consumer<String> then) {
        LinearLayout card = sheetCard(title);
        TextView dots = tv(this, "", 34, skin.text, MED); dots.setGravity(Gravity.CENTER); dots.setLetterSpacing(0.4f);
        card.addView(dots, new LinearLayout.LayoutParams(-1, u(64)));
        StringBuilder pin = new StringBuilder();
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK"};
        LinearLayout grid = new LinearLayout(this); grid.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int c = 0; c < 3; c++) {
                String k = keys[r * 3 + c];
                TextView b = tv(this, k, 26, skin.text, k.equals("OK") ? MED : LIGHT); b.setGravity(Gravity.CENTER);
                GradientDrawable g = new GradientDrawable(); g.setColor(skin.dark ? 0xFF33373F : 0xFFEEF1F5); g.setCornerRadius(uf(18)); b.setBackground(g);
                b.setClickable(true); Kit.pressable(b);
                b.setOnClickListener(v -> {
                    if (k.equals("⌫")) { if (pin.length() > 0) pin.setLength(pin.length() - 1); }
                    else if (k.equals("OK")) {
                        String code = pin.toString();
                        if (accept.test(code)) { closeSheet(); then.accept(code); return; }
                        dots.setText(Lang.s("wrong_pin")); pin.setLength(0); return;
                    } else if (pin.length() < 8) pin.append(k);
                    StringBuilder d = new StringBuilder(); for (int i = 0; i < pin.length(); i++) d.append('•'); dots.setText(d);
                });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, u(64), 1); p.setMargins(u(5), u(5), u(5), u(5));
                row.addView(b, p);
            }
            grid.addView(row);
        }
        card.addView(grid);
        openSheet(card, null);
    }

    // =================================================================================== screensaver + splash
    private static boolean night() { int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY); return hr >= 22 || hr < 6; }
    private void showSaver() { showSaver(Standby.active(this) && !night()); }
    /** the own file stays until it is night or its time is up; then the dim clock (and back in the morning if it plays non-stop) */
    private void saverMinute() {
        if (saver == null) return;
        int max = Standby.minutes(this);
        if (saver instanceof Standby.V) {
            Standby.V v = (Standby.V) saver;
            if (!preview && (night() || (max > 0 && android.os.SystemClock.elapsedRealtime() - v.since > max * 60_000L))) toClock(); else v.minute();
        } else if (max == 0 && Standby.active(this) && !night() && !standbyFailed) { root.removeView(saver); saver = null; showSaver(true); }
        else saver.invalidate();
    }
    private boolean preview, standbyFailed;
    private void toClock() { if (saver == null) return; root.removeView(saver); saver = null; showSaver(false); }
    private void showSaver(boolean file) {
        closeSheet();
        if (!file) preview = false;
        View s = file ? new Standby.V(this, () -> { standbyFailed = true; toClock(); }) : new Saver(this);
        if (file) standbyFailed = false;
        saver = s;
        root.addView(s, new FrameLayout.LayoutParams(-1, -1));
        s.setAlpha(0f); s.animate().alpha(1f).setDuration(600).start();
        brightness(file ? -1f : night() ? 0.03f : 0.18f);
        if (page != HOME) showPage(HOME);
    }
    private void hideSaver() {
        if (saver == null) return;
        root.removeView(saver); saver = null; preview = false; brightness(-1f);
        lastTouch = System.currentTimeMillis();
    }
    private void brightness(float b) { WindowManager.LayoutParams lp = getWindow().getAttributes(); lp.screenBrightness = b; getWindow().setAttributes(lp); }

    /** big calm clock on black, owner name, weather; moves a little every minute (no burn-in) */
    class Saver extends View {
        private final TextPaint alertP = paint(22, 0xFFFF6B60, MED);
        private final Paint glow = new Paint();
        private final TextPaint time = paint(150, 0xFFE8EAED, LIGHT), date = paint(24, 0xFF9CA0A8, REG), own = paint(18, 0xFFE2C487, BOLD), song = paint(18, 0xFF9CA0A8, REG);
        Saver(android.content.Context c) { super(c); setBackgroundColor(0xFF050608); }
        @Override protected void onDraw(Canvas c) {
            float W = getWidth(), H = getHeight();
            Date d = new Date();
            int m = Calendar.getInstance().get(Calendar.MINUTE);
            float dx = (float) Math.sin(m * 0.7) * uf(40), dy = (float) Math.cos(m * 0.9) * uf(30);
            int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            boolean night = hr >= 22 || hr < 6;
            time.setColor(night ? 0xFF6E727A : 0xFFE8EAED);
            String t = new SimpleDateFormat("HH:mm", Locale.US).format(d);
            String ds = new SimpleDateFormat("EEEE, d MMMM", Lang.locale()).format(d);
            Ha a = ha(); String w = weatherId();
            if (w != null && a.state(w) != null && a.attrs(w).has("temperature")) ds += "  ·  " + Tiles.num(a.attrs(w).optDouble("temperature")) + "°";
            float cy = H / 2 + dy;
            c.drawText(t, (W - time.measureText(t)) / 2 + dx, cy + uf(40), time);
            c.drawText(ds, (W - date.measureText(ds)) / 2 + dx, cy + uf(96), date);
            String o = cfg.ownerShow() ? cfg.owner() : "";
            if (!o.isEmpty()) { own.setLetterSpacing(Lang.ar ? 0 : 0.2f); String os = Lang.ar ? o : o.toUpperCase(Locale.ROOT); c.drawText(os, (W - own.measureText(os)) / 2 + dx, cy - uf(110), own); }
            // night security view (0.15): something open or alarming → red glow round the edge + what it is
            if (night && nightGuard()) {
                Dash dd = dash();
                List<String> al = dd.alarmsNow(a); List<String> op = dd.openNow(a);
                if (!al.isEmpty() || !op.isEmpty()) {
                    float gw = Math.min(W, H) * 0.18f;
                    int red = al.isEmpty() ? 0x55FF3B30 : 0x99FF3B30;
                    glow.setShader(new android.graphics.LinearGradient(0, 0, 0, gw, red, 0x00FF3B30, android.graphics.Shader.TileMode.CLAMP)); c.drawRect(0, 0, W, gw, glow);
                    glow.setShader(new android.graphics.LinearGradient(0, H, 0, H - gw, red, 0x00FF3B30, android.graphics.Shader.TileMode.CLAMP)); c.drawRect(0, H - gw, W, H, glow);
                    glow.setShader(new android.graphics.LinearGradient(0, 0, gw, 0, red, 0x00FF3B30, android.graphics.Shader.TileMode.CLAMP)); c.drawRect(0, 0, gw, H, glow);
                    glow.setShader(new android.graphics.LinearGradient(W, 0, W - gw, 0, red, 0x00FF3B30, android.graphics.Shader.TileMode.CLAMP)); c.drawRect(W - gw, 0, W, H, glow);
                    String first = !al.isEmpty() ? Lang.s("alarm_chip") + " · " + nameOf(a, al.get(0)) : nameOf(a, op.get(0)) + " · " + Lang.s("open");
                    int more = al.size() + op.size() - 1;
                    String line = "⚠  " + first + (more > 0 ? "  (+" + more + ")" : "");
                    c.drawText(line, (W - alertP.measureText(line)) / 2, H - uf(48), alertP);
                }
            }
            if (now != null && "playing".equals(now.state) && !now.title.isEmpty()) {
                String s = "♪  " + now.title + (now.artist.isEmpty() ? "" : " – " + now.artist);
                CharSequence e = android.text.TextUtils.ellipsize(s, song, W * 0.7f, android.text.TextUtils.TruncateAt.END);
                c.drawText(e, 0, e.length(), (W - song.measureText(e, 0, e.length())) / 2 + dx, cy + uf(140), song);
            }
        }
    }

    private void splash() {
        FrameLayout s = new FrameLayout(this);
        s.setBackgroundColor(skin.dark ? 0xFF121316 : 0xFFF4F6F9);
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setGravity(Gravity.CENTER);
        Bitmap logo = Theme.logo(this);
        if (logo != null) { ImageView iv = new ImageView(this); iv.setImageBitmap(logo); iv.setScaleType(ImageView.ScaleType.FIT_CENTER); c.addView(iv, new LinearLayout.LayoutParams(u(90), u(120))); }
        else c.addView(new Nav.LogoMark(this), new LinearLayout.LayoutParams(u(96), u(96)));
        String o = cfg.ownerShow() ? cfg.owner() : "";
        if (!o.isEmpty()) {
            TextView w = tv(this, Lang.s("welcome"), 18, skin.sub, REG); w.setPadding(0, u(30), 0, 0); w.setGravity(Gravity.CENTER_HORIZONTAL); c.addView(w);
            TextView on = tv(this, o, 34, skin.text, MED); on.setPadding(0, u(6), 0, 0); on.setGravity(Gravity.CENTER_HORIZONTAL); c.addView(on);
        }
        // the lines fill the width of the column: centre the text itself (it sat at the start – BUG-039)
        TextView b = tv(this, "AJ NETWORK SOLUTIONS", 13, skin.sub, MED); b.setLetterSpacing(0.2f); b.setPadding(0, u(o.isEmpty() ? 26 : 34), 0, 0);
        b.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(b);
        s.addView(c, new FrameLayout.LayoutParams(-1, -1));
        root.addView(s, new FrameLayout.LayoutParams(-1, -1));
        s.animate().alpha(0f).setStartDelay(1300).setDuration(450).withEndAction(() -> root.removeView(s)).start();
    }

    /** small helper: swap a child view in place */
    static final class ViewGroupHelper {
        static void replace(View old, View neu) {
            android.view.ViewGroup p = (android.view.ViewGroup) old.getParent();
            if (p == null) return;
            int i = p.indexOfChild(old);
            android.view.ViewGroup.LayoutParams lp = old.getLayoutParams();
            p.removeViewAt(i); p.addView(neu, i, lp);
        }
    }
}
