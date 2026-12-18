package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint as AndroidPaint
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BlobBlush
import com.example.ui.theme.BlobMint
import com.example.ui.theme.BlobPeach
import com.example.ui.theme.BrandBlack
import com.example.ui.theme.BrandInstaEnd
import com.example.ui.theme.BrandInstaMid
import com.example.ui.theme.BrandInstaStart
import com.example.ui.theme.BrandTikTokCyan
import com.example.ui.theme.BrandTikTokPink
import com.example.ui.theme.BrandYouTube
import com.example.ui.theme.ClayBackground
import com.example.ui.theme.ClayDivider
import com.example.ui.theme.ClayHighlightWhite
import com.example.ui.theme.ClayShadowWarm
import com.example.ui.theme.ClaySurface
import com.example.ui.theme.ClaySurfaceBright
import com.example.ui.theme.ClaySurfaceInset
import com.example.ui.theme.CoralBase
import com.example.ui.theme.CoralDeep
import com.example.ui.theme.CoralShadow
import com.example.ui.theme.CoralTop
import com.example.ui.theme.TealBase
import com.example.ui.theme.TealShadow
import com.example.ui.theme.TealTop
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private object ThumbnailCache {
  private val memoryCache = LruCache<String, Bitmap>(24)
  private val httpClient =
    OkHttpClient.Builder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .followRedirects(true)
      .build()

  suspend fun load(url: String): Bitmap? {
    memoryCache.get(url)?.let { return it }
    return withContext(Dispatchers.IO) {
      runCatching {
        val req = Request.Builder().url(url).header("User-Agent", "GrabberAndroid/1.0").build()
        httpClient.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) return@withContext null
          val bytes = resp.body?.bytes() ?: return@withContext null
          val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
          memoryCache.put(url, bmp)
          bmp
        }
      }.getOrNull()
    }
  }
}

@Composable
fun rememberThumbnailBitmap(url: String?): Bitmap? {
  var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(url) {
    bitmap = if (!url.isNullOrBlank()) ThumbnailCache.load(url) else null
  }
  return bitmap
}

/**
 * Raised claymorphic / soft 3D embossed cream surface matching Grabber's target aesthetic.
 */
fun Modifier.claySurface(
  cornerRadius: Dp = 24.dp,
  elevation: Dp = 7.dp,
  topColor: Color = ClaySurfaceBright,
  bottomColor: Color = ClaySurface,
  shadowColor: Color = ClayShadowWarm.copy(alpha = 0.62f),
  highlightColor: Color = ClayHighlightWhite.copy(alpha = 0.92f),
): Modifier =
  this.drawBehind {
    val radiusPx = cornerRadius.toPx()
    val blurPx = (elevation.toPx() * 1.65f).coerceAtLeast(1f)
    val dxPx = (elevation.toPx() * 0.45f)
    val dyPx = (elevation.toPx() * 0.72f)

    drawIntoCanvas { canvas ->
      val darkPaint =
        AndroidPaint().apply {
          isAntiAlias = true
          color = topColor.toArgb()
          setShadowLayer(blurPx, dxPx, dyPx, shadowColor.toArgb())
        }
      canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, radiusPx, radiusPx, darkPaint)

      val lightPaint =
        AndroidPaint().apply {
          isAntiAlias = true
          color = bottomColor.toArgb()
          setShadowLayer(blurPx * 0.85f, -dxPx * 0.8f, -dyPx * 0.75f, highlightColor.toArgb())
        }
      canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, radiusPx, radiusPx, lightPaint)
    }

    drawRoundRect(
      brush = Brush.verticalGradient(listOf(topColor, bottomColor)),
      cornerRadius = CornerRadius(radiusPx, radiusPx),
    )

    drawRoundRect(
      brush =
        Brush.linearGradient(
          colors =
            listOf(
              ClayHighlightWhite.copy(alpha = 0.95f),
              ClayHighlightWhite.copy(alpha = 0.35f),
              ClayShadowWarm.copy(alpha = 0.25f),
            ),
          start = Offset.Zero,
          end = Offset(size.width, size.height),
        ),
      cornerRadius = CornerRadius(radiusPx, radiusPx),
      style = Stroke(width = 1.4.dp.toPx()),
    )
  }

