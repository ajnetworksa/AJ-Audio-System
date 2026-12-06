/// YouTube links → Music Assistant (INTEGRATION.md C16), same rules as AJ Panel's YouTube.java.
/// A YouTube video id works on YouTube Music too, so Music Assistant's YouTube Music provider plays it in every room
/// in sync – no phone capture needed.
class YtLink {
  final String kind; // track | playlist | album | artist
  final String id;
  const YtLink(this.kind, this.id);
  String get uri => 'ytmusic://$kind/$id';
  @override
  String toString() => uri;
}

final _url = RegExp(r'''https?://[^\s<>"']+''', caseSensitive: false);
final _videoId = RegExp(r'^[A-Za-z0-9_-]{11}$');
final _listId = RegExp(r'^[A-Za-z0-9_-]{10,64}$');

/// first YouTube / YouTube Music link in a text ("Look at this https://youtu.be/…"), or null
YtLink? parseYouTube(String? text) {
  if (text == null) return null;
  for (final m in _url.allMatches(text)) {
    final l = _parseUrl(m.group(0)!);
    if (l != null) return l;
  }
  return null;
}

YtLink? _video(String? id) => id != null && _videoId.hasMatch(id) ? YtLink('track', id) : null;

YtLink? _parseUrl(String url) {
  final Uri u;
  try {
    u = Uri.parse(url);
  } catch (_) {
    return null;
  }
  final host = u.host.toLowerCase();
  final seg = u.pathSegments.where((s) => s.isNotEmpty).toList();
  final first = seg.isNotEmpty ? seg[0] : '';
  final second = seg.length > 1 ? seg[1] : '';
  if (host == 'youtu.be') return _video(first);
  final yt = host == 'youtube.com' || host.endsWith('.youtube.com') || host == 'youtube-nocookie.com' || host.endsWith('.youtube-nocookie.com');
  if (!yt) return null;
  final q = u.queryParameters;
  final v = q['v'];
  final list = q['list'];
  if (first == 'watch') {
    final l = _video(v);
    if (l != null) return l;
  }
  if (const ['shorts', 'live', 'embed', 'v', 'e'].contains(first)) {
    final l = _video(second);
    if (l != null) return l;
  }
  // RD… = YouTube's endless "mix", not a real playlist
  if (list != null && _listId.hasMatch(list) && !list.startsWith('RD')) {
    return YtLink(list.startsWith('OLAK5uy_') ? 'album' : 'playlist', list);
  }
  if (first == 'browse' && second.startsWith('MPRE')) return YtLink('album', second);
  if (first == 'channel' && second.startsWith('UC')) return YtLink('artist', second);
  return _video(v);
}
