package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.AppUpdateState
import com.example.data.AudioFormat
import com.example.data.DownloadItem
import com.example.data.DownloadStatus
import com.example.data.EngineStatus
import com.example.data.SavedMediaFile
import com.example.data.SavedMediaKind
import com.example.data.VideoQuality
import com.example.ui.theme.ClayHighlightWhite
import com.example.ui.theme.ClayInk
import com.example.ui.theme.ClayInkMuted
import com.example.ui.theme.CoralBase
import com.example.ui.theme.CoralDeep
import com.example.ui.theme.CoralShadow
import com.example.ui.theme.CoralTop
import com.example.ui.theme.StatusError
import com.example.ui.theme.TealBase
import com.example.ui.theme.TealDeep
import com.example.ui.theme.TealShadow
import com.example.ui.theme.TealSoftBg
import com.example.ui.theme.TealSoftText
import com.example.ui.theme.TealTop

private enum class QueueFilter(val labelAr: String) {
  ALL("الكل"),
  ACTIVE("جاري"),
  DONE("مكتمل"),
  FAILED("فشل / ملغى"),
}

@Composable
fun DownloadsTabContent(
  downloads: List<DownloadItem>,
  onCancelItem: (String) -> Unit,
  onRetryItem: (String) -> Unit,
  onDismissItem: (String) -> Unit,
  onOpenItem: (DownloadItem) -> Unit,
  onShareItem: (DownloadItem) -> Unit,
  onClearFinished: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var selectedFilter by remember { mutableStateOf(QueueFilter.ALL) }
  val filtered =
    remember(downloads, selectedFilter) {
      when (selectedFilter) {
        QueueFilter.ALL -> downloads
        QueueFilter.ACTIVE ->
          downloads.filter {
            it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED
          }
        QueueFilter.DONE -> downloads.filter { it.status == DownloadStatus.DONE }
        QueueFilter.FAILED ->
          downloads.filter {
            it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
          }
      }
    }
  val hasFinished =
    downloads.any {
      it.status == DownloadStatus.DONE ||
        it.status == DownloadStatus.FAILED ||
        it.status == DownloadStatus.CANCELLED
    }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "تنزيلاتي",
          style = MaterialTheme.typography.headlineMedium,
          color = ClayInk,
        )
        if (hasFinished) {
          Box(
            modifier =
              Modifier.claySurface(cornerRadius = 16.dp, elevation = 4.dp)
                .clip(RoundedCornerShape(16.dp))
                .testTag("clear_finished_button")
                .clickable(onClick = onClearFinished)
                .padding(horizontal = 12.dp, vertical = 8.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.DeleteSweep,
                contentDescription = null,
                tint = CoralBase,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = "مسح المكتملة",
                style = MaterialTheme.typography.labelMedium,
                color = ClayInk,
              )
            }
          }
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        QueueFilter.entries.forEach { filter ->
          val active = filter == selectedFilter
          Box(
            modifier =
              Modifier.then(
                if (active) {
                  Modifier.clayColoredButton(
                    cornerRadius = 18.dp,
                    topColor = CoralTop,
                    bottomColor = CoralBase,
                    lipColor = CoralDeep,
                    shadowColor = CoralShadow.copy(alpha = 0.4f),
                    elevation = 5.dp,
                  )
                } else {
                  Modifier.claySurface(cornerRadius = 18.dp, elevation = 4.dp)
                },
              )
                .clip(RoundedCornerShape(18.dp))
                .clickable { selectedFilter = filter }
                .padding(horizontal = 16.dp, vertical = 10.dp),
          ) {
            Text(
              text = filter.labelAr,
              style = MaterialTheme.typography.labelLarge,
              color = if (active) ClayHighlightWhite else ClayInk,
            )
          }
        }
      }
    }

    if (filtered.isEmpty()) {
      item {
        ClayEmptyMessageCard(
          title = "لا توجد تحميلات هنا",
          subtitle = "انسخ رابطاً من أي منصة مدعومة أو عد إلى الرئيسية لبدء تحميل جديد.",
          icon = Icons.Rounded.AutoAwesome,
        )
      }
    } else {
      items(filtered, key = { it.id }) { item ->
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
fun FilesTabContent(
  files: List<SavedMediaFile>,
  isLoading: Boolean,
  onRefresh: () -> Unit,
  onOpenFile: (SavedMediaFile) -> Unit,
  onShareFile: (SavedMediaFile) -> Unit,
  onDeleteFile: (SavedMediaFile) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column {
          Text(
            text = "الملفات المحفوظة",
            style = MaterialTheme.typography.headlineMedium,
            color = ClayInk,
          )
          Text(
            text = "Movies / Music / Pictures / Grabber",
            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
            color = ClayInkMuted,
          )
        }
        ClayCircleButton(
          onClick = onRefresh,
          contentDescription = "تحديث الملفات",
          size = 42.dp,
        ) {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = null,
            tint = TealBase,
            modifier = Modifier.size(20.dp),
          )
        }
      }
    }

    if (files.isEmpty() && !isLoading) {
      item {
        ClayEmptyMessageCard(
          title = "المجلد فارغ حالياً",
          subtitle = "ستظهر هنا كل الفيديوهات والملفات الصوتية والصور بعد حفظها في جهازك.",
          icon = Icons.Rounded.FolderOpen,
        )
      }
    } else {
      items(files, key = { "${it.kind}_${it.id}" }) { file ->
        val (badgeTop, badgeBottom, badgeLip, icon) =
          when (file.kind) {
            SavedMediaKind.VIDEO -> Quad(CoralTop, CoralBase, CoralDeep, Icons.Rounded.Videocam)
            SavedMediaKind.AUDIO -> Quad(TealTop, TealBase, TealDeep, Icons.Rounded.MusicNote)
            SavedMediaKind.IMAGE ->
              Quad(Color(0xFF9C88FF), Color(0xFF6C5CE7), Color(0xFF5344C7), Icons.Rounded.Image)
          }

        Box(
          modifier =
            Modifier.fillMaxWidth()
              .claySurface(cornerRadius = 22.dp, elevation = 5.dp)
              .clip(RoundedCornerShape(22.dp))
              .clickable { onOpenFile(file) }
              .padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Box(
              modifier =
                Modifier.size(44.dp).clayColoredButton(
                  cornerRadius = 14.dp,
                  topColor = badgeTop,
                  bottomColor = badgeBottom,
                  lipColor = badgeLip,
                  shadowColor = badgeLip.copy(alpha = 0.35f),
                  elevation = 4.dp,
                ),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(21.dp),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = file.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = ClayInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "${file.formattedSize(context)} • ${file.relativePath}",
                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                color = ClayInkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            ClayCircleButton(
              onClick = { onShareFile(file) },
              contentDescription = "مشاركة الملف",
              size = 34.dp,
            ) {
              Icon(
                imageVector = Icons.Rounded.Share,
                contentDescription = null,
                tint = TealBase,
                modifier = Modifier.size(16.dp),
              )
            }
            ClayCircleButton(
              onClick = { onDeleteFile(file) },
              contentDescription = "حذف الملف",
              size = 34.dp,
            ) {
              Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = null,
                tint = StatusError,
                modifier = Modifier.size(16.dp),
              )
            }
          }
        }
      }
    }
  }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsTabContent(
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
  videoQuality: VideoQuality,
  onVideoQualityChange: (VideoQuality) -> Unit,
  audioFormat: AudioFormat,
  onAudioFormatChange: (AudioFormat) -> Unit,
  hasCookies: Boolean,
  cookiesSizeLabel: String,
  engineStatus: EngineStatus,
  isUpdatingEngine: Boolean,
  onUpdateEngineClick: () -> Unit,
  onCheckAppUpdateClick: () -> Unit,
  onInstallUpdateClick: (AppUpdateState.UpdateAvailable) -> Unit,
  onImportCookiesClick: () -> Unit,
  onDeleteCookiesClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val statusLabel =
    when (engineStatus) {
      EngineStatus.Initializing -> "جاري تهيئة yt-dlp و FFmpeg…"
      EngineStatus.Updating -> "جاري تحديث yt-dlp…"
      EngineStatus.Ready -> "جاهز للعمل بأعلى جودة"
      EngineStatus.Updated -> "تم التحديث إلى أحدث إصدار"
      is EngineStatus.FallbackOnly -> "وضع الاحتياط مفعّل: ${engineStatus.reason}"
    }

  val platforms =
    remember {
      listOf(
        "YouTube",
        "YT Music",
        "Facebook",
        "Instagram",
        "Pinterest",
        "X / Twitter",
        "TikTok",
        "Reddit",
        "Vimeo",
      )
    }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    item {
      Text(
        text = "الإعدادات",
        style = MaterialTheme.typography.headlineMedium,
        color = ClayInk,
      )
    }

    // Engine card with real manual update button
    item {
      Box(
        modifier = Modifier.fillMaxWidth().claySurface(cornerRadius = 24.dp, elevation = 6.dp).padding(16.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Box(
              modifier =
                Modifier.size(46.dp).clayColoredButton(
                  cornerRadius = 15.dp,
                  topColor = TealTop,
                  bottomColor = TealBase,
                  lipColor = TealDeep,
                  shadowColor = TealShadow.copy(alpha = 0.4f),
                  elevation = 4.dp,
                ),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "محرك التحميل (yt-dlp + FFmpeg)",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = ClayInk,
              )
              Text(
                text = statusLabel,
                style = MaterialTheme.typography.bodySmall,
                color = ClayInkMuted,
              )
            }
          }

          Box(
            modifier =
              Modifier.fillMaxWidth()
                .height(46.dp)
                .clayColoredButton(
                  cornerRadius = 15.dp,
                  topColor = TealTop,
                  bottomColor = TealBase,
                  lipColor = TealDeep,
                  shadowColor = TealShadow.copy(alpha = 0.35f),
                  elevation = 4.dp,
                )
                .clip(RoundedCornerShape(15.dp))
                .testTag("update_engine_button")
                .clickable(enabled = !isUpdatingEngine, onClick = onUpdateEngineClick),
            contentAlignment = Alignment.Center,
          ) {
            if (isUpdatingEngine) {
              CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = Color.White,
              )
            } else {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Refresh,
                  contentDescription = null,
                  tint = Color.White,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = "تحديث yt-dlp الآن",
                  style = MaterialTheme.typography.labelLarge,
                  color = Color.White,
                )
              }
            }
          }
        }
      }
    }

    // Quality & Audio Format Picker card
    item {
      Box(
        modifier = Modifier.fillMaxWidth().claySurface(cornerRadius = 24.dp, elevation = 6.dp).padding(16.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(
            text = "جودة الفيديو الافتراضية",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = ClayInk,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            VideoQuality.entries.forEach { q ->
              val active = q == videoQuality
              Box(
                modifier =
                  Modifier.weight(1f)
                    .height(44.dp)
                    .then(
                      if (active) {
                        Modifier.clayColoredButton(
                          cornerRadius = 14.dp,
                          topColor = CoralTop,
                          bottomColor = CoralBase,
                          lipColor = CoralDeep,
                          shadowColor = CoralShadow.copy(alpha = 0.38f),
                          elevation = 4.dp,
                        )
                      } else {
                        Modifier.claySurface(cornerRadius = 14.dp, elevation = 3.dp)
                      },
                    )
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onVideoQualityChange(q) },
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = q.labelAr,
                  style =
                    MaterialTheme.typography.labelMedium.copy(
                      fontWeight = FontWeight.Bold,
                      textDirection = TextDirection.Ltr,
                    ),
                  color = if (active) Color.White else ClayInk,
                )
              }
            }
          }

          ClayDashedDivider(modifier = Modifier.padding(vertical = 2.dp))

          Text(
            text = "صيغة الصوت",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = ClayInk,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            AudioFormat.entries.forEach { fmt ->
              val active = fmt == audioFormat
              Box(
                modifier =
                  Modifier.weight(1f)
                    .height(44.dp)
                    .then(
                      if (active) {
                        Modifier.clayColoredButton(
                          cornerRadius = 14.dp,
                          topColor = TealTop,
                          bottomColor = TealBase,
                          lipColor = TealDeep,
                          shadowColor = TealShadow.copy(alpha = 0.38f),
                          elevation = 4.dp,
                        )
                      } else {
                        Modifier.claySurface(cornerRadius = 14.dp, elevation = 3.dp)
                      },
                    )
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onAudioFormatChange(fmt) },
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = fmt.labelAr,
                  style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                  color = if (active) Color.White else ClayInk,
                )
              }
            }
          }
        }
      }
    }

    // All Switches Card
    item {
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .claySurface(cornerRadius = 24.dp, elevation = 6.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          ClaySwitchSettingRow(
            title = "بدء التحميل تلقائياً",
            subtitle = "التقاط الروابط المدعومة من الحافظة فوراً",
            checked = autoStartEnabled,
            onCheckedChange = onAutoStartChange,
            icon = Icons.Rounded.Bolt,
            isTealBadge = true,
            switchTag = "settings_auto_start_switch",
          )
          ClayDashedDivider(modifier = Modifier.padding(vertical = 3.dp))
          ClaySwitchSettingRow(
            title = "مسح الحافظة بعد الالتقاط",
            subtitle = "منع إعادة تحميل نفس الرابط مرتين",
            checked = clearClipboardEnabled,
            onCheckedChange = onClearClipboardChange,
            icon = Icons.Rounded.CleaningServices,
            isTealBadge = false,
            switchTag = "settings_clear_clipboard_switch",
          )
          ClayDashedDivider(modifier = Modifier.padding(vertical = 3.dp))
          ClaySwitchSettingRow(
            title = "التحميل عبر Wi-Fi فقط",
            subtitle = "حماية بيانات الجوال أثناء الالتقاط التلقائي",
            checked = wifiOnlyEnabled,
            onCheckedChange = onWifiOnlyChange,
            icon = Icons.Rounded.Wifi,
            isTealBadge = true,
            switchTag = "settings_wifi_only_switch",
          )
          ClayDashedDivider(modifier = Modifier.padding(vertical = 3.dp))
          ClaySwitchSettingRow(
            title = "تحميل قوائم التشغيل كاملة",
            subtitle = "السماح بتحميل Playlist بدلاً من فيديو واحد",
            checked = downloadPlaylistEnabled,
            onCheckedChange = onDownloadPlaylistChange,
            icon = Icons.Rounded.PlaylistPlay,
            isTealBadge = false,
            switchTag = "settings_playlist_switch",
          )
          ClayDashedDivider(modifier = Modifier.padding(vertical = 3.dp))
          ClaySwitchSettingRow(
            title = "دمج الترجمة التلقائية",
            subtitle = "تضمين الترجمة العربية والإنجليزية في الفيديو",
            checked = embedSubtitlesEnabled,
            onCheckedChange = onEmbedSubtitlesChange,
            icon = Icons.Rounded.ClosedCaption,
            isTealBadge = true,
            switchTag = "settings_subtitles_switch",
          )
        }
      }
    }

    // cookies.txt import / delete card
    item {
      Box(
        modifier = Modifier.fillMaxWidth().claySurface(cornerRadius = 24.dp, elevation = 6.dp).padding(16.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Box(
              modifier =
                Modifier.size(44.dp).clayColoredButton(
                  cornerRadius = 14.dp,
                  topColor = if (hasCookies) TealTop else CoralTop,
                  bottomColor = if (hasCookies) TealBase else CoralBase,
                  lipColor = if (hasCookies) TealDeep else CoralDeep,
                  shadowColor = (if (hasCookies) TealShadow else CoralShadow).copy(alpha = 0.35f),
                  elevation = 4.dp,
                ),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Rounded.Cookie,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "ملف cookies.txt",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = ClayInk,
              )
              Text(
                text =
                  if (hasCookies) {
                    "مُفعّل ($cookiesSizeLabel) — يُمرَّر تلقائياً إلى yt-dlp"
                  } else {
                    "اختياري للمحتوى الخاص أو المقيد بتسجيل الدخول"
                  },
                style = MaterialTheme.typography.bodySmall,
                color = if (hasCookies) TealSoftText else ClayInkMuted,
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Box(
              modifier =
                Modifier.weight(1f)
                  .height(48.dp)
                  .clayColoredButton(
                    cornerRadius = 16.dp,
                    topColor = TealTop,
                    bottomColor = TealBase,
                    lipColor = TealDeep,
                    shadowColor = TealShadow.copy(alpha = 0.35f),
                    elevation = 4.dp,
                  )
                  .clip(RoundedCornerShape(16.dp))
                  .testTag("import_cookies_button")
                  .clickable(onClick = onImportCookiesClick),
              contentAlignment = Alignment.Center,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.UploadFile,
                  contentDescription = null,
                  tint = Color.White,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = "استيراد cookies.txt",
                  style = MaterialTheme.typography.labelLarge,
                  color = Color.White,
                )
              }
            }

            if (hasCookies) {
              Box(
                modifier =
                  Modifier.height(48.dp)
                    .claySurface(cornerRadius = 16.dp, elevation = 4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .testTag("delete_cookies_button")
                    .clickable(onClick = onDeleteCookiesClick)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = StatusError,
                    modifier = Modifier.size(18.dp),
                  )
                  Text(
                    text = "حذف",
                    style = MaterialTheme.typography.labelLarge,
                    color = StatusError,
                  )
                }
              }
            }
          }
        }
      }
    }

    // Supported platforms card
    item {
      Box(
        modifier = Modifier.fillMaxWidth().claySurface(cornerRadius = 24.dp, elevation = 6.dp).padding(16.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = "المنصات المدعومة",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = ClayInk,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            platforms.forEach { name ->
              Box(
                modifier =
                  Modifier.clip(RoundedCornerShape(999.dp))
                    .background(TealSoftBg)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
              ) {
                Text(
                  text = name,
                  style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
                  color = TealSoftText,
                )
              }
            }
          }
        }
      }
    }

    // LSPosed Facebook module + Auto-Update card
    item {
      val updateLabel =
        when (updateState) {
          AppUpdateState.Idle -> "الإصدار الحالي v${BuildConfig.VERSION_NAME} • قواعد فيسبوك v$hookConfigVersion"
          AppUpdateState.Checking -> "جاري التحقق من التحديثات وتحديث قواعد فيسبوك…"
          is AppUpdateState.UpToDate ->
            "لديك أحدث إصدار v${updateState.currentVersion} • قواعد v$hookConfigVersion"
          is AppUpdateState.UpdateAvailable ->
            "يتوفر تحديث جديد ${updateState.latestVersion} جاهز للتنزيل!"
          is AppUpdateState.Error -> updateState.message
        }
      val isCheckingUpdate = updateState is AppUpdateState.Checking

      Box(
        modifier = Modifier.fillMaxWidth().claySurface(cornerRadius = 24.dp, elevation = 6.dp).padding(16.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Box(
              modifier =
                Modifier.size(44.dp).clayColoredButton(
                  cornerRadius = 14.dp,
                  topColor = CoralTop,
                  bottomColor = CoralBase,
                  lipColor = CoralDeep,
                  shadowColor = CoralShadow.copy(alpha = 0.35f),
                  elevation = 4.dp,
                ),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "إضافة LSPosed والتحديث التلقائي",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = ClayInk,
              )
              Text(
                text = updateLabel,
                style = MaterialTheme.typography.bodySmall,
                color = if (updateState is AppUpdateState.UpdateAvailable) CoralDeep else ClayInkMuted,
              )
            }
          }

          Box(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (hookStatusActive) TealSoftBg else CoralTop.copy(alpha = 0.14f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
          ) {
            Text(
              text =
                if (hookStatusActive) {
                  "● $hookStatusLabel"
                } else {
                  "○ $hookStatusLabel"
                },
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
              color = if (hookStatusActive) TealSoftText else CoralDeep,
            )
          }

          Box(
            modifier =
              Modifier.clip(RoundedCornerShape(999.dp))
                .background(if (isFacebookInstalled) TealSoftBg else CoralTop.copy(alpha = 0.16f))
                .padding(horizontal = 12.dp, vertical = 5.dp),
          ) {
            Text(
              text =
                if (isFacebookInstalled) {
                  "فيسبوك مُثبّت على الجهاز — جاهز لحقن الزر"
                } else {
                  "لم يُعثر على فيسبوك / فيسبوك لايت"
                },
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
              color = if (isFacebookInstalled) TealSoftText else CoralDeep,
            )
          }

          ClaySwitchSettingRow(
            title = "فحص التحديثات تلقائياً",
            subtitle = "تحديث قواعد أزرار فيسبوك وفحص إصدارات Grabber عند الفتح",
            checked = autoCheckUpdatesEnabled,
            onCheckedChange = onAutoCheckUpdatesChange,
            icon = Icons.Rounded.AutoAwesome,
            isTealBadge = true,
            switchTag = "settings_auto_update_switch",
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Box(
              modifier =
                Modifier.weight(1f)
                  .height(46.dp)
                  .clayColoredButton(
                    cornerRadius = 15.dp,
                    topColor = TealTop,
                    bottomColor = TealBase,
                    lipColor = TealDeep,
                    shadowColor = TealShadow.copy(alpha = 0.35f),
                    elevation = 4.dp,
                  )
                  .clip(RoundedCornerShape(15.dp))
                  .testTag("check_app_update_button")
                  .clickable(enabled = !isCheckingUpdate, onClick = onCheckAppUpdateClick),
              contentAlignment = Alignment.Center,
            ) {
              if (isCheckingUpdate) {
                CircularProgressIndicator(
                  modifier = Modifier.size(18.dp),
                  strokeWidth = 2.dp,
                  color = Color.White,
                )
              } else {
                Text(
                  text = "تحقق من التحديث الآن",
                  style = MaterialTheme.typography.labelLarge,
                  color = Color.White,
                )
              }
            }

            if (updateState is AppUpdateState.UpdateAvailable) {
              Box(
                modifier =
                  Modifier.weight(1f)
                    .height(46.dp)
                    .clayColoredButton(
                      cornerRadius = 15.dp,
                      topColor = CoralTop,
                      bottomColor = CoralBase,
                      lipColor = CoralDeep,
                      shadowColor = CoralShadow.copy(alpha = 0.4f),
                      elevation = 4.dp,
                    )
                    .clip(RoundedCornerShape(15.dp))
                    .testTag("install_app_update_button")
                    .clickable { onInstallUpdateClick(updateState) },
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = "تنزيل ${updateState.latestVersion}",
                  style = MaterialTheme.typography.labelLarge,
                  color = Color.White,
                )
              }
            }
          }

          ClayDashedDivider(modifier = Modifier.padding(vertical = 2.dp))
          Text(
            text = "1. افتح LSPosed Manager وفعّل وحدة Grabber\n2. حدّد فيسبوك (Facebook / Facebook Lite) ضمن النطاق\n3. أوقف فيسبوك إجبارياً وأعد فتحه — يظهر زر أيقونة التحميل البيضاء أسفل زر الحفظ (Save)، ويحفظ الفيديو مباشرة في الخلفية بالصيغة التي تختارها دون مغادرة فيسبوك",
            style = MaterialTheme.typography.bodySmall,
            color = ClayInk,
          )
        }
      }
    }
  }
}

