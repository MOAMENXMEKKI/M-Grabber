package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppUpdateState
import com.example.data.AudioFormat
import com.example.data.DownloadItem
import com.example.data.DownloadMode
import com.example.data.DownloadStatus
import com.example.data.EngineStatus
import com.example.data.SavedMediaFile
import com.example.data.VideoQuality
import com.example.ui.components.ClayCircleButton
import com.example.ui.components.ClayDashedDivider
import com.example.ui.components.ClayEmptyMessageCard
import com.example.ui.components.ClayPastelBackground
import com.example.ui.components.ClaySwitchSettingRow
import com.example.ui.components.DownloadItemCard
import com.example.ui.components.DownloadsTabContent
import com.example.ui.components.FilesTabContent
import com.example.ui.components.PlatformClayBadge
import com.example.ui.components.SettingsTabContent
import com.example.ui.components.clayColoredButton
import com.example.ui.components.clayInsetWell
import com.example.ui.components.claySurface
import com.example.ui.theme.ClayBackground
import com.example.ui.theme.ClayInk
import com.example.ui.theme.ClayInkMuted
import com.example.ui.theme.ClayInkSubtle
import com.example.ui.theme.CoralBase
import com.example.ui.theme.CoralDeep
import com.example.ui.theme.CoralShadow
import com.example.ui.theme.CoralSoftBg
import com.example.ui.theme.CoralTop
import com.example.ui.theme.TealBase
import com.example.ui.theme.TealDeep
import com.example.ui.theme.TealShadow
import com.example.ui.theme.TealSoftBg
import com.example.ui.theme.TealSoftText
import com.example.ui.theme.TealTop

