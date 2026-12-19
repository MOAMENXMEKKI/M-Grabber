package com.example.data

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.util.Log
import com.example.BuildConfig
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

sealed interface AppUpdateState {
  data object Idle : AppUpdateState
  data object Checking : AppUpdateState
  data class UpToDate(val currentVersion: String) : AppUpdateState
  data class UpdateAvailable(
    val latestVersion: String,
    val releaseNotes: String,
    val apkDownloadUrl: String?,
    val releasePageUrl: String,
  ) : AppUpdateState
  data class Error(val message: String) : AppUpdateState
}

/**
 * Handles safe, transparent automatic updates for Grabber:
 * 1. Fetches declarative JSON UI rules (hook_config.json) for the Facebook LSPosed hook
 *    (pure labels & numeric offsets — zero executable code loading).
 * 2. Checks GitHub Releases API for newer Grabber APK builds and lets the user download
 *    and install them with one tap.
 */
object UpdateManager {
  private const val TAG = "UpdateManager"
  private const val REPO = "MOAMENXMEKKI/M-Grabber"
  private const val RELEASES_API_URL = "https://api.github.com/repos/$REPO/releases/latest"
  private const val HOOK_CONFIG_RAW_URL =
    "https://raw.githubusercontent.com/$REPO/main/hook_config.json"
  private const val HOOK_CONFIG_FILE = "hook_config.json"
  private const val HOOK_CONFIG_PREFS = "hook_config_meta"
  private const val KEY_CONFIG_VERSION = "version"