/**
 * Recessed / pressed-in clay well (used for the URL input bar inside the link card).
 */
fun Modifier.clayInsetWell(
  cornerRadius: Dp = 22.dp,
  fillColor: Color = ClaySurfaceInset,
): Modifier =
  this.drawBehind {
    val r = cornerRadius.toPx()
    drawRoundRect(
      brush =
        Brush.verticalGradient(
          colors = listOf(Color(0xFFE9DFD2), fillColor, Color(0xFFF6EFE6)),
        ),
      cornerRadius = CornerRadius(r, r),
    )

    val clip =
      Path().apply {
        addRoundRect(RoundRect(Rect(0f, 0f, size.width, size.height), CornerRadius(r, r)))
      }
    clipPath(clip) {
      drawRoundRect(
        color = ClayShadowWarm.copy(alpha = 0.50f),
        topLeft = Offset(-2.dp.toPx(), -1.5.dp.toPx()),
        size = Size(size.width + 4.dp.toPx(), size.height + 4.dp.toPx()),
        cornerRadius = CornerRadius(r, r),
        style = Stroke(width = 3.dp.toPx()),
      )
      drawRoundRect(
        color = ClayHighlightWhite.copy(alpha = 0.85f),
        topLeft = Offset(1.dp.toPx(), 1.5.dp.toPx()),
        size = Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()),
        cornerRadius = CornerRadius(r, r),
        style = Stroke(width = 2.dp.toPx()),
      )
    }
  }

/**
 * Rich molded 3D colored clay pill/button/badge (coral CTA, active mode chip, square icon badges).
 */
fun Modifier.clayColoredButton(
  cornerRadius: Dp = 24.dp,
  topColor: Color = CoralTop,
  bottomColor: Color = CoralBase,
  lipColor: Color = CoralDeep,
  shadowColor: Color = CoralShadow.copy(alpha = 0.45f),
  elevation: Dp = 8.dp,
): Modifier =
  this.drawBehind {
    val r = cornerRadius.toPx()
    val blurPx = (elevation.toPx() * 1.6f).coerceAtLeast(1f)
    val dyPx = elevation.toPx() * 0.72f

    drawIntoCanvas { canvas ->
      val shadowPaint =
        AndroidPaint().apply {
          isAntiAlias = true
          color = bottomColor.toArgb()
          setShadowLayer(blurPx, 0f, dyPx, shadowColor.toArgb())
        }
      canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, shadowPaint)
    }

    drawRoundRect(color = lipColor, cornerRadius = CornerRadius(r, r))

    val lipHeight = 3.dp.toPx().coerceAtMost(size.height * 0.14f)
    drawRoundRect(
      brush = Brush.verticalGradient(listOf(topColor, bottomColor)),
      topLeft = Offset.Zero,
      size = Size(size.width, size.height - lipHeight),
      cornerRadius = CornerRadius(r, r),
    )

    val glossPath =
      Path().apply {
        addRoundRect(
          RoundRect(
            rect = Rect(2.dp.toPx(), 1.5.dp.toPx(), size.width - 2.dp.toPx(), (size.height - lipHeight) * 0.55f),
            cornerRadius = CornerRadius(r * 0.9f, r * 0.9f),
          ),
        )
      }
    drawPath(
      path = glossPath,
      brush =
        Brush.verticalGradient(
          colors = listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.0f)),
        ),
    )

    drawRoundRect(
      brush =
        Brush.verticalGradient(
          colors = listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
        ),
      topLeft = Offset(0.7.dp.toPx(), 0.7.dp.toPx()),
      size = Size(size.width - 1.4.dp.toPx(), size.height - lipHeight - 1.4.dp.toPx()),
      cornerRadius = CornerRadius(r, r),
      style = Stroke(width = 1.2.dp.toPx()),
    )
  }

/**
 * Full-screen warm cream canvas with subtle pastel floating blobs matching the mockup.
 */
