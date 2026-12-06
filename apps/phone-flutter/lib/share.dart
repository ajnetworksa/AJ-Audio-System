import 'dart:io' show Platform;
import 'package:flutter/services.dart';

/// Android: links shared to "AJ Audio" (YouTube app → Share → AJ Audio Client). iPhone: use Paste in the Music tab.
class ShareIn {
  static const _ch = MethodChannel('aj/share');

  /// [on] gets the shared text – the one the app was opened with, then every new share while it runs
  static void listen(void Function(String text) on) {
    if (!Platform.isAndroid) return;
    _ch.setMethodCallHandler((c) async {
      if (c.method == 'shared' && c.arguments is String) on(c.arguments as String);
      return null;
    });
    _ch.invokeMethod('initial').then((t) {
      if (t is String && t.isNotEmpty) on(t);
    }).catchError((_) {});
  }
}
