import 'dart:io' show Platform;
import 'package:flutter/services.dart';

/// "Play my phone" (Android 10+): native capture service, see android/app/src/main/java/.../CaptureService.java
class PhoneCapture {
  static const _ch = MethodChannel('aj/capture');
  static bool get supported => Platform.isAndroid;

  static Future<void> start({required String server, required String token, required String target, required String targetName}) =>
      _ch.invokeMethod('start', {'server': server, 'token': token, 'target': target, 'targetName': targetName});

  static Future<void> stop() => _ch.invokeMethod('stop');

  /// Android settings page where the user allows "notification access" (song name + cover for the panels)
  static Future<void> openSongInfoSettings() async {
    try {
      await _ch.invokeMethod('songInfo');
    } catch (_) {}
  }

  /// give the native side the server + token (for the Quick Settings picker) and the mute setting
  static Future<void> configure({required String server, required String token, required bool mute}) async {
    if (!supported) return;
    try {
      await _ch.invokeMethod('configure', {'server': server, 'token': token, 'mute': mute});
    } catch (_) {}
  }

  /// "Play in my room" offers (Android): when another app starts playing on this phone a notification offers to send
  /// it to [room] (one tap; Spotify gets a Spotify Connect hint instead when the server has it). [autoStop]: stop
  /// sending after 2 minutes of silence. [youTube]: YouTube links can play through Music Assistant (no capture).
  static Future<void> route({
    required String room,
    required String roomName,
    required bool offer,
    required bool autoStop,
    required bool spotifyConnect,
    required bool youTube,
  }) async {
    if (!supported) return;
    try {
      await _ch.invokeMethod('route', {
        'room': room,
        'roomName': roomName,
        'offer': offer,
        'autoStop': autoStop,
        'spotifyConnect': spotifyConnect,
        'youTube': youTube,
      });
    } catch (_) {}
  }

  static Future<Map<String, dynamic>> status() async {
    try {
      final r = await _ch.invokeMethod('status');
      return Map<String, dynamic>.from(r as Map);
    } catch (_) {
      return {'running': false};
    }
  }
}
