package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.example.data.AudioFormat
import com.example.data.DownloadMode
import com.example.data.DownloadState
import com.example.data.DownloadStatus
import com.example.data.GrabberPreferences
import com.example.data.VideoQuality
import com.example.engine.UrlSupport
import java.util.concurrent.ConcurrentHashMap

/**
 * Receives high-priority download triggers dispatched by the Grabber LSPosed hook running inside
 * Facebook. Downloads strictly ONCE in the background (using DownloadService or JobScheduler
 * fallback) WITHOUT pulling the user out of Facebook into the Grabber app.
 */
class GrabberBridgeReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent?) {
    if (intent?.action != ACTION_HOOK_DOWNLOAD) return
    val rawText = intent.getStringExtra(EXTRA_URL) ?: return
    val url = UrlSupport.extractUrl(rawText) ?: return

    if (!UrlSupport.isValidHttpUrl(url) || !UrlSupport.isSupported(url)) {
      Log.w(TAG, "Ignored unsupported URL from hook: $url")
      return
    }

    // Receiver-level fast deduplication against back-to-back broadcasts
    val key = url.trim().substringBefore('#').trimEnd('/').lowercase()
    val now = System.currentTimeMillis()
    val prev = recentUrls.put(key, now)
    if (prev != null && now - prev < 8_000L) {
      Log.d(TAG, "Skipping duplicate hook broadcast for $url")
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

      // If this URL is already actively running, do not launch a second worker
      if (item.status == DownloadStatus.RUNNING) {
        return
      }

      // 1. Try instant foreground service; 2. On Android 12–17 background restriction,
      // schedule JobScheduler silently — NEVER open MainActivity and interrupt Facebook!
      val startedFg =
        runCatching {
          DownloadService.enqueue(context, item.id)
          true
        }.getOrDefault(false)

      val scheduledBg =
        if (!startedFg) {
          BackgroundDownloadJobService.schedule(context, item.id)
        } else {
          true
        }

      val label = if (mode == DownloadMode.AUDIO) audioFormat.labelAr else quality.labelAr
      if (scheduledBg) {
        Toast.makeText(context, "بدأ تحميل ($label) في الخلفية", Toast.LENGTH_SHORT).show()
      } else {
        Toast.makeText(context, "تمت إضافة ($label) إلى قائمة Grabber", Toast.LENGTH_SHORT).show()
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
    private val recentUrls = ConcurrentHashMap<String, Long>()
  }
}
