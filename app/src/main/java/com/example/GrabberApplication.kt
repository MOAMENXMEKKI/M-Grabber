package com.example

import android.app.Application
import com.example.data.DownloadState
import com.example.data.EngineStatus
import com.example.data.GrabberPreferences
import com.example.data.UpdateManager
import com.example.engine.YoutubeDlRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GrabberApplication : Application() {
  private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  override fun onCreate() {
    super.onCreate()
    DownloadState.initHistory(this)
    UpdateManager.initHookConfigCache(this)

    appScope.launch {
      // Refresh declarative LSPosed UI anchor rules automatically
      UpdateManager.refreshHookConfig(this@GrabberApplication)

      // Check for newer Grabber APK releases if auto-check is enabled
      if (GrabberPreferences(this@GrabberApplication).autoCheckUpdates) {
        UpdateManager.checkForAppUpdate(this@GrabberApplication, userInitiated = false)
      }
    }

    appScope.launch {
      DownloadState.setEngineStatus(EngineStatus.Initializing)
      val initResult = YoutubeDlRunner.initEngine(this@GrabberApplication)
      if (initResult.isFailure) {
        DownloadState.setEngineStatus(
          EngineStatus.FallbackOnly(initResult.exceptionOrNull()?.localizedMessage ?: "تعذّرت التهيئة"),
        )
        return@launch
      }

      DownloadState.setEngineStatus(EngineStatus.Updating)
      val updated = YoutubeDlRunner.updateEngine(this@GrabberApplication)
      DownloadState.setEngineStatus(if (updated) EngineStatus.Updated else EngineStatus.Ready)
    }
  }
}