@Composable
fun ClayPastelBackground(
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.() -> Unit,
) {
  Box(
    modifier =
      modifier.fillMaxSize().background(ClayBackground).drawBehind {
        val w = size.width
        val h = size.height
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(BlobPeach.copy(alpha = 0.85f), Color.Transparent),
              center = Offset(w * 0.92f, h * 0.06f),
              radius = w * 0.42f,
            ),
          center = Offset(w * 0.92f, h * 0.06f),
          radius = w * 0.42f,
        )
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(BlobMint.copy(alpha = 0.78f), Color.Transparent),
              center = Offset(w * 0.08f, h * 0.14f),
              radius = w * 0.44f,
            ),
          center = Offset(w * 0.08f, h * 0.14f),
          radius = w * 0.44f,
        )
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(BlobBlush.copy(alpha = 0.68f), Color.Transparent),
              center = Offset(w * 0.98f, h * 0.43f),
              radius = w * 0.36f,
            ),
          center = Offset(w * 0.98f, h * 0.43f),
          radius = w * 0.36f,
        )
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(BlobMint.copy(alpha = 0.62f), Color.Transparent),
              center = Offset(w * 0.05f, h * 0.68f),
              radius = w * 0.40f,
            ),
          center = Offset(w * 0.05f, h * 0.68f),
          radius = w * 0.40f,
        )
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(BlobPeach.copy(alpha = 0.55f), Color.Transparent),
              center = Offset(w * 0.92f, h * 0.90f),
              radius = w * 0.46f,
            ),
          center = Offset(w * 0.92f, h * 0.90f),
          radius = w * 0.46f,
        )
      },
    content = content,
  )
}

/**
 * Circular raised clay icon button (≥48dp accessible touch target).
 */
@Composable
fun ClayCircleButton(
  onClick: () -> Unit,
  contentDescription: String,
  modifier: Modifier = Modifier,
  size: Dp = 44.dp,
  badgeDotColor: Color? = null,
  content: @Composable BoxScope.() -> Unit,
) {
  Box(
    modifier =
      modifier
        .minimumInteractiveComponentSize()
        .size(48.dp)
        .clip(CircleShape)
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = ripple(bounded = false, radius = 24.dp),
          role = Role.Button,
          onClick = onClick,
        )
        .semantics { this.contentDescription = contentDescription },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier.size(size).claySurface(cornerRadius = size / 2, elevation = 5.dp),
      contentAlignment = Alignment.Center,
      content = content,
    )
    if (badgeDotColor != null) {
      Box(
        modifier =
          Modifier.align(Alignment.TopEnd)
            .offset(x = (-6).dp, y = 6.dp)
            .size(10.dp)
            .clip(CircleShape)
            .background(ClayHighlightWhite)
            .padding(1.5.dp)
            .clip(CircleShape)
            .background(badgeDotColor),
      )
    }
  }
}

/**
 * Chunky 3D claymorphic toggle switch matching the reference screenshot (LTR internal track so ON knob is on the right).
 */
