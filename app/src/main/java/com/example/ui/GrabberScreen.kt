package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DownloadItem
import com.example.data.DownloadMode
import com.example.data.DownloadStatus
import com.example.data.EngineStatus
import com.example.engine.UrlSupport
import com.example.ui.components.DownloadItemCard
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

@Composable
fun GrabberScreen(
  urlInput: String,
  onUrlInputChange: (String) -> Unit,
  selectedMode: DownloadMode,
  onModeSelected: (DownloadMode) -> Unit,
  autoStartEnabled: Boolean,
  onAutoStartChange: (Boolean) -> Unit,
  clearClipboardEnabled: Boolean,
  onClearClipboardChange: (Boolean) -> Unit,
  hasCookies: Boolean,
  cookiesSizeLabel: String,
  engineStatus: EngineStatus,
  downloads: List<DownloadItem>,
  snackbarHostState: SnackbarHostState,
  onPasteClick: () -> Unit,
  onDownloadClick: () -> Unit,
  onImportCookiesClick: () -> Unit,
  onDeleteCookiesClick: () -> Unit,
  onRetryItem: (String) -> Unit,
  onDismissItem: (String) -> Unit,
  onClearFinished: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val hasFinishedItems =
    downloads.any { it.status == DownloadStatus.DONE || it.status == DownloadStatus.FAILED }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
  ) { innerPadding ->
    Box(
      modifier =
        Modifier.fillMaxSize()
          .background(
            Brush.verticalGradient(
              colors =
                listOf(
                  MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                  MaterialTheme.colorScheme.background,
                  MaterialTheme.colorScheme.background,
                ),
            ),
          )
          .padding(innerPadding),
    ) {
      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 680.dp

        if (isWide) {
          Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
          ) {
            Column(
              modifier = Modifier.weight(0.46f).verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
              HeaderBar(engineStatus = engineStatus)
              UrlInputCard(
                urlInput = urlInput,
                onUrlInputChange = onUrlInputChange,
                selectedMode = selectedMode,
                onModeSelected = onModeSelected,
                onPasteClick = onPasteClick,
                onDownloadClick = onDownloadClick,
              )
              SettingsAndCookiesCard(
                autoStartEnabled = autoStartEnabled,
                onAutoStartChange = onAutoStartChange,
                clearClipboardEnabled = clearClipboardEnabled,
                onClearClipboardChange = onClearClipboardChange,
                hasCookies = hasCookies,
                cookiesSizeLabel = cookiesSizeLabel,
                onImportCookiesClick = onImportCookiesClick,
                onDeleteCookiesClick = onDeleteCookiesClick,
              )
              Spacer(modifier = Modifier.height(16.dp))
            }

            LazyColumn(
              modifier = Modifier.weight(0.54f),
              contentPadding = PaddingValues(bottom = 24.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              item {
                DownloadsHeader(
                  totalCount = downloads.size,
                  activeCount =
                    downloads.count {
                      it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED
                    },
                  hasFinishedItems = hasFinishedItems,
                  onClearFinished = onClearFinished,
                )
              }
              if (downloads.isEmpty()) {
                item { EmptyDownloadsCard() }
              } else {
                items(downloads, key = { it.id }) { item ->
                  DownloadItemCard(
                    item = item,
                    onRetry = { onRetryItem(item.id) },
                    onDismiss = { onDismissItem(item.id) },
                  )
                }
              }
            }
          }
        } else {
          LazyColumn(
            modifier =
              Modifier.fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            item { HeaderBar(engineStatus = engineStatus) }

            item {
              UrlInputCard(
                urlInput = urlInput,
                onUrlInputChange = onUrlInputChange,
                selectedMode = selectedMode,
                onModeSelected = onModeSelected,
                onPasteClick = onPasteClick,
                onDownloadClick = onDownloadClick,
              )
            }

            item {
              SettingsAndCookiesCard(
                autoStartEnabled = autoStartEnabled,
                onAutoStartChange = onAutoStartChange,
                clearClipboardEnabled = clearClipboardEnabled,
                onClearClipboardChange = onClearClipboardChange,
                hasCookies = hasCookies,
                cookiesSizeLabel = cookiesSizeLabel,
                onImportCookiesClick = onImportCookiesClick,
                onDeleteCookiesClick = onDeleteCookiesClick,
              )
            }

            item {
              DownloadsHeader(
                totalCount = downloads.size,
                activeCount =
                  downloads.count {
                    it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED
                  },
                hasFinishedItems = hasFinishedItems,
                onClearFinished = onClearFinished,
              )
            }

            if (downloads.isEmpty()) {
              item { EmptyDownloadsCard() }
            } else {
              items(downloads, key = { it.id }) { item ->
                DownloadItemCard(
                  item = item,
                  onRetry = { onRetryItem(item.id) },
                  onDismiss = { onDismissItem(item.id) },
                )
              }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
          }
        }
      }
    }
  }
}