enum class GrabberTab(
  val labelAr: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val tag: String,
) {
  HOME("الرئيسية", Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
  DOWNLOADS("تنزيلاتي", Icons.Rounded.VerticalAlignBottom, Icons.Outlined.VerticalAlignBottom, "nav_downloads"),
  FILES("الملفات", Icons.Rounded.Folder, Icons.Outlined.Folder, "nav_files"),
  SETTINGS("الإعدادات", Icons.Rounded.Menu, Icons.Outlined.Menu, "nav_settings"),
}

@Composable
fun GrabberScreen(
  activeTab: GrabberTab,
  onTabSelected: (GrabberTab) -> Unit,
  urlInput: String,
  onUrlInputChange: (String) -> Unit,
  selectedMode: DownloadMode,
  onModeSelected: (DownloadMode) -> Unit,
  videoQuality: VideoQuality,
  onVideoQualityChange: (VideoQuality) -> Unit,
  audioFormat: AudioFormat,
  onAudioFormatChange: (AudioFormat) -> Unit,
  autoStartEnabled: Boolean,
  onAutoStartChange: (Boolean) -> Unit,
  clearClipboardEnabled: Boolean,
  onClearClipboardChange: (Boolean) -> Unit,
  wifiOnlyEnabled: Boolean,
  onWifiOnlyChange: (Boolean) -> Unit,
  downloadPlaylistEnabled: Boolean,
  onDownloadPlaylistChange: (Boolean) -> Unit,
  embedSubtitlesEnabled: Boolean,
  onEmbedSubtitlesChange: (Boolean) -> Unit,
  autoCheckUpdatesEnabled: Boolean,
  onAutoCheckUpdatesChange: (Boolean) -> Unit,
  updateState: AppUpdateState,
  hookConfigVersion: Int,
  isFacebookInstalled: Boolean,
  hookStatusActive: Boolean,
  hookStatusLabel: String,
  hasCookies: Boolean,
  cookiesSizeLabel: String,
  engineStatus: EngineStatus,
  isUpdatingEngine: Boolean,
  downloads: List<DownloadItem>,
  savedFiles: List<SavedMediaFile>,
  isLoadingFiles: Boolean,
  snackbarHostState: SnackbarHostState,
  onPasteClick: () -> Unit,
  onDownloadClick: () -> Unit,
  onPlatformHintClick: (String) -> Unit,
  onUpdateEngineClick: () -> Unit,
  onCheckAppUpdateClick: () -> Unit,
  onInstallUpdateClick: (AppUpdateState.UpdateAvailable) -> Unit,
  onImportCookiesClick: () -> Unit,
  onDeleteCookiesClick: () -> Unit,
  onRefreshFiles: () -> Unit,
  onOpenFile: (SavedMediaFile) -> Unit,
  onShareFile: (SavedMediaFile) -> Unit,
  onDeleteFile: (SavedMediaFile) -> Unit,
  onCancelItem: (String) -> Unit,
  onRetryItem: (String) -> Unit,
  onDismissItem: (String) -> Unit,
  onOpenItem: (DownloadItem) -> Unit,
  onShareItem: (DownloadItem) -> Unit,
  onClearFinished: () -> Unit,
  onShowStatusMessage: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val activeCount =
    downloads.count { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = ClayBackground,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = {
      SnackbarHost(
        hostState = snackbarHostState,
        modifier = Modifier.navigationBarsPadding().padding(bottom = 86.dp),
      )
    },
  ) { _ ->
    ClayPastelBackground {
      Box(
        modifier =
          Modifier.fillMaxSize()
            .statusBarsPadding()
            .widthIn(max = 560.dp)
            .align(Alignment.TopCenter),
      ) {
        AnimatedContent(
          targetState = activeTab,
          transitionSpec = { fadeIn() togetherWith fadeOut() },
          label = "grabber_tab_content",
          modifier = Modifier.fillMaxSize(),
        ) { tab ->
          when (tab) {
            GrabberTab.HOME -> {
              HomeTabContent(
                urlInput = urlInput,
                onUrlInputChange = onUrlInputChange,
                selectedMode = selectedMode,
                onModeSelected = onModeSelected,
                videoQuality = videoQuality,
                onCycleQuality = {
                  if (selectedMode == DownloadMode.AUDIO) {
                    val all = AudioFormat.entries
                    onAudioFormatChange(all[(all.indexOf(audioFormat) + 1) % all.size])
                  } else {
                    val all = VideoQuality.entries
                    onVideoQualityChange(all[(all.indexOf(videoQuality) + 1) % all.size])
                  }
                },
                audioFormat = audioFormat,
                autoStartEnabled = autoStartEnabled,
                onAutoStartChange = onAutoStartChange,
                clearClipboardEnabled = clearClipboardEnabled,
                onClearClipboardChange = onClearClipboardChange,
                wifiOnlyEnabled = wifiOnlyEnabled,
                onWifiOnlyChange = onWifiOnlyChange,
                engineStatus = engineStatus,
                hasAppUpdate = updateState is AppUpdateState.UpdateAvailable,
                downloads = downloads,
                activeCount = activeCount,
                onPasteClick = onPasteClick,
                onDownloadClick = onDownloadClick,
                onPlatformHintClick = onPlatformHintClick,
                onOpenSettings = { onTabSelected(GrabberTab.SETTINGS) },
                onViewAllDownloads = { onTabSelected(GrabberTab.DOWNLOADS) },
                onCancelItem = onCancelItem,
                onRetryItem = onRetryItem,
                onDismissItem = onDismissItem,
                onOpenItem = onOpenItem,
                onShareItem = onShareItem,
                onBellClick = {
                  val msg =
                    when {
                      updateState is AppUpdateState.UpdateAvailable ->
                        "يتوفر تحديث جديد (${updateState.latestVersion}) — افتح الإعدادات للتنزيل"
                      engineStatus is EngineStatus.Initializing -> "جاري تهيئة yt-dlp و FFmpeg…"
                      engineStatus is EngineStatus.Updating -> "جاري تحديث yt-dlp…"
                      engineStatus is EngineStatus.Ready -> "المحرك جاهز للاستخدام بأعلى جودة"
                      engineStatus is EngineStatus.Updated -> "yt-dlp محدّث إلى أحدث إصدار"
                      else -> "يعمل الآن بالوضع الاحتياطي"
                    }
                  onShowStatusMessage(msg)
                },
              )
            }
            GrabberTab.DOWNLOADS -> {
              DownloadsTabContent(
                downloads = downloads,
                onCancelItem = onCancelItem,
                onRetryItem = onRetryItem,
                onDismissItem = onDismissItem,
                onOpenItem = onOpenItem,
                onShareItem = onShareItem,
                onClearFinished = onClearFinished,
              )
            }
            GrabberTab.FILES -> {
              FilesTabContent(
                files = savedFiles,
                isLoading = isLoadingFiles,
                onRefresh = onRefreshFiles,
                onOpenFile = onOpenFile,
                onShareFile = onShareFile,
                onDeleteFile = onDeleteFile,
              )
            }
            GrabberTab.SETTINGS -> {
              SettingsTabContent(
                autoStartEnabled = autoStartEnabled,
                onAutoStartChange = onAutoStartChange,
                clearClipboardEnabled = clearClipboardEnabled,
                onClearClipboardChange = onClearClipboardChange,
                wifiOnlyEnabled = wifiOnlyEnabled,
                onWifiOnlyChange = onWifiOnlyChange,
                downloadPlaylistEnabled = downloadPlaylistEnabled,
                onDownloadPlaylistChange = onDownloadPlaylistChange,
                embedSubtitlesEnabled = embedSubtitlesEnabled,
                onEmbedSubtitlesChange = onEmbedSubtitlesChange,
                autoCheckUpdatesEnabled = autoCheckUpdatesEnabled,
                onAutoCheckUpdatesChange = onAutoCheckUpdatesChange,
                updateState = updateState,
                hookConfigVersion = hookConfigVersion,
                isFacebookInstalled = isFacebookInstalled,
                hookStatusActive = hookStatusActive,
                hookStatusLabel = hookStatusLabel,
                videoQuality = videoQuality,
                onVideoQualityChange = onVideoQualityChange,
                audioFormat = audioFormat,
                onAudioFormatChange = onAudioFormatChange,
                hasCookies = hasCookies,
                cookiesSizeLabel = cookiesSizeLabel,
                engineStatus = engineStatus,
                isUpdatingEngine = isUpdatingEngine,
                onUpdateEngineClick = onUpdateEngineClick,
                onCheckAppUpdateClick = onCheckAppUpdateClick,
                onInstallUpdateClick = onInstallUpdateClick,
                onImportCookiesClick = onImportCookiesClick,
                onDeleteCookiesClick = onDeleteCookiesClick,
              )
            }
          }
        }

        FloatingClayBottomNav(
          activeTab = activeTab,
          onTabSelected = onTabSelected,
          modifier =
            Modifier.align(Alignment.BottomCenter)
              .navigationBarsPadding()
              .padding(horizontal = 16.dp, vertical = 12.dp),
        )
      }
    }
  }
}

@Composable
private fun HomeTabContent(
  urlInput: String,
  onUrlInputChange: (String) -> Unit,
  selectedMode: DownloadMode,
  onModeSelected: (DownloadMode) -> Unit,
  videoQuality: VideoQuality,
  audioFormat: AudioFormat,
  onCycleQuality: () -> Unit,
  autoStartEnabled: Boolean,
  onAutoStartChange: (Boolean) -> Unit,
  clearClipboardEnabled: Boolean,
  onClearClipboardChange: (Boolean) -> Unit,
  wifiOnlyEnabled: Boolean,
  onWifiOnlyChange: (Boolean) -> Unit,
  engineStatus: EngineStatus,
  hasAppUpdate: Boolean,
  downloads: List<DownloadItem>,
  activeCount: Int,
  onPasteClick: () -> Unit,
  onDownloadClick: () -> Unit,
  onPlatformHintClick: (String) -> Unit,
  onOpenSettings: () -> Unit,
  onViewAllDownloads: () -> Unit,
  onCancelItem: (String) -> Unit,
  onRetryItem: (String) -> Unit,
  onDismissItem: (String) -> Unit,
  onOpenItem: (DownloadItem) -> Unit,
  onShareItem: (DownloadItem) -> Unit,
  onBellClick: () -> Unit,
) {
  val qualityPillLabel =
    if (selectedMode == DownloadMode.AUDIO) {
      "صوت: ${audioFormat.labelAr}"
    } else {
      "الجودة: ${videoQuality.labelAr}"
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 108.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    item {
      ClayHeaderBar(
        hasUpdateDot =
          hasAppUpdate ||
            engineStatus is EngineStatus.Updating ||
            engineStatus is EngineStatus.FallbackOnly,
        onBellClick = onBellClick,
        onSettingsClick = onOpenSettings,
      )
    }

    item {
      LinkCaptureClayCard(
        urlInput = urlInput,
        onUrlInputChange = onUrlInputChange,
        onPasteClick = onPasteClick,
        onDownloadClick = onDownloadClick,
        onPlatformClick = onPlatformHintClick,
        onSupportedClick = onOpenSettings,
      )
    }

    item {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "وضع التحميل",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = ClayInk,
          )
          Box(
            modifier =
              Modifier.claySurface(cornerRadius = 999.dp, elevation = 3.dp)
                .clip(RoundedCornerShape(999.dp))
                .testTag("quick_quality_pill")
                .clickable(onClick = onCycleQuality)
                .padding(horizontal = 12.dp, vertical = 6.dp),
          ) {
            Text(
              text = qualityPillLabel,
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
              color = if (selectedMode == DownloadMode.AUDIO) TealSoftText else CoralDeep,
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          ModeClayPill(
            labelAr = "تلقائي",
            labelEn = "Auto",
            selected = selectedMode == DownloadMode.AUTO,
            onClick = { onModeSelected(DownloadMode.AUTO) },
            icon = Icons.Rounded.AutoAwesome,
            iconTint = CoralBase,
            iconCircleBg = CoralSoftBg,
            tag = "mode_chip_auto",
            modifier = Modifier.weight(1f),
          )
          ModeClayPill(
            labelAr = "فيديو",
            labelEn = "Video",
            selected = selectedMode == DownloadMode.VIDEO,
            onClick = { onModeSelected(DownloadMode.VIDEO) },
            icon = Icons.Rounded.PlayArrow,
            iconTint = CoralBase,
            iconCircleBg = CoralSoftBg,
            tag = "mode_chip_video",
            modifier = Modifier.weight(1f),
          )
          ModeClayPill(
            labelAr = "صوت",
            labelEn = "Audio",
            selected = selectedMode == DownloadMode.AUDIO,
            onClick = { onModeSelected(DownloadMode.AUDIO) },
            icon = Icons.Rounded.MusicNote,
            iconTint = TealBase,
            iconCircleBg = TealSoftBg,
            tag = "mode_chip_audio",
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    item {
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(68.dp)
            .clayColoredButton(
              cornerRadius = 26.dp,
              topColor = CoralTop,
              bottomColor = CoralBase,
              lipColor = CoralDeep,
              shadowColor = CoralShadow.copy(alpha = 0.45f),
              elevation = 9.dp,
            )
            .clip(RoundedCornerShape(26.dp))
            .testTag("download_button")
            .clickable(onClick = onDownloadClick)
            .padding(horizontal = 16.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxSize(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Box(
            modifier =
              Modifier.size(44.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.Download,
              contentDescription = null,
              tint = Color.White,
              modifier = Modifier.size(24.dp),
            )
          }

          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
              text = "تنزيل الآن",
              style =
                MaterialTheme.typography.titleLarge.copy(
                  fontWeight = FontWeight.Bold,
                  fontSize = 20.sp,
                ),
              color = Color.White,
            )
            Text(
              text = if (selectedMode == DownloadMode.AUDIO) "صوت بجودة ${audioFormat.labelAr}" else "تحميل بجودة ${videoQuality.labelAr}",
              style = MaterialTheme.typography.labelSmall,
              color = Color.White.copy(alpha = 0.90f),
            )
          }

          Icon(
            imageVector = Icons.Rounded.KeyboardDoubleArrowLeft,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.92f),
            modifier = Modifier.size(26.dp),
          )
        }
      }
    }

    item {
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .claySurface(cornerRadius = 26.dp, elevation = 7.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          ClaySwitchSettingRow(
            title = "بدء التحميل تلقائياً",
            subtitle = "التقاط الروابط من الحافظة فوراً",
            checked = autoStartEnabled,
            onCheckedChange = onAutoStartChange,
            icon = Icons.Rounded.Bolt,
            isTealBadge = true,
            switchTag = "auto_start_switch",
          )
          ClayDashedDivider(modifier = Modifier.padding(vertical = 2.dp))
          ClaySwitchSettingRow(
            title = "مسح الحافظة بعد الالتقاط",
            subtitle = "منع تكرار تحميل نفس الرابط مرتين",
            checked = clearClipboardEnabled,
            onCheckedChange = onClearClipboardChange,
            icon = Icons.Rounded.CleaningServices,
            isTealBadge = false,
            switchTag = "clear_clipboard_switch",
          )
          ClayDashedDivider(modifier = Modifier.padding(vertical = 2.dp))
          ClaySwitchSettingRow(
            title = "التنزيل عبر Wi-Fi فقط",
            subtitle = "توفير بيانات الجوال عند التحميل التلقائي",
            checked = wifiOnlyEnabled,
            onCheckedChange = onWifiOnlyChange,
            icon = Icons.Rounded.Wifi,
            isTealBadge = true,
            switchTag = "wifi_only_switch",
          )
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = "عمليات التنزيل",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = ClayInk,
          )
          if (downloads.isNotEmpty()) {
            Box(
              modifier =
                Modifier.clayColoredButton(
                  cornerRadius = 12.dp,
                  topColor = CoralTop.copy(alpha = 0.92f),
                  bottomColor = CoralBase,
                  lipColor = CoralDeep,
                  shadowColor = CoralShadow.copy(alpha = 0.35f),
                  elevation = 3.dp,
                ).padding(horizontal = 10.dp, vertical = 2.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = (if (activeCount > 0) activeCount else downloads.size).toString(),
                style =
                  MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    textDirection = TextDirection.Ltr,
                  ),
                color = Color.White,
              )
            }
          }
        }

        Row(
          modifier =
            Modifier.clip(RoundedCornerShape(12.dp))
              .clickable(onClick = onViewAllDownloads)
              .padding(horizontal = 6.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          Text(
            text = "عرض الكل",
            style = MaterialTheme.typography.labelLarge,
            color = TealBase,
          )
          Icon(
            imageVector = Icons.Rounded.ChevronLeft,
            contentDescription = null,
            tint = TealBase,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }

    if (downloads.isEmpty()) {
      item {
        ClayEmptyMessageCard(
          title = "جاهز للالتقاط التلقائي",
          subtitle = "انسخ أي رابط فيديو أو صوت أو صورة أو شاركه مع Grabber وسيظهر هنا مباشرة.",
          icon = Icons.Rounded.Download,
        )
      }
    } else {
      items(downloads.take(5), key = { it.id }) { item ->
        DownloadItemCard(
          item = item,
          onCancel = { onCancelItem(item.id) },
          onRetry = { onRetryItem(item.id) },
          onDismiss = { onDismissItem(item.id) },
          onOpen = { onOpenItem(item) },
          onShare = { onShareItem(item) },
        )
      }
    }
  }
}

@Composable
private fun ClayHeaderBar(
  hasUpdateDot: Boolean,
  onBellClick: () -> Unit,
  onSettingsClick: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Image(
        painter = painterResource(id = R.drawable.grabber_header_logo),
        contentDescription = "شعار Grabber",
        contentScale = ContentScale.Fit,
        modifier = Modifier.size(56.dp),
      )

      Column {
        Text(
          text = "Grabber",
          style =
            MaterialTheme.typography.headlineMedium.copy(
              fontWeight = FontWeight.Bold,
              fontSize = 27.sp,
              lineHeight = 30.sp,
              textDirection = TextDirection.Ltr,
            ),
          color = ClayInk,
        )
        Text(
          text = "حمّل أي شيء بسهولة",
          style = MaterialTheme.typography.bodyMedium,
          color = ClayInkMuted,
        )
      }
    }

    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      ClayCircleButton(
        onClick = onSettingsClick,
        contentDescription = "الإعدادات",
        size = 42.dp,
        modifier = Modifier.testTag("header_settings_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Settings,
          contentDescription = null,
          tint = Color(0xFF4F5666),
          modifier = Modifier.size(21.dp),
        )
      }

      ClayCircleButton(
        onClick = onBellClick,
        contentDescription = "حالة المحرك والإشعارات",
        size = 42.dp,
        badgeDotColor = if (hasUpdateDot) CoralBase else TealBase,
        modifier = Modifier.testTag("header_bell_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Notifications,
          contentDescription = null,
          tint = Color(0xFF4F5666),
          modifier = Modifier.size(21.dp),
        )
      }
    }
  }
}