@Composable
fun ClaySwitch(
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
  testTag: String = "",
) {
  val knobOffset by
    animateDpAsState(
      targetValue = if (checked) 24.dp else 0.dp,
      animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
      label = "clay_switch_knob",
    )
  val trackTop by
    animateColorAsState(
      targetValue = if (checked) TealTop else Color(0xFFE5DBD0),
      label = "clay_switch_top",
    )
  val trackBottom by
    animateColorAsState(
      targetValue = if (checked) TealBase else Color(0xFFDED3C5),
      label = "clay_switch_bottom",
    )

  Box(
    modifier =
      modifier
        .minimumInteractiveComponentSize()
        .height(48.dp)
        .width(60.dp)
        .testTag(testTag)
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = null,
          role = Role.Switch,
          onClick = { onCheckedChange(!checked) },
        ),
    contentAlignment = Alignment.Center,
  ) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
      Box(
        modifier =
          Modifier.width(56.dp)
            .height(32.dp)
            .drawBehind {
              val r = size.height / 2f
              drawIntoCanvas { canvas ->
                val p =
                  AndroidPaint().apply {
                    isAntiAlias = true
                    color = trackBottom.toArgb()
                    setShadowLayer(
                      6.dp.toPx(),
                      0f,
                      2.dp.toPx(),
                      (if (checked) TealShadow.copy(alpha = 0.35f) else ClayShadowWarm.copy(alpha = 0.45f)).toArgb(),
                    )
                  }
                canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, p)
              }
              drawRoundRect(
                brush = Brush.verticalGradient(listOf(trackTop, trackBottom)),
                cornerRadius = CornerRadius(r, r),
              )
              drawRoundRect(
                color = if (checked) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.65f),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = 1.dp.toPx()),
              )
            }
            .padding(horizontal = 3.dp),
        contentAlignment = Alignment.CenterStart,
      ) {
        Box(
          modifier =
            Modifier.offset(x = knobOffset)
              .size(26.dp)
              .drawWithContent {
                drawIntoCanvas { canvas ->
                  val p =
                    AndroidPaint().apply {
                      isAntiAlias = true
                      color = android.graphics.Color.WHITE
                      setShadowLayer(5.dp.toPx(), 0f, 2.dp.toPx(), Color.Black.copy(alpha = 0.16f).toArgb())
                    }
                  canvas.nativeCanvas.drawCircle(size.width / 2f, size.height / 2f, size.width / 2f, p)
                }
                drawContent()
              }
              .clip(CircleShape)
              .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFF3ECE2)))),
        )
      }
    }
  }
}

/**
 * Chunky 3D progress bar with glossy coral or teal fill and raised white knob at tip.
 */
@Composable
fun ClayProgressBar(
  progressPercent: Int,
  isTeal: Boolean,
  modifier: Modifier = Modifier,
) {
  val animatedFraction by
    animateFloatAsState(
      targetValue = (progressPercent / 100f).coerceIn(0f, 1f),
      animationSpec = spring(dampingRatio = 0.85f, stiffness = 280f),
      label = "clay_progress",
    )
  val fillTop = if (isTeal) TealTop else CoralTop
  val fillBottom = if (isTeal) TealBase else CoralBase
  val shadowClr = if (isTeal) TealShadow else CoralShadow

  Box(modifier = modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.Center) {
    Canvas(modifier = Modifier.fillMaxWidth().height(20.dp)) {
      val barH = 10.dp.toPx()
      val barTop = (size.height - barH) / 2f
      val r = barH / 2f

      drawRoundRect(
        color = ClaySurfaceInset,
        topLeft = Offset(0f, barTop),
        size = Size(size.width, barH),
        cornerRadius = CornerRadius(r, r),
      )
      drawRoundRect(
        color = ClayShadowWarm.copy(alpha = 0.35f),
        topLeft = Offset(0f, barTop),
        size = Size(size.width, barH),
        cornerRadius = CornerRadius(r, r),
        style = Stroke(width = 1.dp.toPx()),
      )

      val clampedW = (size.width * animatedFraction).coerceAtLeast(if (progressPercent > 0) barH else 0f)
      if (clampedW > 0f) {
        drawRoundRect(
          brush = Brush.horizontalGradient(listOf(fillBottom, fillTop)),
          topLeft = Offset(0f, barTop),
          size = Size(clampedW, barH),
          cornerRadius = CornerRadius(r, r),
        )

        val knobRadius = 8.dp.toPx()
        val knobCenterX = clampedW.coerceIn(knobRadius, size.width - knobRadius)
        val knobCenterY = size.height / 2f
        drawIntoCanvas { canvas ->
          val p =
            AndroidPaint().apply {
              isAntiAlias = true
              color = android.graphics.Color.WHITE
              setShadowLayer(4.dp.toPx(), 0f, 1.5.dp.toPx(), shadowClr.copy(alpha = 0.45f).toArgb())
            }
          canvas.nativeCanvas.drawCircle(knobCenterX, knobCenterY, knobRadius, p)
        }
        drawCircle(
          brush = Brush.verticalGradient(listOf(Color.White, Color(0xFFF6EFE6))),
          radius = knobRadius - 1.dp.toPx(),
          center = Offset(knobCenterX, knobCenterY),
        )
      }
    }
  }
}

