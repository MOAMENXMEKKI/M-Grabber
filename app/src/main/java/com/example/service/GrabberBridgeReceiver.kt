package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.example.data.DownloadMode
import com.example.data.DownloadState
import com.example.data.GrabberPreferences
import com.example.engine.UrlSupport

/**
 * Receives silent download triggers dispatched by the Grabber LSPosed hook running inside Facebook,
 * enqueueing supported media URLs directly into Grabber's foreground service without leaving Facebook.
 */
class GrabberBridgeReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent?) {
    if (intent?.action != ACTION_HOOK_DOWNLOAD) return
    val rawText = intent.getStringExtra(EXTRA_URL) ?: return
    val url = UrlSupport.extractUrl(rawText) ?: return

    // Only accept valid HTTPS/HTTP URLs from supported media platforms
    if (!UrlSupport.isValidHttpUrl(url) || !UrlSupport.isSupported(url)) {
      Log.w(TAG, "Ignored unsupported URL from hook: $url")
      return
    }

    runCatching {
      DownloadState.initHistory(context)
      val prefs = GrabberPreferences(context)
      val item =
        DownloadState.enqueue(
          url = url,
          mode = DownloadMode.AUTO,
          quality = prefs.videoQuality,
          audioFormat = prefs.audioFormat,
          downloadPlaylist = prefs.downloadPlaylist,
          embedSubtitles = prefs.embedSubtitles,
        )
      val started =
        runCatching {
          DownloadService.enqueue(context, item.id)
          true
        }.getOrDefault(false)

      if (started) {
        Toast.makeText(context, "جاري التحميل عبر Grabber…", Toast.LENGTH_SHORT).show()
      } else {
        // Android 12–17 background restriction fallback (e.g. OxygenOS)
        val launch =
          Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            setPackage(context.packageName)
            putExtra(Intent.EXTRA_TEXT, url)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
          }
        context.startActivity(launch)
      }
    }.onFailure { err ->
      Log.e(TAG, "Failed to start background download from LSPosed hook", err)
    }
  }

  companion object {
    private const val TAG = "GrabberBridgeReceiver"
    const val ACTION_HOOK_DOWNLOAD = "com.aistudio.grabber.ACTION_HOOK_DOWNLOAD"
    const val EXTRA_URL = "extra_url"
  }
}
