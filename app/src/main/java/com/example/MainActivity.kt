package com.example

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.data.AppUpdateState
import com.example.data.AudioFormat
import com.example.data.DownloadItem
import com.example.data.DownloadMode
import com.example.data.DownloadState
import com.example.data.EngineStatus
import com.example.data.GrabberPreferences
import com.example.data.MediaFilesRepository
import com.example.data.SavedMediaFile
import com.example.data.UpdateManager
import com.example.data.VideoQuality
import com.example.engine.UrlSupport
import com.example.engine.YoutubeDlRunner
import com.example.service.DownloadService
import com.example.service.HookConfigProvider
import com.example.ui.GrabberScreen
import com.example.ui.GrabberTab
import com.example.ui.theme.ClayBackground
import com.example.ui.theme.GrabberTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
  private lateinit var prefs: GrabberPreferences
  private val snackbarHostState = SnackbarHostState()

  private var activeTab by mutableStateOf(GrabberTab.HOME)
  private var urlInput by mutableStateOf("")
  private var selectedMode by mutableStateOf(DownloadMode.AUTO)
  private var videoQuality by mutableStateOf(VideoQuality.BEST_4K)
  private var audioFormat by mutableStateOf(AudioFormat.BEST)
  private var autoStartEnabled by mutableStateOf(true)
  private var clearClipboardEnabled by mutableStateOf(true)
  private var wifiOnlyEnabled by mutableStateOf(false)
  private var downloadPlaylistEnabled by mutableStateOf(false)
  private var embedSubtitlesEnabled by mutableStateOf(false)
  private var autoCheckUpdatesEnabled by mutableStateOf(true)
  private var isFacebookInstalled by mutableStateOf(false)
  private var hookStatusActive by mutableStateOf(false)
  private var hookStatusLabel by mutableStateOf("")
  private var hasCookies by mutableStateOf(false)
  private var cookiesSizeLabel by mutableStateOf("")
  private var isUpdatingEngine by mutableStateOf(false)
  private var savedFiles by mutableStateOf<List<SavedMediaFile>>(emptyList())
  private var isLoadingFiles by mutableStateOf(false)

  private var lastAutoCapturedUrl: String? = null

  private val notificationPermissionLauncher =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (!granted) {
        showMessage(getString(R.string.notification_permission_denied))
      }
    }

  private val cookiesPickerLauncher =
    registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        val ok = prefs.importCookiesFromUri(uri)
        refreshCookiesState()
        if (ok) {
          showMessage(getString(R.string.cookies_imported_msg))
        } else {
          showMessage(getString(R.string.cookies_import_error))
        }
      }
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    DownloadState.initHistory(this)
    prefs = GrabberPreferences(this)
    loadPrefsIntoState()
    refreshCookiesState()
    isFacebookInstalled = UpdateManager.isFacebookInstalled(this)
    refreshHookStatus()

    requestNotificationPermissionIfNeeded()
    handleIncomingIntent(intent)

    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.light(ClayBackground.toArgb(), ClayBackground.toArgb()),
      navigationBarStyle = SystemBarStyle.light(ClayBackground.toArgb(), ClayBackground.toArgb()),
    )
    setContent {
      val downloads by DownloadState.items.collectAsStateWithLifecycle()
      val engineStatus by DownloadState.engineStatus.collectAsStateWithLifecycle()
      val updateState by UpdateManager.updateState.collectAsStateWithLifecycle()
      val hookConfigVersion by UpdateManager.hookConfigVersion.collectAsStateWithLifecycle()

      LaunchedEffect(activeTab) {
        if (activeTab == GrabberTab.FILES) {
          refreshSavedFiles()
        } else if (activeTab == GrabberTab.SETTINGS) {
          isFacebookInstalled = UpdateManager.isFacebookInstalled(this@MainActivity)
          refreshHookStatus()
        }
      }

      BackHandler(enabled = activeTab != GrabberTab.HOME) {
        activeTab = GrabberTab.HOME
      }

      GrabberTheme {
        GrabberScreen(
          activeTab = activeTab,
          onTabSelected = { activeTab = it },
          urlInput = urlInput,
          onUrlInputChange = { urlInput = it },
          selectedMode = selectedMode,
          onModeSelected = { selectedMode = it },
          videoQuality = videoQuality,
          onVideoQualityChange = {
            videoQuality = it
            prefs.videoQuality = it
          },
          audioFormat = audioFormat,
          onAudioFormatChange = {
            audioFormat = it
            prefs.audioFormat = it
          },
          autoStartEnabled = autoStartEnabled,
          onAutoStartChange = { enabled ->
            autoStartEnabled = enabled
            prefs.autoStartDownload = enabled
          },
          clearClipboardEnabled = clearClipboardEnabled,
          onClearClipboardChange = { enabled ->
            clearClipboardEnabled = enabled
            prefs.clearClipboardAfterCapture = enabled
          },
          wifiOnlyEnabled = wifiOnlyEnabled,
          onWifiOnlyChange = { enabled ->
            wifiOnlyEnabled = enabled
            prefs.wifiOnly = enabled
          },
          downloadPlaylistEnabled = downloadPlaylistEnabled,
          onDownloadPlaylistChange = { enabled ->
            downloadPlaylistEnabled = enabled
            prefs.downloadPlaylist = enabled
          },
          embedSubtitlesEnabled = embedSubtitlesEnabled,
          onEmbedSubtitlesChange = { enabled ->
            embedSubtitlesEnabled = enabled
            prefs.embedSubtitles = enabled
          },
          autoCheckUpdatesEnabled = autoCheckUpdatesEnabled,
          onAutoCheckUpdatesChange = { enabled ->
            autoCheckUpdatesEnabled = enabled
            prefs.autoCheckUpdates = enabled
          },
          updateState = updateState,
          hookConfigVersion = hookConfigVersion,
          isFacebookInstalled = isFacebookInstalled,
          hookStatusActive = hookStatusActive,
          hookStatusLabel = hookStatusLabel,
          hasCookies = hasCookies,
          cookiesSizeLabel = cookiesSizeLabel,
          engineStatus = engineStatus,
          isUpdatingEngine = isUpdatingEngine,
          downloads = downloads,
          savedFiles = savedFiles,
          isLoadingFiles = isLoadingFiles,
          snackbarHostState = snackbarHostState,
          onPasteClick = { pasteFromClipboardManually() },
          onDownloadClick = { startManualDownload() },
          onPlatformHintClick = { platformName ->
            showMessage("يدعم التحميل من $platformName بأعلى جودة متاحة")
          },
          onUpdateEngineClick = { updateEngineManually() },
          onCheckAppUpdateClick = { checkUpdatesAndConfigManually() },
          onInstallUpdateClick = { info ->
            val ok = UpdateManager.startApkDownloadOrOpenPage(this@MainActivity, info)
            showMessage(
              if (ok) "جاري تنزيل التحديث ${info.latestVersion}…"
              else "تعذّر فتح رابط التحديث",
            )
          },
          onImportCookiesClick = {
            cookiesPickerLauncher.launch(arrayOf("text/plain", "application/octet-stream", "*/*"))
          },
          onDeleteCookiesClick = {
            prefs.deleteCookies()
            refreshCookiesState()
            showMessage(getString(R.string.cookies_deleted_msg))
          },
          onRefreshFiles = { refreshSavedFiles() },
          onOpenFile = { file -> openMediaUri(file.uri, file.mimeType) },
          onShareFile = { file -> shareMediaUri(file.uri, file.mimeType, file.name) },
          onDeleteFile = { file -> deleteSavedFile(file) },
          onCancelItem = { id ->
            DownloadService.cancel(this@MainActivity, id)
            showMessage("تم إيقاف وإلغاء التحميل")
          },
          onRetryItem = { id ->
            val retried = DownloadState.markForRetry(id)
            if (retried != null) {
              DownloadService.enqueue(this@MainActivity, retried.id)
            }
          },
          onDismissItem = { id -> DownloadState.remove(id) },
          onOpenItem = { item ->
            val uri = item.savedUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (uri != null) {
              openMediaUri(uri, item.savedMimeType ?: "*/*")
            }
          },
          onShareItem = { item ->
            val uri = item.savedUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (uri != null) {
              shareMediaUri(uri, item.savedMimeType ?: "*/*", item.title)
            }
          },
          onClearFinished = { DownloadState.clearFinished() },
          onShowStatusMessage = { showMessage(it) },
        )
      }
    }
  }

  override fun onResume() {
    super.onResume()
    // Sync autoStart in case user toggled it from the Quick Settings tile
    if (::prefs.isInitialized) {
      autoStartEnabled = prefs.autoStartDownload
      refreshHookStatus()
    }
  }

  private fun refreshHookStatus() {
    val (active, label) = HookConfigProvider.readHeartbeatLabel(this)
    hookStatusActive = active
    hookStatusLabel = label
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncomingIntent(intent)
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) {
      inspectClipboardAndAutoCapture()
    }
  }

  private fun loadPrefsIntoState() {
    autoStartEnabled = prefs.autoStartDownload
    clearClipboardEnabled = prefs.clearClipboardAfterCapture
    wifiOnlyEnabled = prefs.wifiOnly
    downloadPlaylistEnabled = prefs.downloadPlaylist
    embedSubtitlesEnabled = prefs.embedSubtitles
    autoCheckUpdatesEnabled = prefs.autoCheckUpdates
    videoQuality = prefs.videoQuality
    audioFormat = prefs.audioFormat
  }

  private fun enqueueWithPrefs(url: String): DownloadItem {
    val item =
      DownloadState.enqueue(
        url = url,
        mode = selectedMode,
        quality = videoQuality,
        audioFormat = audioFormat,
        downloadPlaylist = downloadPlaylistEnabled,
        embedSubtitles = embedSubtitlesEnabled,
      )
    DownloadService.enqueue(this, item.id)
    return item
  }

  private fun inspectClipboardAndAutoCapture() {
    val clipText = readClipboardText() ?: return
    val url = UrlSupport.extractUrl(clipText) ?: return
    if (!UrlSupport.isSupported(url)) return

    if (!clearClipboardEnabled && url == lastAutoCapturedUrl) return
    lastAutoCapturedUrl = url

    val platform = UrlSupport.detectPlatform(url)
    urlInput = url

    if (clearClipboardEnabled) {
      clearClipboard()
      lastAutoCapturedUrl = null
    }

    if (autoStartEnabled) {
      enqueueWithPrefs(url)
      urlInput = ""
    }

    showMessage(getString(R.string.captured_from_clipboard, platform.displayName))
  }

  private fun handleIncomingIntent(intent: Intent?) {
    if (intent?.action != Intent.ACTION_SEND) return
    if (intent.type?.startsWith("text/") != true) return

    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
    val url = UrlSupport.extractUrl(sharedText) ?: return
    val platform = UrlSupport.detectPlatform(url)

    if (UrlSupport.isSupported(url) || UrlSupport.isValidHttpUrl(url)) {
      val overrideMode =
        intent.getStringExtra("extra_mode")?.let { raw ->
          runCatching { DownloadMode.valueOf(raw) }.getOrNull()
        }
      val overrideQuality =
        intent.getStringExtra("extra_quality")?.let { raw ->
          runCatching { VideoQuality.valueOf(raw) }.getOrNull()
        }
      val overrideAudio =
        intent.getStringExtra("extra_audio_format")?.let { raw ->
          runCatching { AudioFormat.valueOf(raw) }.getOrNull()
        }
      val item =
        DownloadState.enqueue(
          url = url,
          mode = overrideMode ?: selectedMode,
          quality = overrideQuality ?: videoQuality,
          audioFormat = overrideAudio ?: audioFormat,
          downloadPlaylist = downloadPlaylistEnabled,
          embedSubtitles = embedSubtitlesEnabled,
        )
      DownloadService.enqueue(this, item.id)
      showMessage(getString(R.string.captured_from_share, platform.displayName))
      intent.action = Intent.ACTION_MAIN
      intent.removeExtra(Intent.EXTRA_TEXT)
    }
  }

  private fun pasteFromClipboardManually() {
    val clipText = readClipboardText()
    if (clipText.isNullOrBlank()) {
      showMessage(getString(R.string.clipboard_empty))
      return
    }
    urlInput = UrlSupport.extractUrl(clipText) ?: clipText.trim()
  }

  private fun startManualDownload() {
    val candidate = UrlSupport.extractUrl(urlInput) ?: urlInput.trim()
    if (!UrlSupport.isValidHttpUrl(candidate)) {
      showMessage(getString(R.string.error_unsupported_url))
      return
    }
    enqueueWithPrefs(candidate)
    urlInput = ""
  }

  private fun updateEngineManually() {
    lifecycleScope.launch {
      isUpdatingEngine = true
      DownloadState.setEngineStatus(EngineStatus.Updating)
      val ok =
        withContext(Dispatchers.IO) {
          YoutubeDlRunner.initEngine(this@MainActivity)
          YoutubeDlRunner.updateEngine(this@MainActivity)
        }
      DownloadState.setEngineStatus(if (ok) EngineStatus.Updated else EngineStatus.Ready)
      isUpdatingEngine = false
      showMessage(if (ok) "تم تحديث yt-dlp إلى أحدث إصدار بنجاح" else "تعذّر التحديث الآن — تأكد من الاتصال بالإنترنت")
    }
  }

  private fun checkUpdatesAndConfigManually() {
    lifecycleScope.launch {
      val configUpdated = UpdateManager.refreshHookConfig(this@MainActivity)
      when (val result = UpdateManager.checkForAppUpdate(this@MainActivity, userInitiated = true)) {
        is AppUpdateState.UpdateAvailable ->
          showMessage("يتوفر إصدار جديد (${result.latestVersion}) — اضغط تنزيل للتحديث")
        is AppUpdateState.UpToDate -> {
          val extra = if (configUpdated) " وتم تحديث قواعد فيسبوك" else ""
          showMessage("التطبيق محدّث (v${result.currentVersion})$extra")
        }
        is AppUpdateState.Error -> showMessage(result.message)
        else -> Unit
      }
    }
  }

  private fun openMediaUri(uri: Uri, mimeType: String) {
    runCatching {
      val intent =
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(uri, mimeType)
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      startActivity(intent)
    }.onFailure {
      showMessage("لا يوجد تطبيق مناسب لفتح هذا الملف")
    }
  }

  private fun shareMediaUri(uri: Uri, mimeType: String, title: String) {
    runCatching {
      val intent =
        Intent(Intent.ACTION_SEND).apply {
          type = mimeType
          putExtra(Intent.EXTRA_STREAM, uri)
          putExtra(Intent.EXTRA_SUBJECT, title)
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      startActivity(Intent.createChooser(intent, "مشاركة الملف"))
    }.onFailure {
      showMessage("تعذّرت مشاركة الملف")
    }
  }

  private fun deleteSavedFile(file: SavedMediaFile) {
    lifecycleScope.launch {
      val deleted = MediaFilesRepository.deleteMediaFile(this@MainActivity, file.uri)
      if (deleted) {
        showMessage("تم حذف الملف بنجاح")
        refreshSavedFiles()
      } else {
        showMessage("تعذّر حذف الملف")
      }
    }
  }

  private fun readClipboardText(): String? {
    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount <= 0) return null
    return clip.getItemAt(0).coerceToText(this)?.toString()
  }

  private fun clearClipboard() {
    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    runCatching {
      cm.clearPrimaryClip()
    }.onFailure {
      cm.setPrimaryClip(ClipData.newPlainText("", ""))
    }
  }

  private fun refreshCookiesState() {
    hasCookies = prefs.hasCookies()
    cookiesSizeLabel = prefs.cookiesSizeLabel()
  }

  private fun refreshSavedFiles() {
    lifecycleScope.launch {
      isLoadingFiles = true
      savedFiles = MediaFilesRepository.loadGrabberFiles(this@MainActivity)
      isLoadingFiles = false
    }
  }

  private fun requestNotificationPermissionIfNeeded() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  private fun showMessage(message: String) {
    lifecycleScope.launch { snackbarHostState.showSnackbar(message) }
  }
}
