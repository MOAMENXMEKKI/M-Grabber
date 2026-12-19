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
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowInsets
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
 * Hardened for Facebook 590.x + Android 17 (OnePlus OxygenOS):
 * - Hooks Instrumentation.callActivityOnResume/OnPause + Activity.onWindowFocusChanged + Dialog.show/onStart/dismiss
 *   so the Grabber button stays attached to the topmost visible window (including Reels/Video modal dialogs).
 * - Fetches declarative UI anchor rules (labels & offsets only — no executable code) from Grabber's
 *   exported read-only HookConfigProvider so label changes update automatically.
 * - Uses high Z-order + lightweight heartbeat to prevent Litho/Bloks view trees from covering/removing the button.
 */
class FacebookGrabberHook : IXposedHookLoadPackage {

  private data class HookConfig(
    val version: Int,
    val shareLabels: List<String>,
    val anchorLabels: List<String>,
    val copyLabels: List<String>,
    val topBarExclude: List<String>,
    val buttonSizeDp: Int,
    val fallbackRightMarginDp: Int,
    val fallbackTopExtraDp: Int,
  )

  private val mainHandler = Handler(Looper.getMainLooper())
  private val layoutListeners = WeakHashMap<ViewGroup, ViewTreeObserver.OnGlobalLayoutListener>()
  private val injectedButtons = WeakHashMap<ViewGroup, ImageButton>()
  private val lastScanTimeMs = WeakHashMap<ViewGroup, Long>()
  private val activeDialogs = LinkedHashSet<WeakReference<Dialog>>()
  private val lastLoggedDecorKey = WeakHashMap<ViewGroup, String>()

  @Volatile private var currentActivityRef: WeakReference<Activity>? = null
  @Volatile private var lastCapturedUrl: String? = null
  @Volatile private var lastCapturedAtMs: Long = 0L
  @Volatile private var awaitingAutoCaptureUntilMs: Long = 0L
  @Volatile private var pendingSheetDismiss = false
  @Volatile private var lastConfigFetchMs: Long = 0L
  @Volatile private var userDraggedX: Int? = null
  @Volatile private var userDraggedY: Int? = null
  @Volatile private var activeConfig: HookConfig = DEFAULT_CONFIG

