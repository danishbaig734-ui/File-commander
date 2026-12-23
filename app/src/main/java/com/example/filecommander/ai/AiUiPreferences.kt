package com.example.filecommander.ai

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

private const val AI_UI_DATASTORE_NAME = "ai_ui"

val Context.aiUiDataStore: DataStore<Preferences> by
  preferencesDataStore(name = AI_UI_DATASTORE_NAME)

/** Persisted UI state for the AI Organize entry screen. */
interface AiUiPreferences {
  val lastFolder: Flow<String?>
  val recursive: Flow<Boolean>

  suspend fun setLastFolder(path: String)

  suspend fun setRecursive(recursive: Boolean)
}

class DataStoreAiUiPreferences(private val dataStore: DataStore<Preferences>) : AiUiPreferences {
  constructor(context: Context) : this(context.applicationContext.aiUiDataStore)

  private val safeData =
    dataStore.data.catch { exception ->
      if (exception is IOException) {
        emit(emptyPreferences())
      } else {
        throw exception
      }
    }

  override val lastFolder: Flow<String?> =
    safeData.map { prefs -> prefs[LAST_FOLDER_KEY]?.trim()?.takeIf { it.isNotEmpty() } }

  override val recursive: Flow<Boolean> =
    safeData.map { prefs -> prefs[RECURSIVE_KEY] ?: false }

  override suspend fun setLastFolder(path: String) {
    val trimmed = path.trim()
    dataStore.edit { prefs ->
      if (trimmed.isEmpty()) {
        prefs.remove(LAST_FOLDER_KEY)
      } else {
        prefs[LAST_FOLDER_KEY] = trimmed
      }
    }
  }

  override suspend fun setRecursive(recursive: Boolean) {
    dataStore.edit { prefs -> prefs[RECURSIVE_KEY] = recursive }
  }

  companion object {
    val LAST_FOLDER_KEY: Preferences.Key<String> = stringPreferencesKey("last_folder")
    val RECURSIVE_KEY: Preferences.Key<Boolean> = booleanPreferencesKey("recursive")
  }
}