@Composable
private fun LinkCaptureClayCard(
  urlInput: String,
  onUrlInputChange: (String) -> Unit,
  onPasteClick: () -> Unit,
  onDownloadClick: () -> Unit,
  onPlatformClick: (String) -> Unit,
  onSupportedClick: () -> Unit,
) {
  Box(
    modifier =
      Modifier.fillMaxWidth()
        .claySurface(cornerRadius = 26.dp, elevation = 8.dp)
        .padding(14.dp),
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Box(
          modifier =
            Modifier.clip(RoundedCornerShape(999.dp))
              .background(TealSoftBg)
              .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.AutoAwesome,
              contentDescription = null,
              tint = TealSoftText,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = "رابط التحميل",
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
              color = TealSoftText,
            )
          }
        }

        Row(
          modifier =
            Modifier.clip(RoundedCornerShape(10.dp))
              .clickable(onClick = onSupportedClick)
              .padding(horizontal = 4.dp, vertical = 2.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "يدعم YouTube و TikTok و Instagram والمزيد",
            style = MaterialTheme.typography.labelSmall,
            color = ClayInkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Icon(
            imageVector = Icons.Rounded.ChevronLeft,
            contentDescription = null,
            tint = ClayInkMuted,
            modifier = Modifier.size(14.dp),
          )
        }
      }

      Row(
        modifier =
          Modifier.fillMaxWidth()
            .height(58.dp)
            .clayInsetWell(cornerRadius = 22.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Box(
          modifier =
            Modifier.size(42.dp)
              .clayColoredButton(
                cornerRadius = 21.dp,
                topColor = TealTop,
                bottomColor = TealBase,
                lipColor = TealDeep,
                shadowColor = TealShadow.copy(alpha = 0.42f),
                elevation = 4.dp,
              ),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.Link,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(22.dp),
          )
        }

        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
          if (urlInput.isEmpty()) {
            Text(
              text = "الصق الرابط هنا...",
              style = MaterialTheme.typography.bodyLarge,
              color = ClayInkSubtle,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          BasicTextField(
            value = urlInput,
            onValueChange = onUrlInputChange,
            singleLine = true,
            textStyle =
              MaterialTheme.typography.bodyLarge.copy(
                color = ClayInk,
                textDirection = TextDirection.Ltr,
              ),
            cursorBrush = SolidColor(CoralBase),
            keyboardOptions =
              KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Go,
              ),
            keyboardActions = KeyboardActions(onGo = { onDownloadClick() }),
            modifier = Modifier.fillMaxWidth().testTag("url_input_field"),
          )
        }

        if (urlInput.isNotBlank()) {
          ClayCircleButton(
            onClick = { onUrlInputChange("") },
            contentDescription = "مسح الرابط",
            size = 38.dp,
            modifier = Modifier.testTag("clear_url_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Clear,
              contentDescription = null,
              tint = ClayInkMuted,
              modifier = Modifier.size(18.dp),
            )
          }
        } else {
          Box(
            modifier =
              Modifier.height(40.dp)
                .claySurface(
                  cornerRadius = 14.dp,
                  elevation = 4.dp,
                  topColor = Color.White,
                  bottomColor = Color(0xFFF3ECE2),
                )
                .clip(RoundedCornerShape(14.dp))
                .testTag("paste_button")
                .clickable(onClick = onPasteClick)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.ContentPaste,
                contentDescription = null,
                tint = CoralBase,
                modifier = Modifier.size(16.dp),
              )
              Text(
                text = "لصق",
                style = MaterialTheme.typography.labelLarge,
                color = CoralDeep,
              )
            }
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          PlatformClayBadge("youtube", onClick = { onPlatformClick("YouTube") })
          PlatformClayBadge("tiktok", onClick = { onPlatformClick("TikTok") })
          PlatformClayBadge("instagram", onClick = { onPlatformClick("Instagram") })
          PlatformClayBadge("x", onClick = { onPlatformClick("X / Twitter") })
        }

        Text(
          text = "+10 منصات أخرى",
          style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
          color = ClayInkMuted,
        )
      }
    }
  }
}

