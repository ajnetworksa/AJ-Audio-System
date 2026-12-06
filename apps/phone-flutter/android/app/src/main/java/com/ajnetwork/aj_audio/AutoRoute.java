package com.ajnetwork.aj_audio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * "Offer to play in my room" (O16): when another app starts playing on this phone, a notification offers the best way
 * to hear it in the user's own room – one tap, no Cast:
 *  - Spotify + Spotify Connect in Music Assistant → "open Spotify → devices → <room>" (Spotify plays on the panels itself);
 *  - YouTube / YouTube Music + YouTube Music in Music Assistant → tip: Share → AJ Audio Client (panels play it in sync,
 *    the phone is free), plus "Play in <room>" right away;
 *  - every other app → "Play in <room>" = "Play my phone" (Android playback capture) to that room, "Other room…", "Not now".
 * Needs notification access (MediaWatch sees which app plays). Android still asks its own "Start recording or casting?"
 * question when capture starts, unless the installer switched it off for this phone (tools\phone_allow_capture.bat).
 * Offers are not repeated for the same app for 10 minutes; "Not now" silences that app for an hour.
 */
public final class AutoRoute {
    private AutoRoute() { }
    static final int NID = 21;
    static final String SNOOZE = "com.ajnetwork.aj_audio.ROUTE_SNOOZE";
    private static final String SPOTIFY = "com.spotify.music";
    private static final String[] YOUTUBE = {"com.google.android.youtube", "com.google.android.apps.youtube.music", "app.revanced.android.youtube"};
    private static String offeredPkg = "";
    private static long offeredAt;

    static void configure(Context c, String room, String roomName, boolean offer, boolean autoStop, boolean spotify, boolean youTube) {
        SharedPreferences.Editor e = Capture.prefs(c).edit()
                .putBoolean("offer", offer).putBoolean("auto_stop", autoStop)
                .putBoolean("spotify_connect", spotify).putBoolean("ytmusic", youTube);
        if (room != null && !room.isEmpty()) e.putString("my_room", room).putString("my_room_name", roomName == null ? "" : roomName);
        e.apply();
        if (!offer) cancel(c);
    }

    static boolean autoStop(Context c) { return Capture.prefs(c).getBoolean("auto_stop", true); }

    private static boolean isYouTube(String pkg) { for (String y : YOUTUBE) if (y.equals(pkg)) return true; return false; }

    /** another app's media session started playing */
    static synchronized void onPlaying(Context c, String pkg, String app, String title) {
        SharedPreferences p = Capture.prefs(c);
        if (!p.getBoolean("offer", true) || CaptureService.running || c.getPackageName().equals(pkg)) return;
        String room = p.getString("my_room", ""), roomName = p.getString("my_room_name", "");
        if (room.isEmpty() || p.getString("server", "").isEmpty()) return;
        long now = System.currentTimeMillis();
        if (now < p.getLong("snooze_" + pkg, 0)) return;
        if (pkg.equals(offeredPkg) && now - offeredAt < 10 * 60_000L) return;
        offeredPkg = pkg; offeredAt = now;

        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel("route", "Offers to play in my room", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setSound(null, null);
        ch.setDescription("When an app starts music on this phone: play it in your room with one tap");
        nm.createNotificationChannel(ch);
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        String where = roomName.isEmpty() ? "my room" : roomName;
        boolean spotify = SPOTIFY.equals(pkg) && p.getBoolean("spotify_connect", false);
        boolean yt = isYouTube(pkg) && p.getBoolean("ytmusic", false);

        Notification.Builder b = new Notification.Builder(c, "route")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setAutoCancel(true).setOnlyAlertOnce(true)
                .setTimeoutAfter(3 * 60_000L)
                .setCategory(Notification.CATEGORY_RECOMMENDATION);
        PendingIntent snooze = PendingIntent.getBroadcast(c, 3, new Intent(c, RouteReceiver.class).setAction(SNOOZE).putExtra("pkg", pkg), flags);
        if (spotify) {
            Intent open = c.getPackageManager().getLaunchIntentForPackage(SPOTIFY);
            b.setContentTitle("Play Spotify in " + where)
                    .setContentText("In Spotify tap the devices icon → " + where + " (Spotify Connect: best sound, phone stays free)")
                    .setStyle(new Notification.BigTextStyle().bigText("In Spotify tap the devices icon and pick " + where
                            + ". Spotify then plays on the panels by itself – your phone stays free and can leave home."));
            if (open != null) b.setContentIntent(PendingIntent.getActivity(c, 4, open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags))
                    .addAction(new Notification.Action.Builder(null, "Open Spotify", PendingIntent.getActivity(c, 5, open, flags)).build());
            b.addAction(new Notification.Action.Builder(null, "Use Play my phone", playIntent(c, room, roomName, 6, flags)).build());
        } else {
            String what = title == null || title.isEmpty() ? app + " is playing" : app + ": " + title;
            String text = yt ? "Tip: YouTube → Share → AJ Audio Client plays it in sync and keeps your phone free"
                    : "Tap to hear it there – your phone's sound goes to " + where;
            b.setContentTitle("Play in " + where + "?").setContentText(what)
                    .setStyle(new Notification.BigTextStyle().bigText(what + "\n" + text))
                    .setContentIntent(playIntent(c, room, roomName, 7, flags))
                    .addAction(new Notification.Action.Builder(null, "Play in " + where, playIntent(c, room, roomName, 8, flags)).build())
                    .addAction(new Notification.Action.Builder(null, "Other room…", PendingIntent.getActivity(c, 9,
                            new Intent(c, PickerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)).build());
        }
        b.addAction(new Notification.Action.Builder(null, "Not now", snooze).build());
        try { nm.notify(NID, b.build()); } catch (SecurityException ignored) { }   // Android 13+ without notification permission
    }

    /** the app stopped / paused: the offer is no longer useful */
    static synchronized void onStopped(Context c, String pkg) {
        if (pkg.equals(offeredPkg)) cancel(c);
    }

    static void cancel(Context c) {
        try { c.getSystemService(NotificationManager.class).cancel(NID); } catch (Exception ignored) { }
    }

    private static PendingIntent playIntent(Context c, String room, String roomName, int req, int flags) {
        Intent i = new Intent(c, CaptureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("target", room).putExtra("targetName", roomName);
        return PendingIntent.getActivity(c, req, i, flags);
    }

    /** "Not now": no offers for this app for an hour */
    public static class RouteReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            String pkg = i.getStringExtra("pkg");
            if (SNOOZE.equals(i.getAction()) && pkg != null)
                Capture.prefs(c).edit().putLong("snooze_" + pkg, System.currentTimeMillis() + 60 * 60_000L).apply();
            cancel(c);
        }
    }
}
