package com.ajnetwork.aj_audio

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

/** Flutter host + "aj/capture" (Play my phone, offers) + "aj/update" (in-app updates) + "aj/share" (links shared to the app). */
class MainActivity : FlutterActivity() {
    private var shareChannel: MethodChannel? = null
    /** text the app was opened with (YouTube → Share → AJ Audio Client), handed to Flutter once */
    private var pendingShare: String? = null

    private fun sharedText(i: Intent?): String? {
        if (i == null || i.action != Intent.ACTION_SEND) return null
        return i.getStringExtra(Intent.EXTRA_TEXT)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val t = sharedText(intent) ?: return
        val ch = shareChannel
        if (ch != null) {
            ch.invokeMethod("shared", t)
        } else {
            pendingShare = t
        }
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        pendingShare = sharedText(intent)
        shareChannel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "aj/share").also { ch ->
            ch.setMethodCallHandler { call, result ->
                when (call.method) {
                    "initial" -> { result.success(pendingShare); pendingShare = null }
                    else -> result.notImplemented()
                }
            }
        }
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "aj/capture").setMethodCallHandler { call, result ->
            when (call.method) {
                "start" -> {
                    Capture.saveTarget(
                        this,
                        call.argument<String>("server") ?: "",
                        call.argument<String>("token") ?: "",
                        call.argument<String>("target") ?: "",
                        call.argument<String>("targetName") ?: ""
                    )
                    Capture.start(this)
                    result.success(true)
                }
                "configure" -> {
                    Capture.configure(this, call.argument<String>("server") ?: "", call.argument<String>("token") ?: "",
                        call.argument<Boolean>("mute") ?: true)
                    result.success(true)
                }
                "route" -> {
                    val offer = call.argument<Boolean>("offer") ?: true
                    AutoRoute.configure(this, call.argument<String>("room") ?: "", call.argument<String>("roomName") ?: "",
                        offer, call.argument<Boolean>("autoStop") ?: true,
                        call.argument<Boolean>("spotifyConnect") ?: false, call.argument<Boolean>("youTube") ?: false)
                    // Android 13+: offers are notifications – ask once
                    if (offer && Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 5)
                    }
                    result.success(true)
                }
                "stop" -> { Capture.stop(this); result.success(true) }
                "status" -> result.success(Capture.status(this))
                "songInfo" -> { MediaWatch.openSettings(this); result.success(true) }
                else -> result.notImplemented()
            }
        }
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "aj/update").setMethodCallHandler { call, result ->
            when (call.method) {
                "version" -> result.success(AppUpdater.version(this))
                "install" -> { AppUpdater.start(this, call.argument<String>("url") ?: ""); result.success(true) }
                "state" -> result.success(AppUpdater.state)
                else -> result.notImplemented()
            }
        }
    }
}