  private val client: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .build()
  }

  private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
  val updateState: StateFlow<AppUpdateState> = _updateState.asStateFlow()

  private val _hookConfigVersion = MutableStateFlow<Int>(2)
  val hookConfigVersion: StateFlow<Int> = _hookConfigVersion.asStateFlow()

  fun initHookConfigCache(context: Context) {
    val prefs = context.getSharedPreferences(HOOK_CONFIG_PREFS, Context.MODE_PRIVATE)
    _hookConfigVersion.value = prefs.getInt(KEY_CONFIG_VERSION, 2)
  }

  fun getCachedHookConfigJson(context: Context): String? {
    val file = File(context.applicationContext.filesDir, HOOK_CONFIG_FILE)
    if (!file.exists() || file.length() == 0L) return null
    return runCatching { file.readText() }.getOrNull()
  }

  suspend fun refreshHookConfig(context: Context): Boolean =
    withContext(Dispatchers.IO) {
      runCatching {
        val request =
          Request.Builder()
            .url(HOOK_CONFIG_RAW_URL)
            .header("User-Agent", "Grabber-Android/${BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            Log.w(TAG, "hook_config.json fetch returned HTTP ${response.code}")
            return@withContext false
          }
          val body = response.body?.string().orEmpty()
          if (body.isBlank() || body.length > 32_000) return@withContext false
          val json = JSONObject(body)
          val version = json.optInt("version", 0)
          if (version <= 0) return@withContext false
          // Validate required declarative fields exist
          if (!json.has("share_labels") && !json.has("anchor_labels")) return@withContext false

          val target = File(context.applicationContext.filesDir, HOOK_CONFIG_FILE)
          target.writeText(json.toString())
          context.applicationContext
            .getSharedPreferences(HOOK_CONFIG_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CONFIG_VERSION, version)
            .apply()
          _hookConfigVersion.value = version
          Log.i(TAG, "Updated declarative hook config to v$version")
          true
        }
      }.getOrElse { err ->
        Log.w(TAG, "Failed to refresh hook config: ${err.message}")
        false
      }
    }

  suspend fun checkForAppUpdate(context: Context, userInitiated: Boolean = false): AppUpdateState =
    withContext(Dispatchers.IO) {
      _updateState.value = AppUpdateState.Checking
      val result =
        runCatching {
          val request =
            Request.Builder()
              .url(RELEASES_API_URL)
              .header("Accept", "application/vnd.github+json")
              .header("User-Agent", "Grabber-Android/${BuildConfig.VERSION_NAME}")
              .build()
          client.newCall(request).execute().use { response ->
            if (response.code == 404) {
              return@use AppUpdateState.UpToDate(BuildConfig.VERSION_NAME)
            }
            if (!response.isSuccessful) {
              return@use AppUpdateState.Error("تعذّر التحقق (رمز ${response.code})")
            }
            val body = response.body?.string().orEmpty()
            val obj = JSONObject(body)
            val tagName = obj.optString("tag_name").trim()
            val htmlUrl =
              obj.optString("html_url").ifBlank { "https://github.com/$REPO/releases/latest" }
            val notes = obj.optString("body").trim().take(280)

            var apkUrl: String? = null
            val assets = obj.optJSONArray("assets")
            if (assets != null) {
              for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").lowercase()
                val dl = asset.optString("browser_download_url")
                if (name.endsWith(".apk") && dl.startsWith("https://")) {
                  apkUrl = dl
                  break
                }
              }
            }

            if (tagName.isNotEmpty() && isNewerVersion(tagName, BuildConfig.VERSION_NAME)) {
              AppUpdateState.UpdateAvailable(
                latestVersion = tagName,
                releaseNotes = notes,
                apkDownloadUrl = apkUrl,
                releasePageUrl = htmlUrl,
              )
            } else {
              AppUpdateState.UpToDate(BuildConfig.VERSION_NAME)
            }
          }
        }.getOrElse { err ->
          if (userInitiated) {
            AppUpdateState.Error(err.localizedMessage ?: "تعذّر الاتصال بخادم التحديثات")
          } else {
            AppUpdateState.Idle
          }
        }
      _updateState.value = result
      result
    }

  fun startApkDownloadOrOpenPage(context: Context, info: AppUpdateState.UpdateAvailable): Boolean {
    val apkUrl = info.apkDownloadUrl
    if (apkUrl != null && apkUrl.startsWith("https://")) {
      val enqueued =
        runCatching {
          val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
          val req =
            DownloadManager.Request(Uri.parse(apkUrl))
              .setTitle("تحديث Grabber ${info.latestVersion}")
              .setDescription("اضغط على الإشعار عند الاكتمال لتثبيت الإصدار الجديد")
              .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
              .setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS,
                "Grabber-${info.latestVersion.replace(Regex("[^A-Za-z0-9._-]"), "_")}.apk",
              )
              .setMimeType("application/vnd.android.package-archive")
          dm.enqueue(req)
          true
        }.getOrDefault(false)
      if (enqueued) return true
    }

    return runCatching {
      val target = if (info.releasePageUrl.startsWith("https://")) info.releasePageUrl else "https://github.com/$REPO/releases"
      val intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      context.startActivity(intent)
      true
    }.getOrDefault(false)
  }

  fun isFacebookInstalled(context: Context): Boolean {
    val pm = context.packageManager
    val candidates = listOf("com.facebook.katana", "com.facebook.lite")
    return candidates.any { pkg ->
      runCatching {
        pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        true
      }.getOrElse {
        runCatching {
          @Suppress("DEPRECATION")
          pm.getPackageInfo(pkg, 0)
          true
        }.getOrDefault(false)
      }
    }
  }

  internal fun isNewerVersion(remote: String, current: String): Boolean {
    val rParts = parseVersionParts(remote)
    val cParts = parseVersionParts(current)
    val maxLen = maxOf(rParts.size, cParts.size)
    for (i in 0 until maxLen) {
      val rv = rParts.getOrElse(i) { 0 }
      val cv = cParts.getOrElse(i) { 0 }
      if (rv != cv) return rv > cv
    }
    return false
  }

  private fun parseVersionParts(raw: String): List<Int> {
    val cleaned = raw.trim().removePrefix("v").removePrefix("V")
    return Regex("""\d+""").findAll(cleaned).mapNotNull { it.value.toIntOrNull() }.toList()
  }
}
