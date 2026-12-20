package com.example.filecommander.data

import android.content.Context

/**
 * Lightweight dependency holder exposing app-wide data singletons backed by Application context.
 */
object ServiceLocator {
  @Volatile private var appContext: Context? = null
  @Volatile private var repositoryInstance: RuleRepository? = null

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
              val context =
                checkNotNull(appContext) {
                  "ServiceLocator.init(context) must be called before accessing ruleRepository."
                }
              DataStoreRuleRepository(context).also { repositoryInstance = it }
            }
        }

  /** Resets singleton state for isolated unit tests. */
  internal fun resetForTest() {
    synchronized(this) {
      repositoryInstance = null
      appContext = null
    }
  }
}