@Composable
private fun HeaderBar(engineStatus: EngineStatus) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Image(
      painter = painterResource(id = R.drawable.grabber_icon_fg_1797628982033),
      contentDescription = stringResource(R.string.cd_app_logo),
      contentScale = ContentScale.Crop,
      modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)),
    )

    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = stringResource(R.string.app_name),
        style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Ltr),
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = stringResource(R.string.app_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    EngineStatusBadge(status = engineStatus)
  }
}

@Composable
private fun EngineStatusBadge(status: EngineStatus) {
  val (label, color, showSpinner) =
    when (status) {
      EngineStatus.Initializing ->
        Triple(stringResource(R.string.engine_initializing), MaterialTheme.colorScheme.primary, true)
      EngineStatus.Updating ->
        Triple(stringResource(R.string.engine_updating), MaterialTheme.colorScheme.primary, true)
      EngineStatus.Ready ->
        Triple(stringResource(R.string.engine_ready), StatusSuccess, false)
      EngineStatus.Updated ->
        Triple(stringResource(R.string.engine_updated), StatusSuccess, false)
      is EngineStatus.FallbackOnly ->
        Triple(stringResource(R.string.engine_fallback_only), StatusWarning, false)
    }

  Surface(
    shape = RoundedCornerShape(999.dp),
    color = color.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, color.copy(alpha = 0.3f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      if (showSpinner) {
        CircularProgressIndicator(
          modifier = Modifier.size(12.dp),
          strokeWidth = 1.8.dp,
          color = color,
        )
      } else {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
      }
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun UrlInputCard(
  urlInput: String,
  onUrlInputChange: (String) -> Unit,
  selectedMode: DownloadMode,
  onModeSelected: (DownloadMode) -> Unit,
  onPasteClick: () -> Unit,
  onDownloadClick: () -> Unit,
) {
  val detectedPlatform =
    remember(urlInput) {
      val extracted = UrlSupport.extractUrl(urlInput)
      if (extracted != null && UrlSupport.isSupported(extracted)) {
        UrlSupport.detectPlatform(extracted)
      } else {
        null
      }
    }

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = stringResource(R.string.url_input_label),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        AnimatedVisibility(visible = detectedPlatform != null, enter = fadeIn(), exit = fadeOut()) {
          detectedPlatform?.let { platform ->
            Surface(
              shape = RoundedCornerShape(999.dp),
              color = MaterialTheme.colorScheme.primaryContainer,
            ) {
              Text(
                text = platform.displayName,
                style =
                  MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              )
            }
          }
        }
      }

      OutlinedTextField(
        value = urlInput,
        onValueChange = onUrlInputChange,
        modifier = Modifier.fillMaxWidth().testTag("url_input_field"),
        placeholder = {
          Text(
            text = stringResource(R.string.url_input_placeholder),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
          )
        },
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        leadingIcon = {
          Icon(
            imageVector = Icons.Outlined.Link,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
          )
        },
        trailingIcon = {
          if (urlInput.isNotBlank()) {
            IconButton(
              onClick = { onUrlInputChange("") },
              modifier = Modifier.testTag("clear_url_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Clear,
                contentDescription = stringResource(R.string.cd_clear_url),
              )
            }
          } else {
            IconButton(
              onClick = onPasteClick,
              modifier = Modifier.testTag("paste_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.ContentPaste,
                contentDescription = stringResource(R.string.cd_paste_url),
                tint = MaterialTheme.colorScheme.primary,
              )
            }
          }
        },
        keyboardOptions =
          KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Go,
          ),
        keyboardActions = KeyboardActions(onGo = { onDownloadClick() }),
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
          ),
      )

      // Mode chips row
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        DownloadMode.entries.forEach { mode ->
          val selected = mode == selectedMode
          val icon =
            when (mode) {
              DownloadMode.AUTO -> Icons.Outlined.AutoAwesome
              DownloadMode.VIDEO -> Icons.Outlined.Videocam
              DownloadMode.AUDIO -> Icons.Outlined.AudioFile
            }
          val tag =
            when (mode) {
              DownloadMode.AUTO -> "mode_chip_auto"
              DownloadMode.VIDEO -> "mode_chip_video"
              DownloadMode.AUDIO -> "mode_chip_audio"
            }

          FilterChip(
            selected = selected,
            onClick = { onModeSelected(mode) },
            modifier = Modifier.testTag(tag),
            label = { Text(text = mode.labelAr, style = MaterialTheme.typography.labelLarge) },
            leadingIcon = {
              Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
            },
            shape = RoundedCornerShape(14.dp),
            colors =
              FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
              ),
          )
        }
      }

      Button(
        onClick = onDownloadClick,
        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("download_button"),
        shape = RoundedCornerShape(16.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
      ) {
        Icon(
          imageVector = Icons.Filled.Download,
          contentDescription = null,
          modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = stringResource(R.string.action_download),
          style = MaterialTheme.typography.titleMedium,
        )
      }
    }
  }
}

