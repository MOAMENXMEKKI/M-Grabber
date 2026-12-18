package com.example

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import com.example.data.DownloadMode
import com.example.data.DownloadState
import com.example.data.GrabberPreferences
import com.example.data.MediaFilesRepository
import com.example.data.SavedMediaFile
import com.example.engine.UrlSupport
import com.example.service.DownloadService
import com.example.ui.GrabberScreen
import com.example.ui.GrabberTab
import com.example.ui.theme.ClayBackground
import com.example.ui.theme.GrabberTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
  private lateinit var prefs: GrabberPreferences
  private val snackbarHostState = SnackbarHostState()

  private var activeTab by mutableStateOf(GrabberTab.HOME)
  private var urlInput by mutableStateOf("")
  private var selectedMode by mutableStateOf(DownloadMode.AUTO)
  private var autoStartEnabled by mutableStateOf(true)
  private var clearClipboardEnabled by mutableStateOf(true)
  private var hasCookies by mutableStateOf(false)
  private var cookiesSizeLabel by mutableStateOf("")
  private var savedFiles by mutableStateOf<List<SavedMediaFile>>(emptyList())
  private var isLoadingFiles by mutableStateOf(false)

  // Guards against re-queuing the exact same clipboard URL if "clear clipboard" is switched off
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
    prefs = GrabberPreferences(this)
    autoStartEnabled = prefs.autoStartDownload
    clearClipboardEnabled = prefs.clearClipboardAfterCapture
    refreshCookiesState()

    requestNotificationPermissionIfNeeded()
    handleIncomingIntent(intent)

    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.light(ClayBackground.toArgb(), ClayBackground.toArgb()),
      navigationBarStyle = SystemBarStyle.light(ClayBackground.toArgb(), ClayBackground.toArgb()),
    )
    setContent {
      val downloads by DownloadState.items.collectAsStateWithLifecycle()
      val engineStatus by DownloadState.engineStatus.collectAsStateWithLifecycle()

      LaunchedEffect(activeTab) {
        if (activeTab == GrabberTab.FILES) {
          refreshSavedFiles()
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
          hasCookies = hasCookies,
          cookiesSizeLabel = cookiesSizeLabel,
          engineStatus = engineStatus,
          downloads = downloads,
          savedFiles = savedFiles,
          isLoadingFiles = isLoadingFiles,
          snackbarHostState = snackbarHostState,
          onPasteClick = { pasteFromClipboardManually() },
          onDownloadClick = { startManualDownload() },
          onPlatformHintClick = { platformName ->
            showMessage("يدعم التحميل من $platformName بأعلى جودة متاحة")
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
          onRetryItem = { id ->
            val retried = DownloadState.markForRetry(id)
            if (retried != null) {
              DownloadService.enqueue(this@MainActivity, retried.id)
            }
          },
          onDismissItem = { id -> DownloadState.remove(id) },
          onClearFinished = { DownloadState.clearFinished() },
          onShowStatusMessage = { showMessage(it) },
        )
      }
    }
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
      val item = DownloadState.enqueue(url, selectedMode)
      DownloadService.enqueue(this, item.id)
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
      val item = DownloadState.enqueue(url, selectedMode)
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
    val item = DownloadState.enqueue(candidate, selectedMode)
    DownloadService.enqueue(this, item.id)
    urlInput = ""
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
