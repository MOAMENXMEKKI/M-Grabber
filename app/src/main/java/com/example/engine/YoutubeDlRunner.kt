package com.example.engine

import android.content.Context
import android.util.Log
import com.example.data.DownloadMode
import com.example.data.GrabberPreferences
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

data class YtDlpResult(
  val title: String,
  val files: List<File>,
)

object YoutubeDlRunner {
  private const val TAG = "YoutubeDlRunner"
  private const val OUTPUT_TEMPLATE = "%(title).80s [%(id)s].%(ext)s"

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

  fun download(
    context: Context,
    url: String,
    mode: DownloadMode,
    downloadId: String,
    targetDir: File,
    onProgress: (percent: Int, message: String) -> Unit,
  ): YtDlpResult {
    if (!isInitialized) {
      initEngine(context).getOrThrow()
    }

    targetDir.mkdirs()
    val request = buildRequest(context, url, mode, targetDir)

    val response =
      YoutubeDL.getInstance().execute(request, processId = downloadId) { progress, etaInSeconds, line ->
        val safePercent = progress.toInt().coerceIn(0, 100)
        val statusMsg =
          when {
            line.contains("Merging", ignoreCase = true) -> "جاري دمج الفيديو والصوت…"
            line.contains("ExtractAudio", ignoreCase = true) -> "جاري استخراج الصوت بأعلى جودة…"
            line.contains("EmbedMetadata", ignoreCase = true) || line.contains("Metadata", ignoreCase = true) ->
              "جاري تضمين البيانات الوصفية…"
            safePercent > 0 && etaInSeconds > 0 -> "جاري التحميل ($safePercent%) · المتبقي ${etaInSeconds}ث"
            safePercent > 0 -> "جاري التحميل ($safePercent%)…"
            else -> "جاري الاتصال بالمصدر…"
          }
        onProgress(safePercent, statusMsg)
      }

    val mediaFiles =
      targetDir
        .walkTopDown()
        .filter { file ->
          file.isFile &&
            file.length() > 0L &&
            !file.name.endsWith(".part", ignoreCase = true) &&
            !file.name.endsWith(".ytdl", ignoreCase = true) &&
            !file.name.endsWith(".temp", ignoreCase = true)
        }
        .sortedByDescending { it.length() }
        .toList()

    if (mediaFiles.isEmpty()) {
      error(response.err.ifBlank { "لم ينتج عن التحميل أي ملف وسائط" })
    }

    val title = mediaFiles.first().nameWithoutExtension.replace(Regex("""\s*\[[^\]]+\]$"""), "").ifBlank {
      mediaFiles.first().nameWithoutExtension
    }
    return YtDlpResult(title = title, files = mediaFiles)
  }

  private fun buildRequest(
    context: Context,
    url: String,
    mode: DownloadMode,
    targetDir: File,
  ): YoutubeDLRequest {
    val request = YoutubeDLRequest(url)
    val audioOnly = mode == DownloadMode.AUDIO || (mode == DownloadMode.AUTO && UrlSupport.isYouTubeMusic(url))

    if (audioOnly) {
      request.addOption("-f", "bestaudio/best")
      request.addOption("-x")
      request.addOption("--audio-format", "best")
      request.addOption("--audio-quality", "0")
      request.addOption("--no-playlist")
      request.addOption("--embed-metadata")
      request.addOption("--no-mtime")
    } else {
      request.addOption("-f", "bv*+ba/b")
      request.addOption("-S", "res,fps,vcodec:h264,acodec:m4a")
      request.addOption("--merge-output-format", "mp4")
      request.addOption("--no-playlist")
      request.addOption("-N", "4")
      request.addOption("--embed-metadata")
      request.addOption("--no-mtime")
    }

    request.addOption("-o", File(targetDir, OUTPUT_TEMPLATE).absolutePath)

    val prefs = GrabberPreferences(context)
    if (prefs.hasCookies()) {
      request.addOption("--cookies", prefs.cookiesFile().absolutePath)
    }

    return request
  }
}
