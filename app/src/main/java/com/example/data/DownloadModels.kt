package com.example.data

import java.util.UUID

enum class DownloadMode(val labelAr: String) {
  AUTO("تلقائي"),
  VIDEO("فيديو"),
  AUDIO("صوت فقط"),
}

enum class VideoQuality(val labelAr: String, val sortExpr: String) {
  BEST_4K("4K", "res,fps,vcodec:h264,acodec:m4a"),
  FHD_1080("1080p", "res:1080,fps,vcodec:h264,acodec:m4a"),
  HD_720("720p", "res:720,fps,vcodec:h264,acodec:m4a"),
  SD_480("480p", "res:480,fps,vcodec:h264,acodec:m4a"),
}

enum class AudioFormat(val labelAr: String, val cliValue: String) {
  BEST("الأصلي", "best"),
  MP3("MP3", "mp3"),
  M4A("M4A", "m4a"),
}

enum class DownloadStatus(val labelAr: String) {
  QUEUED("في الانتظار"),
  RUNNING("جاري التحميل"),
  DONE("مكتمل"),
  FAILED("فشل"),
  CANCELLED("ملغى"),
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
  val quality: VideoQuality = VideoQuality.BEST_4K,
  val audioFormat: AudioFormat = AudioFormat.BEST,
  val downloadPlaylist: Boolean = false,
  val embedSubtitles: Boolean = false,
  val title: String,
  val platform: SupportedPlatform,
  val progress: Int = 0,
  val status: DownloadStatus = DownloadStatus.QUEUED,
  val message: String = "في قائمة الانتظار…",
  val savedLocation: String? = null,
  val savedUri: String? = null,
  val savedMimeType: String? = null,
  val thumbnailUrl: String? = null,
  val durationText: String? = null,
  val sizeText: String? = null,
  val speedText: String? = null,
  val etaText: String? = null,
  val usedFallback: Boolean = false,
  val createdAt: Long = System.currentTimeMillis(),
)
