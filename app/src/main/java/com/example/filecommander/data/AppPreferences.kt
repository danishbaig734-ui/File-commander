package com.example.filecommander.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val APP_PREFS_DATASTORE_NAME = "app_prefs"

val Context.appPrefsDataStore: DataStore<Preferences> by
  preferencesDataStore(name = APP_PREFS_DATASTORE_NAME)

/** Persisted snapshot of the most recent rule execution run. */
@Serializable
data class LastRunSummary(
  val total: Int,
  val moved: Int,
  val skipped: Int,
  val failed: Int,
  val durationMs: Long,
  val cancelled: Boolean,
  val finishedAtEpochMillis: Long,
)

/** Lightweight app preference store backed by DataStore Preferences. */
interface AppPreferences {
  val batteryBannerDismissed: Flow<Boolean>
  val lastRunSummary: Flow<LastRunSummary?>

  suspend fun setBatteryBannerDismissed(dismissed: Boolean)

  suspend fun saveLastRunSummary(summary: LastRunSummary)
}

class DataStoreAppPreferences(
  private val dataStore: DataStore<Preferences>,
  private val json: Json = RuleJson,
) : AppPreferences {

  constructor(context: Context) : this(context.applicationContext.appPrefsDataStore, RuleJson)

  private val safeData =
    dataStore.data.catch { exception ->
      if (exception is IOException) {
        emit(emptyPreferences())
      } else {
        throw exception
      }
    }

  override val batteryBannerDismissed: Flow<Boolean> =
    safeData.map { prefs -> prefs[BATTERY_BANNER_DISMISSED_KEY] ?: false }

  override val lastRunSummary: Flow<LastRunSummary?> =
    safeData.map { prefs ->
      val raw = prefs[LAST_RUN_SUMMARY_KEY] ?: prefs[LEGACY_LAST_RUN_SUMMARY_KEY]
      if (raw.isNullOrBlank()) {
        null
      } else {
        runCatching { json.decodeFromString(LastRunSummary.serializer(), raw) }.getOrNull()
      }
    }

  override suspend fun setBatteryBannerDismissed(dismissed: Boolean) {
    dataStore.edit { prefs -> prefs[BATTERY_BANNER_DISMISSED_KEY] = dismissed }
  }

  override suspend fun saveLastRunSummary(summary: LastRunSummary) {
    dataStore.edit { prefs ->
      prefs[LAST_RUN_SUMMARY_KEY] = json.encodeToString(LastRunSummary.serializer(), summary)
    }
  }

  companion object {
    val BATTERY_BANNER_DISMISSED_KEY: Preferences.Key<Boolean> =
      booleanPreferencesKey("battery_banner_dismissed")
    val LAST_RUN_SUMMARY_KEY: Preferences.Key<String> =
      stringPreferencesKey("last_run_summary")
    private val LEGACY_LAST_RUN_SUMMARY_KEY: Preferences.Key<String> =
      stringPreferencesKey("last_run_summary_json")
  }
}
