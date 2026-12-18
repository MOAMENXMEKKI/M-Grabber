package com.example.engine

import android.net.Uri
import com.example.data.SupportedPlatform

data class TwitterStatusRef(val user: String, val statusId: String)

object UrlSupport {
  private val URL_REGEX = Regex("""https?://[^\s<>"'()\[\]{}]+""", RegexOption.IGNORE_CASE)

  private val TWITTER_STATUS_REGEX =
    Regex(
      """^/(?:i/web|[A-Za-z0-9_]+)/status/(\d+)""",
      RegexOption.IGNORE_CASE,
    )

  private val TWITTER_USER_STATUS_REGEX =
    Regex(
      """^/([A-Za-z0-9_]+)/status/(\d+)""",
      RegexOption.IGNORE_CASE,
    )

  private val PINTEREST_SIZE_SEGMENT = Regex("""/\d+x\d*/""")

  private val SUPPORTED_HOSTS =
    listOf(
      "youtube.com",
      "youtu.be",
      "music.youtube.com",
      "facebook.com",
      "fb.watch",
      "fb.com",
      "instagram.com",
      "pinterest.com",
      "pinterest.co.uk",
      "pinterest.de",
      "pinterest.fr",
      "pinterest.es",
      "pinterest.jp",
      "pin.it",
      "twitter.com",
      "x.com",
      "t.co",
      "fxtwitter.com",
      "vxtwitter.com",
      "tiktok.com",
      "vm.tiktok.com",
      "vt.tiktok.com",
      "reddit.com",
      "redd.it",
      "v.redd.it",
      "vimeo.com",
    )

  /**
   * Extracts the first HTTP(S) URL found inside arbitrary text (e.g., clipboard or share sheet).
   */
  fun extractUrl(text: String?): String? {
    if (text.isNullOrBlank()) return null
    val raw = URL_REGEX.find(text)?.value ?: return null
    return raw.trimEnd('.', ',', ';', '!', '?', ')', ']', '}')
  }

  /**
   * Returns true if the URL belongs to one of the supported social/media platforms.
   */
  fun isSupported(url: String): Boolean {
    val host = extractHost(url) ?: return false
    return SUPPORTED_HOSTS.any { host == it || host.endsWith(".$it") }
  }

  fun isValidHttpUrl(url: String): Boolean {
    val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase()
    return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
  }

  fun isYouTubeMusic(url: String): Boolean {
    val host = extractHost(url) ?: return false
    return host == "music.youtube.com" || host.endsWith(".music.youtube.com")
  }

  fun detectPlatform(url: String): SupportedPlatform {
    val host = extractHost(url) ?: return SupportedPlatform.GENERIC
    return when {
      host == "music.youtube.com" || host.endsWith(".music.youtube.com") ->
        SupportedPlatform.YOUTUBE_MUSIC
      host.matchesHost("youtube.com", "youtu.be") -> SupportedPlatform.YOUTUBE
      host.matchesHost("facebook.com", "fb.watch", "fb.com") -> SupportedPlatform.FACEBOOK
      host.matchesHost("instagram.com") -> SupportedPlatform.INSTAGRAM
      host.matchesHost("pinterest.com", "pin.it") || host.contains(".pinterest.") ->
        SupportedPlatform.PINTEREST
      host.matchesHost("twitter.com", "x.com", "t.co", "fxtwitter.com", "vxtwitter.com") ->
        SupportedPlatform.TWITTER
      host.matchesHost("tiktok.com", "vm.tiktok.com", "vt.tiktok.com") -> SupportedPlatform.TIKTOK
      host.matchesHost("reddit.com", "redd.it", "v.redd.it") -> SupportedPlatform.REDDIT
      host.matchesHost("vimeo.com") -> SupportedPlatform.VIMEO
      else -> SupportedPlatform.GENERIC
    }
  }

  fun shortDisplayTitle(url: String, platform: SupportedPlatform): String {
    val uri = runCatching { Uri.parse(url) }.getOrNull()
    val tail = uri?.lastPathSegment?.takeIf { it.isNotBlank() && it.length <= 36 }
    return if (tail != null) "${platform.displayName} · $tail" else platform.displayName
  }

  fun parseTwitterStatus(url: String): TwitterStatusRef? {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (!host.matchesHost("twitter.com", "x.com", "fxtwitter.com", "vxtwitter.com")) return null
    val path = uri.path ?: return null
    val match = TWITTER_USER_STATUS_REGEX.find(path)
    if (match != null) {
      return TwitterStatusRef(user = match.groupValues[1], statusId = match.groupValues[2])
    }
    val iWebMatch = TWITTER_STATUS_REGEX.find(path)
    if (iWebMatch != null) {
      return TwitterStatusRef(user = "i", statusId = iWebMatch.groupValues[1])
    }
    return null
  }

  fun upgradePinterestImageUrl(url: String): String {
    if (!url.contains("pinimg.com", ignoreCase = true)) return url
    return url.replace(PINTEREST_SIZE_SEGMENT, "/originals/")
  }

  fun upgradeTwitterImageUrl(url: String): String {
    if (!url.contains("pbs.twimg.com", ignoreCase = true)) return url
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return url
    val builder = uri.buildUpon().clearQuery()
    uri.queryParameterNames
      .filterNot { it.equals("name", ignoreCase = true) }
      .forEach { key ->
        uri.getQueryParameters(key).forEach { value -> builder.appendQueryParameter(key, value) }
      }
    builder.appendQueryParameter("name", "orig")
    return builder.build().toString()
  }

  private fun extractHost(url: String): String? {
    val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return null
    return uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.")
  }

  private fun String.matchesHost(vararg candidates: String): Boolean {
    return candidates.any { this == it || this.endsWith(".$it") }
  }
}
