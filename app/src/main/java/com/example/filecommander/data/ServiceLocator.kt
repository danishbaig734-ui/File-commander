package com.example.filecommander.data

import android.content.Context
import com.example.filecommander.ai.AiSettingsRepository
import com.example.filecommander.ai.DataStoreAiSettingsRepository
import com.example.filecommander.ai.GeminiClient

/**
 * Lightweight dependency holder exposing app-wide data singletons backed by Application context.
 */
object ServiceLocator {
  @Volatile private var appContext: Context? = null
  @Volatile private var repositoryInstance: RuleRepository? = null
  @Volatile private var appPreferencesInstance: AppPreferences? = null
  @Volatile private var aiSettingsRepositoryInstance: AiSettingsRepository? = null
  @Volatile private var geminiClientInstance: GeminiClient? = null

  /**
   * Initializes the locator with an Application context. Safe to call multiple times.
   */
  fun init(context: Context) {
    val applicationContext = context.applicationContext
    if (appContext == null) {
      synchronized(this) {
        if (appContext == null) {
          appContext = applicationContext
        }
      }
    }
  }

  /** Singleton [RuleRepository] backed by the Application-scoped `"rules"` DataStore. */
  val ruleRepository: RuleRepository
    get() =
      repositoryInstance
        ?: synchronized(this) {
          repositoryInstance
            ?: run {
              val context = requireAppContext()
              DataStoreRuleRepository(context).also { repositoryInstance = it }
            }
        }

  /** Singleton [AppPreferences] backed by the Application-scoped `"app_prefs"` DataStore. */
  val appPreferences: AppPreferences
    get() =
      appPreferencesInstance
        ?: synchronized(this) {
          appPreferencesInstance
            ?: run {
              val context = requireAppContext()
              DataStoreAppPreferences(context).also { appPreferencesInstance = it }
            }
        }

  /** Singleton [AiSettingsRepository] backed by the Application-scoped `"ai_settings"` DataStore. */
  val aiSettingsRepository: AiSettingsRepository
    get() =
      aiSettingsRepositoryInstance
        ?: synchronized(this) {
          aiSettingsRepositoryInstance
            ?: run {
              val context = requireAppContext()
              DataStoreAiSettingsRepository(context).also { aiSettingsRepositoryInstance = it }
            }
        }

  /** Singleton [GeminiClient] backed by [aiSettingsRepository] and shared OkHttpClient. */
  val geminiClient: GeminiClient
    get() =
      geminiClientInstance
        ?: synchronized(this) {
          geminiClientInstance
            ?: GeminiClient(settingsRepository = aiSettingsRepository).also {
              geminiClientInstance = it
            }
        }

  private fun requireAppContext(): Context =
    checkNotNull(appContext) {
      "ServiceLocator.init(context) must be called before accessing data singletons."
    }

  /** Resets singleton state for isolated unit tests. */
  internal fun resetForTest() {
    synchronized(this) {
      repositoryInstance = null
      appPreferencesInstance = null
      aiSettingsRepositoryInstance = null
      geminiClientInstance = null
      appContext = null
    }
  }
}
