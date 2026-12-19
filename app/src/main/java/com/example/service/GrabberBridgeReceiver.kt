package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.example.data.AudioFormat
import com.example.data.DownloadMode
import com.example.data.DownloadState
import com.example.data.GrabberPreferences
import com.example.data.VideoQuality
import com.example.engine.UrlSupport

/**
 * Receives high-priority download triggers dispatched by the Grabber LSPosed hook running inside
 * Facebook, honoring the exact mode, video quality, and audio format picked by the user.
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
      val mode =
        intent.getStringExtra(EXTRA_MODE)?.let { raw ->
          runCatching { DownloadMode.valueOf(raw) }.getOrNull()
        } ?: DownloadMode.AUTO
      val quality =
        intent.getStringExtra(EXTRA_QUALITY)?.let { raw ->
          runCatching { VideoQuality.valueOf(raw) }.getOrNull()
        } ?: prefs.videoQuality
      val audioFormat =
        intent.getStringExtra(EXTRA_AUDIO_FORMAT)?.let { raw ->
          runCatching { AudioFormat.valueOf(raw) }.getOrNull()
        } ?: prefs.audioFormat

      val item =
        DownloadState.enqueue(
          url = url,
          mode = mode,
          quality = quality,
          audioFormat = audioFormat,
          downloadPlaylist = prefs.downloadPlaylist,
          embedSubtitles = prefs.embedSubtitles,
        )
      val started =
        runCatching {
          DownloadService.enqueue(context, item.id)
          true
        }.getOrDefault(false)

      val label = if (mode == DownloadMode.AUDIO) audioFormat.labelAr else quality.labelAr
      if (started) {
        Toast.makeText(context, "بدأ تحميل ($label) عبر Grabber", Toast.LENGTH_SHORT).show()
      } else {
        // Android 12–17 background restriction fallback (e.g. OxygenOS)
        val launch =
          Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            setPackage(context.packageName)
            putExtra(Intent.EXTRA_TEXT, url)
            putExtra(EXTRA_MODE, mode.name)
            putExtra(EXTRA_QUALITY, quality.name)
            putExtra(EXTRA_AUDIO_FORMAT, audioFormat.name)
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
    const val EXTRA_MODE = "extra_mode"
    const val EXTRA_QUALITY = "extra_quality"
    const val EXTRA_AUDIO_FORMAT = "extra_audio_format"
  }
}
