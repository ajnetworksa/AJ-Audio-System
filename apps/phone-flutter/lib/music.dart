import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'ma.dart';
import 'yt.dart';

const _accent = Color(0xFF6BBC46);
const _card = Color(0xFF141B29);

/// Music tab (INTEGRATION.md O16 / C15 / C16): songs, my playlists (mine + shared only), albums, artists, radio, recent,
/// search (incl. YouTube Music once it is added in Music Assistant) and YouTube links – everything plays straight on a
/// room or group through Music Assistant: no Cast, no phone in the middle.
class MusicPage extends StatefulWidget {
  final Ma ma;
  /// where music goes now (room / group name) – the chip at the top opens [onPickTarget]
  final String targetName;
  final VoidCallback onPickTarget;
  /// plays a URI on the chosen room / group; option: replace · next · add
  final Future<void> Function(String uri, String label, {String option}) play;
  const MusicPage({super.key, required this.ma, required this.targetName, required this.onPickTarget, required this.play});
  @override
  State<MusicPage> createState() => _MusicPageState();
}

class _MusicPageState extends State<MusicPage> {
  static const tabs = [
    (Ma.songs, 'Songs'),
    (Ma.mine, 'My playlists'),
    (Ma.albums, 'Albums'),
    (Ma.artists, 'Artists'),
    (Ma.radio, 'Radio'),
    (Ma.recent, 'Recent'),
  ];
  String tab = Ma.songs;
  String query = '';
  MediaItem? open; // playlist / album / artist whose songs are shown
  bool loading = false;
  String error = '';
  List<MediaItem> items = [];
  Map<String, List<MediaItem>> sections = {};
  final search = TextEditingController();
  int req = 0;

  @override
  void initState() {
    super.initState();
    load();
  }

  @override
  void dispose() {
    search.dispose();
    super.dispose();
  }

  Future<void> load() async {
    final my = ++req;
    setState(() {
      loading = true;
      error = '';
    });
    try {
      if (query.isNotEmpty) {
        final r = await widget.ma.search(query);
        if (my != req || !mounted) return;
        setState(() {
          sections = r;
          items = [];
        });
      } else {
        final r = open != null ? await widget.ma.tracksOf(open!) : await widget.ma.library(tab);
        if (my != req || !mounted) return;
        setState(() {
          items = r;
          sections = {};
        });
      }
    } on MaException catch (e) {
      if (my == req && mounted) setState(() => error = e.code == 403 ? 'Your user may not read the music library.' : e.message);
    } catch (e) {
      if (my == req && mounted) setState(() => error = 'Music server not reachable – pull down to try again.');
    } finally {
      if (my == req && mounted) setState(() => loading = false);
    }
  }