@Composable
private fun ModeClayPill(
  labelAr: String,
  labelEn: String,
  selected: Boolean,
  onClick: () -> Unit,
  icon: ImageVector,
  iconTint: Color,
  iconCircleBg: Color,
  tag: String,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier
        .height(60.dp)
        .then(
          if (selected) {
            Modifier.clayColoredButton(
              cornerRadius = 22.dp,
              topColor = CoralTop,
              bottomColor = CoralBase,
              lipColor = CoralDeep,
              shadowColor = CoralShadow.copy(alpha = 0.45f),
              elevation = 7.dp,
            )
          } else {
            Modifier.claySurface(cornerRadius = 22.dp, elevation = 5.dp)
          },
        )
        .clip(RoundedCornerShape(22.dp))
        .testTag(tag)
        .clickable(onClick = onClick)
        .padding(horizontal = 8.dp),
    contentAlignment = Alignment.Center,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      if (selected) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = Color.White,
          modifier = Modifier.size(22.dp),
        )
      } else {
        Box(
          modifier = Modifier.size(34.dp).clip(CircleShape).background(iconCircleBg),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp),
          )
        }
      }

      Column(horizontalAlignment = Alignment.Start) {
        Text(
          text = labelAr,
          style =
            MaterialTheme.typography.titleSmall.copy(
              fontWeight = FontWeight.Bold,
              lineHeight = 16.sp,
            ),
          color = if (selected) Color.White else ClayInk,
          maxLines = 1,
        )
        Text(
          text = labelEn,
          style =
            MaterialTheme.typography.labelSmall.copy(
              lineHeight = 12.sp,
              textDirection = TextDirection.Ltr,
            ),
          color = if (selected) Color.White.copy(alpha = 0.88f) else ClayInkMuted,
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
private fun FloatingClayBottomNav(
  activeTab: GrabberTab,
  onTabSelected: (GrabberTab) -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .height(68.dp)
        .claySurface(
          cornerRadius = 30.dp,
          elevation = 10.dp,
          topColor = Color(0xFFFDF9F4),
          bottomColor = Color(0xFFF2EAE0),
        )
        .padding(horizontal = 8.dp, vertical = 6.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxSize(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      GrabberTab.entries.forEach { tab ->
        val selected = tab == activeTab
        Box(
          modifier =
            Modifier.weight(1f)
              .height(54.dp)
              .then(
                if (selected) {
                  Modifier.clayColoredButton(
                    cornerRadius = 22.dp,
                    topColor = CoralTop,
                    bottomColor = CoralBase,
                    lipColor = CoralDeep,
                    shadowColor = CoralShadow.copy(alpha = 0.42f),
                    elevation = 5.dp,
                  )
                } else {
                  Modifier
                },
              )
              .clip(RoundedCornerShape(22.dp))
              .testTag(tab.tag)
              .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onTabSelected(tab) },
              ),
          contentAlignment = Alignment.Center,
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            Icon(
              imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
              contentDescription = tab.labelAr,
              tint = if (selected) Color.White else ClayInkMuted,
              modifier = Modifier.size(22.dp),
            )
            Text(
              text = tab.labelAr,
              style =
                MaterialTheme.typography.labelSmall.copy(
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  fontSize = 11.sp,
                ),
              color = if (selected) Color.White else ClayInkMuted,
              maxLines = 1,
              textAlign = TextAlign.Center,
            )
          }
        }
      }
    }
  }
}
