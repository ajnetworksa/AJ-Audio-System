package com.ajnetwork.ajpanel;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * YouTube links → Music Assistant (INTEGRATION.md C16). A video shared from the YouTube app (or pasted into Music search)
 * plays through Music Assistant's YouTube Music provider: the same video id works on YouTube Music, so every room plays
 * it in sync as normal music – no screen capture, light on the panel, works on Android 8.1 panels too.
 * Needs the YouTube Music provider set up in Music Assistant (docs/youtube.md); without it Music Assistant answers with an error.
 *
 * <p>Pure Java (no Android classes) so the JVM test can check it.</p>
 */
public final class YouTube {
    private YouTube() { }

    /** a playable YouTube thing: {@code uri} is what goes to Music Assistant's play_media */
    public static final class Link {
        public final String kind, id, uri;
        Link(String kind, String id) { this.kind = kind; this.id = id; this.uri = "ytmusic://" + kind + "/" + id; }
        @Override public String toString() { return uri; }
    }

    /** the official YouTube apps (phone/tablet, TV) – used for the YouTube button */
    public static final String[] APPS = {"com.google.android.youtube", "com.google.android.youtube.tv", "com.google.android.apps.youtube.music"};

    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"']+", Pattern.CASE_INSENSITIVE);
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern LIST_ID = Pattern.compile("[A-Za-z0-9_-]{10,64}");

    /** first YouTube / YouTube Music link in a shared text ("Check this out https://youtu.be/…"), or null */
    public static Link parse(String text) {
        if (text == null) return null;
        Matcher m = URL.matcher(text);
        while (m.find()) {
            Link l = parseUrl(m.group());
            if (l != null) return l;
        }
        return null;
    }

    static Link parseUrl(String url) {
        String rest = url.replaceFirst("(?i)^https?://", "");
        int slash = rest.indexOf('/');
        String host = (slash < 0 ? rest : rest.substring(0, slash)).toLowerCase(Locale.ROOT);
        int colon = host.indexOf(':'); if (colon >= 0) host = host.substring(0, colon);
        String pathQuery = slash < 0 ? "" : rest.substring(slash);
        int hash = pathQuery.indexOf('#'); if (hash >= 0) pathQuery = pathQuery.substring(0, hash);
        int q = pathQuery.indexOf('?');
        String path = q < 0 ? pathQuery : pathQuery.substring(0, q), query = q < 0 ? "" : pathQuery.substring(q + 1);
        String[] seg = path.replaceAll("^/+", "").split("/");
        String first = seg.length > 0 ? seg[0] : "", second = seg.length > 1 ? seg[1] : "";

        if (host.equals("youtu.be")) return video(first);
        if (!(host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtube-nocookie.com") || host.endsWith(".youtube-nocookie.com")))
            return null;
        String v = param(query, "v"), list = param(query, "list");
        switch (first) {
            case "watch": { Link l = video(v); if (l != null) return l; break; }
            case "shorts": case "live": case "embed": case "v": case "e": { Link l = video(second); if (l != null) return l; break; }
            default: break;
        }
        if (list != null && LIST_ID.matcher(list).matches() && !list.startsWith("RD"))   // RD… = endless "mix", not a real playlist
            return new Link(list.startsWith("OLAK5uy_") ? "album" : "playlist", list);
        if ("browse".equals(first) && second.startsWith("MPRE")) return new Link("album", second);
        if ("channel".equals(first) && second.startsWith("UC")) return new Link("artist", second);
        return video(v);
    }

    private static Link video(String id) {
        return id != null && VIDEO_ID.matcher(id).matches() ? new Link("track", id) : null;
    }

    private static String param(String query, String key) {
        for (String kv : query.split("&")) {
            int e = kv.indexOf('=');
            if (e > 0 && kv.substring(0, e).equals(key)) return kv.substring(e + 1);
        }
        return null;
    }
}
