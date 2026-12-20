package com.example.filecommander.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Shared JSON configuration for rule persistence.
 * Uses a stable `"type"` discriminator for polymorphic [Condition] serialization.
 */
val RuleJson: Json = Json {
  ignoreUnknownKeys = true
  encodeDefaults = true
  classDiscriminator = "type"
}

/** Strategy applied when a destination file already exists. */
@Serializable
enum class ConflictPolicy {
  SKIP,
  OVERWRITE,
  RENAME,
}

/** Filter condition evaluated against candidate files during rule execution. */
@Serializable
sealed class Condition {
  @Serializable
  @SerialName("extension_in")
  data class ExtensionIn(val extensions: Set<String>) : Condition()

  @Serializable
  @SerialName("size_greater_than")
  data class SizeGreaterThan(val bytes: Long) : Condition()

  @Serializable
  @SerialName("size_less_than")
  data class SizeLessThan(val bytes: Long) : Condition()

  @Serializable
  @SerialName("name_contains")
  data class NameContains(val text: String) : Condition()

  @Serializable
  @SerialName("modified_after")
  data class ModifiedAfter(val epochMillis: Long) : Condition()

  @Serializable
  @SerialName("modified_before")
  data class ModifiedBefore(val epochMillis: Long) : Condition()
}

/** Automation rule defining source folders, matching conditions, and destination behavior. */
@Serializable
data class Rule(
  val id: String,
  val name: String,
  val enabled: Boolean = true,
  val sourceFolders: List<String>,
  val recursive: Boolean = true,
  val conditions: List<Condition>,
  val destinationFolder: String,
  val conflictPolicy: ConflictPolicy = ConflictPolicy.RENAME,
)
