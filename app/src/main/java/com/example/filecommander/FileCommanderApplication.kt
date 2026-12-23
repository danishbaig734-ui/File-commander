package com.example.filecommander

import android.app.Application
import com.example.filecommander.data.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Application entry point initializing data-layer singletons and seeding first-launch defaults. */
class FileCommanderApplication : Application() {
  private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  override fun onCreate() {
    super.onCreate()
    ServiceLocator.init(this)
    applicationScope.launch {
      runCatching { ServiceLocator.ruleRepository.seedDefaultsIfNeeded() }
    }
  }
}
