package com.example.data

import com.example.engine.UrlSupport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Shared singleton state holding the download queue and engine initialization status.
 */
object DownloadState {
  private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
  val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

  private val _engineStatus = MutableStateFlow<EngineStatus>(EngineStatus.Initializing)
  val engineStatus: StateFlow<EngineStatus> = _engineStatus.asStateFlow()

  fun setEngineStatus(status: EngineStatus) {
    _engineStatus.value = status
  }

  fun enqueue(url: String, mode: DownloadMode): DownloadItem {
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
        title = UrlSupport.shortDisplayTitle(url, platform),
        platform = platform,
        progress = 0,
        status = DownloadStatus.QUEUED,
        message = "في قائمة الانتظار…",
      )
    _items.update { current -> listOf(item) + current }
    return item
  }

  fun update(id: String, transform: (DownloadItem) -> DownloadItem) {
    _items.update { list -> list.map { if (it.id == id) transform(it) else it } }
  }

  fun getItem(id: String): DownloadItem? = _items.value.firstOrNull { it.id == id }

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
              usedFallback = false,
            )
          retried = updated
          updated
        } else {
          it
        }
      }
    }
    return retried
  }

  fun remove(id: String) {
    _items.update { list -> list.filterNot { it.id == id } }
  }

  fun clearFinished() {
    _items.update { list ->
      list.filter { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.RUNNING }
    }
  }
}
