package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DownloadItem
import com.example.data.DownloadMode
import com.example.data.DownloadStatus
import com.example.data.SupportedPlatform
import com.example.ui.theme.ClayHighlightWhite
import com.example.ui.theme.ClayInk
import com.example.ui.theme.ClayInkMuted
import com.example.ui.theme.CoralBase
import com.example.ui.theme.CoralDeep
import com.example.ui.theme.CoralTop
import com.example.ui.theme.StatusError
import com.example.ui.theme.TealBase
import com.example.ui.theme.TealDeep
import com.example.ui.theme.TealShadow
import com.example.ui.theme.TealTop

@Composable
fun DownloadItemCard(
  item: DownloadItem,
  onCancel: () -> Unit,
  onRetry: () -> Unit,
  onDismiss: () -> Unit,
  onOpen: () -> Unit,
  onShare: () -> Unit,
  modifier: Modifier = Modifier,
) {
  if (item.status == DownloadStatus.DONE) {
    CompletedDownloadClayCard(
      item = item,
      onOpen = onOpen,
      onShare = onShare,
      onDismiss = onDismiss,
      modifier = modifier,
    )
    return
  }

  val isAudio = item.mode == DownloadMode.AUDIO
  val isFailedOrCancelled =
    item.status == DownloadStatus.FAILED || item.status == DownloadStatus.CANCELLED
  val accentColor =
    when {
      isFailedOrCancelled -> StatusError
      isAudio -> TealBase
      else -> CoralBase
    }

  val qualityLabel =
    if (isAudio) item.audioFormat.labelAr else item.quality.labelAr
  val metaLine =
    buildList {
      add(item.platform.displayName)
      add(qualityLabel)
      if (!item.sizeText.isNullOrBlank()) add(item.sizeText)
    }.joinToString(" • ")

  val bottomDetail =
    buildList {
      if (!item.speedText.isNullOrBlank()) add(item.speedText)
      if (!item.etaText.isNullOrBlank()) add("${item.etaText} متبقي")
    }.joinToString(" • ").ifBlank { item.message }

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .testTag("download_card_${item.id}")
        .claySurface(cornerRadius = 24.dp, elevation = 6.dp)
        .padding(horizontal = 12.dp, vertical = 12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Real thumbnail preview (with platform clay gradient fallback)
      MediaThumbnailClay(
        platform = item.platform,
        isAudio = isAudio,
        isFailed = isFailedOrCancelled,
        thumbnailUrl = item.thumbnailUrl,
        badgeLabel = item.durationText ?: qualityLabel,
      )

      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(3.dp),
      ) {
        Text(
          text = item.title,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = ClayInk,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )

        Text(
          text = metaLine,
          style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
          color = ClayInkMuted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = Modifier.height(1.dp))

        ClayProgressBar(
          progressPercent = if (isFailedOrCancelled) 100 else item.progress,
          isTeal = isAudio && !isFailedOrCancelled,
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "${item.progress}%",
            style =
              MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                textDirection = TextDirection.Ltr,
                fontFeatureSettings = "tnum",
              ),
            color = accentColor,
          )
          Text(
            text = bottomDetail,
            style = MaterialTheme.typography.labelSmall,
            color = if (isFailedOrCancelled) StatusError else ClayInkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp),
          )
        }
      }

      if (isFailedOrCancelled) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          ClayCircleButton(
            onClick = onRetry,
            contentDescription = "إعادة المحاولة",
            size = 36.dp,
            modifier = Modifier.testTag("retry_button_${item.id}"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = null,
              tint = CoralBase,
              modifier = Modifier.size(18.dp),
            )
          }
          ClayCircleButton(
            onClick = onDismiss,
            contentDescription = "حذف من القائمة",
            size = 32.dp,
            modifier = Modifier.testTag("dismiss_button_${item.id}"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = null,
              tint = ClayInkMuted,
              modifier = Modifier.size(15.dp),
            )
          }
        }
      } else {
        ClayCircleButton(
          onClick = onCancel,
          contentDescription = "إيقاف وإلغاء التحميل",
          size = 42.dp,
          modifier = Modifier.testTag("cancel_button_${item.id}"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Stop,
            contentDescription = null,
            tint = if (isAudio) TealBase else CoralBase,
            modifier = Modifier.size(22.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun CompletedDownloadClayCard(
  item: DownloadItem,
  onOpen: () -> Unit,
  onShare: () -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val sub =
    buildList {
      add(item.title)
      if (!item.sizeText.isNullOrBlank()) add(item.sizeText)
      else add(item.platform.displayName)
    }.joinToString(" • ")

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .testTag("download_card_${item.id}")
        .claySurface(cornerRadius = 24.dp, elevation = 6.dp)
        .clip(RoundedCornerShape(24.dp))
        .clickable(enabled = item.savedUri != null, onClick = onOpen)
        .padding(horizontal = 12.dp, vertical = 12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Box(
        modifier =
          Modifier.size(46.dp).clayColoredButton(
            cornerRadius = 23.dp,
            topColor = TealTop,
            bottomColor = TealBase,
            lipColor = TealDeep,
            shadowColor = TealShadow.copy(alpha = 0.4f),
            elevation = 5.dp,
          ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Rounded.Check,
          contentDescription = null,
          tint = ClayHighlightWhite,
          modifier = Modifier.size(24.dp),
        )
      }

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "اكتمل التنزيل",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = ClayInk,
        )
        Text(
          text = sub,
          style = MaterialTheme.typography.bodySmall,
          color = ClayInkMuted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (item.savedUri != null) {
        ClayCircleButton(
          onClick = onShare,
          contentDescription = "مشاركة الملف",
          size = 36.dp,
          modifier = Modifier.testTag("share_button_${item.id}"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Share,
            contentDescription = null,
            tint = TealBase,
            modifier = Modifier.size(16.dp),
          )
        }
      }

      ClayCircleButton(
        onClick = onDismiss,
        contentDescription = "إزالة من القائمة",
        size = 36.dp,
        modifier = Modifier.testTag("dismiss_button_${item.id}"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Close,
          contentDescription = null,
          tint = ClayInkMuted,
          modifier = Modifier.size(16.dp),
        )
      }
    }
  }
}

@Composable
private fun MediaThumbnailClay(
  platform: SupportedPlatform,
  isAudio: Boolean,
  isFailed: Boolean,
  thumbnailUrl: String?,
  badgeLabel: String,
) {
  val bitmap = rememberThumbnailBitmap(thumbnailUrl)
  val gradientColors =
    when {
      isFailed -> listOf(Color(0xFFF6C2BA), Color(0xFFE07C6D))
      isAudio -> listOf(Color(0xFFD9A66C), Color(0xFF8C5C34))
      platform == SupportedPlatform.YOUTUBE -> listOf(Color(0xFF3E6C80), Color(0xFF70B09D))
      platform == SupportedPlatform.INSTAGRAM -> listOf(Color(0xFFF59A62), Color(0xFFB3578E))
      platform == SupportedPlatform.TIKTOK -> listOf(Color(0xFF283044), Color(0xFF47B3AD))
      platform == SupportedPlatform.TWITTER -> listOf(Color(0xFF1D273A), Color(0xFF4A5D7A))
      platform == SupportedPlatform.PINTEREST -> listOf(Color(0xFFE88D82), Color(0xFFC84942))
      else -> listOf(CoralTop, CoralDeep)
    }

  Box(
    modifier =
      Modifier.size(width = 80.dp, height = 68.dp)
        .clip(RoundedCornerShape(16.dp))
        .background(Brush.linearGradient(gradientColors)),
    contentAlignment = Alignment.Center,
  ) {
    if (bitmap != null) {
      Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
      )
      Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.16f)))
    }

    if (isFailed) {
      Icon(
        imageVector = Icons.Rounded.WarningAmber,
        contentDescription = null,
        tint = Color.White,
        modifier = Modifier.size(28.dp),
      )
    } else if (isAudio) {
      Box(
        modifier =
          Modifier.align(Alignment.BottomEnd)
            .padding(6.dp)
            .size(28.dp)
            .clayColoredButton(
              cornerRadius = 10.dp,
              topColor = TealTop,
              bottomColor = TealBase,
              lipColor = TealDeep,
              shadowColor = TealShadow.copy(alpha = 0.45f),
              elevation = 3.dp,
            ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Rounded.MusicNote,
          contentDescription = null,
          tint = Color.White,
          modifier = Modifier.size(16.dp),
        )
      }
    } else {
      Box(
        modifier =
          Modifier.size(32.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.30f)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Rounded.PlayArrow,
          contentDescription = null,
          tint = Color.White,
          modifier = Modifier.size(22.dp),
        )
      }
    }

    Box(
      modifier =
        Modifier.align(Alignment.BottomStart)
          .padding(5.dp)
          .clip(RoundedCornerShape(6.dp))
          .background(Color.Black.copy(alpha = 0.52f))
          .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
      Text(
        text = badgeLabel,
        color = Color.White,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
      )
    }
  }
}
