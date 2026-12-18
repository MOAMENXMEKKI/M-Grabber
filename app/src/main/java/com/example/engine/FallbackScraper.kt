package com.example.engine

import android.net.Uri
import android.text.Html
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class FallbackResult(
  val title: String,
  val files: List<File>,
)

/**
 * Fallback media extractor used when yt-dlp fails:
 * - Twitter/X: fetches https://api.fxtwitter.com/USER/status/ID and upgrades pbs.twimg.com images to ?name=orig
 * - Other pages (including Pinterest): scrapes og:video / og:image with User-Agent facebookexternalhit/1.1
 *   and upgrades Pinterest thumbnail folders (/236x/, /474x/, /736x/) to /originals/.
 */
class FallbackScraper {
  private val client =
    OkHttpClient.Builder()
      .followRedirects(true)
      .followSslRedirects(true)
      .connectTimeout(20, TimeUnit.SECONDS)
      .readTimeout(45, TimeUnit.SECONDS)
      .build()

  fun download(
    url: String,
    targetDir: File,
    onProgress: (percent: Int, message: String) -> Unit,
  ): FallbackResult {
    targetDir.mkdirs()

    val twitterRef = UrlSupport.parseTwitterStatus(url)
    if (twitterRef != null) {
      val fxResult = tryFxTwitter(twitterRef, targetDir, onProgress)
      if (fxResult != null && fxResult.files.isNotEmpty()) {
        return fxResult
      }
    }

    return tryOpenGraphScrape(url, targetDir, onProgress)
  }

