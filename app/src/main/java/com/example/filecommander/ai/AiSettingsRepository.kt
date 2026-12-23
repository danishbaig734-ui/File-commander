package com.example.filecommander.ai

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private const val AI_SETTINGS_DATASTORE_NAME = "ai_settings"

val Context.aiSettingsDataStore: DataStore<Preferences> by
  preferencesDataStore(name = AI_SETTINGS_DATASTORE_NAME)

/** App-private storage for Gemini AI Organize settings. */
interface AiSettingsRepository {
  val apiKey: Flow<String?>
  val model: Flow<String>

  suspend fun setApiKey(key: String)

  suspend fun setModel(model: String)

  suspend fun clearKey()

  companion object {
    const val DEFAULT_MODEL = "gemini-2.5-flash"
  }
}

class DataStoreAiSettingsRepository(private val dataStore: DataStore<Preferences>) :
  AiSettingsRepository {

  constructor(context: Context) : this(context.applicationContext.aiSettingsDataStore)

  private val safeData =
    dataStore.data.catch { exception ->
      if (exception is IOException) {
        emit(emptyPreferences())
      } else {
        throw exception
      }
    }

  override val apiKey: Flow<String?> =
    safeData.map { prefs -> prefs[API_KEY_KEY]?.trim()?.takeIf { it.isNotEmpty() } }

  override val model: Flow<String> =
    safeData.map { prefs ->
      prefs[MODEL_KEY]?.trim()?.takeIf { it.isNotEmpty() } ?: AiSettingsRepository.DEFAULT_MODEL
    }

  override suspend fun setApiKey(key: String) {
    val trimmed = key.trim()
    dataStore.edit { prefs ->
      if (trimmed.isEmpty()) {
        prefs.remove(API_KEY_KEY)
      } else {
        prefs[API_KEY_KEY] = trimmed
      }
    }
  }

  override suspend fun setModel(model: String) {
    val trimmed = model.trim()
    dataStore.edit { prefs ->
      prefs[MODEL_KEY] = trimmed.ifEmpty { AiSettingsRepository.DEFAULT_MODEL }
    }
  }

  override suspend fun clearKey() {
    dataStore.edit { prefs -> prefs.remove(API_KEY_KEY) }
  }

  companion object {
    val API_KEY_KEY: Preferences.Key<String> = stringPreferencesKey("api_key")
    val MODEL_KEY: Preferences.Key<String> = stringPreferencesKey("model")
  }
}
