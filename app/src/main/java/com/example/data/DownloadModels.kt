package com.example.data

import java.util.UUID

enum class DownloadMode(val labelAr: String) {
  AUTO("تلقائي"),
  VIDEO("فيديو"),
  AUDIO("صوت فقط"),
}

enum class DownloadStatus(val labelAr: String) {
  QUEUED("في الانتظار"),
  RUNNING("جاري التحميل"),
  DONE("مكتمل"),
  FAILED("فشل"),
}

enum class SupportedPlatform(val displayName: String) {
  YOUTUBE("YouTube"),
  YOUTUBE_MUSIC("YT Music"),
  FACEBOOK("Facebook"),
  INSTAGRAM("Instagram"),
  PINTEREST("Pinterest"),
  TWITTER("X / Twitter"),
  TIKTOK("TikTok"),
  REDDIT("Reddit"),
  VIMEO("Vimeo"),
  GENERIC("رابط ويب"),
}

sealed interface EngineStatus {
  data object Initializing : EngineStatus
  data object Updating : EngineStatus
  data object Ready : EngineStatus
  data object Updated : EngineStatus
  data class FallbackOnly(val reason: String) : EngineStatus
}

data class DownloadItem(
  val id: String = UUID.randomUUID().toString(),
  val url: String,
  val mode: DownloadMode,
  val title: String,
  val platform: SupportedPlatform,
  val progress: Int = 0,
  val status: DownloadStatus = DownloadStatus.QUEUED,
  val message: String = "في قائمة الانتظار…",
  val savedLocation: String? = null,
  val usedFallback: Boolean = false,
  val createdAt: Long = System.currentTimeMillis(),
)
