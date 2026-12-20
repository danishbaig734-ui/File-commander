package com.example.filecommander

import android.app.Application
import com.example.filecommander.data.ServiceLocator

/** Application entry point initializing data-layer singletons. */
class FileCommanderApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    ServiceLocator.init(this)
  }
}
