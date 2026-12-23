package com.example.filecommander.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private const val RULES_DATASTORE_NAME = "rules"
private const val RULES_JSON_KEY_NAME = "rules_json"

val Context.rulesDataStore: DataStore<Preferences> by preferencesDataStore(name = RULES_DATASTORE_NAME)

/** Contract for persisting and observing file automation [Rule] definitions. */
interface RuleRepository {
  val rules: Flow<List<Rule>>

  suspend fun getRule(id: String): Rule?

  suspend fun upsert(rule: Rule)

  suspend fun delete(id: String)

  suspend fun setEnabled(id: String, enabled: Boolean)

  suspend fun replaceAll(rules: List<Rule>)

  suspend fun addAll(rules: List<Rule>)
}

/**
 * [RuleRepository] backed by Jetpack DataStore Preferences storing rules as a single JSON array
 * string under key `"rules_json"` in a DataStore named `"rules"`.
 */
class DataStoreRuleRepository(
  private val dataStore: DataStore<Preferences>,
  private val json: Json = RuleJson,
) : RuleRepository {

  constructor(context: Context) : this(context.applicationContext.rulesDataStore, RuleJson)

  private val rulesListSerializer = ListSerializer(Rule.serializer())

  override val rules: Flow<List<Rule>> =
    dataStore.data
      .catch { exception ->
        if (exception is IOException) {
          emit(emptyPreferences())
        } else {
          throw exception
        }
      }
      .map { preferences -> decodeRules(preferences[RULES_JSON_KEY]) }

  override suspend fun getRule(id: String): Rule? = rules.first().firstOrNull { it.id == id }

  override suspend fun upsert(rule: Rule) {
    val normalized =
      if (rule.id.isBlank()) {
        rule.copy(id = UUID.randomUUID().toString())
      } else {
        rule
      }

    dataStore.edit { preferences ->
      val current = decodeRules(preferences[RULES_JSON_KEY]).toMutableList()
      val existingIndex = current.indexOfFirst { it.id == normalized.id }
      if (existingIndex >= 0) {
        current[existingIndex] = normalized
      } else {
        current.add(normalized)
      }
      preferences[RULES_JSON_KEY] = json.encodeToString(rulesListSerializer, current)
    }
  }

  override suspend fun delete(id: String) {
    dataStore.edit { preferences ->
      val updated = decodeRules(preferences[RULES_JSON_KEY]).filterNot { it.id == id }
      preferences[RULES_JSON_KEY] = json.encodeToString(rulesListSerializer, updated)
    }
  }

  override suspend fun setEnabled(id: String, enabled: Boolean) {
    dataStore.edit { preferences ->
      val current = decodeRules(preferences[RULES_JSON_KEY])
      val updated = current.map { if (it.id == id) it.copy(enabled = enabled) else it }
      if (updated != current) {
        preferences[RULES_JSON_KEY] = json.encodeToString(rulesListSerializer, updated)
      }
    }
  }

  override suspend fun replaceAll(rules: List<Rule>) {
    val normalized =
      rules.map { rule ->
        if (rule.id.isBlank()) rule.copy(id = UUID.randomUUID().toString()) else rule
      }
    dataStore.edit { preferences ->
      preferences[RULES_JSON_KEY] = json.encodeToString(rulesListSerializer, normalized)
    }
  }

  override suspend fun addAll(rules: List<Rule>) {
    if (rules.isEmpty()) return
    dataStore.edit { preferences ->
      val current = decodeRules(preferences[RULES_JSON_KEY]).toMutableList()
      val existingIds = current.map { it.id }.toMutableSet()
      for (rule in rules) {
        val resolvedId =
          if (rule.id.isBlank() || rule.id in existingIds) {
            UUID.randomUUID().toString()
          } else {
            rule.id
          }
        existingIds.add(resolvedId)
        current.add(rule.copy(id = resolvedId))
      }
      preferences[RULES_JSON_KEY] = json.encodeToString(rulesListSerializer, current)
    }
  }

  private fun decodeRules(rawJson: String?): List<Rule> {
    if (rawJson.isNullOrBlank()) return emptyList()
    return runCatching { json.decodeFromString(rulesListSerializer, rawJson) }.getOrElse {
      emptyList()
    }
  }

  companion object {
    val RULES_JSON_KEY: Preferences.Key<String> = stringPreferencesKey(RULES_JSON_KEY_NAME)
  }
}