  void toast(String m) {
    if (mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(m)));
  }

  /// search box: a YouTube link plays right away, anything else searches
  Future<void> submit(String text) async {
    final t = text.trim();
    final link = parseYouTube(t);
    if (link != null) {
      search.clear();
      await widget.play(link.uri, 'YouTube');
      return;
    }
    setState(() {
      query = t;
      open = null;
    });
    load();
  }

  Future<void> paste() async {
    final d = await Clipboard.getData(Clipboard.kTextPlain);
    final t = d?.text ?? '';
    if (parseYouTube(t) != null) {
      await submit(t);
    } else {
      toast('Copy a YouTube link first (YouTube → Share → Copy link)');
    }
  }

  // ---------- add to my playlist ----------
  Future<void> addToPlaylist(MediaItem song) async {
    List<MediaItem> mine = [];
    try {
      mine = await widget.ma.myPlaylists();
    } catch (_) {}
    if (!mounted) return;
    final pick = await showModalBottomSheet<String>(
      context: context,
      builder: (c) => SafeArea(
        child: ListView(shrinkWrap: true, children: [
          ListTile(title: Text('Add “${song.name}” to', style: const TextStyle(fontWeight: FontWeight.w700))),
          ListTile(leading: const Icon(Icons.add, color: _accent), title: const Text('New playlist…'), onTap: () => Navigator.pop(c, '+')),
          for (final p in mine)
            ListTile(
              leading: Icon(p.name.toLowerCase().endsWith('(@all)') ? Icons.group : Icons.queue_music),
              title: Text(p.title),
              subtitle: p.name.toLowerCase().endsWith('(@all)') ? const Text('shared') : null,
              onTap: () => Navigator.pop(c, p.id),
            ),
        ]),
      ),
    );
    if (pick == null) return;
    try {
      var id = pick;
      if (pick == '+') {
        final made = await newPlaylist();
        if (made == null) return;
        id = made;
      }
      await widget.ma.addToPlaylist(id, song.uri);
      toast('Added “${song.name}”');
      if (tab == Ma.mine && open == null) load();
    } on MaException catch (e) {
      toast(e.code == 403 ? 'Your user may not change playlists.' : e.message);
    } catch (e) {
      toast('$e');
    }
  }

  /// asks name + shared; returns the new playlist id
  Future<String?> newPlaylist() async {
    final name = TextEditingController();
    var shared = false;
    final ok = await showDialog<bool>(
      context: context,
      builder: (c) => StatefulBuilder(
        builder: (c, set) => AlertDialog(
          title: const Text('New playlist'),
          content: Column(mainAxisSize: MainAxisSize.min, children: [
            TextField(controller: name, autofocus: true, decoration: const InputDecoration(labelText: 'Name')),
            CheckboxListTile(
              contentPadding: EdgeInsets.zero,
              value: shared,
              onChanged: (v) => set(() => shared = v == true),
              title: const Text('Shared with everyone at home'),
              subtitle: const Text('Otherwise only you see it (app and panels)'),
            ),
          ]),
          actions: [
            TextButton(onPressed: () => Navigator.pop(c, false), child: const Text('Cancel')),
            FilledButton(onPressed: () => Navigator.pop(c, true), child: const Text('Create')),
          ],
        ),
      ),
    );
    if (ok != true || name.text.trim().isEmpty) return null;
    return widget.ma.createPlaylist(name.text.trim(), shared: shared);
  }

  // ---------- widgets ----------
  Widget cover(MediaItem it, {double size = 48}) {
    final url = widget.ma.abs(it.image);
    final icon = switch (it.type) {
      'artist' => Icons.person,
      'album' => Icons.album,
      'playlist' => Icons.queue_music,
      'radio' => Icons.radio,
      _ => Icons.music_note,
    };
    final ph = Container(width: size, height: size, color: const Color(0xFF1C2638), child: Icon(icon, color: Colors.white38));
    return ClipRRect(
      borderRadius: BorderRadius.circular(it.type == 'artist' ? size / 2 : 8),
      child: url.isEmpty
          ? ph
          : Image.network(url,
              width: size,
              height: size,
              fit: BoxFit.cover,
              cacheWidth: (size * 3).round(),
              headers: {if (widget.ma.token.isNotEmpty && url.startsWith(widget.ma.base)) 'Authorization': 'Bearer ${widget.ma.token}'},
              errorBuilder: (_, __, ___) => ph),
    );
  }

  Widget row(MediaItem it) {
    final opens = const ['album', 'artist', 'playlist'].contains(it.type);
    return ListTile(
      contentPadding: const EdgeInsets.symmetric(horizontal: 8),
      leading: cover(it),
      title: Text(it.title, maxLines: 1, overflow: TextOverflow.ellipsis),
      subtitle: it.sub.isEmpty ? null : Text(it.sub, maxLines: 1, overflow: TextOverflow.ellipsis, style: const TextStyle(color: Colors.white60)),
      onTap: () {
        if (opens) {
          setState(() {
            open = it;
            query = '';
          });
          load();
        } else {
          widget.play(it.uri, it.title);
        }
      },
      onLongPress: it.isTrack ? () => more(it) : null,
      trailing: Row(mainAxisSize: MainAxisSize.min, children: [
        if (it.isTrack) IconButton(tooltip: 'Add to my playlist', icon: const Icon(Icons.playlist_add), onPressed: () => addToPlaylist(it)),
        IconButton(
          tooltip: 'Play',
          icon: const Icon(Icons.play_circle, color: _accent, size: 30),
          onPressed: () => widget.play(it.uri, it.title),
        ),
      ]),
    );
  }

  /// long press on a song: play now / next / add to queue / add to playlist
  Future<void> more(MediaItem it) async {
    final a = await showModalBottomSheet<String>(
      context: context,
      builder: (c) => SafeArea(
        child: Column(mainAxisSize: MainAxisSize.min, children: [
          ListTile(title: Text(it.title, style: const TextStyle(fontWeight: FontWeight.w700)), subtitle: Text(it.sub)),
          ListTile(leading: const Icon(Icons.play_arrow), title: const Text('Play now'), onTap: () => Navigator.pop(c, 'replace')),
          ListTile(leading: const Icon(Icons.queue_play_next), title: const Text('Play next'), onTap: () => Navigator.pop(c, 'next')),
          ListTile(leading: const Icon(Icons.add_to_queue), title: const Text('Add to queue'), onTap: () => Navigator.pop(c, 'add')),
          ListTile(leading: const Icon(Icons.playlist_add), title: const Text('Add to my playlist'), onTap: () => Navigator.pop(c, 'pl')),
        ]),
      ),
    );
    if (a == null) return;
    if (a == 'pl') {
      addToPlaylist(it);
    } else {
      widget.play(it.uri, it.title, option: a);
    }
  }

  static const _sectionNames = {'tracks': 'Songs', 'artists': 'Artists', 'albums': 'Albums', 'playlists': 'My playlists', 'radio': 'Radio'};

  @override
  Widget build(BuildContext context) {
    final body = <Widget>[];
    if (error.isNotEmpty) {
      body.add(Padding(padding: const EdgeInsets.all(16), child: Text(error, style: const TextStyle(color: Color(0xFFFF8A80)))));
    }
    if (open != null) {
      body.add(Padding(
        padding: const EdgeInsets.fromLTRB(4, 4, 8, 4),
        child: Row(children: [
          IconButton(icon: const Icon(Icons.arrow_back), onPressed: () {
            setState(() => open = null);
            load();
          }),
          Expanded(child: Text(open!.title, maxLines: 1, overflow: TextOverflow.ellipsis, style: const TextStyle(fontSize: 19, fontWeight: FontWeight.w700))),
          FilledButton.icon(onPressed: () => widget.play(open!.uri, open!.title), icon: const Icon(Icons.play_arrow), label: const Text('Play all')),
        ]),
      ));
    }
    if (query.isNotEmpty) {
      if (!loading && sections.isEmpty && error.isEmpty) {
        body.add(const Padding(padding: EdgeInsets.all(16), child: Text('Nothing found', style: TextStyle(color: Colors.white54))));
      }
      sections.forEach((k, list) {
        body.add(Padding(
          padding: const EdgeInsets.fromLTRB(12, 14, 12, 2),
          child: Text(_sectionNames[k] ?? k, style: const TextStyle(color: Colors.white60, fontWeight: FontWeight.w600, letterSpacing: 1)),
        ));
        body.addAll(list.map(row));
      });
    } else {
      if (tab == Ma.mine && open == null) {
        body.add(Padding(
          padding: const EdgeInsets.fromLTRB(8, 4, 8, 4),
          child: OutlinedButton.icon(
            onPressed: () async {
              try {
                if (await newPlaylist() != null) load();
              } catch (e) {
                toast('$e');
              }
            },
            icon: const Icon(Icons.add),
            label: const Text('New playlist'),
          ),
        ));
      }
      if (!loading && items.isEmpty && error.isEmpty) {
        body.add(Padding(
          padding: const EdgeInsets.all(16),
          child: Text(
            tab == Ma.mine && open == null ? 'No playlists yet – tap + next to a song to start one.' : 'Empty',
            style: const TextStyle(color: Colors.white54),
          ),
        ));
      }
      body.addAll(items.map(row));
    }

    return Column(children: [
      Padding(
        padding: const EdgeInsets.fromLTRB(12, 8, 12, 4),
        child: TextField(
          controller: search,
          textInputAction: TextInputAction.search,
          onSubmitted: submit,
          decoration: InputDecoration(
            hintText: 'Search, or paste a YouTube link',
            prefixIcon: const Icon(Icons.search),
            suffixIcon: Row(mainAxisSize: MainAxisSize.min, children: [
              if (query.isNotEmpty)
                IconButton(
                  icon: const Icon(Icons.close),
                  onPressed: () {
                    search.clear();
                    setState(() => query = '');
                    load();
                  },
                ),
              IconButton(tooltip: 'Paste YouTube link', icon: const Icon(Icons.content_paste), onPressed: paste),
            ]),
            filled: true,
            fillColor: _card,
            border: OutlineInputBorder(borderRadius: BorderRadius.circular(24), borderSide: BorderSide.none),
            contentPadding: const EdgeInsets.symmetric(vertical: 0),
          ),
        ),
      ),
      SizedBox(
        height: 44,
        child: ListView(scrollDirection: Axis.horizontal, padding: const EdgeInsets.symmetric(horizontal: 12), children: [
          ActionChip(
            avatar: const Icon(Icons.speaker_group, size: 18, color: _accent),
            label: Text('Play on ${widget.targetName}'),
            onPressed: widget.onPickTarget,
          ),
          const SizedBox(width: 8),
          for (final t in tabs)
            Padding(
              padding: const EdgeInsets.only(right: 8),
              child: ChoiceChip(
                label: Text(t.$2),
                selected: query.isEmpty && open == null && tab == t.$1,
                onSelected: (_) {
                  search.clear();
                  setState(() {
                    tab = t.$1;
                    query = '';
                    open = null;
                  });
                  load();
                },
              ),
            ),
        ]),
      ),
      if (loading) const LinearProgressIndicator(minHeight: 2) else const SizedBox(height: 2),
      Expanded(
        child: RefreshIndicator(
          onRefresh: load,
          child: ListView(padding: const EdgeInsets.fromLTRB(4, 4, 4, 90), children: body),
        ),
      ),
    ]);
  }
}
