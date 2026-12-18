package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File

data class SavedMediaEntry(
  val uri: Uri,
  val displayName: String,
  val relativeFolder: String,
  val mimeType: String,
)

/**
 * Saves finished files into MediaStore (Movies/Grabber, Music/Grabber, Pictures/Grabber)
 * using RELATIVE_PATH and IS_PENDING on API 29+.
 */
object MediaStoreSaver {
  private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "flv", "3gp", "ts")
  private val AUDIO_EXTS = setOf("m4a", "mp3", "opus", "ogg", "flac", "wav", "aac", "oga")
  private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "avif")

  fun saveFile(
    context: Context,
    sourceFile: File,
    preferAudio: Boolean,
  ): SavedMediaEntry {
    val ext = sourceFile.extension.lowercase()
    val isAudio = preferAudio || ext in AUDIO_EXTS
    val isImage = !isAudio && ext in IMAGE_EXTS
    val isVideo = !isAudio && !isImage

    val collection: Uri
    val relativeFolder: String
    val mimeType: String

    when {
      isImage -> {
        collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        relativeFolder = "${Environment.DIRECTORY_PICTURES}/Grabber"
        mimeType = guessMime(ext, "image/jpeg")
      }
      isAudio -> {
        collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        relativeFolder = "${Environment.DIRECTORY_MUSIC}/Grabber"
        mimeType =
          when (ext) {
            "opus" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "webm" -> "audio/webm"
            else -> guessMime(ext, "audio/mpeg")
          }
      }
      isVideo -> {
        collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        relativeFolder = "${Environment.DIRECTORY_MOVIES}/Grabber"
        mimeType = guessMime(ext, "video/mp4")
      }
      else -> error("Unsupported media type")
    }

    val displayName = sourceFile.name
    val values =
      ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
        put(MediaStore.MediaColumns.RELATIVE_PATH, relativeFolder)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
      }

    val resolver = context.contentResolver
    val itemUri = resolver.insert(collection, values) ?: error("تعذّر إنشاء ملف في MediaStore")

    try {
      resolver.openOutputStream(itemUri)?.use { out ->
        sourceFile.inputStream().use { input -> input.copyTo(out) }
      } ?: error("تعذّر فتح مسار الكتابة في MediaStore")

      val publishValues = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
      resolver.update(itemUri, publishValues, null, null)
    } catch (t: Throwable) {
      runCatching { resolver.delete(itemUri, null, null) }
      throw t
    }

    return SavedMediaEntry(
      uri = itemUri,
      displayName = displayName,
      relativeFolder = relativeFolder,
      mimeType = mimeType,
    )
  }

  private fun guessMime(ext: String, fallback: String): String {
    if (ext.isBlank()) return fallback
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: fallback
  }
}
