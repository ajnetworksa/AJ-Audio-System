package com.ajnetwork.ajpanel;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

/**
 * "AJ-only mode" (0.19.0): the panel shows only our screens. AJ Panel is the fixed home screen, Android's own swipe-down
 * (notifications, quick settings) is closed – ours ({@link QuickPanel}) takes its place – and the panel's stock apps are not
 * on the Apps page. Set by tools\panel_aj_only.bat or Settings → Panel (installer PIN). Everything is undone by turning it off.
 *
 * Official Android ways only: device owner where the panel allows it, else the panel's own adb the owner allowed for updates
 * (that flag is lost at every reboot, so it is sent again when AJ Panel starts).
 */
final class AjOnly {
    static volatile String state = "off";

    static boolean on(Context c) { return new Cfg(c).prefs().getBoolean("aj_only", false); }

    static void set(Context c, boolean on) {
        new Cfg(c).edit().putBoolean("aj_only", on).commit();
        if (on) homeAlias(c, true);   // off keeps us as home: without a vendor launcher the panel would have no home screen
        apply(c);
    }

    /** offer AJ Panel as a home screen. Only the app itself may switch its own component on – adb may not (BUG-052) */
    static void homeAlias(Context c, boolean on) {
        c.getPackageManager().setComponentEnabledSetting(alias(c),
                on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
        Log.i("home screen: AJ Panel " + (on ? "offered" : "not offered"));
    }
    private static ComponentName alias(Context c) { return new ComponentName(c.getPackageName(), "com.ajnetwork.ajpanel.HomeAlias"); }

    /** package of the current home screen ("android" = none chosen yet, Android asks) */
    static String homeApp(Context c) {
        try {
            ResolveInfo r = c.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
            return r == null || r.activityInfo == null ? "" : r.activityInfo.packageName;
        } catch (Exception e) { return ""; }
    }

    /** at start of the service and after every change */
    static void apply(Context c0) {
        final Context c = c0.getApplicationContext();
        new Thread(() -> { synchronized (AjOnly.class) { applyNow(c); } }, "aj-only").start();
    }

    private static void applyNow(Context c) {
        boolean on = on(c);
        // never used on this panel: leave everything alone
        if (!on && !new Cfg(c).prefs().getBoolean("aj_only_applied", false)) { state = "off"; return; }
        String how;
        if (AdminReceiver.owner(c)) how = policies(c, on) ? "device owner" : "device owner refused";
        else if (LocalAdb.ok(c)) {
            String r = null;
            for (int k = 0; k < 6 && r == null; k++) {   // right after a restart adb needs a moment
                if (k > 0) try { Thread.sleep(10_000); } catch (InterruptedException e) { return; }
                r = LocalAdb.run(c, "cmd statusbar send-disable-flag " + (on ? "statusbar-expansion" : "none"));
            }
            how = r == null ? "local adb not reachable" : r.isEmpty() ? "local adb" : "swipe-down stays: " + r;
        } else how = "swipe-down stays (no device owner)";
        new Cfg(c).edit().putBoolean("aj_only_applied", on).apply();
        state = (on ? "on" : "off") + " · " + how;
        Log.i("aj-only: " + state + " · home " + homeApp(c));
    }

    static boolean policies(Context c, boolean on) {
        DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        ComponentName admin = AdminReceiver.component(c);
        boolean ok = true;
        try {
            dpm.clearPackagePersistentPreferredActivities(admin, c.getPackageName());
            if (on) {
                IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
                f.addCategory(Intent.CATEGORY_HOME); f.addCategory(Intent.CATEGORY_DEFAULT);
                dpm.addPersistentPreferredActivity(admin, f, alias(c));
            }
        } catch (Exception e) { ok = false; Log.e("aj-only home", e); }
        try { ok &= dpm.setStatusBarDisabled(admin, on); } catch (Exception e) { ok = false; Log.e("aj-only status bar", e); }
        try { dpm.setKeyguardDisabled(admin, on); } catch (Exception e) { Log.e("aj-only lock screen", e); }
        return ok;
    }
}