  private fun tryFxTwitter(
    ref: TwitterStatusRef,
    targetDir: File,
    onProgress: (percent: Int, message: String) -> Unit,
  ): FallbackResult? {
    onProgress(10, "جاري استخراج الوسائط من X عبر fxtwitter…")
    val apiUrl = "https://api.fxtwitter.com/${ref.user}/status/${ref.statusId}"
    val req = Request.Builder().url(apiUrl).header("User-Agent", "GrabberAndroid/1.0").build()
    val bodyText =
      runCatching {
        client.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) return null
          resp.body?.string().orEmpty()
        }
      }.getOrNull() ?: return null

    if (bodyText.isBlank()) return null

    val mediaItems = mutableListOf<Pair<String, String>>() // url to extension hint
    var title = "X_${ref.statusId}"

    runCatching {
      val root = JSONObject(bodyText)
      val tweet = root.optJSONObject("tweet") ?: return null
      val author = tweet.optJSONObject("author")?.optString("screen_name").orEmpty()
      val text = tweet.optString("text").trim().replace(Regex("\\s+"), " ")
      title =
        if (text.isNotBlank()) {
          text.take(60)
        } else if (author.isNotBlank()) {
          "${author}_${ref.statusId}"
        } else {
          "X_${ref.statusId}"
        }

      val media = tweet.optJSONObject("media") ?: return null
      val allArray = media.optJSONArray("all")
      if (allArray != null && allArray.length() > 0) {
        for (i in 0 until allArray.length()) {
          val entry = allArray.optJSONObject(i) ?: continue
          val type = entry.optString("type")
          val mediaUrl = entry.optString("url")
          if (mediaUrl.isBlank()) continue
          if (type == "video" || type == "gif") {
            mediaItems.add(mediaUrl to "mp4")
          } else {
            mediaItems.add(UrlSupport.upgradeTwitterImageUrl(mediaUrl) to guessExt(mediaUrl, "jpg"))
          }
        }
      } else {
        val videos = media.optJSONArray("videos")
        if (videos != null) {
          for (i in 0 until videos.length()) {
            val v = videos.optJSONObject(i)?.optString("url").orEmpty()
            if (v.isNotBlank()) mediaItems.add(v to "mp4")
          }
        }
        val photos = media.optJSONArray("photos")
        if (photos != null) {
          for (i in 0 until photos.length()) {
            val p = photos.optJSONObject(i)?.optString("url").orEmpty()
            if (p.isNotBlank()) {
              mediaItems.add(UrlSupport.upgradeTwitterImageUrl(p) to guessExt(p, "jpg"))
            }
          }
        }
      }
    }

    if (mediaItems.isEmpty()) return null
    val downloaded = downloadMediaList(mediaItems, sanitizeFileName(title), targetDir, onProgress)
    return FallbackResult(title = title, files = downloaded)
  }

  private fun tryOpenGraphScrape(
    url: String,
    targetDir: File,
    onProgress: (percent: Int, message: String) -> Unit,
  ): FallbackResult {
    onProgress(12, "جاري تحليل الصفحة عبر الوضع الاحتياطي…")
    val req =
      Request.Builder()
        .url(url)
        .header("User-Agent", FACEBOOK_UA)
        .header("Accept", "text/html,application/xhtml+xml,*/*")
        .build()

    val (finalUrl, html) =
      client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) {
          error("تعذّر فتح الصفحة (رمز ${resp.code})")
        }
        resp.request.url.toString() to resp.body?.string().orEmpty()
      }

    if (html.isBlank()) error("الصفحة لا تحتوي على بيانات قابلة للتحليل")

    val ogTitle =
      findMetaContent(html, listOf("og:title", "twitter:title"))?.let { decodeHtml(it).trim() }
        ?: "Grabber_media"

    val ogVideos = findAllMetaContents(html, listOf("og:video:secure_url", "og:video"))
    val ogImages =
      findAllMetaContents(html, listOf("og:image:secure_url", "og:image"))
        .map { raw ->
          var cleaned = decodeHtml(raw)
          if (finalUrl.contains("pinterest", ignoreCase = true) ||
            url.contains("pinterest", ignoreCase = true) ||
            url.contains("pin.it", ignoreCase = true) ||
            cleaned.contains("pinimg.com", ignoreCase = true)
          ) {
            cleaned = UrlSupport.upgradePinterestImageUrl(cleaned)
          }
          if (cleaned.contains("pbs.twimg.com", ignoreCase = true)) {
            cleaned = UrlSupport.upgradeTwitterImageUrl(cleaned)
          }
          cleaned
        }

    val candidates = linkedMapOf<String, String>()
    ogVideos
      .map { decodeHtml(it) }
      .filter { it.startsWith("http") && !it.endsWith(".m3u8", ignoreCase = true) }
      .forEach { candidates[it] = guessExt(it, "mp4") }

    if (candidates.isEmpty()) {
      ogImages
        .filter { it.startsWith("http") }
        .forEach { candidates[it] = guessExt(it, "jpg") }
    }

    if (candidates.isEmpty()) {
      error("لم يُعثر على فيديو أو صورة مباشرة في الصفحة")
    }

    val mediaList = candidates.entries.map { it.key to it.value }
    val files = downloadMediaList(mediaList, sanitizeFileName(ogTitle), targetDir, onProgress)
    if (files.isEmpty()) {
      error("فشل تنزيل الوسائط المكتشفة")
    }
    return FallbackResult(title = ogTitle.take(80), files = files)
  }

  private fun downloadMediaList(
    items: List<Pair<String, String>>,
    baseName: String,
    targetDir: File,
    onProgress: (percent: Int, message: String) -> Unit,
  ): List<File> {
    val saved = mutableListOf<File>()
    val total = items.size
    items.forEachIndexed { index, (mediaUrl, ext) ->
      val suffix = if (total > 1) "_${index + 1}" else ""
      val destFile = File(targetDir, "${baseName}${suffix}.$ext")
      val req =
        Request.Builder()
          .url(mediaUrl)
          .header("User-Agent", FACEBOOK_UA)
          .build()

      runCatching {
        client.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) error("HTTP ${resp.code}")
          val body = resp.body ?: error("Empty body")
          val contentLength = body.contentLength()
          var bytesReadTotal = 0L

          destFile.outputStream().use { output ->
            body.byteStream().use { input ->
              val buffer = ByteArray(16 * 1024)
              while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                output.write(buffer, 0, read)
                bytesReadTotal += read
                if (contentLength > 0) {
                  val itemFraction = bytesReadTotal.toFloat() / contentLength.toFloat()
                  val overall = ((index + itemFraction) / total.toFloat() * 100f).toInt().coerceIn(0, 99)
                  onProgress(overall, "جاري تحميل الملف ${index + 1} من $total…")
                }
              }
            }
          }

          if (destFile.length() > 0L) {
            saved.add(destFile)
          } else {
            destFile.delete()
          }
        }
      }.onFailure {
        destFile.delete()
      }
    }
    return saved
  }

  private fun findMetaContent(html: String, keys: List<String>): String? {
    return findAllMetaContents(html, keys).firstOrNull()
  }

  private fun findAllMetaContents(html: String, keys: List<String>): List<String> {
    val results = linkedSetOf<String>()
    val metaTagRegex = Regex("""<meta\s+[^>]*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val attrRegex = Regex("""([a-zA-Z0-9_:-]+)\s*=\s*["']([^"']*)["']""")

    metaTagRegex.findAll(html).forEach { match ->
      val attrs = mutableMapOf<String, String>()
      attrRegex.findAll(match.value).forEach { attr ->
        attrs[attr.groupValues[1].lowercase()] = attr.groupValues[2]
      }
      val key = attrs["property"]?.lowercase() ?: attrs["name"]?.lowercase()
      val content = attrs["content"]
      if (key != null && !content.isNullOrBlank() && keys.any { it.equals(key, ignoreCase = true) }) {
        results.add(content)
      }
    }
    return results.toList()
  }

  private fun decodeHtml(raw: String): String {
    return Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
  }

  private fun guessExt(url: String, defaultExt: String): String {
    val path = runCatching { Uri.parse(url).path.orEmpty() }.getOrDefault("")
    val ext = path.substringAfterLast('.', "").lowercase()
    return when (ext) {
      "mp4", "mov", "webm", "mkv", "jpg", "jpeg", "png", "webp", "gif", "m4a", "mp3", "opus" -> ext
      else -> defaultExt
    }
  }

  private fun sanitizeFileName(raw: String): String {
    return raw
      .replace(Regex("""[\\/:*?"<>|\r\n]+"""), "_")
      .trim()
      .take(70)
      .ifBlank { "grabber_${System.currentTimeMillis()}" }
  }

  companion object {
    const val FACEBOOK_UA = "facebookexternalhit/1.1"
  }
}
