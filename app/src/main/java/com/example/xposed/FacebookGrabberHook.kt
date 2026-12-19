package com.example.xposed

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.Shape
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Version-independent LSPosed module for Facebook (com.facebook.katana / com.facebook.lite).
 *
 * Uses only public Android framework hooks (Activity, View, ClipboardManager, Intent) and
 * localized Accessibility labels (contentDescription / text) so it does not rely on obfuscated
 * Facebook internal class names that break across app updates.
 */
class FacebookGrabberHook : IXposedHookLoadPackage {

  private val mainHandler = Handler(Looper.getMainLooper())
  private val layoutListeners = WeakHashMap<Activity, ViewTreeObserver.OnGlobalLayoutListener>()
  private val injectedButtons = WeakHashMap<Activity, ImageButton>()
  private val lastScanTimeMs = WeakHashMap<Activity, Long>()

  @Volatile private var currentActivityRef: WeakReference<Activity>? = null
  @Volatile private var lastCapturedUrl: String? = null
  @Volatile private var lastCapturedAtMs: Long = 0L
  @Volatile private var awaitingAutoCaptureUntilMs: Long = 0L
  @Volatile private var pendingSheetDismiss = false

  override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
    if (lpparam.packageName != PKG_FACEBOOK && lpparam.packageName != PKG_FACEBOOK_LITE) return
    XposedBridge.log("$TAG: Loaded inside ${lpparam.packageName}")

