package com.example.engine

import android.content.Context
import android.util.Log
import com.example.data.AudioFormat
import com.example.data.DownloadMode
import com.example.data.GrabberPreferences
import com.example.data.VideoQuality
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.Locale

data class PreviewMeta(
  val title: String? = null,
  val thumbnailUrl: String? = null,
  val durationText: String? = null,
)

data class YtDlpResult(
  val title: String,
  val files: List<File>,
)

object YoutubeDlRunner {
  private const val TAG = "YoutubeDlRunner"
  private const val OUTPUT_TEMPLATE = "%(title).80s [%(id)s].%(ext)s"

  private val SIZE_REGEX = Regex("""of\s+~?\s*([0-9]+(?:\.[0-9]+)?\s*[KMGTP]i?B)""", RegexOption.IGNORE_CASE)
  private val SPEED_REGEX = Regex("""at\s+([0-9]+(?:\.[0-9]+)?\s*[KMGTP]i?B/s)""", RegexOption.IGNORE_CASE)
  private val ETA_REGEX = Regex("""ETA\s+([0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)""", RegexOption.IGNORE_CASE)

  @Volatile var isInitialized: Boolean = false
    private set

  fun initEngine(context: Context): Result<Unit> {
    if (isInitialized) return Result.success(Unit)
    return runCatching {
      YoutubeDL.getInstance().init(context.applicationContext)
      FFmpeg.getInstance().init(context.applicationContext)
      isInitialized = true
    }.onFailure { err ->
      Log.e(TAG, "Failed to initialize yt-dlp / FFmpeg", err)
    }
  }

