package com.example.data

import android.content.Context
import android.net.Uri
import android.text.format.Formatter
import java.io.File

class GrabberPreferences(context: Context) {
  private val appContext = context.applicationContext
  private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  var autoStartDownload: Boolean
    get() = prefs.getBoolean(KEY_AUTO_START, true)
    set(value) {
      prefs.edit().putBoolean(KEY_AUTO_START, value).apply()
    }

  var clearClipboardAfterCapture: Boolean
    get() = prefs.getBoolean(KEY_CLEAR_CLIPBOARD, true)
    set(value) {
      prefs.edit().putBoolean(KEY_CLEAR_CLIPBOARD, value).apply()
    }

  var wifiOnly: Boolean
    get() = prefs.getBoolean(KEY_WIFI_ONLY, false)
    set(value) {
      prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply()
    }

  var downloadPlaylist: Boolean
    get() = prefs.getBoolean(KEY_PLAYLIST, false)
    set(value) {
      prefs.edit().putBoolean(KEY_PLAYLIST, value).apply()
    }

  var embedSubtitles: Boolean
    get() = prefs.getBoolean(KEY_SUBTITLES, false)
    set(value) {
      prefs.edit().putBoolean(KEY_SUBTITLES, value).apply()
    }

  var autoCheckUpdates: Boolean
    get() = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)
    set(value) {
      prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, value).apply()
    }

  var videoQuality: VideoQuality
    get() =
      runCatching {
        VideoQuality.valueOf(prefs.getString(KEY_VIDEO_QUALITY, VideoQuality.BEST_4K.name) ?: VideoQuality.BEST_4K.name)
      }.getOrDefault(VideoQuality.BEST_4K)
    set(value) {
      prefs.edit().putString(KEY_VIDEO_QUALITY, value.name).apply()
    }

  var audioFormat: AudioFormat
    get() =
      runCatching {
        AudioFormat.valueOf(prefs.getString(KEY_AUDIO_FORMAT, AudioFormat.BEST.name) ?: AudioFormat.BEST.name)
      }.getOrDefault(AudioFormat.BEST)
    set(value) {
      prefs.edit().putString(KEY_AUDIO_FORMAT, value.name).apply()
    }

  fun cookiesFile(): File = File(appContext.filesDir, COOKIES_FILE_NAME)

  fun hasCookies(): Boolean {
    val file = cookiesFile()
    return file.exists() && file.length() > 0L
  }

  fun cookiesSizeLabel(): String {
    val file = cookiesFile()
    return if (file.exists()) Formatter.formatShortFileSize(appContext, file.length()) else ""
  }

  fun importCookiesFromUri(uri: Uri): Boolean {
    return runCatching {
      val target = cookiesFile()
      val temp = File(appContext.cacheDir, "cookies_import.tmp")
      appContext.contentResolver.openInputStream(uri)?.use { input ->
        temp.outputStream().use { output -> input.copyTo(output) }
      } ?: return false

      if (temp.length() == 0L) {
        temp.delete()
        return false
      }
      temp.copyTo(target, overwrite = true)
      temp.delete()
      true
    }.getOrDefault(false)
  }

  fun deleteCookies(): Boolean {
    val file = cookiesFile()
    return if (file.exists()) file.delete() else false
  }

  companion object {
    private const val PREFS_NAME = "grabber_prefs"
    private const val KEY_AUTO_START = "auto_start_download"
    private const val KEY_CLEAR_CLIPBOARD = "clear_clipboard_after_capture"
    private const val KEY_WIFI_ONLY = "wifi_only"
    private const val KEY_PLAYLIST = "download_playlist"
    private const val KEY_SUBTITLES = "embed_subtitles"
    private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
    private const val KEY_VIDEO_QUALITY = "video_quality"
    private const val KEY_AUDIO_FORMAT = "audio_format"
    private const val COOKIES_FILE_NAME = "cookies.txt"
  }
}
