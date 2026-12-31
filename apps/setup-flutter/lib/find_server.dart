import 'dart:async';
import 'dart:convert';
import 'dart:io';

/// Finds Music Assistant servers on this phone's own network (every address of its /24 subnets, port 8095),
/// so nobody has to type the server address. Reads only: a short GET of /info, then of / when /info is missing.
/// The same file is in the Installer and the AJ Audio app – change both.
class FindServer {
  static const port = 8095;

  /// true when the answers come from Music Assistant: /info JSON with a server_id, or its web page
  static bool looksLikeMa(String? info, String? root) {
    if (info != null && info.contains('"server_id"') && info.contains('"server_version"')) return true;
    return root != null && root.contains('<title>Music Assistant');
  }

  /// the /24 subnets ("192.168.1") of the given private IPv4 addresses
  static List<String> prefixesOf(Iterable<String> ips) {
    final out = <String>{};
    for (final ip in ips) {
      final p = ip.split('.');
      if (p.length != 4) continue;
      final a = int.tryParse(p[0]), b = int.tryParse(p[1]);
      if (a == null || b == null) continue;
      final private = a == 10 || (a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31);
      if (private) out.add('${p[0]}.${p[1]}.${p[2]}');
    }
    return out.toList();
  }

  static Future<List<String>> myIps() async {
    final out = <String>[];
    try {
      for (final ni in await NetworkInterface.list(type: InternetAddressType.IPv4)) {
        for (final a in ni.addresses) {
          if (!a.isLoopback) out.add(a.address);
        }
      }
    } catch (_) {}
    return out;
  }

  static Future<String?> _get(HttpClient c, String url) async {
    try {
      final rq = await c.getUrl(Uri.parse(url)).timeout(const Duration(milliseconds: 1500));
      final rs = await rq.close().timeout(const Duration(milliseconds: 1500));
      if (rs.statusCode != 200) {
        await rs.drain<void>();
        return null;
      }
      final bytes = <int>[];
      await for (final chunk in rs.timeout(const Duration(milliseconds: 1500))) {
        bytes.addAll(chunk);
        if (bytes.length > 65536) break;
      }
      return utf8.decode(bytes, allowMalformed: true);
    } catch (_) {
      return null;
    }
  }

  static Future<bool> probe(String ip) async {
    try {
      final s = await Socket.connect(ip, port, timeout: const Duration(milliseconds: 400));
      s.destroy();
    } catch (_) {
      return false;
    }
    final c = HttpClient()..connectionTimeout = const Duration(milliseconds: 800);
    try {
      final base = 'http://$ip:$port';
      final info = await _get(c, '$base/info');
      if (looksLikeMa(info, null)) return true;
      return looksLikeMa(null, await _get(c, '$base/'));
    } finally {
      c.close(force: true);
    }
  }

  /// addresses of all Music Assistant servers found (takes about 5–15 s)
  static Future<List<String>> scan({void Function(int done, int total)? progress}) async {
    final me = await myIps();
    final ips = <String>[
      for (final p in prefixesOf(me))
        for (var i = 1; i < 255; i++)
          if (!me.contains('$p.$i')) '$p.$i',
    ];
    final found = <String>[];
    var done = 0;
    const batch = 48;
    for (var i = 0; i < ips.length; i += batch) {
      final part = ips.sublist(i, i + batch > ips.length ? ips.length : i + batch);
      final r = await Future.wait(part.map(probe));
      for (var k = 0; k < part.length; k++) {
        if (r[k]) found.add(part[k]);
      }
      done += part.length;
      progress?.call(done, ips.length);
    }
    return found;
  }
}
