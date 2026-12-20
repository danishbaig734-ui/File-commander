package com.example.filecommander.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
class RuleRepositoryTest {

  @get:JUnitRule val tempFolder = TemporaryFolder()

  private fun createSampleRule(id: String = "rule-123"): Rule =
    Rule(
      id = id,
      name = "Archive Large Downloads",
      enabled = true,
      sourceFolders = listOf("/storage/emulated/0/Download", "/storage/emulated/0/Temp"),
      recursive = true,
      conditions =
        listOf(
          Condition.ExtensionIn(setOf("pdf", "zip", "tar")),
          Condition.SizeGreaterThan(1024L * 1024L),
          Condition.SizeLessThan(500L * 1024L * 1024L),
          Condition.NameContains("invoice"),
          Condition.ModifiedAfter(1_700_000_000_000L),
          Condition.ModifiedBefore(1_800_000_000_000L),
        ),
      destinationFolder = "/storage/emulated/0/Documents/Archive",
      conflictPolicy = ConflictPolicy.OVERWRITE,
    )

  private fun createRepository(scope: TestScope): DataStoreRuleRepository {
    val file = File(tempFolder.newFolder(), "rules.preferences_pb")
    val dataStore = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { file }
    return DataStoreRuleRepository(dataStore)
  }

  @Test
  fun `all Condition subtypes serialize and deserialize identically`() {
    val original = createSampleRule()
    val encoded = RuleJson.encodeToString(Rule.serializer(), original)
    val decoded = RuleJson.decodeFromString(Rule.serializer(), encoded)

    assertEquals(original, decoded)
    assertTrue(encoded.contains("\"type\":\"extension_in\""))
    assertTrue(encoded.contains("\"type\":\"size_greater_than\""))
    assertTrue(encoded.contains("\"type\":\"size_less_than\""))
    assertTrue(encoded.contains("\"type\":\"name_contains\""))
    assertTrue(encoded.contains("\"type\":\"modified_after\""))
    assertTrue(encoded.contains("\"type\":\"modified_before\""))
  }

  @Test
  fun `upsert persists rule and getRule returns identical object`() =
    runTest(UnconfinedTestDispatcher()) {
      val repo = createRepository(this)
      val sample = createSampleRule()

      repo.upsert(sample)

      val fetched = repo.getRule(sample.id)
      assertEquals(sample, fetched)
      assertEquals(listOf(sample), repo.rules.first())
    }

  @Test
  fun `upsert generates UUID when id is blank`() =
    runTest(UnconfinedTestDispatcher()) {
      val repo = createRepository(this)
      val blankIdRule = createSampleRule(id = "   ")

      repo.upsert(blankIdRule)

      val stored = repo.rules.first()
      assertEquals(1, stored.size)
      val savedRule = stored.first()
      assertTrue(savedRule.id.isNotBlank())
      // Validate generated ID is a valid UUID string
      assertNotNull(UUID.fromString(savedRule.id))
      assertEquals(blankIdRule.copy(id = savedRule.id), savedRule)
    }

  @Test
  fun `upsert replaces existing rule and setEnabled and delete work`() =
    runTest(UnconfinedTestDispatcher()) {
      val repo = createRepository(this)
      val original = createSampleRule("r1")
      val second = createSampleRule("r2").copy(name = "Move Screenshots", conflictPolicy = ConflictPolicy.SKIP)

      repo.upsert(original)
      repo.upsert(second)

      val updated = original.copy(name = "Renamed Rule", conflictPolicy = ConflictPolicy.RENAME)
      repo.upsert(updated)

      assertEquals(2, repo.rules.first().size)
      assertEquals("Renamed Rule", repo.getRule("r1")?.name)

      repo.setEnabled("r1", false)
      assertFalse(repo.getRule("r1")!!.enabled)
      assertTrue(repo.getRule("r2")!!.enabled)

      repo.delete("r1")
      assertNull(repo.getRule("r1"))
      assertEquals(listOf(second), repo.rules.first())
    }

  @Test
  fun `ServiceLocator returns singleton RuleRepository`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    ServiceLocator.resetForTest()
    ServiceLocator.init(context)

    val first = ServiceLocator.ruleRepository
    val second = ServiceLocator.ruleRepository

    assertSame(first, second)
  }
}
