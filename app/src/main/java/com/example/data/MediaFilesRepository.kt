package com.example.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.text.format.Formatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class SavedMediaKind { VIDEO, AUDIO, IMAGE }

data class SavedMediaFile(
  val id: Long,
  val name: String,
  val uri: Uri,
  val mimeType: String,
  val sizeBytes: Long,
  val dateAddedSec: Long,
  val relativePath: String,
  val kind: SavedMediaKind,
) {
  fun formattedSize(context: Context): String = Formatter.formatShortFileSize(context, sizeBytes)
}

object MediaFilesRepository {
  suspend fun loadGrabberFiles(context: Context): List<SavedMediaFile> =
    withContext(Dispatchers.IO) {
      val results = mutableListOf<SavedMediaFile>()
      results +=
        queryCollection(
          context = context,
          collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
          kind = SavedMediaKind.VIDEO,
          defaultMime = "video/mp4",
        )
      results +=
        queryCollection(
          context = context,
          collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
          kind = SavedMediaKind.AUDIO,
          defaultMime = "audio/mpeg",
        )
      results +=
        queryCollection(
          context = context,
          collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
          kind = SavedMediaKind.IMAGE,
          defaultMime = "image/jpeg",
        )
      results.sortedByDescending { it.dateAddedSec }
    }

  suspend fun deleteMediaFile(context: Context, uri: Uri): Boolean =
    withContext(Dispatchers.IO) {
      runCatching {
        context.contentResolver.delete(uri, null, null) > 0
      }.getOrDefault(false)
    }

  private fun queryCollection(
    context: Context,
    collection: Uri,
    kind: SavedMediaKind,
    defaultMime: String,
  ): List<SavedMediaFile> {
    val projection =
      arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.MIME_TYPE,
        MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.RELATIVE_PATH,
      )
    val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
    val selectionArgs = arrayOf("%Grabber%")
    val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"
    val items = mutableListOf<SavedMediaFile>()

    runCatching {
      context.contentResolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
        val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
        val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
        val pathCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)

        while (cursor.moveToNext()) {
          val id = cursor.getLong(idCol)
          val name = cursor.getString(nameCol) ?: "Grabber file"
          val mime = cursor.getString(mimeCol) ?: defaultMime
          val size = cursor.getLong(sizeCol)
          val date = cursor.getLong(dateCol)
          val path = cursor.getString(pathCol) ?: "Grabber"
          val uri = ContentUris.withAppendedId(collection, id)
          items.add(
            SavedMediaFile(
              id = id,
              name = name,
              uri = uri,
              mimeType = mime,
              sizeBytes = size,
              dateAddedSec = date,
              relativePath = path.trimEnd('/'),
              kind = kind,
            ),
          )
        }
      }
    }
    return items
  }
}