  fun updateEngine(context: Context): Boolean {
    if (!isInitialized) return false
    return try {
      val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext)
      Log.i(TAG, "updateYoutubeDL result: $status")
      true
    } catch (t: Throwable) {
      Log.w(TAG, "updateYoutubeDL failed: ${t.message}")
      false
    }
  }

  fun cancel(downloadId: String): Boolean {
    return runCatching {
      YoutubeDL.getInstance().destroyProcessById(downloadId)
    }.getOrDefault(false)
  }

  fun fetchPreviewMeta(context: Context, url: String): PreviewMeta? {
    if (!isInitialized) return null
    return runCatching {
      val req = YoutubeDLRequest(url)
      req.addOption("--no-playlist")
      val prefs = GrabberPreferences(context)
      if (prefs.hasCookies()) {
        req.addOption("--cookies", prefs.cookiesFile().absolutePath)
      }
      val info = YoutubeDL.getInstance().getInfo(req)
      val durationSec = info.duration.toLong()
      val durationText =
        if (durationSec > 0) {
          val h = durationSec / 3600
          val m = (durationSec % 3600) / 60
          val s = durationSec % 60
          if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
          else String.format(Locale.US, "%02d:%02d", m, s)
        } else {
          null
        }
      PreviewMeta(
        title = info.title?.takeIf { it.isNotBlank() },
        thumbnailUrl = info.thumbnail?.takeIf { it.startsWith("http") },
        durationText = durationText,
      )
    }.getOrNull()
  }

  fun download(
    context: Context,
    url: String,
    mode: DownloadMode,
    quality: VideoQuality,
    audioFormat: AudioFormat,
    downloadPlaylist: Boolean,
    embedSubtitles: Boolean,
    downloadId: String,
    targetDir: File,
    onProgress: (TransferProgress) -> Unit,
  ): YtDlpResult {
    if (!isInitialized) {
      initEngine(context).getOrThrow()
    }

    targetDir.mkdirs()
    val request =
      buildRequest(
        context = context,
        url = url,
        mode = mode,
        quality = quality,
        audioFormat = audioFormat,
        downloadPlaylist = downloadPlaylist,
        embedSubtitles = embedSubtitles,
        targetDir = targetDir,
      )

    var lastSize: String? = null
    val response =
      YoutubeDL.getInstance().execute(request, processId = downloadId) { progress, etaInSeconds, line ->
        val safePercent = progress.toInt().coerceIn(0, 100)
        val parsedSize = SIZE_REGEX.find(line)?.groupValues?.getOrNull(1)?.replace("iB", "B")
        if (parsedSize != null) lastSize = parsedSize
        val parsedSpeed = SPEED_REGEX.find(line)?.groupValues?.getOrNull(1)?.replace("iB", "B")
        val parsedEta =
          ETA_REGEX.find(line)?.groupValues?.getOrNull(1)
            ?: if (etaInSeconds > 0) {
              val m = etaInSeconds / 60
              val s = etaInSeconds % 60
              String.format(Locale.US, "%02d:%02d", m, s)
            } else {
              null
            }

        val statusMsg =
          when {
            line.contains("Merging", ignoreCase = true) -> "جاري دمج الفيديو والصوت…"
            line.contains("ExtractAudio", ignoreCase = true) -> "جاري استخراج الصوت بأعلى جودة…"
            line.contains("EmbedMetadata", ignoreCase = true) || line.contains("Metadata", ignoreCase = true) ->
              "جاري تضمين البيانات الوصفية…"
            line.contains("Embedding subtitles", ignoreCase = true) -> "جاري دمج الترجمة…"
            parsedSpeed != null && parsedEta != null -> "$parsedSpeed • متبقي $parsedEta"
            safePercent > 0 -> "جاري التحميل ($safePercent%)…"
            else -> "جاري الاتصال بالمصدر…"
          }

        onProgress(
          TransferProgress(
            percent = safePercent,
            message = statusMsg,
            sizeText = lastSize,
            speedText = parsedSpeed,
            etaText = parsedEta,
          ),
        )
      }

    val mediaFiles =
      targetDir
        .walkTopDown()
        .filter { file ->
          file.isFile &&
            file.length() > 0L &&
            !file.name.endsWith(".part", ignoreCase = true) &&
            !file.name.endsWith(".ytdl", ignoreCase = true) &&
            !file.name.endsWith(".temp", ignoreCase = true) &&
            !file.name.endsWith(".vtt", ignoreCase = true) &&
            !file.name.endsWith(".srt", ignoreCase = true)
        }
        .sortedByDescending { it.length() }
        .toList()

    if (mediaFiles.isEmpty()) {
      error(response.err.ifBlank { "لم ينتج عن التحميل أي ملف وسائط" })
    }

    val title =
      mediaFiles.first().nameWithoutExtension.replace(Regex("""\s*\[[^\]]+\]$"""), "").ifBlank {
        mediaFiles.first().nameWithoutExtension
      }
    return YtDlpResult(title = title, files = mediaFiles)
  }

  private fun buildRequest(
    context: Context,
    url: String,
    mode: DownloadMode,
    quality: VideoQuality,
    audioFormat: AudioFormat,
    downloadPlaylist: Boolean,
    embedSubtitles: Boolean,
    targetDir: File,
  ): YoutubeDLRequest {
    val request = YoutubeDLRequest(url)
    val audioOnly =
      mode == DownloadMode.AUDIO || (mode == DownloadMode.AUTO && UrlSupport.isYouTubeMusic(url))

    if (audioOnly) {
      request.addOption("-f", "bestaudio/best")
      request.addOption("-x")
      request.addOption("--audio-format", audioFormat.cliValue)
      request.addOption("--audio-quality", "0")
      request.addOption("--embed-metadata")
      request.addOption("--no-mtime")
    } else {
      request.addOption("-f", "bv*+ba/b")
      request.addOption("-S", quality.sortExpr)
      request.addOption("--merge-output-format", "mp4")
      request.addOption("-N", "4")
      request.addOption("--embed-metadata")
      request.addOption("--no-mtime")
      if (embedSubtitles) {
        request.addOption("--write-subs")
        request.addOption("--write-auto-subs")
        request.addOption("--sub-langs", "ar,en")
        request.addOption("--embed-subs")
      }
    }

    if (downloadPlaylist) {
      request.addOption("--yes-playlist")
    } else {
      request.addOption("--no-playlist")
    }

    request.addOption("-o", File(targetDir, OUTPUT_TEMPLATE).absolutePath)

    val prefs = GrabberPreferences(context)
    if (prefs.hasCookies()) {
      request.addOption("--cookies", prefs.cookiesFile().absolutePath)
    }

    return request
  }
}
