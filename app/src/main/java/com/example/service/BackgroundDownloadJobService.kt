package com.example.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.DownloadMode
import com.example.data.DownloadState
import com.example.data.DownloadStatus
import com.example.engine.FallbackScraper
import com.example.engine.MediaStoreSaver
import com.example.engine.SavedMediaEntry
import com.example.engine.UrlSupport
import com.example.engine.YoutubeDlRunner
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fallback background download runner via Android JobScheduler used when Android 12–17
 * blocks startForegroundService() from a background BroadcastReceiver (e.g. from Facebook).
 * Downloads directly in the background WITHOUT switching the user out of Facebook!
 */
class BackgroundDownloadJobService : JobService() {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val runningJobs = ConcurrentHashMap<Int, Job>()
  private val fallbackScraper = FallbackScraper()

  override fun onStartJob(params: JobParameters): Boolean {
    DownloadState.initHistory(applicationContext)
    ensureChannels()

    val downloadId = params.extras.getString(EXTRA_DOWNLOAD_ID)
    if (downloadId.isNullOrBlank()) return false
    val item = DownloadState.getItem(downloadId) ?: return false

    val job =
      scope.launch {
        val workDir = File(cacheDir, "downloads/${item.id}")
        try {
          // Ensure yt-dlp is initialized if process was cold-started for the job
          YoutubeDlRunner.initEngine(applicationContext)

          DownloadState.update(item.id) {
            it.copy(status = DownloadStatus.RUNNING, progress = 5, message = "جاري التحميل في الخلفية…")
          }
          val preferAudio =
            item.mode == DownloadMode.AUDIO ||
              (item.mode == DownloadMode.AUTO && UrlSupport.isYouTubeMusic(item.url))

          var finalTitle = item.title
          var producedFiles: List<File> = emptyList()
          var usedFallback = false
          var ytError: String? = null

          try {
            val ytRes =
              YoutubeDlRunner.download(
                context = applicationContext,
                url = item.url,
                mode = item.mode,
                quality = item.quality,
                audioFormat = item.audioFormat,
                downloadPlaylist = item.downloadPlaylist,
                embedSubtitles = item.embedSubtitles,
                downloadId = item.id,
                targetDir = workDir,
              ) { tp ->
                DownloadState.update(item.id) { cur ->
                  cur.copy(
                    status = DownloadStatus.RUNNING,
                    progress = tp.percent,
                    message = tp.message,
                    sizeText = tp.sizeText ?: cur.sizeText,
                    speedText = tp.speedText ?: cur.speedText,
                    etaText = tp.etaText ?: cur.etaText,
                  )
                }
              }
            finalTitle = ytRes.title
            producedFiles = ytRes.files
          } catch (t: Throwable) {
            ytError = t.localizedMessage ?: t.javaClass.simpleName
            Log.w(TAG, "Job yt-dlp failed: $ytError — trying fallback")
          }

          if (producedFiles.isEmpty()) {
            usedFallback = true
            runCatching { workDir.deleteRecursively() }
            val fbRes =
              fallbackScraper.download(url = item.url, targetDir = workDir) { tp ->
                DownloadState.update(item.id) { cur ->
                  cur.copy(
                    status = DownloadStatus.RUNNING,
                    progress = tp.percent,
                    message = tp.message,
                    usedFallback = true,
                  )
                }
              }
            finalTitle = fbRes.title
            producedFiles = fbRes.files
          }

          val saved = mutableListOf<SavedMediaEntry>()
          producedFiles.forEach { file ->
            runCatching {
              MediaStoreSaver.saveFile(applicationContext, file, preferAudio = preferAudio)
            }.onSuccess { entry ->
              saved.add(entry)
              postNotification(
                title = getString(R.string.notif_done_title),
                text = "${entry.displayName}\n${getString(R.string.notif_saved_to, entry.relativeFolder)}",
                uri = entry.uri,
                mimeType = entry.mimeType,
              )
            }
          }

          if (saved.isNotEmpty()) {
            val first = saved.first()
            val folder = saved.map { it.relativeFolder }.distinct().joinToString(" · ")
            DownloadState.update(item.id, persist = true) {
              it.copy(
                title = finalTitle,
                progress = 100,
                status = DownloadStatus.DONE,
                message = "تم الحفظ في $folder",
                savedLocation = folder,
                savedUri = first.uri.toString(),
                savedMimeType = first.mimeType,
                usedFallback = usedFallback,
                speedText = null,
                etaText = null,
              )
            }
          } else {
            val reason = ytError ?: "تعذّر حفظ الملف في الجهاز"
            DownloadState.update(item.id, persist = true) {
              it.copy(
                status = DownloadStatus.FAILED,
                progress = 0,
                message = reason,
                speedText = null,
                etaText = null,
              )
            }
            postNotification(getString(R.string.notif_failed_title), "$finalTitle — $reason", null, null)
          }
        } catch (err: Throwable) {
          val msg = err.localizedMessage ?: "خطأ غير متوقع"
          DownloadState.update(item.id, persist = true) {
            it.copy(status = DownloadStatus.FAILED, progress = 0, message = msg)
          }
          postNotification(getString(R.string.notif_failed_title), msg, null, null)
        } finally {
          runCatching { workDir.deleteRecursively() }
          runningJobs.remove(params.jobId)
          jobFinished(params, false)
        }
      }

    runningJobs[params.jobId] = job
    return true
  }

  override fun onStopJob(params: JobParameters): Boolean {
    runningJobs.remove(params.jobId)?.cancel()
    return false
  }

  private fun ensureChannels() {
    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    nm.createNotificationChannel(
      NotificationChannel(
        CHANNEL_DONE,
        getString(R.string.notif_channel_done),
        NotificationManager.IMPORTANCE_DEFAULT,
      ),
    )
  }

  private fun postNotification(title: String, text: String, uri: Uri?, mimeType: String?) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    val intent =
      if (uri != null) {
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(uri, mimeType ?: "*/*")
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      } else {
        Intent(this, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
      }
    val pi =
      PendingIntent.getActivity(
        this,
        notifIdCounter.incrementAndGet(),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val notif =
      NotificationCompat.Builder(this, CHANNEL_DONE)
        .setSmallIcon(R.drawable.ic_notif_download)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setAutoCancel(true)
        .setContentIntent(pi)
        .build()
    runCatching { NotificationManagerCompat.from(this).notify(notifIdCounter.incrementAndGet(), notif) }
  }

  companion object {
    private const val TAG = "BgDownloadJob"
    private const val CHANNEL_DONE = "grabber_done"
    const val EXTRA_DOWNLOAD_ID = "extra_download_id"
    private val jobIdCounter = AtomicInteger(7000)
    private val notifIdCounter = AtomicInteger(2000)

    fun schedule(context: Context, downloadId: String): Boolean {
      val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
        ?: return false
      val extras = PersistableBundle().apply { putString(EXTRA_DOWNLOAD_ID, downloadId) }
      val info =
        JobInfo.Builder(
          jobIdCounter.incrementAndGet(),
          ComponentName(context, BackgroundDownloadJobService::class.java),
        )
          .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
          .setMinimumLatency(0L)
          .setOverrideDeadline(500L)
          .setExtras(extras)
          .build()
      return scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS
    }
  }
}
