package com.example.data

import android.content.Context
import com.example.engine.UrlSupport
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Shared singleton state holding the download queue (persisted locally to filesDir/download_history.json)
 * and the engine initialization status.
 */
object DownloadState {
  private const val HISTORY_FILE = "download_history.json"
  private const val MAX_HISTORY_ITEMS = 120

  private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  @Volatile private var historyFile: File? = null
  @Volatile private var isInitialized = false

  private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
  val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

  private val _engineStatus = MutableStateFlow<EngineStatus>(EngineStatus.Initializing)
  val engineStatus: StateFlow<EngineStatus> = _engineStatus.asStateFlow()

  fun initHistory(context: Context) {
    if (isInitialized) return
    synchronized(this) {
      if (isInitialized) return
      val file = File(context.applicationContext.filesDir, HISTORY_FILE)
      historyFile = file
      isInitialized = true
      val loaded = readHistoryFromDisk(file)
      if (loaded.isNotEmpty()) {
        _items.value = loaded
      }
    }
  }

  fun setEngineStatus(status: EngineStatus) {
    _engineStatus.value = status
  }

  private fun normalizeUrlKey(url: String): String =
    url.trim().substringBefore('#').trimEnd('/').lowercase()

  fun enqueue(
    url: String,
    mode: DownloadMode,
    quality: VideoQuality = VideoQuality.BEST_4K,
    audioFormat: AudioFormat = AudioFormat.BEST,
    downloadPlaylist: Boolean = false,
    embedSubtitles: Boolean = false,
    allowDuplicate: Boolean = false,
  ): DownloadItem {
    val normKey = normalizeUrlKey(url)
    val now = System.currentTimeMillis()
    if (!allowDuplicate) {
      val existing =
        _items.value.firstOrNull { item ->
          normalizeUrlKey(item.url) == normKey &&
            (item.status == DownloadStatus.QUEUED ||
              item.status == DownloadStatus.RUNNING ||
              now - item.createdAt < 10_000L)
        }
      if (existing != null) return existing
    }

    val platform = UrlSupport.detectPlatform(url)
    val effectiveMode =
      if (mode == DownloadMode.AUTO && UrlSupport.isYouTubeMusic(url)) {
        DownloadMode.AUDIO
      } else {
        mode
      }
    val item =
      DownloadItem(
        url = url,
        mode = effectiveMode,
        quality = quality,
        audioFormat = audioFormat,
        downloadPlaylist = downloadPlaylist,
        embedSubtitles = embedSubtitles,
        title = UrlSupport.shortDisplayTitle(url, platform),
        platform = platform,
        progress = 0,
        status = DownloadStatus.QUEUED,
        message = "في قائمة الانتظار…",
      )
    _items.update { current -> (listOf(item) + current).take(MAX_HISTORY_ITEMS) }
    persistAsync()
    return item
  }

  fun update(
    id: String,
    persist: Boolean = false,
    transform: (DownloadItem) -> DownloadItem,
  ) {
    _items.update { list -> list.map { if (it.id == id) transform(it) else it } }
    if (persist) persistAsync()
  }

  fun getItem(id: String): DownloadItem? = _items.value.firstOrNull { it.id == id }

  fun markCancelled(id: String) {
    update(id, persist = true) {
      it.copy(
        status = DownloadStatus.CANCELLED,
        message = "تم إلغاء التحميل",
        speedText = null,
        etaText = null,
      )
    }
  }

  fun markForRetry(id: String): DownloadItem? {
    var retried: DownloadItem? = null
    _items.update { list ->
      list.map {
        if (it.id == id) {
          val updated =
            it.copy(
              status = DownloadStatus.QUEUED,
              progress = 0,
              message = "جاري إعادة المحاولة…",
              savedLocation = null,
              savedUri = null,
              savedMimeType = null,
              speedText = null,
              etaText = null,
              usedFallback = false,
            )
          retried = updated
          updated
        } else {
          it
        }
      }
    }
    persistAsync()
    return retried
  }

