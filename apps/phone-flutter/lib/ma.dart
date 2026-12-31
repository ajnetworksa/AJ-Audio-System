import 'dart:convert';
import 'package:http/http.dart' as http;

/// a song / album / artist / playlist / radio from Music Assistant (library, search, playlist)
class MediaItem {
  final String type, name, sub, uri, image, id, provider;
  const MediaItem({this.type = '', this.name = '', this.sub = '', this.uri = '', this.image = '', this.id = '', this.provider = ''});

  /// playlist name without the owner tag (C15): "Chill (@ahmed)" → "Chill"
  String get title => plainName(name);
  bool get isTrack => type == 'track';
  bool get fromYouTube => provider.startsWith('ytmusic') || uri.startsWith('ytmusic');

  static MediaItem? from(dynamic o) {
    if (o is! Map) return null;
    final uri = '${o['uri'] ?? ''}';
    if (uri.isEmpty) return null;
    final type = '${o['media_type'] ?? ''}';
    final provider = '${o['provider'] ?? ''}';
    final names = <String>[];
    for (final a in (o['artists'] as List? ?? const [])) {
      if (a is Map && names.length < 2) names.add('${a['name'] ?? ''}');
    }
    var sub = names.where((x) => x.isNotEmpty).join(', ');
    if (sub.isEmpty && o['owner'] != null) sub = '${o['owner']}';
    if (sub.isEmpty && type == 'radio') sub = 'Radio';
    if (sub.isEmpty && type == 'playlist') sub = 'Playlist';
    if (provider.startsWith('ytmusic') || uri.startsWith('ytmusic')) sub = sub.isEmpty ? 'YouTube' : '$sub · YouTube';
    return MediaItem(type: type, name: '${o['name'] ?? ''}', sub: sub, uri: uri, image: _imageUrl(o), id: '${o['item_id'] ?? ''}', provider: provider);
  }

  /// image of an item → URL (relative ones go to the Music Assistant server, see [Ma.abs])
  static String _imageUrl(Map o) {
    dynamic img = o['image'];
    if (img is! Map) {
      final imgs = (o['metadata'] is Map ? (o['metadata'] as Map)['images'] : null) as List?;
      img = null;
      for (final x in imgs ?? const []) {
        if (x is Map && x['type'] == 'thumb') {
          img = x;
          break;
        }
      }
      if (img == null && imgs != null && imgs.isNotEmpty) img = imgs.first;
    }
    if (img is! Map) return '';
    final proxy = '${img['proxy_id'] ?? ''}';
    if (proxy.isNotEmpty && proxy != 'null') return '/imageproxy/$proxy?size=256';
    final path = '${img['path'] ?? ''}';
    if (path.isEmpty) return '';
    if (img['remotely_accessible'] == true && path.startsWith('http')) return path;
    return '/imageproxy?path=${Uri.encodeQueryComponent(path)}&provider=${Uri.encodeQueryComponent('${img['provider'] ?? ''}')}&size=256';
  }
}

/// "Chill (@ahmed)" → "Chill"
String plainName(String name) => name.replaceAll(RegExp(r'\s*\(@[^)]*\)\s*$'), '');

List<MediaItem> _items(dynamic r) {
  final list = r is List ? r : (r is Map ? r['items'] as List? : null);
  return (list ?? const []).map(MediaItem.from).whereType<MediaItem>().toList();
}

/// Music Assistant HTTP API: POST /api {message_id, command, args}, Bearer token.
class MaException implements Exception {
  final int code;
  final String message;
  MaException(this.code, this.message);
  @override
  String toString() => '$code: $message';
}

class Ma {
  String base; // e.g. http://192.168.1.10:8095 (typed or found)
  String token;
  Ma(this.base, this.token);

  Future<dynamic> cmd(String command, [Map<String, dynamic> args = const {}]) async {
    final r = await http
        .post(Uri.parse('$base/api'),
            headers: {
              'Content-Type': 'application/json',
              if (token.isNotEmpty) 'Authorization': 'Bearer $token',
            },
            body: jsonEncode({
              'message_id': DateTime.now().microsecondsSinceEpoch.toString(),
              'command': command,
              'args': args,
            }))
        .timeout(const Duration(seconds: 15));
    if (r.statusCode >= 400) throw MaException(r.statusCode, r.body);
    final b = utf8.decode(r.bodyBytes).trim();
    if (b.isEmpty || b == 'null') return null;
    return jsonDecode(b);
  }

  Future<String> login(String user, String pass, String device) async {
    final r = await cmd('auth/login', {'username': user, 'password': pass, 'device_name': device});
    if (r is Map && r['success'] == true && r['access_token'] != null) {
      token = r['access_token'];
      try {
        final t = await cmd('auth/token/create', {'name': device});
        if (t is String && t.isNotEmpty) token = t;
      } catch (_) {}
      return token;
    }
    throw MaException(401, r is Map ? (r['error'] ?? 'login failed').toString() : 'login failed');
  }

