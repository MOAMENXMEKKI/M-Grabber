package com.example.service

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import com.example.data.UpdateManager

/**
 * Read-only exported provider exposing only non-sensitive declarative JSON rules
 * (TalkBack button labels and numeric screen offsets) to the Grabber LSPosed hook,
 * and recording a harmless "ping" heartbeat so Grabber's Settings screen can show
 * whether the LSPosed module actually loaded inside Facebook.
 */
class HookConfigProvider : ContentProvider() {
  override fun onCreate(): Boolean = true

  override fun query(
    uri: Uri,
    projection: Array<out String>?,
    selection: String?,
    selectionArgs: Array<out String>?,
    sortOrder: String?,
  ): Cursor? {
    val ctx = context ?: return null
    val json = UpdateManager.getCachedHookConfigJson(ctx) ?: return null
    val cursor = MatrixCursor(arrayOf("config_json"))
    cursor.addRow(arrayOf(json))
    return cursor
  }

  override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
    val ctx = context ?: return null
    if (method == "ping") {
      val allowed = arg == "com.facebook.katana" || arg == "com.facebook.lite"
      if (allowed) {
        val status = extras?.getString("status")?.take(80).orEmpty()
        recordHookHeartbeat(ctx, arg, status)
        return Bundle().apply { putBoolean("ok", true) }
      }
    }
    return null
  }

  override fun getType(uri: Uri): String = "application/json"

  override fun insert(uri: Uri, values: ContentValues?): Uri? = null

  override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

  override fun update(
    uri: Uri,
    values: ContentValues?,
    selection: String?,
    selectionArgs: Array<out String>?,
  ): Int = 0

  companion object {
    private const val PREFS_NAME = "lsposed_heartbeat"
    private const val KEY_LAST_TIME = "last_time_ms"
    private const val KEY_LAST_PKG = "last_pkg"
    private const val KEY_LAST_STATUS = "last_status"

    fun recordHookHeartbeat(context: Context, pkg: String, status: String) {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putLong(KEY_LAST_TIME, System.currentTimeMillis())
        .putString(KEY_LAST_PKG, pkg)
        .putString(KEY_LAST_STATUS, status)
        .apply()
    }

    fun readHeartbeatLabel(context: Context): Pair<Boolean, String> {
      val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      val ts = prefs.getLong(KEY_LAST_TIME, 0L)
      if (ts <= 0L) {
        return false to "لم يُسجّل دخول الإضافة لفيسبوك بعد (تأكد من تفعيل LSPosed ثم Force Stop لفيسبوك)"
      }
      val status = prefs.getString(KEY_LAST_STATUS, "").orEmpty()
      val ageSec = ((System.currentTimeMillis() - ts) / 1000L).coerceAtLeast(0L)
      val ageText =
        when {
          ageSec < 60L -> "منذ ${ageSec}ث"
          ageSec < 3600L -> "منذ ${ageSec / 60L}د"
          else -> "منذ ${ageSec / 3600L}س"
        }
      return true to "الإضافة متصلة بفيسبوك ($ageText) — $status"
    }
  }
}
