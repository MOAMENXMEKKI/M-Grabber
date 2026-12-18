package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.DownloadItem
import com.example.data.DownloadMode
import com.example.data.DownloadState
import com.example.data.DownloadStatus
import com.example.engine.FallbackScraper
import com.example.engine.MediaStoreSaver
import com.example.engine.SavedMediaEntry
import com.example.engine.UrlSupport
import com.example.engine.YoutubeDlRunner
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class DownloadService : Service() {
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val semaphore = Semaphore(MAX_PARALLEL_DOWNLOADS)
  private val pendingOrRunning = AtomicInteger(0)
  private val completionNotifCounter = AtomicInteger(1000)
  private val fallbackScraper = FallbackScraper()
  private var wakeLock: PowerManager.WakeLock? = null

  override fun onCreate() {
    super.onCreate()
    createNotificationChannels()
    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Grabber::DownloadWakeLock")
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val downloadId = intent?.getStringExtra(EXTRA_DOWNLOAD_ID)
    startAsForegroundSafely()

    if (downloadId != null) {
      val item = DownloadState.getItem(downloadId)
      if (item != null) {
        launchDownloadJob(item)
      } else {
        maybeStopIfIdle()
      }
    } else {
      maybeStopIfIdle()
    }

    return START_NOT_STICKY
  }

  private fun startAsForegroundSafely() {
    val notification = buildOngoingNotification()
    runCatching {
      ServiceCompat.startForeground(
        this,
        ONGOING_NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
      )
    }.onFailure { err ->
      Log.e(TAG, "Unable to enter foreground", err)
    }
  }

  private fun launchDownloadJob(initialItem: DownloadItem) {
    pendingOrRunning.incrementAndGet()
    acquireWakeLockIfNeeded()
    refreshOngoingNotification()

    serviceScope.launch {
      val workDir = File(cacheDir, "downloads/${initialItem.id}")
      try {
        semaphore.withPermit {
          processSingleDownload(initialItem, workDir)
        }
      } finally {
        runCatching { workDir.deleteRecursively() }
        val remaining = pendingOrRunning.decrementAndGet()
        if (remaining <= 0) {
          releaseWakeLock()
          ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
          stopSelf()
        } else {
          refreshOngoingNotification()
        }
      }
    }
  }

  private fun processSingleDownload(item: DownloadItem, workDir: File) {
    DownloadState.update(item.id) {
      it.copy(
        status = DownloadStatus.RUNNING,
        progress = 0,
        message = "جاري تجهيز التحميل…",
      )
    }
    refreshOngoingNotification()

    val preferAudio =
      item.mode == DownloadMode.AUDIO ||
        (item.mode == DownloadMode.AUTO && UrlSupport.isYouTubeMusic(item.url))

    var finalTitle = item.title
    var producedFiles: List<File> = emptyList()
    var usedFallback = false
    var ytDlpError: String? = null

    try {
      val ytResult =
        YoutubeDlRunner.download(
          context = applicationContext,
          url = item.url,
          mode = item.mode,
          downloadId = item.id,
          targetDir = workDir,
        ) { percent, msg ->
          DownloadState.update(item.id) { current ->
            current.copy(
              status = DownloadStatus.RUNNING,
              progress = percent,
              message = msg,
            )
          }
          if (percent % 10 == 0 || percent == 100) {
            refreshOngoingNotification()
          }
        }
      finalTitle = ytResult.title
      producedFiles = ytResult.files
    } catch (t: Throwable) {
      ytDlpError = t.localizedMessage ?: t.javaClass.simpleName
      Log.w(TAG, "yt-dlp failed for ${item.url}: $ytDlpError — attempting fallback")
    }

    if (producedFiles.isEmpty()) {
      DownloadState.update(item.id) {
        it.copy(
          status = DownloadStatus.RUNNING,
          progress = 5,
          message = "فشل yt-dlp، جاري تجربة الاستخراج الاحتياطي…",
        )
      }
      runCatching { workDir.deleteRecursively() }
      usedFallback = true
      try {
        val fallbackResult =
          fallbackScraper.download(
            url = item.url,
            targetDir = workDir,
          ) { percent, msg ->
            DownloadState.update(item.id) { current ->
              current.copy(
                status = DownloadStatus.RUNNING,
                progress = percent,
                message = msg,
                usedFallback = true,
              )
            }
          }
        finalTitle = fallbackResult.title
        producedFiles = fallbackResult.files
      } catch (fallbackErr: Throwable) {
        val detail = fallbackErr.localizedMessage ?: ytDlpError ?: "خطأ غير معروف"
        DownloadState.update(item.id) {
          it.copy(
            status = DownloadStatus.FAILED,
            progress = 0,
            message = "تعذّر التحميل: $detail",
            usedFallback = true,
          )
        }
        postResultNotification(
          title = getString(R.string.notif_failed_title),
          text = "$finalTitle — $detail",
          openUri = null,
        )
        return
      }
    }

    DownloadState.update(item.id) {
      it.copy(
        title = finalTitle,
        progress = 98,
        message = "جاري الحفظ في الجهاز…",
        usedFallback = usedFallback,
      )
    }

    val savedEntries = mutableListOf<SavedMediaEntry>()
    var saveError: String? = null
    producedFiles.forEach { file ->
      runCatching {
        MediaStoreSaver.saveFile(applicationContext, file, preferAudio = preferAudio)
      }.onSuccess { entry ->
        savedEntries.add(entry)
        postResultNotification(
          title = getString(R.string.notif_done_title),
          text = "${entry.displayName}\n${getString(R.string.notif_saved_to, entry.relativeFolder)}",
          openUri = entry.uri,
        )
      }.onFailure { err ->
        saveError = err.localizedMessage ?: "فشل الحفظ"
        Log.e(TAG, "MediaStore save failed for ${file.name}", err)
      }
    }

    if (savedEntries.isEmpty()) {
      val reason = saveError ?: "تعذّر حفظ الملف في الجهاز"
      DownloadState.update(item.id) {
        it.copy(
          status = DownloadStatus.FAILED,
          progress = 0,
          message = reason,
          usedFallback = usedFallback,
        )
      }
      postResultNotification(
        title = getString(R.string.notif_failed_title),
        text = "$finalTitle — $reason",
        openUri = null,
      )
      return
    }

    val folderSummary = savedEntries.map { it.relativeFolder }.distinct().joinToString(" · ")
    val message =
      if (savedEntries.size == 1) {
        val prefix = if (usedFallback) "تم الحفظ (احتياطي) في " else "تم الحفظ في "
        "$prefix$folderSummary"
      } else {
        "تم حفظ ${savedEntries.size} ملفات في $folderSummary"
      }

    DownloadState.update(item.id) {
      it.copy(
        title = finalTitle,
        progress = 100,
        status = DownloadStatus.DONE,
        message = message,
        savedLocation = folderSummary,
        usedFallback = usedFallback,
      )
    }
  }

  private fun maybeStopIfIdle() {
    if (pendingOrRunning.get() <= 0) {
      releaseWakeLock()
      ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
      stopSelf()
    }
  }

  private fun acquireWakeLockIfNeeded() {
    runCatching {
      val lock = wakeLock ?: return
      if (!lock.isHeld) {
        lock.acquire(WAKE_LOCK_TIMEOUT_MS)
      }
    }
  }

  private fun releaseWakeLock() {
    runCatching {
      val lock = wakeLock ?: return
      if (lock.isHeld) {
        lock.release()
      }
    }
  }

  private fun refreshOngoingNotification() {
    if (!canPostNotifications()) return
    runCatching {
      NotificationManagerCompat.from(this).notify(ONGOING_NOTIFICATION_ID, buildOngoingNotification())
    }
  }

  private fun buildOngoingNotification(): Notification {
    val snapshot = DownloadState.items.value
    val runningCount = snapshot.count { it.status == DownloadStatus.RUNNING }
    val queuedCount = snapshot.count { it.status == DownloadStatus.QUEUED }
    val activePercent =
      snapshot
        .filter { it.status == DownloadStatus.RUNNING }
        .map { it.progress }
        .takeIf { it.isNotEmpty() }
        ?.average()
        ?.toInt()
        ?: 0

    val contentIntent =
      PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    return NotificationCompat.Builder(this, CHANNEL_ONGOING)
      .setSmallIcon(R.drawable.ic_notif_download)
      .setContentTitle(getString(R.string.notif_ongoing_title))
      .setContentText(getString(R.string.notif_ongoing_count, runningCount, queuedCount))
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setContentIntent(contentIntent)
      .setProgress(100, activePercent, runningCount == 0 || activePercent == 0)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .build()
  }

  private fun postResultNotification(
    title: String,
    text: String,
    openUri: android.net.Uri?,
  ) {
    if (!canPostNotifications()) return
    val targetIntent =
      if (openUri != null) {
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(openUri, contentResolver.getType(openUri) ?: "*/*")
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      } else {
        Intent(this, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
      }

    val pendingIntent =
      PendingIntent.getActivity(
        this,
        completionNotifCounter.incrementAndGet(),
        targetIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notification =
      NotificationCompat.Builder(this, CHANNEL_DONE)
        .setSmallIcon(R.drawable.ic_notif_download)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setAutoCancel(true)
        .setContentIntent(pendingIntent)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()

    runCatching {
      NotificationManagerCompat.from(this).notify(completionNotifCounter.incrementAndGet(), notification)
    }
  }

  private fun canPostNotifications(): Boolean {
    return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      true
    }
  }

  private fun createNotificationChannels() {
    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    val ongoing =
      NotificationChannel(
        CHANNEL_ONGOING,
        getString(R.string.notif_channel_ongoing),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = getString(R.string.notif_channel_ongoing_desc)
        setShowBadge(false)
      }

    val done =
      NotificationChannel(
        CHANNEL_DONE,
        getString(R.string.notif_channel_done),
        NotificationManager.IMPORTANCE_DEFAULT,
      ).apply {
        description = getString(R.string.notif_channel_done_desc)
      }

    nm.createNotificationChannel(ongoing)
    nm.createNotificationChannel(done)
  }

  override fun onDestroy() {
    releaseWakeLock()
    serviceScope.cancel()
    super.onDestroy()
  }

  companion object {
    private const val TAG = "DownloadService"
    private const val MAX_PARALLEL_DOWNLOADS = 2
    private const val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
    private const val ONGOING_NOTIFICATION_ID = 42
    private const val CHANNEL_ONGOING = "grabber_ongoing"
    private const val CHANNEL_DONE = "grabber_done"
    const val EXTRA_DOWNLOAD_ID = "extra_download_id"

    fun enqueue(context: Context, downloadId: String) {
      val intent =
        Intent(context, DownloadService::class.java).apply {
          putExtra(EXTRA_DOWNLOAD_ID, downloadId)
        }
      ContextCompat.startForegroundService(context, intent)
    }
  }
}
