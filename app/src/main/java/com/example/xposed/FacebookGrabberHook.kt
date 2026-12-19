package com.example.xposed

import android.app.Activity
import android.app.Dialog
import android.app.Instrumentation
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.Shape
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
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
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/**
 * Version-independent LSPosed module for Facebook (com.facebook.katana / com.facebook.lite).
 *
 * Uses a TYPE_APPLICATION_PANEL child window bound directly to the Facebook Activity's own
 * windowToken (NO SYSTEM_ALERT_WINDOW permission needed!). This floats strictly above ALL
 * Litho/Bloks views, SurfaceView video players, and edge-to-edge overlays inside Facebook,
 * and falls back to DecorView injection if the window token rejects a panel.
 *
 * Also sends a harmless "ping" heartbeat to Grabber's HookConfigProvider so the Grabber
 * Settings screen shows real live confirmation of whether LSPosed injected into Facebook.
 */
class FacebookGrabberHook : IXposedHookLoadPackage {

  private data class HookConfig(
    val version: Int,
    val shareLabels: List<String>,
    val copyLabels: List<String>,
    val excludeLabels: List<String>,
    val buttonSizeDp: Int,
    val fallbackRightMarginDp: Int,
    val fallbackTopExtraDp: Int,
  )

  private val mainHandler: Handler by lazy(LazyThreadSafetyMode.NONE) {
    Handler(Looper.getMainLooper())
  }

  private val panelButtons = WeakHashMap<Activity, ImageButton>()
  private val panelParams = WeakHashMap<Activity, WindowManager.LayoutParams>()
  private val decorFallbackButtons = WeakHashMap<Activity, ImageButton>()
  private val activeDialogs = LinkedHashSet<WeakReference<Dialog>>()

  @Volatile private var currentActivityRef: WeakReference<Activity>? = null
  @Volatile private var lastCapturedUrl: String? = null
  @Volatile private var lastCapturedAtMs: Long = 0L
  @Volatile private var awaitingAutoCaptureUntilMs: Long = 0L
  @Volatile private var pendingSheetDismiss = false
  @Volatile private var lastConfigFetchMs: Long = 0L
  @Volatile private var lastPingMs: Long = 0L
  @Volatile private var hasShownActiveToast = false
  @Volatile private var userDraggedFromEndPx: Int? = null
  @Volatile private var userDraggedTopPx: Int? = null
  @Volatile private var activeConfig: HookConfig = DEFAULT_CONFIG
  @Volatile private var targetPackageName: String = PKG_FACEBOOK