  private val watchdogRunnable =
    object : Runnable {
      override fun run() {
        val activity = currentActivityRef?.get()
        if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
          refreshOverlayOnTopWindow(activity)
          mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
        }
      }
    }

  override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
    if (lpparam.packageName != PKG_FACEBOOK && lpparam.packageName != PKG_FACEBOOK_LITE) return
    // Only attach UI hooks in the main app process, avoiding :fbns / :video / :browser subprocesses
    if (lpparam.processName != lpparam.packageName) {
      XposedBridge.log("$TAG: Skipping subprocess ${lpparam.processName}")
      return
    }
    XposedBridge.log("$TAG: Loaded inside ${lpparam.packageName} (process=${lpparam.processName})")

    hookClipboard()
    hookStartActivityIntents()
    hookInstrumentationLifecycle()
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
    }.onFailure {
      XposedBridge.log("$TAG: Instrumentation lifecycle hook failed: ${it.message}, falling back to Activity")
      hookActivityLifecycleFallback()
    }
  }

  private fun hookActivityLifecycleFallback() {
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
    }.onFailure { XposedBridge.log("$TAG: Activity fallback lifecycle hook failed: ${it.message}") }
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
              mainHandler.postDelayed({ refreshOverlayOnTopWindow(activity) }, 180L)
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
          registerDialog(dialog)
          val activity = currentActivityRef?.get() ?: return
          mainHandler.postDelayed({
            if (isAwaitingCapture()) {
              scanAllWindowsForCopyLink(activity)
            }
            refreshOverlayOnTopWindow(activity)
          }, 220L)
        }
      }

    runCatching {
      XposedHelpers.findAndHookMethod(Dialog::class.java, "onStart", onDialogVisible)
    }.onFailure { XposedBridge.log("$TAG: Dialog.onStart hook failed: ${it.message}") }

    runCatching {
      XposedHelpers.findAndHookMethod(Dialog::class.java, "show", onDialogVisible)
    }.onFailure { XposedBridge.log("$TAG: Dialog.show hook failed: ${it.message}") }

    runCatching {
      XposedHelpers.findAndHookMethod(
        Dialog::class.java,
        "dismiss",
        object : XC_MethodHook() {
          override fun afterHookedMethod(param: MethodHookParam) {
            val dialog = param.thisObject as? Dialog ?: return
            unregisterDialog(dialog)
            currentActivityRef?.get()?.let { activity ->
              mainHandler.postDelayed({ refreshOverlayOnTopWindow(activity) }, 160L)
            }
          }
        },
      )
    }.onFailure { XposedBridge.log("$TAG: Dialog.dismiss hook failed: ${it.message}") }
  }

  private fun onHostActivityResumed(activity: Activity) {
    currentActivityRef = WeakReference(activity)
    maybeRefreshRemoteConfig(activity)
    XposedBridge.log("$TAG: Resumed ${activity.javaClass.name}")
    (activity.window?.decorView as? ViewGroup)?.let { decor -> attachDecorObserver(activity, decor) }
    mainHandler.removeCallbacks(watchdogRunnable)
    mainHandler.postDelayed({ refreshOverlayOnTopWindow(activity) }, 220L)
    mainHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
  }

  private fun onHostActivityPaused(activity: Activity) {
    (activity.window?.decorView as? ViewGroup)?.let { decor -> detachDecorObserver(decor) }
    if (currentActivityRef?.get() === activity) {
      mainHandler.removeCallbacks(watchdogRunnable)
    }
  }

  private fun registerDialog(dialog: Dialog) {
    cleanupDeadDialogs()
    if (activeDialogs.none { it.get() === dialog }) {
      activeDialogs.add(WeakReference(dialog))
    }
    val activity = currentActivityRef?.get()
    val decor = dialog.window?.decorView as? ViewGroup
    if (activity != null && decor != null) {
      attachDecorObserver(activity, decor)
    }
  }

  private fun unregisterDialog(dialog: Dialog) {
    val iter = activeDialogs.iterator()
    while (iter.hasNext()) {
      val d = iter.next().get()
      if (d == null || d === dialog) {
        (d?.window?.decorView as? ViewGroup)?.let { decor ->
          detachDecorObserver(decor)
          injectedButtons.remove(decor)?.let { (it.parent as? ViewGroup)?.removeView(it) }
        }
        iter.remove()
      }
    }
  }

  private fun cleanupDeadDialogs() {
    val iter = activeDialogs.iterator()
    while (iter.hasNext()) {
      val d = iter.next().get()
      if (d == null || !d.isShowing) {
        iter.remove()
      }
    }
  }

  private fun pickTopWindow(activity: Activity): Window? {
    cleanupDeadDialogs()
    val dialogs = activeDialogs.mapNotNull { it.get() }.asReversed()
    for (dialog in dialogs) {
      val win = dialog.window ?: continue
      val decor = win.decorView as? ViewGroup ?: continue
      if (dialog.isShowing && decor.isShown && decor.width >= 200 && decor.height >= 200) {
        val attrs = win.attributes
        // Skip tiny popups/toasts/tooltips that are narrower than 65% of the screen
        val screenW = activity.resources.displayMetrics.widthPixels
        if (decor.width >= screenW * 0.65f && attrs != null) {
          return win
        }
      }
    }
    return activity.window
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

  private fun attachDecorObserver(activity: Activity, decor: ViewGroup) {
    if (layoutListeners.containsKey(decor)) return

    val listener =
      ViewTreeObserver.OnGlobalLayoutListener {
        val now = SystemClock.uptimeMillis()
        val last = lastScanTimeMs[decor] ?: 0L
        if (now - last < SCAN_THROTTLE_MS) return@OnGlobalLayoutListener
        lastScanTimeMs[decor] = now
        mainHandler.post { refreshOverlayOnTopWindow(activity) }
      }
    layoutListeners[decor] = listener
    runCatching { decor.viewTreeObserver?.addOnGlobalLayoutListener(listener) }
  }

  private fun detachDecorObserver(decor: ViewGroup) {
    val listener = layoutListeners.remove(decor)
    if (listener != null) {
      runCatching { decor.viewTreeObserver?.removeOnGlobalLayoutListener(listener) }
    }
    lastScanTimeMs.remove(decor)
  }

  private fun refreshOverlayOnTopWindow(activity: Activity) {
    if (activity.isFinishing || activity.isDestroyed) return

    if (isAwaitingCapture()) {
      if (scanAllWindowsForCopyLink(activity)) return
    }

    val topWindow = pickTopWindow(activity) ?: return
    val topDecor = topWindow.decorView as? ViewGroup ?: return
    if (topDecor.width <= 0 || topDecor.height <= 0) {
      mainHandler.postDelayed({ refreshOverlayOnTopWindow(activity) }, 250L)
      return
    }

    // Hide duplicate buttons on covered windows so only the active topmost window displays it
    val iterator = injectedButtons.entries.iterator()
    while (iterator.hasNext()) {
      val (decor, btn) = iterator.next()
      if (decor !== topDecor) {
        btn.visibility = View.GONE
      }
    }

    attachDecorObserver(activity, topDecor)
    updateOverlayButton(activity, topDecor)
  }

  private fun scanAllWindowsForCopyLink(activity: Activity): Boolean {
    val cfg = activeConfig
    for (decor in allCandidateDecors(activity)) {
      val copyNode = findBestMatchingView(decor, cfg.copyLabels, emptyList(), decor.width, decor.height)
      if (copyNode != null && copyNode.isShown) {
        XposedBridge.log("$TAG: Found copy-link node: desc='${copyNode.contentDescription}' text='${(copyNode as? TextView)?.text}'")
        pendingSheetDismiss = true
        runCatching { clickSelfOrParent(copyNode) }
        return true
      }
    }
    return false
  }

  private fun updateOverlayButton(activity: Activity, decor: ViewGroup) {
    if (activity.isFinishing || activity.isDestroyed) return
    val cfg = activeConfig
    val dm = activity.resources.displayMetrics
    val btnSizePx = (cfg.buttonSizeDp * dm.density).toInt().coerceIn((32 * dm.density).toInt(), (52 * dm.density).toInt())
    val marginPx = (10f * dm.density).toInt()
    val safeTop = getSafeTopInset(activity, decor) + (cfg.fallbackTopExtraDp * dm.density).toInt()

    val button = ensureButton(activity, decor, btnSizePx) ?: return
    val lp = button.layoutParams as? FrameLayout.LayoutParams ?: return
    lp.width = btnSizePx
    lp.height = btnSizePx

    val draggedX = userDraggedX
    val draggedY = userDraggedY
    val anchor =
      if (draggedX == null || draggedY == null) {
        findBestMatchingView(decor, cfg.anchorLabels, cfg.topBarExclude, decor.width, decor.height)
      } else {
        null
      }

    if (draggedX != null && draggedY != null) {
      lp.gravity = Gravity.TOP or Gravity.START
      lp.leftMargin = draggedX.coerceIn(marginPx, (decor.width - btnSizePx - marginPx).coerceAtLeast(marginPx))
      lp.topMargin = draggedY.coerceIn(safeTop, (decor.height - btnSizePx - marginPx * 5).coerceAtLeast(safeTop))
      lp.rightMargin = 0
    } else if (anchor != null && anchor.isShown && anchor.width > 0 && anchor.height > 0) {
      val anchorLoc = IntArray(2)
      val decorLoc = IntArray(2)
      anchor.getLocationOnScreen(anchorLoc)
      decor.getLocationOnScreen(decorLoc)

      val relX = anchorLoc[0] - decorLoc[0]
      val relY = anchorLoc[1] - decorLoc[1]
      val isOnRightHalf = relX + anchor.width / 2 > decor.width / 2

      val targetX =
        if (relY > decor.height * 0.35f) {
          // Reels/Video right-side vertical column: align cleanly above the anchor icon
          if (isOnRightHalf) relX + (anchor.width - btnSizePx) / 2 else relX + anchor.width + marginPx / 2
        } else {
          // Top toolbar: tuck cleanly to the inner side of the anchor icon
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
      lp.topMargin = targetY.coerceIn(safeTop, (decor.height - btnSizePx - marginPx * 5).coerceAtLeast(safeTop))
      lp.rightMargin = 0
    } else {
      // Clean fallback matching Facebook 590.x Reels top bar: sits left of Search & '...' icons
      lp.gravity = Gravity.TOP or Gravity.END
      lp.rightMargin = (cfg.fallbackRightMarginDp * dm.density).toInt()
      lp.topMargin = safeTop
      lp.leftMargin = 0
    }

    button.layoutParams = lp
    button.visibility = View.VISIBLE
    button.alpha = 1f
    button.elevation = 999f
    button.translationZ = 999f
    button.bringToFront()

    val logKey = "${decor.javaClass.simpleName}_${decor.width}x${decor.height}_${anchor != null}_${lp.leftMargin}_${lp.rightMargin}_${lp.topMargin}"
    if (lastLoggedDecorKey[decor] != logKey) {
      lastLoggedDecorKey[decor] = logKey
      val anchorDesc = anchor?.contentDescription?.toString()?.take(32) ?: "none(fallback)"
      XposedBridge.log(
        "$TAG: Button visible on ${activity.javaClass.simpleName}/${decor.javaClass.simpleName} " +
          "(${decor.width}x${decor.height}) anchor='$anchorDesc' pos=(L=${lp.leftMargin},R=${lp.rightMargin},T=${lp.topMargin})",
      )
    }
  }

  private fun ensureButton(activity: Activity, decor: ViewGroup, sizePx: Int): ImageButton? {
    injectedButtons[decor]?.let { existing ->
      if (existing.parent === decor) return existing
      (existing.parent as? ViewGroup)?.removeView(existing)
    }

    val dm = activity.resources.displayMetrics
    val btn =
      ImageButton(activity).apply {
        tag = BUTTON_TAG
        contentDescription = "تحميل عبر Grabber"
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        elevation = 999f
        translationZ = 999f
        isClickable = true
        isFocusable = true
        background =
          GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#FF8D62"), Color.parseColor("#11A99B")),
          ).apply {
            shape = GradientDrawable.OVAL
            setStroke((1.8f * dm.density).toInt(), Color.argb(230, 255, 255, 255))
          }
        setImageDrawable(createDownloadArrowDrawable())
        setPadding(
          (9f * dm.density).toInt(),
          (9f * dm.density).toInt(),
          (9f * dm.density).toInt(),
          (9f * dm.density).toInt(),
        )
        attachDragAndClick(this, activity, decor)
      }

    return runCatching {
      val lp = FrameLayout.LayoutParams(sizePx, sizePx)
      decor.addView(btn, lp)
      injectedButtons[decor] = btn
      btn
    }.onFailure { err ->
      XposedBridge.log("$TAG: Failed to addView to ${decor.javaClass.name}: ${err.message}")
    }.getOrNull()
  }

  private fun attachDragAndClick(btn: ImageButton, activity: Activity, decor: ViewGroup) {
    var downRawX = 0f
    var downRawY = 0f
    var startLeft = 0
    var startTop = 0
    var dragging = false
    val touchSlop = (12f * activity.resources.displayMetrics.density)

    btn.setOnTouchListener { v, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          downRawX = event.rawX
          downRawY = event.rawY
          val loc = IntArray(2)
          val decorLoc = IntArray(2)
          v.getLocationOnScreen(loc)
          decor.getLocationOnScreen(decorLoc)
          startLeft = loc[0] - decorLoc[0]
          startTop = loc[1] - decorLoc[1]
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
            val newX = (startLeft + dx).toInt()
            val newY = (startTop + dy).toInt()
            userDraggedX = newX
            userDraggedY = newY
            val lp = v.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
              lp.gravity = Gravity.TOP or Gravity.START
              lp.leftMargin = newX.coerceIn(0, (decor.width - v.width).coerceAtLeast(0))
              lp.topMargin = newY.coerceIn(0, (decor.height - v.height).coerceAtLeast(0))
              lp.rightMargin = 0
              v.layoutParams = lp
            }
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
      // Long-press resets position back to automatic smart docking
      userDraggedX = null
      userDraggedY = null
      refreshOverlayOnTopWindow(activity)
      Toast.makeText(activity, "تم إعادة الزر لموقعه التلقائي", Toast.LENGTH_SHORT).show()
      true
    }
  }

  private fun onGrabberButtonClicked(activity: Activity) {
    val cfg = activeConfig
    // 1. If a Share/Options bottom sheet is already open with "Copy link", tap it immediately
    if (scanAllWindowsForCopyLink(activity)) {
      awaitingAutoCaptureUntilMs = SystemClock.uptimeMillis() + CAPTURE_WINDOW_MS
      return
    }

    // 2. Look across all visible windows (Activity + Dialogs) for the Share button
    for (decor in allCandidateDecors(activity)) {
      val shareAnchor = findBestMatchingView(decor, cfg.shareLabels, cfg.topBarExclude, decor.width, decor.height)
      if (shareAnchor != null && shareAnchor.isShown) {
        XposedBridge.log("$TAG: Clicking share anchor desc='${shareAnchor.contentDescription}'")
        awaitingAutoCaptureUntilMs = SystemClock.uptimeMillis() + CAPTURE_WINDOW_MS
        pendingSheetDismiss = true
        clickSelfOrParent(shareAnchor)
        mainHandler.postDelayed({
          if (isAwaitingCapture()) scanAllWindowsForCopyLink(activity)
        }, 460L)
        mainHandler.postDelayed({
          if (isAwaitingCapture()) scanAllWindowsForCopyLink(activity)
        }, 950L)
        return
      }
    }

    // 3. Fallback: recent captured link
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
            val parsed = parseConfig(jsonStr)
            if (parsed != null) {
              activeConfig = parsed
              XposedBridge.log("$TAG: Loaded declarative hook config v${parsed.version} from Grabber")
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
        anchorLabels = readList("anchor_labels", DEFAULT_CONFIG.anchorLabels),
        copyLabels = readList("copy_labels", DEFAULT_CONFIG.copyLabels),
        topBarExclude = readList("exclude_labels", DEFAULT_CONFIG.topBarExclude),
        buttonSizeDp = obj.optInt("button_size_dp", DEFAULT_CONFIG.buttonSizeDp).coerceIn(32, 52),
        fallbackRightMarginDp = obj.optInt("fallback_right_margin_dp", DEFAULT_CONFIG.fallbackRightMarginDp).coerceIn(40, 180),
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

      // Guard against matching giant Litho/React row containers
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
    private const val SCAN_THROTTLE_MS = 320L
    private const val WATCHDOG_INTERVAL_MS = 1200L
    private const val CAPTURE_WINDOW_MS = 3000L
    private const val RECENT_URL_TTL_MS = 45_000L
    private const val CONFIG_REFRESH_TTL_MS = 30_000L

    private val URL_REGEX = Regex("""https?://[^\s<>"'()\[\]{}]+""", RegexOption.IGNORE_CASE)

    private val DEFAULT_CONFIG =
      HookConfig(
        version = 2,
        shareLabels = listOf("share", "مشاركة", "إرسال", "send"),
        anchorLabels =
          listOf(
            "share",
            "more options",
            "more",
            "search",
            "مشاركة",
            "خيارات إضافية",
            "المزيد",
            "بحث",
          ),
        copyLabels = listOf("copy link", "نسخ الرابط", "copy url", "نسخ عنوان url", "copy"),
        topBarExclude =
          listOf(
            "add a comment",
            "write a comment",
            "share your thoughts",
            "on your mind",
            "تعليق",
            "بم تفكر",
          ),
        buttonSizeDp = 38,
        fallbackRightMarginDp = 104,
        fallbackTopExtraDp = 8,
      )
  }
}