  fun remove(id: String) {
    _items.update { list -> list.filterNot { it.id == id } }
    persistAsync()
  }

  fun clearFinished() {
    _items.update { list ->
      list.filter { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.RUNNING }
    }
    persistAsync()
  }

  private fun persistAsync() {
    val target = historyFile ?: return
    val snapshot = _items.value.take(MAX_HISTORY_ITEMS)
    ioScope.launch {
      runCatching {
        val arr = JSONArray()
        snapshot.forEach { item ->
          arr.put(
            JSONObject().apply {
              put("id", item.id)
              put("url", item.url)
              put("mode", item.mode.name)
              put("quality", item.quality.name)
              put("audioFormat", item.audioFormat.name)
              put("downloadPlaylist", item.downloadPlaylist)
              put("embedSubtitles", item.embedSubtitles)
              put("title", item.title)
              put("platform", item.platform.name)
              put("progress", item.progress)
              put("status", item.status.name)
              put("message", item.message)
              putOpt("savedLocation", item.savedLocation)
              putOpt("savedUri", item.savedUri)
              putOpt("savedMimeType", item.savedMimeType)
              putOpt("thumbnailUrl", item.thumbnailUrl)
              putOpt("durationText", item.durationText)
              putOpt("sizeText", item.sizeText)
              put("usedFallback", item.usedFallback)
              put("createdAt", item.createdAt)
            },
          )
        }
        val tmp = File(target.parentFile, "$HISTORY_FILE.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(target)
      }
    }
  }

  private fun readHistoryFromDisk(file: File): List<DownloadItem> {
    if (!file.exists()) return emptyList()
    return runCatching {
      val arr = JSONArray(file.readText())
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val rawStatus =
            runCatching { DownloadStatus.valueOf(obj.optString("status")) }
              .getOrDefault(DownloadStatus.FAILED)
          // Interrupted jobs from a previous app session become retryable FAILED entries
          val status =
            if (rawStatus == DownloadStatus.RUNNING || rawStatus == DownloadStatus.QUEUED) {
              DownloadStatus.FAILED
            } else {
              rawStatus
            }
          val msg =
            if (rawStatus == DownloadStatus.RUNNING || rawStatus == DownloadStatus.QUEUED) {
              "انقطع التحميل عند إغلاق التطبيق"
            } else {
              obj.optString("message", "")
            }

          add(
            DownloadItem(
              id = obj.optString("id"),
              url = obj.optString("url"),
              mode =
                runCatching { DownloadMode.valueOf(obj.optString("mode")) }
                  .getOrDefault(DownloadMode.AUTO),
              quality =
                runCatching { VideoQuality.valueOf(obj.optString("quality")) }
                  .getOrDefault(VideoQuality.BEST_4K),
              audioFormat =
                runCatching { AudioFormat.valueOf(obj.optString("audioFormat")) }
                  .getOrDefault(AudioFormat.BEST),
              downloadPlaylist = obj.optBoolean("downloadPlaylist", false),
              embedSubtitles = obj.optBoolean("embedSubtitles", false),
              title = obj.optString("title"),
              platform =
                runCatching { SupportedPlatform.valueOf(obj.optString("platform")) }
                  .getOrDefault(SupportedPlatform.GENERIC),
              progress = obj.optInt("progress", 0),
              status = status,
              message = msg,
              savedLocation = obj.optString("savedLocation").takeIf { it.isNotBlank() && it != "null" },
              savedUri = obj.optString("savedUri").takeIf { it.isNotBlank() && it != "null" },
              savedMimeType = obj.optString("savedMimeType").takeIf { it.isNotBlank() && it != "null" },
              thumbnailUrl = obj.optString("thumbnailUrl").takeIf { it.isNotBlank() && it != "null" },
              durationText = obj.optString("durationText").takeIf { it.isNotBlank() && it != "null" },
              sizeText = obj.optString("sizeText").takeIf { it.isNotBlank() && it != "null" },
              usedFallback = obj.optBoolean("usedFallback", false),
              createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
            ),
          )
        }
      }
    }.getOrDefault(emptyList())
  }
}