  private val watchdogRunnable =
    object : Runnable {
      override fun run() {
        val activity = currentActivityRef?.get()
        if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
          ensureButtonVisible(activity)
          mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
        }
      }
    }

  override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
    if (lpparam.packageName != PKG_FACEBOOK && lpparam.packageName != PKG_FACEBOOK_LITE) return
    if (lpparam.processName != lpparam.packageName) {
      XposedBridge.log("$TAG: Skipping subprocess ${lpparam.processName}")
      return
    }
    targetPackageName = lpparam.packageName
    XposedBridge.log("$TAG: Loaded inside ${lpparam.packageName} (process=${lpparam.processName})")

    hookClipboard()
    hookStartActivityIntents()
    hookInstrumentationLifecycle()
    hookActivityFallbackLifecycle()
    hookActivityWindowFocus()
    hookDialogs()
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
                  mainHandler.postDelayed({ dismissTopDialogOrBack(activity) }, 140L)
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

  private fun hookInstrumentationLifecycle() {
    runCatching {
      XposedHelpers.findAndHookMethod(
        Instrumentation::class.java,
        "callActivityOnResume",
        Activity::class.java,
        object : XC_MethodHook() {
          override fun afterHookedMethod(param: MethodHookParam) {
            val activity = param.args.getOrNull(0) as? Activity ?: return
            onHostActivityResumed(activity)
          }
        },
      )

      XposedHelpers.findAndHookMethod(
        Instrumentation::class.java,
        "callActivityOnPause",
        Activity::class.java,
        object : XC_MethodHook() {
          override fun beforeHookedMethod(param: MethodHookParam) {
            val activity = param.args.getOrNull(0) as? Activity ?: return
            onHostActivityPaused(activity)
          }
        },
      )

      XposedHelpers.findAndHookMethod(
        Instrumentation::class.java,
        "callActivityOnDestroy",
        Activity::class.java,
        object : XC_MethodHook() {
          override fun beforeHookedMethod(param: MethodHookParam) {
            val activity = param.args.getOrNull(0) as? Activity ?: return
            removeOverlay(activity)
          }
        },
      )
    }.onFailure { XposedBridge.log("$TAG: Instrumentation hook failed: ${it.message}") }
  }

  private fun hookActivityFallbackLifecycle() {
    runCatching {
      XposedHelpers.findAndHookMethod(
        Activity::class.java,
        "onResume",
        object : XC_MethodHook() {
          override fun afterHookedMethod(param: MethodHookParam) {
            val activity = param.thisObject as? Activity ?: return
            onHostActivityResumed(activity)
          }
        },
      )
      XposedHelpers.findAndHookMethod(
        Activity::class.java,
        "onPause",
        object : XC_MethodHook() {
          override fun beforeHookedMethod(param: MethodHookParam) {
            val activity = param.thisObject as? Activity ?: return
            onHostActivityPaused(activity)
          }
        },
      )
      XposedHelpers.findAndHookMethod(
        Activity::class.java,
        "onDestroy",
        object : XC_MethodHook() {
          override fun beforeHookedMethod(param: MethodHookParam) {
            val activity = param.thisObject as? Activity ?: return
            removeOverlay(activity)
          }
        },
      )
    }.onFailure { XposedBridge.log("$TAG: Activity fallback hook failed: ${it.message}") }
  }

  private fun hookActivityWindowFocus() {
    runCatching {
      XposedHelpers.findAndHookMethod(
        Activity::class.java,
        "onWindowFocusChanged",
        Boolean::class.javaPrimitiveType,
        object : XC_MethodHook() {
          override fun afterHookedMethod(param: MethodHookParam) {
            val hasFocus = param.args.getOrNull(0) as? Boolean ?: return
            val activity = param.thisObject as? Activity ?: return
            if (hasFocus) {
              currentActivityRef = WeakReference(activity)
              maybeRefreshRemoteConfig(activity)
              mainHandler.postDelayed({ ensureButtonVisible(activity) }, 160L)
            }
          }
        },
      )
    }.onFailure { XposedBridge.log("$TAG: onWindowFocusChanged hook failed: ${it.message}") }
  }

  private fun hookDialogs() {
    val onDialogVisible =
      object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam) {
          val dialog = param.thisObject as? Dialog ?: return
          cleanupDeadDialogs()
          if (activeDialogs.none { it.get() === dialog }) {
            activeDialogs.add(WeakReference(dialog))
          }
          val activity = currentActivityRef?.get() ?: return
          if (isAwaitingCapture()) {
            mainHandler.postDelayed({ scanAllWindowsForCopyLink(activity) }, 200L)
          }
        }
      }

    runCatching { XposedHelpers.findAndHookMethod(Dialog::class.java, "onStart", onDialogVisible) }
    runCatching { XposedHelpers.findAndHookMethod(Dialog::class.java, "show", onDialogVisible) }
    runCatching {
      XposedHelpers.findAndHookMethod(
        Dialog::class.java,
        "dismiss",
        object : XC_MethodHook() {
          override fun afterHookedMethod(param: MethodHookParam) {
            val dialog = param.thisObject as? Dialog ?: return
            val iter = activeDialogs.iterator()
            while (iter.hasNext()) {
              val d = iter.next().get()
              if (d == null || d === dialog) iter.remove()
            }
          }
        },
      )
    }
  }

  private fun onHostActivityResumed(activity: Activity) {
    currentActivityRef = WeakReference(activity)
    maybeRefreshRemoteConfig(activity)
    sendHeartbeat(activity, "resumed:${activity.javaClass.simpleName}")
    XposedBridge.log("$TAG: Resumed ${activity.javaClass.name}")
    mainHandler.removeCallbacks(watchdogRunnable)
    mainHandler.postDelayed({ ensureButtonVisible(activity) }, 180L)
    mainHandler.postDelayed({ ensureButtonVisible(activity) }, 700L)
    mainHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
  }

  private fun onHostActivityPaused(activity: Activity) {
    hideOverlay(activity)
    if (currentActivityRef?.get() === activity) {
      mainHandler.removeCallbacks(watchdogRunnable)
    }
  }

  private fun ensureButtonVisible(activity: Activity) {
    if (activity.isFinishing || activity.isDestroyed) {
      removeOverlay(activity)
      return
    }
    val decor = activity.window?.decorView as? ViewGroup ?: return
    val token = decor.windowToken
    if (token == null) {
      // Wait for window attachment
      decor.post { ensureButtonVisible(activity) }
      return
    }

    if (isAwaitingCapture()) {
      scanAllWindowsForCopyLink(activity)
    }

    // 1. Preferred path: TYPE_APPLICATION_PANEL child window bound to Facebook Activity's windowToken
    val panelAdded = attachOrShowPanelButton(activity, decor, token)
    if (panelAdded) {
      // Ensure no duplicate fallback view stays on decorView
      decorFallbackButtons.remove(activity)?.let { (it.parent as? ViewGroup)?.removeView(it) }
      showActiveToastOnce(activity, "panel")
      sendHeartbeat(activity, "panel_visible")
      return
    }

    // 2. Fallback path: DecorView direct overlay
    val decorAdded = attachOrShowDecorButton(activity, decor)
    if (decorAdded) {
      showActiveToastOnce(activity, "decor")
      sendHeartbeat(activity, "decor_visible")
    }
  }

  private fun attachOrShowPanelButton(
    activity: Activity,
    decor: ViewGroup,
    token: android.os.IBinder,
  ): Boolean {
    val cfg = activeConfig
    val dm = activity.resources.displayMetrics
    val sizePx = (cfg.buttonSizeDp * dm.density).toInt().coerceIn((36 * dm.density).toInt(), (56 * dm.density).toInt())
    val defaultX = (cfg.fallbackRightMarginDp * dm.density).toInt()
    val defaultY = getSafeTopInset(activity, decor) + (cfg.fallbackTopExtraDp * dm.density).toInt()
    val posX = userDraggedFromEndPx ?: defaultX
    val posY = userDraggedTopPx ?: defaultY

    val existing = panelButtons[activity]
    val existingLp = panelParams[activity]
    if (existing != null && existingLp != null && existing.isAttachedToWindow) {
      existingLp.width = sizePx
      existingLp.height = sizePx
      existingLp.x = posX.coerceIn(0, (dm.widthPixels - sizePx).coerceAtLeast(0))
      existingLp.y = posY.coerceIn(0, (dm.heightPixels - sizePx).coerceAtLeast(0))
      existing.visibility = View.VISIBLE
      existing.alpha = 1f
      return runCatching {
        activity.windowManager.updateViewLayout(existing, existingLp)
        true
      }.getOrDefault(false)
    }

    // Clean stale unattached reference
    if (existing != null) {
      runCatching { activity.windowManager.removeViewImmediate(existing) }
      panelButtons.remove(activity)
      panelParams.remove(activity)
    }

    val btn = createGrabberButton(activity)
    val lp =
      WindowManager.LayoutParams(
        sizePx,
        sizePx,
        WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
          WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
      ).apply {
        this.token = token
        gravity = Gravity.TOP or Gravity.END
        x = posX.coerceIn(0, (dm.widthPixels - sizePx).coerceAtLeast(0))
        y = posY.coerceIn(0, (dm.heightPixels - sizePx).coerceAtLeast(0))
        title = "GrabberActionBtn"
      }

    attachPanelTouchAndClick(btn, activity, lp, dm.widthPixels, dm.heightPixels)

    return runCatching {
      activity.windowManager.addView(btn, lp)
      panelButtons[activity] = btn
      panelParams[activity] = lp
      XposedBridge.log("$TAG: Panel button ADDED on ${activity.javaClass.simpleName} at end=${lp.x}, top=${lp.y}")
      true
    }.onFailure { err ->
      XposedBridge.log("$TAG: Panel addView failed (${err.javaClass.simpleName}: ${err.message})")
    }.getOrDefault(false)
  }

  private fun attachOrShowDecorButton(activity: Activity, decor: ViewGroup): Boolean {
    val cfg = activeConfig
    val dm = activity.resources.displayMetrics
    val sizePx = (cfg.buttonSizeDp * dm.density).toInt().coerceIn((36 * dm.density).toInt(), (56 * dm.density).toInt())
    val defaultX = (cfg.fallbackRightMarginDp * dm.density).toInt()
    val defaultY = getSafeTopInset(activity, decor) + (cfg.fallbackTopExtraDp * dm.density).toInt()
    val posX = userDraggedFromEndPx ?: defaultX
    val posY = userDraggedTopPx ?: defaultY

    val btn =
      decorFallbackButtons[activity]?.takeIf { it.parent === decor }
        ?: createGrabberButton(activity).also { created ->
          val lp = FrameLayout.LayoutParams(sizePx, sizePx)
          runCatching {
            decor.addView(created, lp)
            decorFallbackButtons[activity] = created
          }.onFailure { err ->
            XposedBridge.log("$TAG: Decor fallback addView failed: ${err.message}")
            return false
          }
          created.setOnClickListener { onGrabberButtonClicked(activity) }
          created.setOnLongClickListener {
            userDraggedFromEndPx = null
            userDraggedTopPx = null
            ensureButtonVisible(activity)
            Toast.makeText(activity, "تم إعادة الزر لمكانه التلقائي", Toast.LENGTH_SHORT).show()
            true
          }
        }

    val lp = btn.layoutParams as? FrameLayout.LayoutParams ?: return false
    lp.width = sizePx
    lp.height = sizePx
    lp.gravity = Gravity.TOP or Gravity.END
    lp.rightMargin = posX.coerceIn(0, (decor.width - sizePx).coerceAtLeast(0))
    lp.topMargin = posY.coerceIn(0, (decor.height - sizePx).coerceAtLeast(0))
    btn.layoutParams = lp
    btn.visibility = View.VISIBLE
    btn.alpha = 1f
    btn.elevation = 999f
    btn.translationZ = 999f
    btn.bringToFront()
    return true
  }

  private fun hideOverlay(activity: Activity) {
    panelButtons[activity]?.visibility = View.GONE
    decorFallbackButtons[activity]?.visibility = View.GONE
  }

  private fun removeOverlay(activity: Activity) {
    panelButtons.remove(activity)?.let { btn ->
      runCatching { activity.windowManager.removeViewImmediate(btn) }
    }
    panelParams.remove(activity)
    decorFallbackButtons.remove(activity)?.let { btn ->
      runCatching { (btn.parent as? ViewGroup)?.removeView(btn) }
    }
  }

  private fun createGrabberButton(activity: Activity): ImageButton {
    val dm = activity.resources.displayMetrics
    return ImageButton(activity).apply {
      tag = BUTTON_TAG
      contentDescription = "تحميل عبر Grabber"
      scaleType = ImageView.ScaleType.CENTER_INSIDE
      elevation = 12f * dm.density
      isClickable = true
      isFocusable = false
      background =
        GradientDrawable(
          GradientDrawable.Orientation.TL_BR,
          intArrayOf(Color.parseColor("#FF8D62"), Color.parseColor("#11A99B")),
        ).apply {
          shape = GradientDrawable.OVAL
          setStroke((2f * dm.density).toInt(), Color.WHITE)
        }
      setImageDrawable(createDownloadArrowDrawable())
      setPadding(
        (9f * dm.density).toInt(),
        (9f * dm.density).toInt(),
        (9f * dm.density).toInt(),
        (9f * dm.density).toInt(),
      )
    }
  }

  private fun attachPanelTouchAndClick(
    btn: ImageButton,
    activity: Activity,
    lp: WindowManager.LayoutParams,
    screenW: Int,
    screenH: Int,
  ) {
    var downRawX = 0f
    var downRawY = 0f
    var startX = 0
    var startY = 0
    var dragging = false
    val touchSlop = 12f * activity.resources.displayMetrics.density

    btn.setOnTouchListener { _, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          downRawX = event.rawX
          downRawY = event.rawY
          startX = lp.x
          startY = lp.y
          dragging = false
          false
        }
        MotionEvent.ACTION_MOVE -> {
          val dx = event.rawX - downRawX
          val dy = event.rawY - downRawY
          if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
            dragging = true
          }
          if (dragging) {
            // gravity = TOP | END, so dragging left increases x offset from right edge
            val newEnd = (startX - dx).toInt().coerceIn(0, (screenW - lp.width).coerceAtLeast(0))
            val newTop = (startY + dy).toInt().coerceIn(0, (screenH - lp.height).coerceAtLeast(0))
            lp.x = newEnd
            lp.y = newTop
            userDraggedFromEndPx = newEnd
            userDraggedTopPx = newTop
            runCatching { activity.windowManager.updateViewLayout(btn, lp) }
            true
          } else {
            false
          }
        }
        MotionEvent.ACTION_UP -> {
          if (dragging) {
            dragging = false
            true
          } else {
            false
          }
        }
        else -> false
      }
    }

    btn.setOnClickListener { onGrabberButtonClicked(activity) }
    btn.setOnLongClickListener {
      userDraggedFromEndPx = null
      userDraggedTopPx = null
      ensureButtonVisible(activity)
      Toast.makeText(activity, "تم إعادة الزر لمكانه التلقائي", Toast.LENGTH_SHORT).show()
      true
    }
  }

  private fun showActiveToastOnce(activity: Activity, mode: String) {
    if (hasShownActiveToast) return
    hasShownActiveToast = true
    runCatching {
      Toast.makeText(
        activity,
        "✓ زر Grabber جاهز داخل فيسبوك ($mode)",
        Toast.LENGTH_SHORT,
      ).show()
    }
  }

  private fun onGrabberButtonClicked(activity: Activity) {
    val cfg = activeConfig
    // 1. If a Share/Options bottom sheet is already open with "Copy link", tap it immediately
    if (scanAllWindowsForCopyLink(activity)) {
      awaitingAutoCaptureUntilMs = SystemClock.uptimeMillis() + CAPTURE_WINDOW_MS
      return
    }

    // 2. Otherwise trigger the visible Share button across Activity + Dialog windows
    for (decor in allCandidateDecors(activity)) {
      val shareAnchor = findBestMatchingView(decor, cfg.shareLabels, cfg.excludeLabels, decor.width, decor.height)
      if (shareAnchor != null && shareAnchor.isShown) {
        XposedBridge.log("$TAG: Clicking share anchor desc='${shareAnchor.contentDescription}'")
        awaitingAutoCaptureUntilMs = SystemClock.uptimeMillis() + CAPTURE_WINDOW_MS
        pendingSheetDismiss = true
        clickSelfOrParent(shareAnchor)
        mainHandler.postDelayed({
          if (isAwaitingCapture()) scanAllWindowsForCopyLink(activity)
        }, 420L)
        mainHandler.postDelayed({
          if (isAwaitingCapture()) scanAllWindowsForCopyLink(activity)
        }, 900L)
        return
      }
    }

    // 3. Fallback: dispatch recently captured link
    val cached = lastCapturedUrl
    val isFresh = SystemClock.uptimeMillis() - lastCapturedAtMs <= RECENT_URL_TTL_MS
    if (cached != null && isFresh) {
      dispatchToGrabber(activity, cached)
      return
    }

    Toast.makeText(
      activity,
      "اضغط (مشاركة ← نسخ الرابط) ليبدأ Grabber التحميل فوراً",
      Toast.LENGTH_SHORT,
    ).show()
  }

  private fun scanAllWindowsForCopyLink(activity: Activity): Boolean {
    val cfg = activeConfig
    for (decor in allCandidateDecors(activity)) {
      val copyNode = findBestMatchingView(decor, cfg.copyLabels, emptyList(), decor.width, decor.height)
      if (copyNode != null && copyNode.isShown) {
        pendingSheetDismiss = true
        runCatching { clickSelfOrParent(copyNode) }
        return true
      }
    }
    return false
  }

  private fun allCandidateDecors(activity: Activity): List<ViewGroup> {
    cleanupDeadDialogs()
    val list = mutableListOf<ViewGroup>()
    for (dialog in activeDialogs.mapNotNull { it.get() }.asReversed()) {
      if (dialog.isShowing) {
        (dialog.window?.decorView as? ViewGroup)?.let { list.add(it) }
      }
    }
    (activity.window?.decorView as? ViewGroup)?.let { list.add(it) }
    return list
  }

  private fun cleanupDeadDialogs() {
    val iter = activeDialogs.iterator()
    while (iter.hasNext()) {
      val d = iter.next().get()
      if (d == null || !d.isShowing) iter.remove()
    }
  }

  private fun dismissTopDialogOrBack(activity: Activity) {
    cleanupDeadDialogs()
    val topDialog = activeDialogs.mapNotNull { it.get() }.lastOrNull { it.isShowing }
    if (topDialog != null) {
      runCatching { topDialog.dismiss() }
    } else {
      runCatching {
        @Suppress("DEPRECATION")
        activity.onBackPressed()
      }
    }
  }

  private fun dispatchToGrabber(context: Context, url: String) {
    mainHandler.post {
      val sent =
        runCatching {
          val broadcast =
            Intent(ACTION_HOOK_DOWNLOAD).apply {
              component = ComponentName(GRABBER_PACKAGE, GRABBER_RECEIVER_CLASS)
              setPackage(GRABBER_PACKAGE)
              addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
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
              addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            }
          context.startActivity(shareFallback)
        }
      }
    }
  }

  private fun sendHeartbeat(context: Context, status: String) {
    val now = SystemClock.uptimeMillis()
    if (now - lastPingMs < 20_000L && lastPingMs != 0L) return
    lastPingMs = now
    runCatching {
      val extras = Bundle().apply { putString("status", status.take(80)) }
      context.contentResolver.call(
        Uri.parse("content://$CONFIG_PROVIDER_AUTHORITY"),
        "ping",
        targetPackageName,
        extras,
      )
    }
  }

  private fun maybeRefreshRemoteConfig(context: Context) {
    val now = SystemClock.uptimeMillis()
    if (now - lastConfigFetchMs < CONFIG_REFRESH_TTL_MS && lastConfigFetchMs != 0L) return
    lastConfigFetchMs = now

    runCatching {
      val cursor =
        context.contentResolver.query(
          Uri.parse("content://$CONFIG_PROVIDER_AUTHORITY/config"),
          null,
          null,
          null,
          null,
        )
      cursor?.use {
        if (it.moveToFirst()) {
          val jsonStr = it.getString(0)
          if (!jsonStr.isNullOrBlank()) {
            parseConfig(jsonStr)?.let { parsed ->
              activeConfig = parsed
              XposedBridge.log("$TAG: Loaded declarative hook config v${parsed.version}")
            }
          }
        }
      }
    }.onFailure {
      XposedBridge.log("$TAG: Using built-in hook config (${it.message})")
    }
  }

  private fun parseConfig(rawJson: String): HookConfig? {
    return runCatching {
      val obj = JSONObject(rawJson)
      fun readList(key: String, fallback: List<String>): List<String> {
        val arr: JSONArray = obj.optJSONArray(key) ?: return fallback
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
          val v = arr.optString(i).trim().lowercase()
          if (v.isNotEmpty()) out.add(v)
        }
        return if (out.isNotEmpty()) out else fallback
      }
      HookConfig(
        version = obj.optInt("version", DEFAULT_CONFIG.version),
        shareLabels = readList("share_labels", DEFAULT_CONFIG.shareLabels),
        copyLabels = readList("copy_labels", DEFAULT_CONFIG.copyLabels),
        excludeLabels = readList("exclude_labels", DEFAULT_CONFIG.excludeLabels),
        buttonSizeDp = obj.optInt("button_size_dp", DEFAULT_CONFIG.buttonSizeDp).coerceIn(36, 54),
        fallbackRightMarginDp = obj.optInt("fallback_right_margin_dp", DEFAULT_CONFIG.fallbackRightMarginDp).coerceIn(48, 180),
        fallbackTopExtraDp = obj.optInt("fallback_top_extra_dp", DEFAULT_CONFIG.fallbackTopExtraDp).coerceIn(0, 64),
      )
    }.getOrNull()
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

  private fun findBestMatchingView(
    root: View,
    keywords: List<String>,
    excludes: List<String>,
    decorW: Int,
    decorH: Int,
  ): View? {
    var bestExact: View? = null
    var bestPartial: View? = null

    fun visit(node: View) {
      if (bestExact != null || node.tag == BUTTON_TAG || node.visibility != View.VISIBLE) return

      val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
      val text = (node as? TextView)?.text?.toString()?.trim()?.lowercase().orEmpty()
      val label = if (desc.isNotEmpty()) desc else text

      val reasonableSize =
        (node.width <= 0 || node.width <= decorW * 0.55f) &&
          (node.height <= 0 || node.height <= decorH * 0.25f)

      if (label.isNotEmpty() && reasonableSize && excludes.none { label.contains(it) }) {
        if (keywords.any { label == it || label == "$it button" }) {
          bestExact = node
          return
        }
        if (bestPartial == null && keywords.any { label.startsWith("$it ") || label.startsWith("$it,") || label.contains(it) }) {
          bestPartial = node
        }
      }

      if (node is ViewGroup) {
        for (i in node.childCount - 1 downTo 0) {
          val child = node.getChildAt(i) ?: continue
          visit(child)
          if (bestExact != null) return
        }
      }
    }

    visit(root)
    return bestExact ?: bestPartial
  }

  private fun clickSelfOrParent(view: View) {
    var cursor: View? = view
    var hops = 0
    while (cursor != null && hops < 5) {
      if (cursor.isClickable) {
        cursor.performClick()
        return
      }
      cursor = cursor.parent as? View
      hops++
    }
    view.performClick()
  }

  private fun getSafeTopInset(activity: Activity, decor: ViewGroup): Int {
    runCatching {
      val insets = decor.rootWindowInsets
      if (insets != null) {
        val statusTop = insets.getInsets(WindowInsets.Type.statusBars()).top
        val cutoutTop = insets.displayCutout?.safeInsetTop ?: 0
        val best = maxOf(statusTop, cutoutTop)
        if (best > 0) return best
      }
    }
    val resId = activity.resources.getIdentifier("status_bar_height", "dimen", "android")
    return if (resId > 0) activity.resources.getDimensionPixelSize(resId) else 84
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
    private const val GRABBER_RECEIVER_CLASS = "com.example.service.GrabberBridgeReceiver"
    private const val CONFIG_PROVIDER_AUTHORITY = "com.aistudio.grabber.xkmqzp.hookconfig"
    private const val ACTION_HOOK_DOWNLOAD = "com.aistudio.grabber.ACTION_HOOK_DOWNLOAD"
    private const val EXTRA_URL = "extra_url"
    private const val BUTTON_TAG = "grabber_lsposed_download_btn"
    private const val WATCHDOG_INTERVAL_MS = 1200L
    private const val CAPTURE_WINDOW_MS = 3000L
    private const val RECENT_URL_TTL_MS = 45_000L
    private const val CONFIG_REFRESH_TTL_MS = 30_000L

    private val URL_REGEX = Regex("""https?://[^\s<>"'()\[\]{}]+""", RegexOption.IGNORE_CASE)

    private val DEFAULT_CONFIG =
      HookConfig(
        version = 3,
        shareLabels = listOf("share", "مشاركة", "إرسال", "send"),
        copyLabels = listOf("copy link", "نسخ الرابط", "copy url", "نسخ عنوان url", "copy"),
        excludeLabels =
          listOf(
            "add a comment",
            "write a comment",
            "share your thoughts",
            "on your mind",
            "تعليق",
            "بم تفكر",
          ),
        buttonSizeDp = 40,
        fallbackRightMarginDp = 108,
        fallbackTopExtraDp = 8,
      )
  }
}
