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
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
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
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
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
 * Design & behavior:
 * - Renders a clean Facebook-native white outlined "تحميل" action icon (no floating colored circle),
 *   aligned dynamically inline with the Reels right-side action bar (Like / Comment / Share / Save).
 * - Uses TYPE_APPLICATION_PANEL bound to the Facebook Activity's windowToken (zero SYSTEM_ALERT_WINDOW
 *   permission needed) with DecorView fallback so it never gets buried behind Litho/SurfaceView players.
 * - Tapping opens a sleek Facebook Dark Mode bottom sheet to choose video quality or audio format.
 * - Captures the Reel/Video URL instantaneously using BOTH ClipboardManager.setPrimaryClip hook AND
 *   OnPrimaryClipChangedListener + fast burst Copy-Link scanning, then dispatches immediately with
 *   FLAG_RECEIVER_FOREGROUND and the user's chosen format extras.
 */
class FacebookGrabberHook : IXposedHookLoadPackage {

  private data class HookConfig(
    val version: Int,
    val buttonLabel: String,
    val shareLabels: List<String>,
    val saveLabels: List<String>,
    val likeLabels: List<String>,
    val copyLabels: List<String>,
    val excludeLabels: List<String>,
    val fallbackRightMarginDp: Int,
    val fallbackTopExtraDp: Int,
  )

  private data class DownloadChoice(
    val labelAr: String,
    val badge: String?,
    val mode: String,
    val videoQuality: String,
    val audioFormat: String,
    val isAudio: Boolean,
  )

  private val mainHandler: Handler by lazy(LazyThreadSafetyMode.NONE) {
    Handler(Looper.getMainLooper())
  }

  private val panelButtons = WeakHashMap<Activity, View>()
  private val panelParams = WeakHashMap<Activity, WindowManager.LayoutParams>()
  private val decorFallbackButtons = WeakHashMap<Activity, View>()
  private val activeDialogs = LinkedHashSet<WeakReference<Dialog>>()
  private val clipListeners = WeakHashMap<Context, ClipboardManager.OnPrimaryClipChangedListener>()

