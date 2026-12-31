package com.ajnetwork.ajpanel;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Panel settings (0.13.2, BUG-040): a real settings screen in the panel's look – sections on the left (or a list on
 * 4" panels, tap = open the section, ‹ = back), the chosen section on the right. No music player here (that is the
 * Music screen) and the log only under Diagnostics. Same settings and actions as before.
 */
public class SettingsActivity extends Activity implements PanelService.Listener {
    private static final int STATUS = 0, ACCOUNT = 1, HOME = 2, LOOK = 3, SECURITY = 4, MUSIC = 5, UPDATES = 6, DIAG = 7, ZIGBEE = 8, SPEAKER = 9, PANEL = 10;
    private static final String[][] SECTIONS = {
            {"Status", "Connections at a glance"},
            {"Sign in", "Panel user for Home Assistant + Music"},
            {"Home Assistant", "Address, token, room"},
            {"Look & screen", "Theme, language, owner name, standby screen"},
            {"PINs", "Owner and installer PIN"},
            {"Music", "Server, panel name, sound"},
            {"Updates", "AJ Panel version"},
            {"Diagnostics", "Log for support"},
            {"Zigbee radio", "Installer: coordinator or router, network"},
            {"Speaker", "Installer: this panel's IP speaker"},
            {"Panel", "Installer: Wi-Fi, Bluetooth, clock, AJ-only mode"},
    };

    private Cfg cfg;
    private boolean twoPane;
    private int section = -1;
    private LinearLayout list, body;
    private ScrollView bodyScroll;
    private TextView headerTitle;
    private View back;
    private final TextView[] rows = new TextView[SECTIONS.length];
    // live parts (Status, Diagnostics)
    private NowPlaying last;
    private TextView statusMusic, statusHa, statusSync, statusServer, statusId, statusUser, logView;

