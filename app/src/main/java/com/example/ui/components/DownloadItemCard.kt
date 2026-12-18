package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DownloadItem
import com.example.data.DownloadMode
import com.example.data.DownloadStatus
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

@Composable
fun DownloadItemCard(
  item: DownloadItem,
  onRetry: () -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val animatedProgress by
    animateFloatAsState(
      targetValue = (item.progress / 100f).coerceIn(0f, 1f),
      animationSpec = spring(dampingRatio = 0.85f, stiffness = 300f),
      label = "download_progress",
    )

  val statusColor =
    when (item.status) {
      DownloadStatus.QUEUED -> StatusWarning
      DownloadStatus.RUNNING -> MaterialTheme.colorScheme.primary
      DownloadStatus.DONE -> StatusSuccess
      DownloadStatus.FAILED -> StatusError
    }

  val statusIcon =
    when (item.status) {
      DownloadStatus.QUEUED -> Icons.Outlined.HourglassTop
      DownloadStatus.RUNNING -> Icons.Outlined.AutoAwesome
      DownloadStatus.DONE -> Icons.Outlined.TaskAlt
      DownloadStatus.FAILED -> Icons.Outlined.ErrorOutline
    }

  val modeIcon =
    when (item.mode) {
      DownloadMode.AUTO -> Icons.Outlined.AutoAwesome
      DownloadMode.VIDEO -> Icons.Outlined.Videocam
      DownloadMode.AUDIO -> Icons.Outlined.AudioFile
    }

  Card(
    modifier = modifier.fillMaxWidth().testTag("download_card_${item.id}"),
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    border =
      BorderStroke(
        width = 1.dp,
        color =
          if (item.status == DownloadStatus.RUNNING) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
          } else {
            MaterialTheme.colorScheme.outlineVariant
          },
      ),
    elevation = CardDefaults.cardElevation(defaultElevation = if (item.status == DownloadStatus.RUNNING) 2.dp else 0.dp),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        // Platform pill
        Surface(
          shape = RoundedCornerShape(999.dp),
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
          Text(
            text = item.platform.displayName,
            style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          )
        }

        // Mode indicator
        Surface(
          shape = RoundedCornerShape(999.dp),
          color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = modeIcon,
              contentDescription = null,
              modifier = Modifier.size(13.dp),
              tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
              text = item.mode.labelAr,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
          }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Status badge
        Surface(
          shape = RoundedCornerShape(999.dp),
          color = statusColor.copy(alpha = 0.14f),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = statusIcon,
              contentDescription = null,
              modifier = Modifier.size(13.dp),
              tint = statusColor,
            )
            Text(
              text = item.status.labelAr,
              style = MaterialTheme.typography.labelSmall,
              color = statusColor,
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
          Spacer(modifier = Modifier.height(2.dp))
          Text(
            text = item.url,
            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        if (item.status == DownloadStatus.FAILED) {
          IconButton(
            onClick = onRetry,
            modifier = Modifier.testTag("retry_button_${item.id}"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Refresh,
              contentDescription = stringResource(R.string.cd_retry_download),
              tint = MaterialTheme.colorScheme.primary,
            )
          }
        }

        if (item.status == DownloadStatus.DONE || item.status == DownloadStatus.FAILED) {
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag("dismiss_button_${item.id}"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = stringResource(R.string.cd_dismiss_download),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      when (item.status) {
        DownloadStatus.QUEUED -> {
          LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
            color = StatusWarning,
            trackColor = StatusWarning.copy(alpha = 0.16f),
          )
        }
        DownloadStatus.RUNNING -> {
          if (item.progress > 0) {
            LinearProgressIndicator(
              progress = { animatedProgress },
              modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
              color = MaterialTheme.colorScheme.primary,
              trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
              strokeCap = StrokeCap.Round,
            )
          } else {
            LinearProgressIndicator(
              modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
              color = MaterialTheme.colorScheme.primary,
              trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
              strokeCap = StrokeCap.Round,
            )
          }
        }
        DownloadStatus.DONE -> {
          LinearProgressIndicator(
            progress = { 1f },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
            color = StatusSuccess,
            trackColor = StatusSuccess.copy(alpha = 0.16f),
            strokeCap = StrokeCap.Round,
          )
        }
        DownloadStatus.FAILED -> {
          LinearProgressIndicator(
            progress = { 1f },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
            color = StatusError,
            trackColor = StatusError.copy(alpha = 0.16f),
            strokeCap = StrokeCap.Round,
          )
        }
      }

      Spacer(modifier = Modifier.height(8.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          if (item.status == DownloadStatus.DONE && item.savedLocation != null) {
            Icon(
              imageVector = Icons.Outlined.FolderOpen,
              contentDescription = null,
              modifier = Modifier.size(15.dp),
              tint = StatusSuccess,
            )
          }
          Text(
            text = item.message,
            style = MaterialTheme.typography.bodySmall,
            color =
              when (item.status) {
                DownloadStatus.FAILED -> StatusError
                DownloadStatus.DONE -> StatusSuccess
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }

        if (item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.DONE) {
          Text(
            text = "${item.progress}%",
            style =
              MaterialTheme.typography.labelMedium.copy(
                textDirection = TextDirection.Ltr,
                fontFeatureSettings = "tnum",
              ),
            color =
              if (item.status == DownloadStatus.DONE) {
                StatusSuccess
              } else {
                MaterialTheme.colorScheme.primary
              },
            modifier = Modifier.padding(start = 8.dp),
          )
        }
      }
    }
  }
}