  @Volatile private var currentActivityRef: WeakReference<Activity>? = null
  @Volatile private var pickerDialogRef: WeakReference<Dialog>? = null
  @Volatile private var lastCapturedUrl: String? = null
  @Volatile private var lastCapturedAtMs: Long = 0L
  @Volatile private var lastDispatchedKey: String? = null
  @Volatile private var lastDispatchedAtMs: Long = 0L
  @Volatile private var awaitingAutoCaptureUntilMs: Long = 0L
  @Volatile private var pendingChoice: DownloadChoice? = null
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
            handleClipData(clip)
          }
        },
      )
    }.onFailure { XposedBridge.log("$TAG: clipboard hook failed: ${it.message}") }
  }

  private fun ensureClipboardListener(activity: Activity) {
    if (clipListeners.containsKey(activity)) return
    val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val listener =
      ClipboardManager.OnPrimaryClipChangedListener {
        runCatching {
          val clip = cm.primaryClip ?: return@runCatching
          handleClipData(clip)
        }
      }
    runCatching {
      cm.addPrimaryClipChangedListener(listener)
      clipListeners[activity] = listener
    }
  }

  private fun removeClipboardListener(activity: Activity) {
    val listener = clipListeners.remove(activity) ?: return
    runCatching {
      val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      cm?.removePrimaryClipChangedListener(listener)
    }
  }

  private fun handleClipData(clip: ClipData) {
    if (clip.itemCount <= 0) return
    val text = clip.getItemAt(0).text?.toString() ?: return
    val url = extractFacebookUrl(text) ?: return
    recordCapturedUrl(url)

    if (isAwaitingCapture()) {
      val choice = pendingChoice ?: DEFAULT_CHOICE
      completeCaptureAndDispatch(url, choice)
    }
  }

  private fun completeCaptureAndDispatch(url: String, choice: DownloadChoice) {
    awaitingAutoCaptureUntilMs = 0L
    pendingChoice = null
    val activity = currentActivityRef?.get() ?: return
    dispatchToGrabber(activity, url, choice)
    if (pendingSheetDismiss) {
      pendingSheetDismiss = false
      mainHandler.postDelayed({ dismissTopDialogOrBack(activity) }, 90L)
    }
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
            val choice = pendingChoice ?: DEFAULT_CHOICE
            awaitingAutoCaptureUntilMs = 0L
            pendingChoice = null
            pendingSheetDismiss = false
            dispatchToGrabber(ctx, url, choice)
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
    }

    runCatching {
      XposedHelpers.findAndHookMethod(
        ContextWrapper::class.java,
        "startActivity",
        Intent::class.java,
        hook,
      )
    }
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
            removeClipboardListener(activity)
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
            removeClipboardListener(activity)
          }
        },
      )
    }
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
              ensureClipboardListener(activity)
              maybeRefreshRemoteConfig(activity)
              mainHandler.postDelayed({ ensureButtonVisible(activity) }, 140L)
            }
          }
        },
      )
    }
  }

  private fun hookDialogs() {
    val onDialogVisible =
      object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam) {
          val dialog = param.thisObject as? Dialog ?: return
          // Never track our own quality picker sheet as a Facebook Share dialog
          if (dialog === pickerDialogRef?.get()) return
          cleanupDeadDialogs()
          if (activeDialogs.none { it.get() === dialog }) {
            activeDialogs.add(WeakReference(dialog))
          }
          val activity = currentActivityRef?.get() ?: return
          if (isAwaitingCapture()) {
            mainHandler.postDelayed({ scanAllWindowsForCopyLink(activity) }, 90L)
            mainHandler.postDelayed({ scanAllWindowsForCopyLink(activity) }, 220L)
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
    ensureClipboardListener(activity)
    maybeRefreshRemoteConfig(activity)
    sendHeartbeat(activity, "native_resumed:${activity.javaClass.simpleName}")
    mainHandler.removeCallbacks(watchdogRunnable)
    mainHandler.postDelayed({ ensureButtonVisible(activity) }, 150L)
    mainHandler.postDelayed({ ensureButtonVisible(activity) }, 550L)
    mainHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
  }

  private fun onHostActivityPaused(activity: Activity) {
    hideOverlay(activity)
    if (currentActivityRef?.get() === activity) {
      mainHandler.removeCallbacks(watchdogRunnable)
    }
  }

  private data class TargetSlot(val fromEndPx: Int, val topPx: Int, val alignedInline: Boolean)

  private fun computeTargetSlot(activity: Activity, decor: ViewGroup, btnW: Int, btnH: Int): TargetSlot {
    val cfg = activeConfig
    val dm = activity.resources.displayMetrics
    val screenW = dm.widthPixels
    val screenH = dm.heightPixels
    val safeTop = getSafeTopInset(activity, decor)

    val draggedX = userDraggedFromEndPx
    val draggedY = userDraggedTopPx
    if (draggedX != null && draggedY != null) {
      return TargetSlot(draggedX, draggedY, alignedInline = false)
    }

    val bottomLimit = screenH - (112f * dm.density).toInt()
    val decorLoc = IntArray(2)
    decor.getLocationOnScreen(decorLoc)

    // 1. Try to align directly below the Reels "Save" bookmark icon (matching the native bar)
    val saveAnchor = findRightColumnIcon(decor, cfg.saveLabels, cfg.excludeLabels, screenW, screenH)
    if (saveAnchor != null && saveAnchor.isShown && saveAnchor.width > 0 && saveAnchor.height > 0) {
      val loc = IntArray(2)
      saveAnchor.getLocationOnScreen(loc)
      val centerX = loc[0] + saveAnchor.width / 2
      val fromEnd = (screenW - centerX - btnW / 2).coerceIn((4f * dm.density).toInt(), (screenW - btnW).coerceAtLeast(0))
      val belowY = loc[1] + saveAnchor.height + (14f * dm.density).toInt()
      if (belowY + btnH <= bottomLimit) {
        return TargetSlot(fromEnd, belowY, alignedInline = true)
      }
      // If Save sits too close to the bottom comment box, align inline above the Like icon
      val likeAnchor = findRightColumnIcon(decor, cfg.likeLabels, cfg.excludeLabels, screenW, screenH)
      if (likeAnchor != null && likeAnchor.isShown && likeAnchor.height > 0) {
        val likeLoc = IntArray(2)
        likeAnchor.getLocationOnScreen(likeLoc)
        val aboveLikeY = likeLoc[1] - btnH - (14f * dm.density).toInt()
        if (aboveLikeY >= safeTop + (56f * dm.density).toInt()) {
          return TargetSlot(fromEnd, aboveLikeY, alignedInline = true)
        }
      }
      // Otherwise place cleanly just left of Save so it never touches bottom caption
      val safeY = (loc[1] + (saveAnchor.height - btnH) / 2).coerceIn(safeTop, bottomLimit - btnH)
      val leftOfSave = (screenW - loc[0] + (10f * dm.density).toInt()).coerceIn(0, (screenW - btnW).coerceAtLeast(0))
      return TargetSlot(leftOfSave, safeY, alignedInline = true)
    }

    // 2. Try to align inline in the vertical column using the Share arrow icon
    val shareAnchor = findRightColumnIcon(decor, cfg.shareLabels, cfg.excludeLabels, screenW, screenH)
    if (shareAnchor != null && shareAnchor.isShown && shareAnchor.width > 0 && shareAnchor.height > 0) {
      val loc = IntArray(2)
      shareAnchor.getLocationOnScreen(loc)
      val centerX = loc[0] + shareAnchor.width / 2
      val fromEnd = (screenW - centerX - btnW / 2).coerceIn((4f * dm.density).toInt(), (screenW - btnW).coerceAtLeast(0))
      val belowY = loc[1] + shareAnchor.height + (16f * dm.density).toInt()
      if (belowY + btnH <= bottomLimit) {
        return TargetSlot(fromEnd, belowY, alignedInline = true)
      }
    }

    // 3. Clean top-bar fallback matching Facebook's native white icons beside Search
    return TargetSlot(
      fromEndPx = (cfg.fallbackRightMarginDp * dm.density).toInt(),
      topPx = safeTop + (cfg.fallbackTopExtraDp * dm.density).toInt(),
      alignedInline = false,
    )
  }

  private fun ensureButtonVisible(activity: Activity) {
    if (activity.isFinishing || activity.isDestroyed) {
      removeOverlay(activity)
      return
    }
    // Hide the button while our own quality picker sheet is open
    if (pickerDialogRef?.get()?.isShowing == true) {
      hideOverlay(activity)
      return
    }

    val decor = activity.window?.decorView as? ViewGroup ?: return
    val token = decor.windowToken
    if (token == null) {
      decor.post { ensureButtonVisible(activity) }
      return
    }

    if (isAwaitingCapture()) {
      scanAllWindowsForCopyLink(activity)
    }

    val dm = activity.resources.displayMetrics
    val btnW = (50f * dm.density).toInt()
    val btnH = (52f * dm.density).toInt()
    val slot = computeTargetSlot(activity, decor, btnW, btnH)

    val panelAdded = attachOrShowPanelButton(activity, token, btnW, btnH, slot)
    if (panelAdded) {
      decorFallbackButtons.remove(activity)?.let { (it.parent as? ViewGroup)?.removeView(it) }
      showActiveToastOnce(activity)
      sendHeartbeat(activity, if (slot.alignedInline) "native_inline_ok" else "native_topbar_ok")
      return
    }

    val decorAdded = attachOrShowDecorButton(activity, decor, btnW, btnH, slot)
    if (decorAdded) {
      showActiveToastOnce(activity)
      sendHeartbeat(activity, "native_decor_ok")
    }
  }

  private fun attachOrShowPanelButton(
    activity: Activity,
    token: android.os.IBinder,
    btnW: Int,
    btnH: Int,
    slot: TargetSlot,
  ): Boolean {
    val dm = activity.resources.displayMetrics
    val existing = panelButtons[activity]
    val existingLp = panelParams[activity]
    if (existing != null && existingLp != null && existing.isAttachedToWindow) {
      existingLp.width = btnW
      existingLp.height = btnH
      existingLp.x = slot.fromEndPx.coerceIn(0, (dm.widthPixels - btnW).coerceAtLeast(0))
      existingLp.y = slot.topPx.coerceIn(0, (dm.heightPixels - btnH).coerceAtLeast(0))
      existing.visibility = View.VISIBLE
      existing.alpha = 1f
      return runCatching {
        activity.windowManager.updateViewLayout(existing, existingLp)
        true
      }.getOrDefault(false)
    }

    if (existing != null) {
      runCatching { activity.windowManager.removeViewImmediate(existing) }
      panelButtons.remove(activity)
      panelParams.remove(activity)
    }

    val btn = createNativeFacebookActionButton(activity)
    val lp =
      WindowManager.LayoutParams(
        btnW,
        btnH,
        WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
          WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
      ).apply {
        this.token = token
        gravity = Gravity.TOP or Gravity.END
        x = slot.fromEndPx.coerceIn(0, (dm.widthPixels - btnW).coerceAtLeast(0))
        y = slot.topPx.coerceIn(0, (dm.heightPixels - btnH).coerceAtLeast(0))
        title = "GrabberNativeAction"
      }

    attachPanelTouchAndClick(btn, activity, lp, dm.widthPixels, dm.heightPixels)

    return runCatching {
      activity.windowManager.addView(btn, lp)
      panelButtons[activity] = btn
      panelParams[activity] = lp
      true
    }.onFailure { err ->
      XposedBridge.log("$TAG: Panel addView failed: ${err.message}")
    }.getOrDefault(false)
  }

  private fun attachOrShowDecorButton(
    activity: Activity,
    decor: ViewGroup,
    btnW: Int,
    btnH: Int,
    slot: TargetSlot,
  ): Boolean {
    val btn =
      decorFallbackButtons[activity]?.takeIf { it.parent === decor }
        ?: createNativeFacebookActionButton(activity).also { created ->
          val lp = FrameLayout.LayoutParams(btnW, btnH)
          runCatching {
            decor.addView(created, lp)
            decorFallbackButtons[activity] = created
          }.onFailure { return false }
          created.setOnClickListener { openQualityPickerSheet(activity) }
          created.setOnLongClickListener {
            userDraggedFromEndPx = null
            userDraggedTopPx = null
            ensureButtonVisible(activity)
            Toast.makeText(activity, "تم إعادة الأيقونة لمكانها التلقائي", Toast.LENGTH_SHORT).show()
            true
          }
        }

    val lp = btn.layoutParams as? FrameLayout.LayoutParams ?: return false
    lp.width = btnW
    lp.height = btnH
    lp.gravity = Gravity.TOP or Gravity.END
    lp.rightMargin = slot.fromEndPx.coerceIn(0, (decor.width - btnW).coerceAtLeast(0))
    lp.topMargin = slot.topPx.coerceIn(0, (decor.height - btnH).coerceAtLeast(0))
    btn.layoutParams = lp
    btn.visibility = View.VISIBLE
    btn.alpha = 1f
    btn.elevation = 999f
    btn.translationZ = 999f
    btn.bringToFront()
    return true
  }

  /**
   * Builds a pure Facebook-native Reels action item: crisp flat white outlined download arrow
   * with subtle dark shadow + small white label underneath. Zero background circle, zero colored tint.
   */
  private fun createNativeFacebookActionButton(activity: Activity): View {
    val dm = activity.resources.displayMetrics
    val iconSize = (28f * dm.density).toInt()
    return LinearLayout(activity).apply {
      tag = BUTTON_TAG
      orientation = LinearLayout.VERTICAL
      gravity = Gravity.CENTER
      isClickable = true
      isFocusable = false
      background = null
      contentDescription = "تحميل عبر Grabber"

      addView(
        ImageView(activity).apply {
          scaleType = ImageView.ScaleType.FIT_CENTER
          setImageDrawable(createWhiteOutlinedDownloadDrawable(dm.density))
          layoutParams = LinearLayout.LayoutParams(iconSize, iconSize)
        },
      )

      addView(
        TextView(activity).apply {
          text = activeConfig.buttonLabel
          setTextColor(Color.WHITE)
          textSize = 11.5f
          typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
          gravity = Gravity.CENTER
          setShadowLayer(4f * dm.density, 0f, 1.2f * dm.density, Color.argb(190, 0, 0, 0))
          includeFontPadding = false
          layoutParams =
            LinearLayout.LayoutParams(
              LinearLayout.LayoutParams.WRAP_CONTENT,
              LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
              topMargin = (2f * dm.density).toInt()
            }
        },
      )
    }
  }

  private fun attachPanelTouchAndClick(
    btn: View,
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

    btn.setOnClickListener { openQualityPickerSheet(activity) }
    btn.setOnLongClickListener {
      userDraggedFromEndPx = null
      userDraggedTopPx = null
      ensureButtonVisible(activity)
      Toast.makeText(activity, "تم إعادة الأيقونة لمكانها التلقائي", Toast.LENGTH_SHORT).show()
      true
    }
  }

  /**
   * Opens a sleek Facebook Dark Mode (#1C1E21) bottom sheet allowing the user to pick
   * exact video quality or audio format before immediately capturing & downloading.
   */
  private fun openQualityPickerSheet(activity: Activity) {
    if (activity.isFinishing || activity.isDestroyed) return
    runCatching { pickerDialogRef?.get()?.dismiss() }

    val dm = activity.resources.displayMetrics
    fun dp(v: Float): Int = (v * dm.density).toInt()

    val dialog = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar)
    pickerDialogRef = WeakReference(dialog)

    val root =
      FrameLayout(activity).apply {
        setBackgroundColor(Color.argb(140, 0, 0, 0))
        setOnClickListener { dialog.dismiss() }
      }

    val sheet =
      LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(dp(18f), dp(10f), dp(18f), dp(24f))
        background =
          GradientDrawable().apply {
            setColor(Color.parseColor("#1C1E21"))
            cornerRadii =
              floatArrayOf(
                dp(22f).toFloat(), dp(22f).toFloat(),
                dp(22f).toFloat(), dp(22f).toFloat(),
                0f, 0f,
                0f, 0f,
              )
          }
        isClickable = true
        isFocusable = true
      }

    // Drag handle bar
    sheet.addView(
      View(activity).apply {
        background =
          GradientDrawable().apply {
            setColor(Color.parseColor("#4E4F50"))
            cornerRadius = dp(99f).toFloat()
          }
        layoutParams =
          LinearLayout.LayoutParams(dp(40f), dp(4f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(14f)
          }
      },
    )

    // Header title
    sheet.addView(
      TextView(activity).apply {
        text = "تحميل الفيديو — Grabber"
        setTextColor(Color.parseColor("#E4E6EB"))
        textSize = 18f
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        gravity = Gravity.START
        layoutParams =
          LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
          ).apply {
            bottomMargin = dp(4f)
          }
      },
    )

    sheet.addView(
      TextView(activity).apply {
        text = "اختر الصيغة والجودة ليبدأ التحميل فوراً"
        setTextColor(Color.parseColor("#B0B3B8"))
        textSize = 13f
        gravity = Gravity.START
        layoutParams =
          LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
          ).apply {
            bottomMargin = dp(12f)
          }
      },
    )

    QUALITY_CHOICES.forEachIndexed { idx, choice ->
      if (idx > 0) {
        sheet.addView(
          View(activity).apply {
            setBackgroundColor(Color.parseColor("#2F3134"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
          },
        )
      }

      val row =
        LinearLayout(activity).apply {
          orientation = LinearLayout.HORIZONTAL
          gravity = Gravity.CENTER_VERTICAL
          minimumHeight = dp(52f)
          setPadding(dp(4f), dp(10f), dp(4f), dp(10f))
          isClickable = true
          isFocusable = true
          background =
            GradientDrawable().apply {
              setColor(Color.TRANSPARENT)
              cornerRadius = dp(12f).toFloat()
            }

          addView(
            ImageView(activity).apply {
              setImageDrawable(
                if (choice.isAudio) createWhiteAudioNoteDrawable(dm.density)
                else createWhiteOutlinedDownloadDrawable(dm.density),
              )
              layoutParams =
                LinearLayout.LayoutParams(dp(22f), dp(22f)).apply {
                  marginEnd = dp(14f)
                }
            },
          )

          addView(
            TextView(activity).apply {
              text = choice.labelAr
              setTextColor(Color.parseColor("#E4E6EB"))
              textSize = 15.5f
              typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
              layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            },
          )

          if (choice.badge != null) {
            addView(
              TextView(activity).apply {
                text = choice.badge
                setTextColor(Color.parseColor("#E4E6EB"))
                textSize = 11.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
                background =
                  GradientDrawable().apply {
                    setColor(Color.parseColor("#3A3B3C"))
                    cornerRadius = dp(999f).toFloat()
                  }
              },
            )
          }

          setOnClickListener {
            dialog.dismiss()
            startImmediateDownloadFlow(activity, choice)
          }
        }
      sheet.addView(row)
    }

    val sheetLp =
      FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.WRAP_CONTENT,
        Gravity.BOTTOM,
      )
    root.addView(sheet, sheetLp)

    dialog.setContentView(root)
    dialog.window?.apply {
      setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
      setBackgroundDrawableResource(android.R.color.transparent)
      setGravity(Gravity.BOTTOM)
    }
    dialog.setOnDismissListener {
      pickerDialogRef = null
      mainHandler.postDelayed({ ensureButtonVisible(activity) }, 80L)
    }

    hideOverlay(activity)
    runCatching { dialog.show() }.onFailure { err ->
      XposedBridge.log("$TAG: Failed to show quality picker dialog: ${err.message}")
      startImmediateDownloadFlow(activity, DEFAULT_CHOICE)
    }
  }

  private fun startImmediateDownloadFlow(activity: Activity, choice: DownloadChoice) {
    val cfg = activeConfig
    pendingChoice = choice
    awaitingAutoCaptureUntilMs = SystemClock.uptimeMillis() + CAPTURE_WINDOW_MS
    ensureClipboardListener(activity)

    // 1. If a Share/Options sheet is already open with "Copy link", click it immediately
    if (scanAllWindowsForCopyLink(activity)) {
      return
    }

    // 2. Otherwise click Facebook's Share icon and burst-poll for "Copy link"
    for (decor in allCandidateDecors(activity)) {
      val shareAnchor =
        findBestMatchingView(decor, cfg.shareLabels, cfg.excludeLabels, decor.width, decor.height)
      if (shareAnchor != null && shareAnchor.isShown) {
        pendingSheetDismiss = true
        clickSelfOrParent(shareAnchor)
        // Fast burst polling so Copy link is tapped the millisecond the sheet renders
        for (delay in COPY_LINK_POLL_DELAYS_MS) {
          mainHandler.postDelayed({
            if (isAwaitingCapture()) {
              scanAllWindowsForCopyLink(activity)
            }
          }, delay)
        }
        return
      }
    }

    // 3. Fallback: if a link was captured very recently, dispatch immediately
    val cached = lastCapturedUrl
    val isFresh = SystemClock.uptimeMillis() - lastCapturedAtMs <= RECENT_URL_TTL_MS
    if (cached != null && isFresh) {
      awaitingAutoCaptureUntilMs = 0L
      pendingChoice = null
      dispatchToGrabber(activity, cached, choice)
      return
    }

    Toast.makeText(
      activity,
      "اضغط (مشاركة ← نسخ الرابط) ليبدأ تحميل (${choice.labelAr}) فوراً",
      Toast.LENGTH_SHORT,
    ).show()
  }

  private fun scanAllWindowsForCopyLink(activity: Activity): Boolean {
    val cfg = activeConfig
    for (decor in allCandidateDecors(activity)) {
      val copyNode =
        findBestMatchingView(decor, cfg.copyLabels, emptyList(), decor.width, decor.height)
      if (copyNode != null && copyNode.isShown) {
        pendingSheetDismiss = true
        runCatching { clickSelfOrParent(copyNode) }
        return true
      }
    }
    return false
  }

  private fun dispatchToGrabber(context: Context, url: String, choice: DownloadChoice) {
    val now = SystemClock.uptimeMillis()
    val dedupKey = "$url|${choice.mode}|${choice.videoQuality}|${choice.audioFormat}"
    if (dedupKey == lastDispatchedKey && now - lastDispatchedAtMs < 2500L) {
      return
    }
    lastDispatchedKey = dedupKey
    lastDispatchedAtMs = now

    mainHandler.post {
      val sent =
        runCatching {
          val broadcast =
            Intent(ACTION_HOOK_DOWNLOAD).apply {
              component = ComponentName(GRABBER_PACKAGE, GRABBER_RECEIVER_CLASS)
              setPackage(GRABBER_PACKAGE)
              addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND)
              putExtra(EXTRA_URL, url)
              putExtra(EXTRA_MODE, choice.mode)
              putExtra(EXTRA_QUALITY, choice.videoQuality)
              putExtra(EXTRA_AUDIO_FORMAT, choice.audioFormat)
            }
          context.sendBroadcast(broadcast)
          Toast.makeText(context, "جاري تحميل (${choice.labelAr}) عبر Grabber…", Toast.LENGTH_SHORT).show()
          true
        }.getOrDefault(false)

      if (!sent) {
        runCatching {
          val shareFallback =
            Intent(Intent.ACTION_SEND).apply {
              type = "text/plain"
              setPackage(GRABBER_PACKAGE)
              putExtra(Intent.EXTRA_TEXT, url)
              putExtra(EXTRA_MODE, choice.mode)
              putExtra(EXTRA_QUALITY, choice.videoQuality)
              putExtra(EXTRA_AUDIO_FORMAT, choice.audioFormat)
              addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            }
          context.startActivity(shareFallback)
        }
      }
    }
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

  private fun showActiveToastOnce(activity: Activity) {
    if (hasShownActiveToast) return
    hasShownActiveToast = true
    runCatching {
      Toast.makeText(activity, "✓ Grabber جاهز داخل شريط فيسبوك", Toast.LENGTH_SHORT).show()
    }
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
        buttonLabel = obj.optString("button_label", DEFAULT_CONFIG.buttonLabel).ifBlank { DEFAULT_CONFIG.buttonLabel },
        shareLabels = readList("share_labels", DEFAULT_CONFIG.shareLabels),
        saveLabels = readList("save_labels", DEFAULT_CONFIG.saveLabels),
        likeLabels = readList("like_labels", DEFAULT_CONFIG.likeLabels),
        copyLabels = readList("copy_labels", DEFAULT_CONFIG.copyLabels),
        excludeLabels = readList("exclude_labels", DEFAULT_CONFIG.excludeLabels),
        fallbackRightMarginDp =
          obj.optInt("fallback_right_margin_dp", DEFAULT_CONFIG.fallbackRightMarginDp).coerceIn(48, 180),
        fallbackTopExtraDp =
          obj.optInt("fallback_top_extra_dp", DEFAULT_CONFIG.fallbackTopExtraDp).coerceIn(0, 64),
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

  private fun findRightColumnIcon(
    root: View,
    keywords: List<String>,
    excludes: List<String>,
    screenW: Int,
    screenH: Int,
  ): View? {
    var bestExact: View? = null
    var bestPartial: View? = null
    val loc = IntArray(2)

    fun visit(node: View) {
      if (bestExact != null || node.tag == BUTTON_TAG || node.visibility != View.VISIBLE) return

      val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
      if (desc.isNotEmpty() && excludes.none { desc.contains(it) }) {
        val reasonableSize =
          node.width in 1..(screenW * 0.35f).toInt() && node.height in 1..(screenH * 0.2f).toInt()
        if (reasonableSize) {
          node.getLocationOnScreen(loc)
          val centerX = loc[0] + node.width / 2
          val centerY = loc[1] + node.height / 2
          val inRightColumn = centerX > screenW * 0.72f && centerY in (screenH * 0.22f).toInt()..(screenH * 0.92f).toInt()
          if (inRightColumn) {
            if (keywords.any { desc == it || desc == "$it button" }) {
              bestExact = node
              return
            }
            if (bestPartial == null && keywords.any { desc.startsWith("$it ") || desc.startsWith("$it,") || desc.contains(it) }) {
              bestPartial = node
            }
          }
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

  private fun createWhiteOutlinedDownloadDrawable(density: Float): ShapeDrawable {
    return ShapeDrawable(
      object : Shape() {
        override fun draw(canvas: Canvas, paint: Paint) {
          val w = width
          val h = height
          paint.color = Color.WHITE
          paint.isAntiAlias = true
          paint.style = Paint.Style.STROKE
          paint.strokeWidth = (2.15f * density).coerceAtLeast(3.5f)
          paint.strokeCap = Paint.Cap.ROUND
          paint.strokeJoin = Paint.Join.ROUND
          paint.setShadowLayer(3.5f * density, 0f, 1.0f * density, Color.argb(175, 0, 0, 0))

          // Clean downward arrow matching Facebook Reels icon stroke weight
          val shaft =
            Path().apply {
              moveTo(w * 0.50f, h * 0.14f)
              lineTo(w * 0.50f, h * 0.64f)
              moveTo(w * 0.28f, h * 0.44f)
              lineTo(w * 0.50f, h * 0.66f)
              lineTo(w * 0.72f, h * 0.44f)
            }
          canvas.drawPath(shaft, paint)

          // Minimal open bottom tray
          val tray =
            Path().apply {
              moveTo(w * 0.18f, h * 0.64f)
              lineTo(w * 0.18f, h * 0.80f)
              quadTo(w * 0.18f, h * 0.85f, w * 0.24f, h * 0.85f)
              lineTo(w * 0.76f, h * 0.85f)
              quadTo(w * 0.82f, h * 0.85f, w * 0.82f, h * 0.80f)
              lineTo(w * 0.82f, h * 0.64f)
            }
          canvas.drawPath(tray, paint)
        }
      },
    )
  }

  private fun createWhiteAudioNoteDrawable(density: Float): ShapeDrawable {
    return ShapeDrawable(
      object : Shape() {
        override fun draw(canvas: Canvas, paint: Paint) {
          val w = width
          val h = height
          paint.color = Color.WHITE
          paint.isAntiAlias = true
          paint.style = Paint.Style.STROKE
          paint.strokeWidth = (2.0f * density).coerceAtLeast(3.0f)
          paint.strokeCap = Paint.Cap.ROUND
          paint.strokeJoin = Paint.Join.ROUND

          val note =
            Path().apply {
              moveTo(w * 0.36f, h * 0.74f)
              lineTo(w * 0.36f, h * 0.24f)
              lineTo(w * 0.78f, h * 0.16f)
              lineTo(w * 0.78f, h * 0.64f)
            }
          canvas.drawPath(note, paint)
          canvas.drawCircle(w * 0.28f, h * 0.76f, w * 0.10f, paint)
          canvas.drawCircle(w * 0.70f, h * 0.66f, w * 0.10f, paint)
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
    private const val EXTRA_MODE = "extra_mode"
    private const val EXTRA_QUALITY = "extra_quality"
    private const val EXTRA_AUDIO_FORMAT = "extra_audio_format"
    private const val BUTTON_TAG = "grabber_lsposed_download_btn"
    private const val WATCHDOG_INTERVAL_MS = 650L
    private const val CAPTURE_WINDOW_MS = 8000L
    private const val RECENT_URL_TTL_MS = 45_000L
    private const val CONFIG_REFRESH_TTL_MS = 30_000L

    private val COPY_LINK_POLL_DELAYS_MS = longArrayOf(80L, 180L, 300L, 450L, 650L, 900L, 1250L, 1650L)
    private val URL_REGEX = Regex("""https?://[^\s<>"'()\[\]{}]+""", RegexOption.IGNORE_CASE)

    private val DEFAULT_CHOICE =
      DownloadChoice("أعلى جودة (4K / الأصلي)", "الأفضل", "VIDEO", "BEST_4K", "BEST", isAudio = false)

    private val QUALITY_CHOICES =
      listOf(
        DEFAULT_CHOICE,
        DownloadChoice("Full HD (1080p MP4)", null, "VIDEO", "FHD_1080", "BEST", isAudio = false),
        DownloadChoice("HD (720p MP4)", null, "VIDEO", "HD_720", "BEST", isAudio = false),
        DownloadChoice("صوت فقط (MP3)", null, "AUDIO", "BEST_4K", "MP3", isAudio = true),
        DownloadChoice("الصوت الأصلي (أعلى جودة)", null, "AUDIO", "BEST_4K", "BEST", isAudio = true),
      )

    private val DEFAULT_CONFIG =
      HookConfig(
        version = 4,
        buttonLabel = "تحميل",
        shareLabels = listOf("share", "مشاركة", "إرسال", "send"),
        saveLabels = listOf("save", "saved", "bookmark", "حفظ", "تم الحفظ"),
        likeLabels = listOf("like", "likes", "أعجبني", "إعجاب"),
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
        fallbackRightMarginDp = 104,
        fallbackTopExtraDp = 8,
      )
  }
}