  Future<List<Map<String, dynamic>>> players() async {
    final r = await cmd('players/all', {'return_unavailable': false});
    return (r as List? ?? []).cast<Map<String, dynamic>>();
  }

  /// who is playing per panel – only the AJ server (AJ Snap provider) has this. On the official Music Assistant
  /// asking would log an ERROR every time, so first check (every 30 min) whether the provider is there at all.
  bool _ajServer = false;
  DateTime _ajChecked = DateTime(2000);
  Future<Map<String, Map<String, dynamic>>> ajPanels() async {
    if (DateTime.now().difference(_ajChecked).inMinutes >= 30) {
      _ajChecked = DateTime.now();
      try {
        _ajServer = (await providers()).any((p) => p['domain'] == 'ajsnap');
      } catch (_) {
        _ajServer = false;
      }
    }
    if (!_ajServer) return {};
    try {
      final r = await cmd('ajsnap/panels');
      return {for (final p in (r as List).cast<Map<String, dynamic>>()) p['player_id'] as String: p};
    } catch (_) {
      return {};
    }
  }

  Future<void> setMembers(String leader, {List<String> add = const [], List<String> remove = const []}) =>
      cmd('players/cmd/set_members', {
        'target_player': leader,
        if (add.isNotEmpty) 'player_ids_to_add': add,
        if (remove.isNotEmpty) 'player_ids_to_remove': remove,
      });
  Future<void> ungroup(String id) => cmd('players/cmd/ungroup', {'player_id': id});
  Future<void> volume(String id, int v) => cmd('players/cmd/volume_set', {'player_id': id, 'volume_level': v});
  Future<void> groupVolume(String id, int v) => cmd('players/cmd/group_volume', {'player_id': id, 'volume_level': v});
  Future<void> mute(String id, bool m) => cmd('players/cmd/volume_mute', {'player_id': id, 'muted': m});
  Future<void> simple(String c, String id) => cmd('players/cmd/$c', {'player_id': id});
  Future<void> playUrl(String queueId, String url) =>
      cmd('player_queues/play_media', {'queue_id': queueId, 'media': url, 'option': 'replace'});

  // ---- groups / plugins ----
  /// loaded provider instances (domain, instance_id, ...)
  Future<List<Map<String, dynamic>>> providers() async {
    final r = await cmd('providers');
    return (r as List? ?? []).cast<Map<String, dynamic>>();
  }

  Future<String?> providerInstance(String domain) async {
    for (final p in await providers()) {
      if (p['domain'] == domain) return (p['instance_id'] ?? p['lookup_key'] ?? domain).toString();
    }
    return null;
  }

  /// permanent, named group ("Sync group" in Music Assistant) - returns the new group player
  Future<Map<String, dynamic>?> createGroup(String name, List<String> members) async {
    final inst = await providerInstance('sync_group');
    if (inst == null) throw MaException(404, 'Sync group provider not found in Music Assistant');
    final r = await cmd('players/create_group_player',
        {'provider': inst, 'name': name, 'members': members, 'dynamic': true});
    return r is Map<String, dynamic> ? r : null;
  }

  /// rename a saved group (also its AirPlay name). Needs an MA admin login (config.players.write).
  Future<void> renamePlayer(String id, String name) =>
      cmd('config/players/save', {'player_id': id, 'values': {'name': name}});

  Future<void> removeGroup(String id) => cmd('players/remove_group_player', {'player_id': id});

  /// expose a player/group as AirPlay receiver ("<name> | Music Assistant")
  Future<bool> setAirplayReceiver(String playerId, bool on) async {
    final inst = await providerInstance('airplay_receiver');
    if (inst == null) return false;
    await cmd('config/players/save', {
      'player_id': playerId,
      'values': {'$inst||plugin||enabled': on},
    });
    return true;
  }

  /// player ids that currently have the AirPlay receiver enabled
  Future<Set<String>> airplayReceiverPlayers() async {
    try {
      final inst = await providerInstance('airplay_receiver');
      if (inst == null) return {};
      final v = await cmd('config/providers/get_value', {'instance_id': inst, 'key': 'connected_players'});
      return {for (final x in (v as List? ?? [])) x.toString()};
    } catch (_) {
      return {};
    }
  }

  // ---- library, search, personal playlists (C15) ----
  /// absolute URL for a picture / path from Music Assistant
  String abs(String u) => u.isEmpty || u.startsWith('http') ? u : '$base${u.startsWith('/') ? '' : '/'}$u';

  String _me = '';
  /// the Music Assistant user this app is signed in as (lower case), '' when unknown
  Future<String> me() async {
    if (_me.isNotEmpty) return _me;
    try {
      final r = await cmd('auth/me');
      if (r is Map) {
        _me = '${r['username'] ?? r['display_name'] ?? ''}'.trim().toLowerCase();
        displayName = '${r['display_name'] ?? r['username'] ?? ''}'.trim();
      }
    } catch (_) {}
    return _me;
  }

