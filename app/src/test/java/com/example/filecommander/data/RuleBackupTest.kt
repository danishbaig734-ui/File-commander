package com.example.filecommander.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule as JUnitRule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RuleBackupTest {

  @get:JUnitRule val tempFolder = TemporaryFolder()

  private fun createRepository(scope: TestScope): DataStoreRuleRepository {
    val file = File(tempFolder.newFolder(), "backup_rules.preferences_pb")
    val dataStore = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { file }
    return DataStoreRuleRepository(dataStore)
  }

  private fun sampleRule(
    id: String,
    name: String,
    enabled: Boolean = true,
    sources: List<String> = listOf("/storage/emulated/0/Download"),
    destination: String = "/storage/emulated/0/Documents/Sorted",
  ): Rule =
    Rule(
      id = id,
      name = name,
      enabled = enabled,
      sourceFolders = sources,
      recursive = true,
      conditions =
        listOf(
          Condition.ExtensionIn(setOf("pdf", "jpg")),
          Condition.SizeGreaterThan(1024L),
        ),
      destinationFolder = destination,
      conflictPolicy = ConflictPolicy.RENAME,
    )

  @Test
  fun `encode and decode round-trips enabled and disabled rules identically with prettyPrint`() {
    val rules =
      listOf(
        sampleRule(id = "r1", name = "Enabled Rule", enabled = true),
        sampleRule(id = "r2", name = "Disabled Rule", enabled = false),
      )

    val json = encodeRulesBackup(rules)
    assertTrue(json.contains("\n"))
    assertTrue(json.contains("\"type\": \"extension_in\""))
    assertTrue(json.contains("\"type\": \"size_greater_than\""))

    val result = decodeAndValidateRulesBackup(json)
    assertTrue(result is BackupImportResult.Ready)
    val ready = result as BackupImportResult.Ready
    assertEquals(rules, ready.rules)
    assertEquals(0, ready.skippedCount)
  }

  @Test
  fun `decode rejects malformed JSON, empty array, and skips invalid entries`() {
    assertEquals(BackupImportResult.InvalidFile, decodeAndValidateRulesBackup("{not valid json"))
    assertEquals(BackupImportResult.Empty(0), decodeAndValidateRulesBackup("[]"))

    val mixed =
      listOf(
        sampleRule(id = "ok", name = "Valid Rule"),
        sampleRule(id = "bad1", name = "   "),
        sampleRule(id = "bad2", name = "No Dest", destination = ""),
        sampleRule(id = "bad3", name = "No Sources", sources = emptyList()),
      )
    val result = decodeAndValidateRulesBackup(encodeRulesBackup(mixed))
    assertTrue(result is BackupImportResult.Ready)
    val ready = result as BackupImportResult.Ready
    assertEquals(1, ready.rules.size)
    assertEquals("ok", ready.rules.single().id)
    assertEquals(3, ready.skippedCount)
  }

  @Test
  fun `suggestedBackupFilename matches expected timestamp format`() {
    val timestamp = LocalDateTime.of(2026, 12, 22, 9, 5, 3)
    assertEquals(
      "file_commander_rules_20261222_090503.json",
      suggestedBackupFilename(timestamp),
    )
  }

  @Test
  fun `replaceAll overwrites entire list and addAll merges with fresh UUIDs on duplicate or blank IDs`() =
    runTest(UnconfinedTestDispatcher()) {
      val repo = createRepository(this)
      val existing = sampleRule(id = "r1", name = "Original 1")
      val other = sampleRule(id = "r2", name = "Original 2")

      repo.replaceAll(listOf(existing, other))
      assertEquals(listOf(existing, other), repo.rules.first())

      val incoming =
        listOf(
          sampleRule(id = "r1", name = "Duplicate ID"),
          sampleRule(id = "", name = "Blank ID"),
          sampleRule(id = "r3", name = "Unique ID"),
        )
      repo.addAll(incoming)

      val merged = repo.rules.first()
      assertEquals(5, merged.size)
      val ids = merged.map { it.id }
      assertEquals(ids.size, ids.toSet().size)
      assertNotEquals("r1", merged[2].id)
      assertNotNull(UUID.fromString(merged[2].id))
      assertNotNull(UUID.fromString(merged[3].id))
      assertEquals("r3", merged[4].id)
      assertEquals(existing, merged[0])
      assertEquals(other, merged[1])

      repo.replaceAll(listOf(sampleRule(id = "r9", name = "Only Nine")))
      assertEquals(listOf(sampleRule(id = "r9", name = "Only Nine")), repo.rules.first())
    }
}
