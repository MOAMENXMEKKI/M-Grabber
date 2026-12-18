package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val GrabberClayColorScheme =
  lightColorScheme(
    primary = CoralBase,
    onPrimary = ClayHighlightWhite,
    primaryContainer = CoralSoftBg,
    onPrimaryContainer = CoralDeep,
    secondary = TealBase,
    onSecondary = ClayHighlightWhite,
    secondaryContainer = TealSoftBg,
    onSecondaryContainer = TealSoftText,
    tertiary = TealTop,
    onTertiary = ClayHighlightWhite,
    background = ClayBackground,
    onBackground = ClayInk,
    surface = ClaySurface,
    onSurface = ClayInk,
    surfaceContainerLow = ClaySurfaceBright,
    surfaceContainer = ClaySurface,
    surfaceContainerHigh = ClaySurfaceInset,
    onSurfaceVariant = ClayInkMuted,
    outline = ClayDivider,
    outlineVariant = ClaySurfaceMuted,
    error = StatusError,
    onError = ClayHighlightWhite,
  )

val GrabberShapes =
  Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
  )

@Composable
fun GrabberTheme(
  content: @Composable () -> Unit,
) {
  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
    MaterialTheme(
      colorScheme = GrabberClayColorScheme,
      typography = GrabberTypography,
      shapes = GrabberShapes,
      content = content,
    )
  }
}
