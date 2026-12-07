package com.ajnetwork.aj_audio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** "Not now" on a "Play in my room" offer (AutoRoute): no offers for that app for an hour. */
public class RouteReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String pkg = i.getStringExtra("pkg");
        if (AutoRoute.SNOOZE.equals(i.getAction()) && pkg != null)
            Capture.prefs(c).edit().putLong("snooze_" + pkg, System.currentTimeMillis() + 60 * 60_000L).apply();
        AutoRoute.cancel(c);
    }
}