/**
 * Dashed warm divider used between rows in the switches card.
 */
@Composable
fun ClayDashedDivider(modifier: Modifier = Modifier) {
  Canvas(modifier = modifier.fillMaxWidth().height(1.dp)) {
    drawLine(
      color = ClayDivider,
      start = Offset(0f, 0f),
      end = Offset(size.width, 0f),
      strokeWidth = 1.2.dp.toPx(),
      cap = StrokeCap.Round,
      pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f),
    )
  }
}

/**
 * Raised circular 3D platform icon badges (YouTube, TikTok, Instagram, X) drawn crisply with Canvas.
 */
@Composable
fun PlatformClayBadge(
  kind: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier
        .size(40.dp)
        .claySurface(
          cornerRadius = 20.dp,
          elevation = 4.dp,
          topColor = Color.White,
          bottomColor = ClaySurface,
        )
        .clip(CircleShape)
        .clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.size(20.dp)) {
      val w = size.width
      val h = size.height
      when (kind) {
        "youtube" -> {
          drawRoundRect(
            color = BrandYouTube,
            topLeft = Offset(0f, h * 0.14f),
            size = Size(w, h * 0.72f),
            cornerRadius = CornerRadius(w * 0.24f, w * 0.24f),
          )
          val play =
            Path().apply {
              moveTo(w * 0.40f, h * 0.33f)
              lineTo(w * 0.70f, h * 0.50f)
              lineTo(w * 0.40f, h * 0.67f)
              close()
            }
          drawPath(play, Color.White)
        }
        "tiktok" -> {
          val drawNote = { dx: Float, dy: Float, clr: Color ->
            drawCircle(clr, radius = w * 0.19f, center = Offset(w * 0.37f + dx, h * 0.72f + dy))
            drawLine(
              clr,
              start = Offset(w * 0.53f + dx, h * 0.72f + dy),
              end = Offset(w * 0.53f + dx, h * 0.16f + dy),
              strokeWidth = w * 0.13f,
              cap = StrokeCap.Round,
            )
            drawLine(
              clr,
              start = Offset(w * 0.53f + dx, h * 0.18f + dy),
              end = Offset(w * 0.80f + dx, h * 0.30f + dy),
              strokeWidth = w * 0.13f,
              cap = StrokeCap.Round,
            )
          }
          drawNote(-w * 0.04f, -h * 0.03f, BrandTikTokCyan)
          drawNote(w * 0.04f, h * 0.03f, BrandTikTokPink)
          drawNote(0f, 0f, BrandBlack)
        }
        "instagram" -> {
          drawRoundRect(
            brush = Brush.linearGradient(listOf(BrandInstaStart, BrandInstaMid, BrandInstaEnd)),
            size = size,
            cornerRadius = CornerRadius(w * 0.28f, w * 0.28f),
          )
          drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.18f, h * 0.18f),
            size = Size(w * 0.64f, h * 0.64f),
            cornerRadius = CornerRadius(w * 0.20f, w * 0.20f),
            style = Stroke(width = w * 0.09f),
          )
          drawCircle(
            color = Color.White,
            radius = w * 0.16f,
            center = Offset(w * 0.5f, h * 0.5f),
            style = Stroke(width = w * 0.09f),
          )
          drawCircle(
            color = Color.White,
            radius = w * 0.055f,
            center = Offset(w * 0.70f, h * 0.31f),
          )
        }
        "x" -> {
          val sw = w * 0.12f
          drawLine(BrandBlack, Offset(w * 0.16f, h * 0.16f), Offset(w * 0.84f, h * 0.84f), sw, StrokeCap.Round)
          drawLine(BrandBlack, Offset(w * 0.84f, h * 0.16f), Offset(w * 0.16f, h * 0.84f), sw, StrokeCap.Round)
        }
      }
    }
  }
}
