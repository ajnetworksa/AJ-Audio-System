package com.ajnetwork.ajpanel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * The Music Assistant library as the panel shows it (Music page): songs first, the user's OWN playlists (not the hundreds
 * a streaming provider imports), albums, artists, radio, recent, search.
 *
 * <p>Personal playlists (INTEGRATION.md C15): Music Assistant has no per-user playlists, so the owner is written into the
 * name – {@code "Chill (@ahmed)"} belongs to the MA user "ahmed", {@code "Party (@all)"} is shared with everyone.
 * Panels and the client app show only the signed-in user's playlists + shared ones, with the tag hidden.</p>
 */
public final class Library {
    private Library() { }

    public static class Item {
        public String type = "", name = "", sub = "", uri = "", image = "", id = "", provider = "";
        /** playlist name without the owner tag */
        public String title() { return plain(name); }
    }

    public static final String RECENT = "recent", PLAYLISTS = "playlists", ALBUMS = "albums", ARTISTS = "artists",
            RADIO = "radios", SONGS = "tracks", MINE = "mine";

    // ------------------------------------------------------------------ personal playlists (C15)
    private static volatile String meCache = "";
    /** the Music Assistant user this panel / app is signed in as (auth/me), "" when unknown */
    public static String me(Ma ma) {
        if (!meCache.isEmpty()) return meCache;
        try {
            Object r = ma.cmd("auth/me", new JSONObject());
            if (r instanceof JSONObject) meCache = ((JSONObject) r).optString("username", ((JSONObject) r).optString("display_name", ""));
        } catch (Exception ignored) { }
        return meCache;
    }
    public static void forgetMe() { meCache = ""; }
    static String tag(String user) { return " (@" + user.trim().toLowerCase(java.util.Locale.ROOT) + ")"; }
    /** "Chill (@ahmed)" → "Chill" */
    public static String plain(String name) { return name == null ? "" : name.replaceAll("\\s*\\(@[^)]*\\)\\s*$", ""); }
    /** mine or shared */
    public static boolean visible(String name, String user) {
        String n = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(" (@all)") || (!user.isEmpty() && n.endsWith(tag(user)));
    }
    /** my + shared playlists */
    public static List<Item> myPlaylists(Ma ma) throws Exception {
        String user = me(ma);
        Object r = ma.cmd("music/playlists/library_items", new JSONObject().put("limit", 500).put("order_by", "sort_name").put("search", "(@"));
        List<Item> all = parse(r instanceof JSONArray ? (JSONArray) r : r instanceof JSONObject ? ((JSONObject) r).optJSONArray("items") : null), out = new ArrayList<>();
        for (Item it : all) if (visible(it.name, user)) out.add(it);
        return out;
    }
    public static List<Item> playlistTracks(Ma ma, Item pl) throws Exception {
        Object r = ma.cmd("music/playlists/playlist_tracks", new JSONObject().put("item_id", pl.id).put("provider_instance_id_or_domain", pl.provider.isEmpty() ? "library" : pl.provider));
        return parse(r instanceof JSONArray ? (JSONArray) r : r instanceof JSONObject ? ((JSONObject) r).optJSONArray("items") : null);
    }
    /** creates "name (@me)" (or "(@all)" when shared) and returns its library id */
    public static String createPlaylist(Ma ma, String name, boolean shared) throws Exception {
        String user = me(ma);
        if (!shared && user.isEmpty()) throw new Exception("not signed in to Music Assistant");
        Object r = ma.cmd("music/playlists/create_playlist", new JSONObject().put("name", name.trim() + (shared ? " (@all)" : tag(user))));
        if (r instanceof JSONObject) return ((JSONObject) r).optString("item_id");
        throw new Exception("Music Assistant did not create the playlist");
    }
    public static void addToPlaylist(Ma ma, String playlistId, String uri) throws Exception {
        ma.cmd("music/playlists/add_playlist_tracks", new JSONObject().put("db_playlist_id", playlistId).put("uris", new JSONArray().put(uri)));
    }