@Composable
private fun SettingsAndCookiesCard(
  autoStartEnabled: Boolean,
  onAutoStartChange: (Boolean) -> Unit,
  clearClipboardEnabled: Boolean,
  onClearClipboardChange: (Boolean) -> Unit,
  hasCookies: Boolean,
  cookiesSizeLabel: String,
  onImportCookiesClick: () -> Unit,
  onDeleteCookiesClick: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(22.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
      Text(
        text = stringResource(R.string.settings_title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Spacer(modifier = Modifier.height(8.dp))

      SwitchRow(
        title = stringResource(R.string.switch_auto_start),
        subtitle = stringResource(R.string.switch_auto_start_desc),
        checked = autoStartEnabled,
        onCheckedChange = onAutoStartChange,
        switchTag = "auto_start_switch",
      )

      HorizontalDivider(
        modifier = Modifier.padding(vertical = 8.dp),
        color = MaterialTheme.colorScheme.outlineVariant,
      )

      SwitchRow(
        title = stringResource(R.string.switch_clear_clipboard),
        subtitle = stringResource(R.string.switch_clear_clipboard_desc),
        checked = clearClipboardEnabled,
        onCheckedChange = onClearClipboardChange,
        switchTag = "clear_clipboard_switch",
      )

      HorizontalDivider(
        modifier = Modifier.padding(vertical = 10.dp),
        color = MaterialTheme.colorScheme.outlineVariant,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color =
            if (hasCookies) {
              StatusSuccess.copy(alpha = 0.14f)
            } else {
              MaterialTheme.colorScheme.surfaceContainerHigh
            },
        ) {
          Icon(
            imageVector = Icons.Outlined.Cookie,
            contentDescription = null,
            modifier = Modifier.padding(10.dp).size(20.dp),
            tint = if (hasCookies) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.cookies_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              if (hasCookies) {
                stringResource(R.string.cookies_active, cookiesSizeLabel)
              } else {
                stringResource(R.string.cookies_missing)
              },
            style = MaterialTheme.typography.bodySmall,
            color = if (hasCookies) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        OutlinedButton(
          onClick = onImportCookiesClick,
          modifier = Modifier.testTag("import_cookies_button"),
          shape = RoundedCornerShape(12.dp),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.UploadFile,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = stringResource(R.string.action_import_cookies),
            style = MaterialTheme.typography.labelMedium,
          )
        }

        if (hasCookies) {
          IconButton(
            onClick = onDeleteCookiesClick,
            modifier = Modifier.testTag("delete_cookies_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.DeleteOutline,
              contentDescription = stringResource(R.string.cd_delete_cookies),
              tint = MaterialTheme.colorScheme.error,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SwitchRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  switchTag: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(switchTag),
    )
  }
}

@Composable
private fun DownloadsHeader(
  totalCount: Int,
  activeCount: Int,
  hasFinishedItems: Boolean,
  onClearFinished: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
        text = stringResource(R.string.downloads_section_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      if (totalCount > 0) {
        Surface(
          shape = RoundedCornerShape(999.dp),
          color =
            if (activeCount > 0) {
              MaterialTheme.colorScheme.primaryContainer
            } else {
              MaterialTheme.colorScheme.surfaceContainerHigh
            },
        ) {
          Text(
            text = totalCount.toString(),
            style =
              MaterialTheme.typography.labelSmall.copy(
                textDirection = TextDirection.Ltr,
                fontFeatureSettings = "tnum",
              ),
            color =
              if (activeCount > 0) {
                MaterialTheme.colorScheme.onPrimaryContainer
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
          )
        }
      }
    }

    if (hasFinishedItems) {
      TextButton(
        onClick = onClearFinished,
        modifier = Modifier.testTag("clear_finished_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.DeleteSweep,
          contentDescription = stringResource(R.string.cd_clear_finished),
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
          text = stringResource(R.string.action_clear_finished),
          style = MaterialTheme.typography.labelMedium,
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyDownloadsCard() {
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

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(22.dp),
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
      ),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.size(64.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Filled.Download,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(30.dp),
          )
        }
      }

      Text(
        text = stringResource(R.string.empty_downloads_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
      )

      Text(
        text = stringResource(R.string.empty_downloads_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )

      Spacer(modifier = Modifier.height(4.dp))

      Text(
        text = stringResource(R.string.supported_platforms_label),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        platforms.forEach { name ->
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
          ) {
            Text(
              text = name,
              style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }
        }
      }
    }
  }
}