  String displayName = '';
  void forgetMe() {
    _me = '';
    displayName = '';
  }

  static String _tag(String user) => ' (@${user.trim().toLowerCase()})';
  /// mine or shared ("(@all)")
  static bool visiblePlaylist(String name, String user) {
    final n = name.toLowerCase();
    return n.endsWith(' (@all)') || (user.isNotEmpty && n.endsWith(_tag(user)));
  }

  static const songs = 'tracks', mine = 'mine', albums = 'albums', artists = 'artists', radio = 'radios', recent = 'recent';

  Future<List<MediaItem>> library(String tab) async {
    if (tab == mine) return myPlaylists();
    if (tab == recent) return _items(await cmd('music/recently_played_items', {'limit': 40}));
    var r = await cmd('music/$tab/library_items', {
      'limit': 150,
      'order_by': tab == songs ? 'timestamp_added_desc' : 'sort_name',
      if (tab == songs) 'favorite': true,
    });
    // nothing marked as favourite yet → the newest songs
    if (tab == songs && _items(r).isEmpty) {
      r = await cmd('music/tracks/library_items', {'limit': 150, 'order_by': 'timestamp_added_desc'});
    }
    return _items(r);
  }

  /// search everything (also YouTube Music once it is added in Music Assistant); playlists: only mine + shared
  Future<Map<String, List<MediaItem>>> search(String q) async {
    final r = await cmd('music/search', {
      'search_query': q,
      'limit': 15,
      'media_types': ['track', 'artist', 'album', 'playlist', 'radio'],
    });
    final out = <String, List<MediaItem>>{};
    if (r is! Map) return out;
    final user = await me();
    for (final k in const ['tracks', 'artists', 'albums', 'playlists', 'radio']) {
      var l = _items(r[k]);
      if (k == 'playlists') l = l.where((x) => visiblePlaylist(x.name, user)).toList();
      if (l.isNotEmpty) out[k] = l;
    }
    return out;
  }

  Future<List<MediaItem>> myPlaylists() async {
    final user = await me();
    final r = await cmd('music/playlists/library_items', {'limit': 500, 'order_by': 'sort_name', 'search': '(@'});
    return _items(r).where((x) => visiblePlaylist(x.name, user)).toList();
  }

  Future<List<MediaItem>> playlistTracks(MediaItem pl) async => _items(await cmd('music/playlists/playlist_tracks',
      {'item_id': pl.id, 'provider_instance_id_or_domain': pl.provider.isEmpty ? 'library' : pl.provider}));

  /// albums / artists: their songs
  Future<List<MediaItem>> tracksOf(MediaItem it) async {
    final prov = it.provider.isEmpty ? 'library' : it.provider;
    if (it.type == 'album') return _items(await cmd('music/albums/album_tracks', {'item_id': it.id, 'provider_instance_id_or_domain': prov}));
    if (it.type == 'artist') return _items(await cmd('music/artists/artist_tracks', {'item_id': it.id, 'provider_instance_id_or_domain': prov}));
    if (it.type == 'playlist') return playlistTracks(it);
    return [];
  }

  /// creates "name (@me)" or "name (@all)"; returns its id
  Future<String> createPlaylist(String name, {bool shared = false}) async {
    final user = await me();
    if (!shared && user.isEmpty) throw MaException(401, 'Not signed in to Music Assistant');
    final r = await cmd('music/playlists/create_playlist', {'name': name.trim() + (shared ? ' (@all)' : _tag(user))});
    if (r is Map && r['item_id'] != null) return '${r['item_id']}';
    throw MaException(500, 'Music Assistant did not create the playlist');
  }

  Future<void> addToPlaylist(String playlistId, String uri) =>
      cmd('music/playlists/add_playlist_tracks', {'db_playlist_id': playlistId, 'uris': [uri]});

  /// play a song / album / playlist / radio / YouTube link on a room or group.
  /// option: replace (now, new queue) · next · add
  Future<void> playMedia(String queueId, String uri, {String option = 'replace'}) =>
      cmd('player_queues/play_media', {'queue_id': queueId, 'media': uri, 'option': option});

  Set<String> _domains = {};
  DateTime _domainsAt = DateTime(2000);
  /// provider domains loaded in Music Assistant (cached 10 min): ytmusic, spotify_connect, airplay_receiver …
  Future<Set<String>> domains() async {
    if (DateTime.now().difference(_domainsAt).inMinutes < 10 && _domains.isNotEmpty) return _domains;
    try {
      _domains = {for (final p in await providers()) '${p['domain']}'};
      _domainsAt = DateTime.now();
    } catch (_) {}
    return _domains;
  }
}