    private int dp(float v) { return Ui.dp(this, v); }
    private float sp(float v) { return Kit.compact ? v * 0.9f : v; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cfg = new Cfg(this);
        Nav.setup(this);
        Nav.applyLook(cfg);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN);
        PanelService.start(this);
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        twoPane = m.widthPixels / m.density >= 720;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.PAGE);
        root.setLayoutDirection(Lang.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        int pad = dp(Kit.compact ? 12 : 20);
        root.setPadding(pad, pad, pad, 0);

        // header: ‹ back · title · version
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        // drawn arrow (a "‹" character sits high and to one side in most fonts – BUG-044), centred in a round button
        FrameLayout bk = new FrameLayout(this);
        bk.setBackground(Ui.round(this, Ui.BUTTON, 24));
        bk.addView(new Glyph.V(this, Glyph.BACK, Ui.TEXT), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        bk.setClickable(true); Kit.pressable(bk);
        bk.setContentDescription("Back");
        bk.setOnClickListener(v -> goBack());
        back = bk;
        head.addView(back, new LinearLayout.LayoutParams(dp(46), dp(46)));
        headerTitle = Ui.text(this, Lang.s("settings"), sp(26), Ui.TEXT, true);
        headerTitle.setPaddingRelative(dp(14), 0, 0, 0);
        head.addView(headerTitle, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(Ui.text(this, "AJ Panel " + version(), sp(14), Ui.SUB, false));
        root.addView(head, new LinearLayout.LayoutParams(-1, dp(52)));

        LinearLayout panes = new LinearLayout(this);
        list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < SECTIONS.length; i++) list.addView(sectionRow(i));
        // installer-only sections: only after the INSTALLER PIN (not the owner PIN)
        rows[ZIGBEE].setVisibility(Cfg.installerActive() ? View.VISIBLE : View.GONE);
        rows[SPEAKER].setVisibility(Cfg.installerActive() ? View.VISIBLE : View.GONE);
        rows[PANEL].setVisibility(Cfg.installerActive() ? View.VISIBLE : View.GONE);
        ScrollView listScroll = new ScrollView(this); listScroll.setVerticalScrollBarEnabled(false);
        listScroll.addView(list);
        body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, dp(40));
        bodyScroll = new ScrollView(this); bodyScroll.addView(body);
        LinearLayout.LayoutParams top = new LinearLayout.LayoutParams(-1, 0, 1); top.topMargin = dp(12);
        if (twoPane) {
            panes.addView(listScroll, new LinearLayout.LayoutParams(dp(300), -1));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -1, 1); bl.setMarginStart(dp(20));
            panes.addView(bodyScroll, bl);
        } else {
            FrameLayout f = new FrameLayout(this);
            f.addView(listScroll, new FrameLayout.LayoutParams(-1, -1));
            f.addView(bodyScroll, new FrameLayout.LayoutParams(-1, -1));
            panes.addView(f, new LinearLayout.LayoutParams(-1, -1));
        }
        root.addView(panes, top);
        setContentView(root);
        // first time (not signed in yet): straight to Sign in
        open(cfg.token().isEmpty() && cfg.haToken().isEmpty() ? ACCOUNT : (twoPane ? STATUS : -1));
    }

    @Override public void onBackPressed() { goBack(); }
    private void goBack() { if (!twoPane && section >= 0) open(-1); else finish(); }

    /** -1 = the section list (single pane) */
    private void open(int s) {
        section = s;
        statusMusic = null; logView = null;
        body.removeAllViews();
        for (int i = 0; i < rows.length; i++) rows[i].setBackground(i == s ? Ui.round(this, selColor(), 14) : null);
        if (!twoPane) {
            ((View) list.getParent()).setVisibility(s < 0 ? View.VISIBLE : View.GONE);
            bodyScroll.setVisibility(s < 0 ? View.GONE : View.VISIBLE);
        }
        headerTitle.setText(s < 0 || twoPane ? Lang.s("settings") : Lang.tr(SECTIONS[s][0]));
        if (s < 0) return;
        if (twoPane) body.addView(Ui.text(this, Lang.tr(SECTIONS[s][0]), sp(22), Ui.TEXT, true), wrap());
        switch (s) {
            case STATUS: buildStatus(); break;
            case ACCOUNT: buildAccount(); break;
            case HOME: buildHome(); break;
            case LOOK: buildLook(); break;
            case SECURITY: buildPins(); break;
            case MUSIC: buildMusic(); break;
            case UPDATES: buildUpdates(); break;
            case DIAG: buildDiag(); break;
            case ZIGBEE: if (Cfg.installerActive()) buildZigbee(); break;
            case SPEAKER: if (Cfg.installerActive()) buildSpeaker(); break;
            case PANEL: if (Cfg.installerActive()) buildPanel(); break;
            default: break;
        }
        bodyScroll.scrollTo(0, 0);
        refreshLive();
    }

    private int selColor() { return (Ui.ACCENT & 0x00FFFFFF) | 0x33000000; }

    private TextView sectionRow(int i) {
        TextView t = new TextView(this);
        t.setText(Lang.tr(SECTIONS[i][0]));
        t.setTextSize(sp(18)); t.setTextColor(Ui.TEXT); t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        t.setPaddingRelative(dp(16), 0, dp(12), 0);
        if (!twoPane) t.setText(Lang.tr(SECTIONS[i][0]) + "   ›");
        t.setOnClickListener(v -> open(i));
        rows[i] = t;
        t.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(Kit.compact ? 52 : 56)));
        return t;
    }

    // ------------------------------------------------------------------ sections
    private void buildStatus() {
        LinearLayout c = card(null);
        statusMusic = info(c, Lang.tr("Music"));
        statusHa = info(c, "Home Assistant");
        statusSync = info(c, Lang.tr("Sync player"));
        statusUser = info(c, Lang.tr("Signed in as"));
        statusServer = info(c, Lang.tr("Music server"));
        statusId = info(c, Lang.tr("Player id"));
        note("Something wrong? Sign in again under “Sign in”, or open Diagnostics and send the log to your installer.");
    }

    private void buildAccount() {
        DashHub hub = hub();
        String haState = hub == null || hub.ha == null ? "not set" : hub.ha.connected ? "connected" : hub.ha.status;
        LinearLayout c = card("One panel user signs in to Home Assistant AND Music Assistant (e.g. panel-majlis). The password is not stored – the panel keeps only its own tokens.");
        TextView st = small(c, "Home Assistant: " + haState + (cfg.haUser().isEmpty() ? "" : " · signed in as " + cfg.haUser()));
        EditText su = field(c, "Username", cfg.haUser(), "panel-majlis", false);
        EditText sp = field(c, "Password", "", "", true);
        Button signIn = primary(c, "Sign in");
        signIn.setOnClickListener(v -> {
            PanelService sv = PanelService.instance;
            String user = su.getText().toString().trim(), pw = sp.getText().toString();
            if (sv == null || user.isEmpty() || pw.isEmpty()) { Toast.makeText(this, "Type username and password", Toast.LENGTH_SHORT).show(); return; }
            signIn.setText("Signing in…"); signIn.setEnabled(false);
            sv.login(user, pw, "both", () -> {
                signIn.setText("Sign in"); signIn.setEnabled(true);
                st.setText(sv.loginResult);
                Toast.makeText(this, sv.loginResult, Toast.LENGTH_LONG).show();
            });
            sp.setText("");
        });
    }

    private void buildHome() {
        DashHub hub = hub();
        LinearLayout c = card(null);
        EditText haUrl = field(c, "Home Assistant address", cfg.haUrlRaw(), cfg.hasServer() ? "empty = http://" + cfg.host() + " (port 8123 or 80 found automatically)" : "e.g. http://192.168.1.10:8123", false);
        EditText haTok = field(c, "Advanced: Home Assistant token", "", cfg.haToken().isEmpty() ? "paste a token instead of signing in" : "saved – paste a new one to replace", true);
        // this panel's room: HA areas (auto = matched by panel name)
        java.util.List<String[]> areas = new java.util.ArrayList<>();
        areas.add(new String[]{"", "Auto (matched by panel name)"});
        if (hub != null && hub.ha != null) for (int i = 0; i < hub.ha.areas.length(); i++) {
            org.json.JSONObject a = hub.ha.areas.optJSONObject(i);
            if (a != null) areas.add(new String[]{a.optString("area_id"), a.optString("name")});
        }
        final int[] area = {0};
        String curArea = cfg.panelData().optString("area", "");
        for (int i = 0; i < areas.size(); i++) if (areas.get(i)[0].equals(curArea)) area[0] = i;
        Button areaB = choice(c, "This panel's room", areas.get(area[0])[1]);
        areaB.setOnClickListener(v -> { area[0] = (area[0] + 1) % areas.size(); setChoice(areaB, "This panel's room", areas.get(area[0])[1]); });
        Switch dashOn = toggle(c, "Dashboard is AJ Panel's start screen", cfg.dashboard());
        Button save = primary(c, "Save");
        save.setOnClickListener(v -> {
            android.content.SharedPreferences.Editor e = cfg.edit();
            e.putString("ha_url", haUrl.getText().toString().trim());
            String tok = haTok.getText().toString().trim();
            if (!tok.isEmpty()) e.putString("ha_token", tok);
            e.putBoolean("dashboard", dashOn.isChecked());
            e.commit();
            haTok.setText("");
            java.util.Map<String, String> m = new java.util.HashMap<>();
            m.put("area", areas.get(area[0])[0]);
            saveDash(m);
        });
    }

    private void buildLook() {
        LinearLayout c = card(null);
        String[] looks = {"auto", "graphite", "pearl"}, lookNames = {"Auto (pearl by day, graphite at night)", "Graphite (dark)", "Pearl (light)"};
        final int[] look = {Math.max(0, java.util.Arrays.asList(looks).indexOf(cfg.look()))};
        Button lookB = choice(c, "Look", lookNames[look[0]]);
        lookB.setOnClickListener(v -> { look[0] = (look[0] + 1) % 3; setChoice(lookB, "Look", lookNames[look[0]]); });
        final boolean[] ar = {"ar".equals(cfg.lang())};
        Button langB = choice(c, "Language", ar[0] ? "العربية" : "English");
        langB.setOnClickListener(v -> { ar[0] = !ar[0]; setChoice(langB, "Language", ar[0] ? "العربية" : "English"); });
        EditText ownEn = field(c, "Owner name (English)", cfg.ownerEn(), "e.g. Al Rashid Residence", false);
        EditText ownAr = field(c, "Owner name (Arabic)", cfg.ownerAr(), "", false);
        Switch ownShow = toggle(c, "Show the owner name on this panel", cfg.ownerShow());
        EditText saver = field(c, "Screensaver after (minutes, 0 = never)", String.valueOf(cfg.saverMin()), "", false);
        Switch night = toggle(c, Lang.s("night_guard"), cfg.panelData().optBoolean("night_guard", true));
        saver.setInputType(InputType.TYPE_CLASS_NUMBER);
        Button save = primary(c, "Save");
        save.setOnClickListener(v -> {
            java.util.Map<String, String> m = new java.util.HashMap<>();
            m.put("look", looks[look[0]]); m.put("lang", ar[0] ? "ar" : "en");
            m.put("owner_en", ownEn.getText().toString()); m.put("owner_ar", ownAr.getText().toString());
            m.put("owner_show", String.valueOf(ownShow.isChecked())); m.put("saver_min", saver.getText().toString());
            m.put("night_guard", String.valueOf(night.isChecked()));
            saveDash(m);
            if (!looks[look[0]].equals(cfg.look()) || ar[0] != "ar".equals(cfg.lang())) recreate();
        });
        buildStandby();
    }

    // ---------------- standby screen: clock, or an own picture / GIF / video (0.20.0)
    private static final int PICK_STANDBY = 71;
    private TextView standbyInfo;
    private void buildStandby() {
        LinearLayout c = card(Lang.tr("Standby screen: the clock, or your own picture, GIF or video. Nothing chosen = only the clock."));
        boolean on = Standby.active(this);
        standbyInfo = small(c, Lang.tr("Now") + ": " + (on ? Standby.name(this) : Lang.tr("Clock")));
        primary(c, Lang.tr(on ? "Change the file" : "Choose a file")).setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
            try { startActivityForResult(i, PICK_STANDBY); } catch (Exception e) { standbyInfo.setText("This panel has no file picker – use tools\\panel_standby.bat"); }
        });
        if (!on) return;
        plain(c, Lang.tr("Preview")).setOnClickListener(v -> startActivity(new Intent(this, HomeActivity.class).putExtra("standby_preview", true).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
        plain(c, Lang.tr("Remove – show only the clock")).setOnClickListener(v -> { Standby.clear(this); open(LOOK); });
        toggle(c, Lang.tr("Small clock in the corner"), Standby.clock(this)).setOnCheckedChangeListener((b, x) -> Standby.clock(this, x));
        EditText min = field(c, Lang.tr("Play for (minutes, 0 = non-stop), then the clock"), String.valueOf(Standby.minutes(this)), "", false);
        min.setInputType(InputType.TYPE_CLASS_NUMBER);
        min.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int d) { }
            public void onTextChanged(CharSequence s, int a, int b, int d) { }
            public void afterTextChanged(android.text.Editable s) { try { Standby.minutes(SettingsActivity.this, Integer.parseInt(s.toString().trim())); } catch (Exception ignored) { } }
        });
        small(c, Lang.tr("Always silent. From 22:00 to 06:00 the dim clock is shown."));
    }
    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != PICK_STANDBY || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (standbyInfo != null) standbyInfo.setText(Lang.tr("Copying…"));
        new Thread(() -> {
            String name = "", err;
            try (android.database.Cursor q = getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) { if (q != null && q.moveToFirst()) name = q.getString(0); } catch (Exception ignored) { }
            try { err = Standby.set(getApplicationContext(), getContentResolver().openInputStream(uri), name); } catch (Exception e) { err = "Cannot read this file: " + e.getMessage(); }
            final String fe = err;
            runOnUiThread(() -> { if (isFinishing()) return; if (section == LOOK) open(LOOK); if (fe != null) { if (standbyInfo != null && section == LOOK) standbyInfo.setText(fe); Toast.makeText(this, fe, Toast.LENGTH_LONG).show(); } });
        }, "standby-copy").start();
    }

    private void buildPins() {
        LinearLayout c = card("Owner PIN protects settings and unlocking. The installer PIN opens everything and is changed from the AJ Installer.");
        EditText pinO = field(c, "Owner PIN", "", cfg.hasPin(Cfg.OWNER) ? "set – type a new one, 0 = remove" : "at least 4 digits", true);
        pinO.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        EditText pinI = field(c, "Installer PIN", "", cfg.hasPin(Cfg.INSTALLER) ? "set (change it from the AJ Installer)" : "at least 4 digits", true);
        pinI.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinI.setEnabled(!cfg.hasPin(Cfg.INSTALLER));
        Button save = primary(c, "Save PINs");
        save.setOnClickListener(v -> {
            String po = pinO.getText().toString().trim(), pi = pinI.getText().toString().trim();
            if (po.equals("0")) cfg.setPin(Cfg.OWNER, ""); else if (po.length() >= 4) cfg.setPin(Cfg.OWNER, po);
            if (pi.length() >= 4 && !cfg.hasPin(Cfg.INSTALLER)) cfg.setPin(Cfg.INSTALLER, pi);
            pinO.setText(""); pinI.setText("");
            boolean bad = (po.length() > 0 && po.length() < 4 && !po.equals("0")) || (pi.length() > 0 && pi.length() < 4);
            Toast.makeText(this, bad ? "A PIN needs at least 4 digits" : "Saved", Toast.LENGTH_LONG).show();
            open(SECURITY);
        });
    }

    private void buildMusic() {
        LinearLayout c = card(null);
        EditText host = field(c, "Music server (Music Assistant) address", cfg.host(), Lang.tr("e.g. 192.168.1.10 – or tap Find"), false);
        Button find = plain(c, Lang.tr("Find the music server on this network"));
        find.setOnClickListener(v -> {
            find.setEnabled(false); find.setText(Lang.tr("Searching this network…"));
            new Thread(() -> {
                java.util.List<String> found = FindServer.scan();
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    find.setEnabled(true); find.setText(Lang.tr("Find the music server on this network"));
                    if (found.isEmpty()) { Toast.makeText(this, Lang.tr("No Music Assistant found on this network. Type its address."), Toast.LENGTH_LONG).show(); return; }
                    if (found.size() == 1) { host.setText(found.get(0)); Toast.makeText(this, Lang.tr("Found – tap Save & connect"), Toast.LENGTH_LONG).show(); return; }
                    String[] ips = found.toArray(new String[0]);
                    new android.app.AlertDialog.Builder(this).setTitle(Lang.tr("Which music server?"))
                            .setItems(ips, (d, w) -> host.setText(ips[w])).show();
                });
            }, "find-server").start();
        });
        EditText name = field(c, "Panel name", cfg.name(), "", false);
        EditText lat = field(c, "Latency trim (ms, + = later)", String.valueOf(cfg.latencyMs()), "0", false);
        lat.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        Switch pl = toggle(c, "Run built-in sync player", cfg.player());
        Switch sysVol = toggle(c, "Volume = panel volume (buttons and app stay in sync)", cfg.systemVolume());
        Switch opensl = toggle(c, "Use OpenSL output (try if sound stutters)", "opensl".equals(cfg.engine()));
        Switch ov = toggle(c, "Floating now-playing card over other apps", cfg.overlay());
        Switch vb = toggle(c, "Show the song in the panel's own music player (Judian)", cfg.vendorBridge());
        Button save = primary(c, "Save & connect");
        save.setOnClickListener(v -> {
            int l = 0; try { l = Integer.parseInt(lat.getText().toString().trim()); } catch (Exception ignored) { }
            cfg.edit().putString("host", host.getText().toString().trim()).putString("name", name.getText().toString().trim())
                    .putInt("latency", l).putString("engine", opensl.isChecked() ? "opensl" : "oboe")
                    .putBoolean("overlay", ov.isChecked()).putBoolean("player", pl.isChecked()).putBoolean("vendor_bridge", vb.isChecked())
                    .putBoolean("system_volume", sysVol.isChecked()).apply();
            PanelService sv = PanelService.instance;
            if (sv == null) PanelService.start(this); else sv.reload();
            Toast.makeText(this, "Saved – connecting", Toast.LENGTH_SHORT).show();
        });
        Button perm = plain(c, "Allow the floating card over other apps");
        perm.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this))
                try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }
                catch (Exception e) { Toast.makeText(this, "Use the deploy script (appops)", Toast.LENGTH_LONG).show(); }
            else Toast.makeText(this, "Already allowed", Toast.LENGTH_SHORT).show();
        });
    }

    /** installer: the few Android pages still needed on a wall panel, and AJ-only mode */
    private void buildPanel() {
        LinearLayout n = card("These open the panel's own Android pages. Back returns here.");
        String[][] pages = {{"Wi-Fi", Settings.ACTION_WIFI_SETTINGS}, {"Bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS},
                {"Date & time", Settings.ACTION_DATE_SETTINGS}, {"All Android settings", Settings.ACTION_SETTINGS}};
        for (String[] pg : pages) plain(n, Lang.tr(pg[0])).setOnClickListener(v -> {
            try { startActivity(new Intent(pg[1])); } catch (Exception e) { Toast.makeText(this, "This panel has no such page", Toast.LENGTH_SHORT).show(); }
        });
        LinearLayout c = card("AJ-only mode: AJ Panel is the fixed home screen, Android's swipe-down is closed (ours opens instead) and the panel's stock apps are hidden.");
        small(c, AjOnly.state + "\n" + "home: " + AjOnly.homeApp(this));
        boolean on = AjOnly.on(this);
        plain(c, Lang.tr(on ? "Turn AJ-only mode off" : "Turn AJ-only mode on")).setOnClickListener(v -> {
            AjOnly.set(this, !on);
            v.postDelayed(() -> { if (section == PANEL && !isFinishing()) open(PANEL); }, 2500);
        });
    }

    private void buildUpdates() {
        LinearLayout c = card(null);
        small(c, "Installed: AJ Panel " + version());
        Button upd = primary(c, "Check for update");
        upd.setOnClickListener(v -> {
            PanelService sv = PanelService.instance;
            if (sv == null) return;
            upd.setText("Checking…");
            sv.checkUpdate(() -> {
                if (Updater.availableVersion.isEmpty()) { upd.setText("Up to date (" + version() + ")"); return; }
                upd.setText("Install AJ Panel " + Updater.availableVersion);
                upd.setOnClickListener(x -> { upd.setText("Downloading… then tap Install"); sv.installUpdate(); });
            });
        });
    }

    private void buildDiag() {
        LinearLayout c = card("The newest lines are at the bottom. Your installer can also collect this with aj_tools.");
        logView = Ui.text(this, "", Kit.compact ? 10 : 11, Ui.SUB, false);
        logView.setSingleLine(false); logView.setTypeface(Typeface.MONOSPACE); logView.setTextIsSelectable(true);
        c.addView(logView, wrap());
        Button refresh = plain(c, "Refresh");
        refresh.setOnClickListener(v -> refreshLive());
    }

    // ------------------------------------------------------------------ IP speaker of this room (installer only, 0.18, C18)
    private void buildSpeaker() {
        LinearLayout c = card("Pair this panel with a network speaker (Lithe Audio, any AirPlay / Google Cast speaker Music Assistant sees). "
                + "Music from this panel then always plays there; other rooms only when they are grouped.");
        TextView now = info(c, "Plays on");
        now.setText(cfg.paired() ? cfg.speakerName() : "This panel's own amplifier");
        if (cfg.paired()) plain(c, "Unpair – use the panel's own amplifier").setOnClickListener(v -> pair("", ""));
        LinearLayout l = card(null);
        TextView st = small(l, "Looking for speakers in Music Assistant…");
        new Thread(() -> {
            java.util.List<Site.Room> found = new java.util.ArrayList<>(); String err = "";
            try { for (Site.Room r : Site.fetch(new Ma(cfg.maBase(), cfg.token())).rooms) if (!r.panel() && !r.id.equals(cfg.ownPlayerId())) found.add(r); }
            catch (Exception e) { err = String.valueOf(e.getMessage()); }
            String error = err;
            runOnUiThread(() -> {
                if (section != SPEAKER || isFinishing()) return;
                st.setText(!error.isEmpty() ? "Music Assistant does not answer: " + error : found.isEmpty()
                        ? "No network speaker found. Switch on the AirPlay (best) or Google Cast provider in Music Assistant, and check that this panel's user may use the speaker."
                        : "Tap the speaker of this room. Not sure which one it is? Rename it in Music Assistant first.");
                for (Site.Room r : found) {
                    boolean sel = r.id.equals(cfg.speakerId());
                    plain(l, (sel ? "✓ " : "") + r.name).setOnClickListener(v -> { if (!sel) pair(r.id, r.name); });
                }
            });
        }, "speakers").start();
    }
    private void pair(String id, String name) {
        cfg.edit().putString("speaker_id", id).putString("speaker_name", name).commit();
        PanelService sv = PanelService.instance;
        if (sv == null) PanelService.start(this); else sv.reload();
        Toast.makeText(this, id.isEmpty() ? "Unpaired" : "Paired with " + name, Toast.LENGTH_SHORT).show();
        open(SPEAKER);
    }

    // ------------------------------------------------------------------ Zigbee radio (installer only, 0.17.1)
    // ---------------- pairing mode of the Zigbee2MQTT this panel's radio belongs to (0.21.0, C19)
    private static long pairUntil; private static java.util.List<String> pairBefore = new java.util.ArrayList<>();
    private Runnable pairTick;
    private static java.util.Set<String> myIps() {
        java.util.Set<String> s = new java.util.HashSet<>();
        try { for (java.net.NetworkInterface n : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) for (java.net.InetAddress a : java.util.Collections.list(n.getInetAddresses())) if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress()) s.add(a.getHostAddress()); } catch (Exception ignored) { }
        return s;
    }
    private void buildPairing(LinearLayout box) {
        box.removeAllViews();
        DashHub hub = hub(); Ha ha = hub == null ? null : hub.ha;
        if (ha == null || !ha.connected) { small(box, Lang.tr("Pairing from the panel needs Home Assistant (Settings → Sign in).")); return; }
        java.util.Map<String, String> all = ZigbeePair.switches(ha.states);
        org.json.JSONObject net = ZigbeePair.network(ha.states, myIps());
        if (net != null && !all.containsKey(net.optString("pairing_entity")) && cfg.prefs().getString("zigbee_pair_entity", "").isEmpty()) {
            small(box, Lang.tr("This panel's Zigbee network is not ready in Home Assistant yet – wait a minute and open this page again.")); return;
        }
        if (all.isEmpty()) { small(box, Lang.tr("No Zigbee2MQTT found in Home Assistant yet (its \"Permit join\" switch is missing).")); return; }
        String ent = ZigbeePair.pick(ha.states, cfg.prefs().getString("zigbee_pair_entity", ""), myIps());
        Runnable choose = () -> {
            String[] ids = all.keySet().toArray(new String[0]), names = new String[ids.length];
            for (int i = 0; i < ids.length; i++) names[i] = all.get(ids[i]) + "\n" + ids[i];
            new android.app.AlertDialog.Builder(this).setTitle(Lang.tr("Which Zigbee2MQTT uses this panel's radio?"))
                    .setItems(names, (d, w) -> { cfg.edit().putString("zigbee_pair_entity", ids[w]).apply(); buildPairing(box); }).show();
        };
        if (ent.isEmpty()) { primary(box, Lang.tr("Choose this panel's Zigbee2MQTT")).setOnClickListener(v -> choose.run()); return; }
        Button b = primary(box, "");
        TextView info = small(box, "");
        if (all.size() > 1) plain(box, Lang.tr("Other Zigbee2MQTT") + ":  " + all.get(ent) + "   ›").setOnClickListener(v -> choose.run());
        b.setOnClickListener(v -> {
            boolean start = !"on".equals(ha.stateOf(ent));
            b.setEnabled(false);
            if (start) pairBefore = ZigbeePair.ids(ha.devices);
            ha.call("switch", start ? "turn_on" : "turn_off", ent, null, (ok, r, err) -> runOnUiThread(() -> {
                b.setEnabled(true);
                Log.i("zigbee pairing " + (start ? "on" : "off") + " " + ent + (ok ? "" : " failed: " + err));
                if (!ok) { Toast.makeText(this, String.valueOf(err), Toast.LENGTH_LONG).show(); return; }
                pairUntil = start ? System.currentTimeMillis() + ZigbeePair.SECONDS * 1000L : 0;
            }));
        });
        if (pairTick != null) box.removeCallbacks(pairTick);
        pairTick = new Runnable() { public void run() {
            if (section != ZIGBEE || isFinishing() || !b.isAttachedToWindow()) return;
            String st = ha.stateOf(ent); long left = (pairUntil - System.currentTimeMillis()) / 1000;
            boolean on = "on".equals(st);
            b.setText(on ? Lang.tr("Stop pairing") + (left > 0 ? String.format(java.util.Locale.US, "  (%d:%02d)", left / 60, left % 60) : "") : Lang.tr("Pair a new device"));
            StringBuilder t = new StringBuilder(!on && "unavailable".equals(st) ? Lang.tr("Zigbee2MQTT is not running.") : on ? Lang.tr("Pairing is open – put the new device in pairing mode, close to this panel.") : "");
            if (pairUntil > 0 && left > -120) for (String n : ZigbeePair.joined(ha.devices, pairBefore)) t.append(t.length() > 0 ? "\n" : "").append("✓ ").append(n);
            info.setText(t);
            b.postDelayed(this, 1000);
        } };
        b.post(pairTick);
    }

    private void buildZigbee() {
        LinearLayout c = card("The panel's own Zigbee radio. Coordinator = Home Assistant / Zigbee2MQTT uses it through this panel. "
                + "Router = it extends another coordinator's network on its own (docs/zigbee.md).");
        TextView role = info(c, "Radio"), net = info(c, "Network");
        // "leave" / "search" are commands of the ROUTER firmware only – a coordinator makes its own network and joins nobody (0.21.0)
        LinearLayout pair = new LinearLayout(this), router = new LinearLayout(this);
        pair.setOrientation(LinearLayout.VERTICAL); router.setOrientation(LinearLayout.VERTICAL); router.setVisibility(View.GONE);
        Runnable check = () -> {
            role.setText("checking…"); net.setText("");
            new Thread(() -> {
                String[] r = ZigbeeBridge.role();
                runOnUiThread(() -> {
                    router.setVisibility("router".equals(r[0]) ? View.VISIBLE : View.GONE);
                    switch (r[0]) {
                        case "router": role.setText("Router"); net.setText(r[1]); break;
                        case "coordinator": role.setText("Coordinator – " + r[1]); net.setText("managed by Home Assistant / Zigbee2MQTT\n" + ZigbeeBridge.link()); break;
                        case "off": role.setText("Bridge off"); net.setText(r[1]); break;
                        default: role.setText("Coordinator firmware"); net.setText(r[1]);
                    }
                });
            }, "zb-check").start();
        };
        Button refresh = plain(c, "Check again");
        refresh.setOnClickListener(v -> check.run());
        c.addView(pair, wrap()); c.addView(router, wrap());
        buildPairing(pair);
        Button leave = plain(router, "Leave network – join a new coordinator");
        leave.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                .setTitle("Leave the Zigbee network?")
                .setMessage("Router only. The radio leaves its network and joins the next coordinator that has 'Permit join' open – open it only on the right one.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Leave", (d, w) -> new Thread(() -> {
                    String a = ZigbeeBridge.routerCmd("network leave", 2500);
                    runOnUiThread(() -> { Toast.makeText(this, a.isEmpty() ? "Sent" : a, Toast.LENGTH_LONG).show(); check.run(); });
                }, "zb-leave").start()).show());
        Button steer = plain(router, "Search for an open network now");
        steer.setOnClickListener(v -> new Thread(() -> {
            String a = ZigbeeBridge.routerCmd("network steer", 2500);
            runOnUiThread(() -> { Toast.makeText(this, a.isEmpty() ? "Searching…" : a, Toast.LENGTH_LONG).show(); check.run(); });
        }, "zb-steer").start());
        small(c, "Changing the radio firmware (coordinator ⇄ router) is done from a PC: tools\\zigbee_fw.bat.");
        check.run();
    }

    private void saveDash(java.util.Map<String, String> m) {
        PanelService sv = PanelService.instance;
        PanelHttp.dashSettings(sv, cfg, m);
        if (sv != null) sv.reload(); else PanelService.start(this);
        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ widgets
    private LinearLayout.LayoutParams wrap() { return new LinearLayout.LayoutParams(-1, -2); }

    /** a rounded card in the body; optional explanation on top */
    private LinearLayout card(String explain) {
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.round(this, Ui.CARD, 18));
        int p = dp(Kit.compact ? 14 : 20);
        c.setPadding(p, p, p, p);
        if (explain != null) { TextView t = small(c, explain); t.setPadding(0, 0, 0, dp(6)); }
        LinearLayout.LayoutParams l = wrap(); l.topMargin = dp(12);
        body.addView(c, l);
        return c;
    }
    private void note(String s) {
        TextView t = Ui.text(this, s, sp(14), Ui.SUB, false); t.setSingleLine(false);
        LinearLayout.LayoutParams l = wrap(); l.topMargin = dp(12);
        body.addView(t, l);
    }
    private TextView small(LinearLayout c, String s) {
        TextView t = Ui.text(this, s, sp(14), Ui.SUB, false); t.setSingleLine(false);
        c.addView(t, wrap());
        return t;
    }
    /** "label …… value" row; returns the value view */
    private TextView info(LinearLayout c, String label) {
        LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, dp(6), 0, dp(6));
        r.addView(Ui.text(this, label, sp(13), Ui.SUB, false));
        TextView v = Ui.text(this, "…", sp(17), Ui.TEXT, false); v.setSingleLine(false); v.setMaxLines(3);
        r.addView(v);
        c.addView(r, wrap());
        return v;
    }
    private EditText field(LinearLayout c, String label, String value, String hint, boolean secret) {
        TextView l = Ui.text(this, label, sp(13), Ui.SUB, false);
        l.setPadding(0, dp(10), 0, dp(4));
        c.addView(l, wrap());
        EditText e = new EditText(this);
        e.setText(value); e.setHint(hint); e.setTextColor(Ui.TEXT); e.setHintTextColor(Ui.SUB);
        e.setSingleLine(true); e.setTextSize(sp(17));
        e.setBackground(Ui.round(this, Ui.BUTTON, 12));
        e.setPadding(dp(14), 0, dp(14), 0);
        if (secret) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        c.addView(e, new LinearLayout.LayoutParams(-1, dp(48)));
        return e;
    }
    private Switch toggle(LinearLayout c, String label, boolean on) {
        Switch s = new Switch(this);
        s.setText(label); s.setTextColor(Ui.TEXT); s.setTextSize(sp(16)); s.setChecked(on);
        s.setPadding(0, dp(8), 0, dp(8));
        c.addView(s, wrap());
        return s;
    }
    /** a row that cycles through options: "Label  –  value ›" */
    private Button choice(LinearLayout c, String label, String value) {
        Button b = Ui.button(this, "");
        b.setTextSize(sp(16)); b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        setChoice(b, label, value);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, dp(52)); l.topMargin = dp(10);
        c.addView(b, l);
        return b;
    }
    private void setChoice(Button b, String label, String value) { b.setText(label + ":  " + value + "   ›"); }
    private Button primary(LinearLayout c, String text) {
        Button b = Ui.button(this, text);
        b.setTextSize(sp(17)); b.setTextColor(0xFFFFFFFF); b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(Ui.round(this, Ui.ACCENT, 14));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, dp(52)); l.topMargin = dp(16);
        c.addView(b, l);
        return b;
    }
    private Button plain(LinearLayout c, String text) {
        Button b = Ui.button(this, text);
        b.setTextSize(sp(16));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, dp(52)); l.topMargin = dp(10);
        c.addView(b, l);
        return b;
    }

    private DashHub hub() { return PanelService.instance == null ? null : PanelService.instance.hub; }
    private String version() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; } }

    // ------------------------------------------------------------------ live status
    @Override protected void onResume() { super.onResume(); PanelService.addListener(this); refreshLive(); }
    @Override protected void onPause() { PanelService.removeListener(this); super.onPause(); }

    @Override public void onUpdate(NowPlaying n, Bitmap a) { last = n; runOnUiThread(this::refreshLive); }

    private void refreshLive() {
        if (statusMusic != null) {
            PanelService s = PanelService.instance;
            NowPlaying n = last;
            statusMusic.setText(s == null ? "service not running" : n == null ? "starting…" : s.statusLine(n));
            DashHub hub = hub();
            statusHa.setText(hub == null || hub.ha == null ? "not set up – Sign in" : hub.ha.connected ? "connected" : hub.ha.status);
            statusSync.setText(!cfg.player() ? "off" : s == null || s.snap == null ? "…" : (s.snap.connected ? "connected" : "connecting…")
                    + (s.snap.restarts > 0 ? " · restarts " + s.snap.restarts : ""));
            statusUser.setText(cfg.haUser().isEmpty() ? "not signed in" : cfg.haUser());
            statusServer.setText(cfg.host());
            statusId.setText(cfg.maPlayerId());
        }
        if (logView != null) logView.setText(Log.dump());
    }
}