@Composable
fun ClaySwitchSettingRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  icon: ImageVector,
  isTealBadge: Boolean,
  switchTag: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Box(
      modifier =
        Modifier.size(44.dp).clayColoredButton(
          cornerRadius = 15.dp,
          topColor = if (isTealBadge) TealTop else CoralTop,
          bottomColor = if (isTealBadge) TealBase else CoralBase,
          lipColor = if (isTealBadge) TealDeep else CoralDeep,
          shadowColor = (if (isTealBadge) TealShadow else CoralShadow).copy(alpha = 0.38f),
          elevation = 4.dp,
        ),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = Color.White,
        modifier = Modifier.size(22.dp),
      )
    }

    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = ClayInk,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = ClayInkMuted,
      )
    }

    ClaySwitch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      testTag = switchTag,
    )
  }
}

@Composable
fun ClayEmptyMessageCard(
  title: String,
  subtitle: String,
  icon: ImageVector,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier.fillMaxWidth().claySurface(cornerRadius = 24.dp, elevation = 5.dp).padding(horizontal = 20.dp, vertical = 22.dp),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Box(
        modifier =
          Modifier.size(52.dp).clayColoredButton(
            cornerRadius = 18.dp,
            topColor = TealTop,
            bottomColor = TealBase,
            lipColor = TealDeep,
            shadowColor = TealShadow.copy(alpha = 0.35f),
            elevation = 4.dp,
          ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = Color.White,
          modifier = Modifier.size(26.dp),
        )
      }
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = ClayInk,
        textAlign = TextAlign.Center,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = ClayInkMuted,
        textAlign = TextAlign.Center,
      )
    }
  }
}