    hookClipboard()
    hookStartActivityIntents()
    hookActivityLifecycle()
  }

  private fun hookClipboard() {
    runCatching {
      XposedHelpers.findAndHookMethod(
        ClipboardManager::class.java,
        "setPrimaryClip",
        ClipData::class.java,
        object : XC_MethodHook() {
          override fun afterHookedMethod(param: MethodHookParam) {
            val clip = param.args.getOrNull(0) as? ClipData ?: return
            if (clip.itemCount <= 0) return
            val text = clip.getItemAt(0).text?.toString() ?: return
            val url = extractFacebookUrl(text) ?: return
            recordCapturedUrl(url)

            if (isAwaitingCapture()) {
              awaitingAutoCaptureUntilMs = 0L
              val activity = currentActivityRef?.get()
              if (activity != null) {
                dispatchToGrabber(activity, url)
                if (pendingSheetDismiss) {
                  pendingSheetDismiss = false
                  mainHandler.postDelayed({
                    runCatching { activity.onBackPressed() }
                  }, 120L)
                }
              }
            }
          }
        },
      )
    }.onFailure { XposedBridge.log("$TAG: clipboard hook failed: ${it.message}") }
  }

  private fun hookStartActivityIntents() {
    val hook =
      object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
          val intent = param.args.getOrNull(0) as? Intent ?: return
          val url = extractUrlFromIntent(intent) ?: return
          recordCapturedUrl(url)

          if (isAwaitingCapture()) {
            val ctx = param.thisObject as? Context ?: currentActivityRef?.get() ?: return
            awaitingAutoCaptureUntilMs = 0L
            pendingSheetDismiss = false
            dispatchToGrabber(ctx, url)
            // Suppress Facebook's share chooser since Grabber already received the link
            param.result = null
          }
        }
      }

    runCatching {
      XposedHelpers.findAndHookMethod(
        Activity::class.java,
        "startActivityForResult",
        Intent::class.java,
        Int::class.javaPrimitiveType,
        Bundle::class.java,
        hook,
      )
    }.onFailure { XposedBridge.log("$TAG: startActivityForResult hook failed: ${it.message}") }

    runCatching {
      XposedHelpers.findAndHookMethod(
        ContextWrapper::class.java,
        "startActivity",
        Intent::class.java,
        hook,
      )
    }.onFailure { XposedBridge.log("$TAG: ContextWrapper.startActivity hook failed: ${it.message}") }
  }

  private fun hookActivityLifecycle() {
    runCatching {
      XposedHelpers.findAndHookMethod(
        Activity::class.java,
        "onResume",
        object : XC_MethodHook() {
          override fun afterHookedMethod(param: MethodHookParam) {
            val activity = param.thisObject as? Activity ?: return
            currentActivityRef = WeakReference(activity)
            attachOverlayObserver(activity)
          }
        },
      )

      XposedHelpers.findAndHookMethod(
        Activity::class.java,
        "onPause",
        object : XC_MethodHook() {
          override fun beforeHookedMethod(param: MethodHookParam) {
            val activity = param.thisObject as? Activity ?: return
            detachOverlayObserver(activity)
          }
        },
      )
    }.onFailure { XposedBridge.log("$TAG: Activity lifecycle hook failed: ${it.message}") }
  }

  private fun attachOverlayObserver(activity: Activity) {
    val decor = activity.window?.decorView as? ViewGroup ?: return
    if (layoutListeners.containsKey(activity)) return

    val listener =
      ViewTreeObserver.OnGlobalLayoutListener {
        val now = SystemClock.uptimeMillis()
        val last = lastScanTimeMs[activity] ?: 0L
        if (now - last < SCAN_THROTTLE_MS) return@OnGlobalLayoutListener
        lastScanTimeMs[activity] = now
        mainHandler.post { updateOverlayButton(activity, decor) }
      }
    layoutListeners[activity] = listener
    runCatching { decor.viewTreeObserver?.addOnGlobalLayoutListener(listener) }
    mainHandler.postDelayed({ updateOverlayButton(activity, decor) }, 220L)
  }

  private fun detachOverlayObserver(activity: Activity) {
    val decor = activity.window?.decorView as? ViewGroup
    val listener = layoutListeners.remove(activity)
    if (listener != null && decor != null) {
      runCatching { decor.viewTreeObserver?.removeOnGlobalLayoutListener(listener) }
    }
    lastScanTimeMs.remove(activity)
  }

  private fun updateOverlayButton(activity: Activity, decor: ViewGroup) {
    if (activity.isFinishing || activity.isDestroyed) return

    // If we just clicked Share programmatically, look for "Copy link" silently right away
    if (isAwaitingCapture()) {
      val copyNode = findFirstMatchingView(decor, COPY_LINK_LABELS)
      if (copyNode != null && copyNode.isShown) {
        pendingSheetDismiss = true
        runCatching { clickSelfOrParent(copyNode) }
        return
      }
    }

    val button = ensureButton(activity, decor)
    val anchor = findFirstMatchingView(decor, ACTION_BAR_ANCHOR_LABELS)

    val dm = activity.resources.displayMetrics
    val btnSizePx = (38f * dm.density).toInt()
    val marginPx = (10f * dm.density).toInt()
    val lp = button.layoutParams as FrameLayout.LayoutParams

    if (anchor != null && anchor.isShown && anchor.width > 0 && anchor.height > 0) {
      val anchorLoc = IntArray(2)
      val decorLoc = IntArray(2)
      anchor.getLocationOnScreen(anchorLoc)
      decor.getLocationOnScreen(decorLoc)

      val relX = anchorLoc[0] - decorLoc[0]
      val relY = anchorLoc[1] - decorLoc[1]
      val isOnRightHalf = relX + anchor.width / 2 > decor.width / 2

      val targetX =
        if (relY > decor.height * 0.35f) {
          // Reels / Video vertical side bar or bottom action bar: place neatly above/beside anchor
          if (isOnRightHalf) relX else relX + anchor.width + marginPx / 2
        } else {
          // Top toolbar: place cleanly adjacent toward screen center
          if (isOnRightHalf) relX - btnSizePx - marginPx / 2 else relX + anchor.width + marginPx / 2
        }

      val targetY =
        if (relY > decor.height * 0.35f && isOnRightHalf) {
          relY - btnSizePx - marginPx / 2
        } else {
          relY + (anchor.height - btnSizePx) / 2
        }

      lp.gravity = Gravity.TOP or Gravity.START
      lp.leftMargin = targetX.coerceIn(marginPx, (decor.width - btnSizePx - marginPx).coerceAtLeast(marginPx))
      lp.topMargin = targetY.coerceIn(getStatusBarHeight(activity) + marginPx / 2, (decor.height - btnSizePx - marginPx * 4).coerceAtLeast(marginPx))
      button.layoutParams = lp
      button.visibility = View.VISIBLE
      button.bringToFront()
    } else {
      // Dock cleanly inside Facebook's top action bar edge so it stays reachable on every screen
      val topOffset = getStatusBarHeight(activity) + (8f * dm.density).toInt()
      lp.gravity = Gravity.TOP or Gravity.END
      lp.rightMargin = (56f * dm.density).toInt()
      lp.topMargin = topOffset
      lp.leftMargin = 0
      button.layoutParams = lp
      button.visibility = View.VISIBLE
      button.bringToFront()
    }
  }

  private fun ensureButton(activity: Activity, decor: ViewGroup): ImageButton {
    injectedButtons[activity]?.let { existing ->
      if (existing.parent === decor) return existing
      (existing.parent as? ViewGroup)?.removeView(existing)
    }

    val dm = activity.resources.displayMetrics
    val sizePx = (38f * dm.density).toInt()

    val btn =
      ImageButton(activity).apply {
        tag = BUTTON_TAG
        contentDescription = "تحميل عبر Grabber"
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        elevation = 10f * dm.density
        background =
          GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#FF8D62"), Color.parseColor("#11A99B")),
          ).apply {
            shape = GradientDrawable.OVAL
            setStroke((1.5f * dm.density).toInt(), Color.argb(215, 255, 255, 255))
          }
        setImageDrawable(createDownloadArrowDrawable())
        setPadding(
          (9f * dm.density).toInt(),
          (9f * dm.density).toInt(),
          (9f * dm.density).toInt(),
          (9f * dm.density).toInt(),
        )
        setOnClickListener { onGrabberButtonClicked(activity, decor) }
      }

    val lp = FrameLayout.LayoutParams(sizePx, sizePx)
    decor.addView(btn, lp)
    injectedButtons[activity] = btn
    return btn
  }

  private fun onGrabberButtonClicked(activity: Activity, decor: ViewGroup) {
    // 1. If a Share/Options bottom sheet is already open with "Copy link", tap it immediately
    val copyNow = findFirstMatchingView(decor, COPY_LINK_LABELS)
    if (copyNow != null && copyNow.isShown) {
      awaitingAutoCaptureUntilMs = SystemClock.uptimeMillis() + CAPTURE_WINDOW_MS
      pendingSheetDismiss = true
      clickSelfOrParent(copyNow)
      return
    }

    // 2. Otherwise trigger the visible Share button to let Facebook expose the exact post/Reel/video URL
    val shareAnchor = findFirstMatchingView(decor, SHARE_ONLY_LABELS)
    if (shareAnchor != null && shareAnchor.isShown) {
      awaitingAutoCaptureUntilMs = SystemClock.uptimeMillis() + CAPTURE_WINDOW_MS
      pendingSheetDismiss = true
      clickSelfOrParent(shareAnchor)
      // Give the bottom sheet a moment to inflate and scan for Copy link
      mainHandler.postDelayed({
        if (isAwaitingCapture()) {
          val copyLater = findFirstMatchingView(decor, COPY_LINK_LABELS)
          if (copyLater != null && copyLater.isShown) {
            clickSelfOrParent(copyLater)
          }
        }
      }, 480L)
      return
    }

    // 3. Fallback: if a link was captured recently, download it immediately
    val cached = lastCapturedUrl
    val isFresh = SystemClock.uptimeMillis() - lastCapturedAtMs <= RECENT_URL_TTL_MS
    if (cached != null && isFresh) {
      dispatchToGrabber(activity, cached)
      return
    }

    // 4. Prompt user cleanly if Facebook screen exposes neither Share nor a recent link
    Toast.makeText(
      activity,
      "اضغط (مشاركة ← نسخ الرابط) ليبدأ Grabber التحميل فوراً",
      Toast.LENGTH_SHORT,
    ).show()
  }

  private fun dispatchToGrabber(context: Context, url: String) {
    mainHandler.post {
      val sent =
        runCatching {
          val broadcast =
            Intent(ACTION_HOOK_DOWNLOAD).apply {
              setPackage(GRABBER_PACKAGE)
              putExtra(EXTRA_URL, url)
            }
          context.sendBroadcast(broadcast)
          Toast.makeText(context, "جاري التحميل عبر Grabber…", Toast.LENGTH_SHORT).show()
          true
        }.getOrDefault(false)

      if (!sent) {
        runCatching {
          val shareFallback =
            Intent(Intent.ACTION_SEND).apply {
              type = "text/plain"
              setPackage(GRABBER_PACKAGE)
              putExtra(Intent.EXTRA_TEXT, url)
              addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
          context.startActivity(shareFallback)
        }
      }
    }
  }

  private fun recordCapturedUrl(url: String) {
    lastCapturedUrl = url
    lastCapturedAtMs = SystemClock.uptimeMillis()
  }

  private fun isAwaitingCapture(): Boolean = SystemClock.uptimeMillis() <= awaitingAutoCaptureUntilMs

  private fun extractUrlFromIntent(intent: Intent): String? {
    if (intent.action == Intent.ACTION_SEND) {
      val text = intent.getStringExtra(Intent.EXTRA_TEXT)
      extractFacebookUrl(text)?.let { return it }
    }
    if (intent.action == Intent.ACTION_CHOOSER) {
      @Suppress("DEPRECATION")
      val inner = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
      if (inner != null) return extractUrlFromIntent(inner)
    }
    return null
  }

  private fun extractFacebookUrl(text: String?): String? {
    if (text.isNullOrBlank()) return null
    val match = URL_REGEX.find(text)?.value?.trimEnd('.', ',', ';', '!', '?', ')', ']') ?: return null
    val lower = match.lowercase()
    return if (lower.contains("facebook.com") || lower.contains("fb.watch") || lower.contains("fb.com")) {
      match
    } else {
      null
    }
  }

  private fun findFirstMatchingView(root: View, keywords: List<String>): View? {
    if (root.tag == BUTTON_TAG || root.visibility != View.VISIBLE) return null

    val desc = root.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
    val text = (root as? TextView)?.text?.toString()?.trim()?.lowercase().orEmpty()

    if (desc.isNotEmpty() && keywords.any { desc == it || desc.contains(it) }) {
      return root
    }
    if (text.isNotEmpty() && keywords.any { text == it || text.contains(it) }) {
      return root
    }

    if (root is ViewGroup) {
      for (i in root.childCount - 1 downTo 0) {
        val child = root.getChildAt(i) ?: continue
        val found = findFirstMatchingView(child, keywords)
        if (found != null) return found
      }
    }
    return null
  }

  private fun clickSelfOrParent(view: View) {
    var cursor: View? = view
    var hops = 0
    while (cursor != null && hops < 4) {
      if (cursor.isClickable) {
        cursor.performClick()
        return
      }
      cursor = cursor.parent as? View
      hops++
    }
    view.performClick()
  }

  private fun getStatusBarHeight(activity: Activity): Int {
    val resId = activity.resources.getIdentifier("status_bar_height", "dimen", "android")
    return if (resId > 0) activity.resources.getDimensionPixelSize(resId) else 72
  }

  private fun createDownloadArrowDrawable(): ShapeDrawable {
    return ShapeDrawable(
      object : Shape() {
        override fun draw(canvas: android.graphics.Canvas, paint: Paint) {
          val w = width
          val h = height
          paint.color = Color.WHITE
          paint.isAntiAlias = true
          paint.style = Paint.Style.FILL
          paint.strokeCap = Paint.Cap.ROUND
          paint.strokeJoin = Paint.Join.ROUND

          val arrow =
            Path().apply {
              moveTo(w * 0.40f, h * 0.12f)
              lineTo(w * 0.60f, h * 0.12f)
              lineTo(w * 0.60f, h * 0.48f)
              lineTo(w * 0.78f, h * 0.48f)
              lineTo(w * 0.50f, h * 0.76f)
              lineTo(w * 0.22f, h * 0.48f)
              lineTo(w * 0.40f, h * 0.48f)
              close()
            }
          canvas.drawPath(arrow, paint)
          canvas.drawRoundRect(w * 0.18f, h * 0.80f, w * 0.82f, h * 0.92f, w * 0.06f, w * 0.06f, paint)
        }
      },
    )
  }

  companion object {
    private const val TAG = "GrabberLSP"
    private const val PKG_FACEBOOK = "com.facebook.katana"
    private const val PKG_FACEBOOK_LITE = "com.facebook.lite"
    private const val GRABBER_PACKAGE = "com.aistudio.grabber.xkmqzp"
    private const val ACTION_HOOK_DOWNLOAD = "com.aistudio.grabber.ACTION_HOOK_DOWNLOAD"
    private const val EXTRA_URL = "extra_url"
    private const val BUTTON_TAG = "grabber_lsposed_download_btn"
    private const val SCAN_THROTTLE_MS = 280L
    private const val CAPTURE_WINDOW_MS = 2500L
    private const val RECENT_URL_TTL_MS = 45_000L

    private val URL_REGEX = Regex("""https?://[^\s<>"'()\[\]{}]+""", RegexOption.IGNORE_CASE)

    private val SHARE_ONLY_LABELS =
      listOf("share", "مشاركة", "إرسال", "send")

    private val ACTION_BAR_ANCHOR_LABELS =
      listOf("share", "more", "more options", "مشاركة", "المزيد", "خيارات إضافية")

    private val COPY_LINK_LABELS =
      listOf("copy link", "نسخ الرابط", "copy url", "نسخ عنوان url")
  }
}