    /** blocking – call from a background thread */
    public static List<Item> load(Ma ma, String tab) throws Exception {
        Object r;
        if (MINE.equals(tab)) return myPlaylists(ma);
        if (RECENT.equals(tab)) {
            r = ma.cmd("music/recently_played_items", new JSONObject().put("limit", 40));
        } else {
            JSONObject a = new JSONObject().put("limit", 120).put("order_by", SONGS.equals(tab) ? "timestamp_added_desc" : "sort_name");
            if (SONGS.equals(tab)) a.put("favorite", true);
            r = ma.cmd("music/" + tab + "/library_items", a);
            // nothing marked as favourite yet → just the newest songs
            if (SONGS.equals(tab) && r instanceof JSONArray && ((JSONArray) r).length() == 0)
                r = ma.cmd("music/tracks/library_items", new JSONObject().put("limit", 120).put("order_by", "timestamp_added_desc"));
        }
        return parse(r instanceof JSONArray ? (JSONArray) r : r instanceof JSONObject ? ((JSONObject) r).optJSONArray("items") : null);
    }

    /** search everything; returns sections in display order */
    public static List<List<Item>> search(Ma ma, String q) throws Exception {
        Object r = ma.cmd("music/search", new JSONObject().put("search_query", q).put("limit", 12)
                .put("media_types", new JSONArray().put("track").put("album").put("artist").put("playlist").put("radio")));
        List<List<Item>> out = new ArrayList<>();
        if (!(r instanceof JSONObject)) return out;
        JSONObject o = (JSONObject) r;
        for (String k : new String[]{"tracks", "artists", "albums", "playlists", "radio"}) out.add(parse(o.optJSONArray(k)));
        String user = me(ma);
        List<Item> pl = new ArrayList<>(); for (Item it : out.get(3)) if (visible(it.name, user)) pl.add(it);
        out.set(3, pl);
        return out;
    }

    static List<Item> parse(JSONArray a) {
        List<Item> l = new ArrayList<>();
        if (a == null) return l;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optString("uri", "").isEmpty()) continue;
            Item it = new Item();
            it.type = o.optString("media_type", "");
            it.name = o.optString("name", "");
            it.uri = o.optString("uri");
            it.id = o.optString("item_id", "");
            it.provider = o.optString("provider", "");
            it.image = imageUrl(o);
            JSONArray ar = o.optJSONArray("artists");
            StringBuilder sb = new StringBuilder();
            if (ar != null) for (int k = 0; k < ar.length() && k < 2; k++) {
                JSONObject x = ar.optJSONObject(k);
                if (x != null) sb.append(sb.length() > 0 ? ", " : "").append(x.optString("name"));
            }
            if (sb.length() == 0 && !o.isNull("owner")) sb.append(o.optString("owner", ""));
            if (sb.length() == 0 && "radio".equals(it.type)) sb.append("Radio");
            if (sb.length() == 0 && "playlist".equals(it.type)) sb.append("Playlist");
            // from YouTube Music (search results that are not in the library yet): say so
            if (it.provider.startsWith("ytmusic") || it.uri.startsWith("ytmusic")) sb.append(sb.length() > 0 ? " · " : "").append("YouTube");
            it.sub = sb.toString();
            l.add(it);
        }
        return l;
    }

    /** image of a media item / item mapping → URL the panel can load (relative URLs go to the MA server) */
    static String imageUrl(JSONObject o) {
        JSONObject img = o.optJSONObject("image");
        if (img == null) {
            JSONObject md = o.optJSONObject("metadata");
            JSONArray imgs = md == null ? null : md.optJSONArray("images");
            if (imgs != null) for (int i = 0; i < imgs.length(); i++) {
                JSONObject x = imgs.optJSONObject(i);
                if (x != null && "thumb".equals(x.optString("type"))) { img = x; break; }
            }
            if (img == null && imgs != null && imgs.length() > 0) img = imgs.optJSONObject(0);
        }
        if (img == null) return "";
        String proxy = img.isNull("proxy_id") ? "" : img.optString("proxy_id", "");
        if (!proxy.isEmpty()) return "/imageproxy/" + proxy + "?size=256";
        String path = img.optString("path", "");
        if (path.isEmpty()) return "";
        if (img.optBoolean("remotely_accessible", false) && path.startsWith("http")) return path;
        try {
            return "/imageproxy?path=" + URLEncoder.encode(path, "UTF-8") + "&provider=" + URLEncoder.encode(img.optString("provider", ""), "UTF-8") + "&size=256";
        } catch (Exception e) { return ""; }
    }
}
