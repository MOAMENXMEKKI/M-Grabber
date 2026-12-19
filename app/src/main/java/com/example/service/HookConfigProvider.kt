package com.example.service

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.example.data.UpdateManager

/**
 * Read-only exported provider exposing only non-sensitive declarative JSON rules
 * (TalkBack button labels and numeric screen offsets) to the Grabber LSPosed hook.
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

  override fun getType(uri: Uri): String = "application/json"

  override fun insert(uri: Uri, values: ContentValues?): Uri? = null

  override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

  override fun update(
    uri: Uri,
    values: ContentValues?,
    selection: String?,
    selectionArgs: Array<out String>?,
  ): Int = 0
}
