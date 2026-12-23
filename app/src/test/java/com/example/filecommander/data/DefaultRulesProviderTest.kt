package com.example.filecommander.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.example.filecommander.ui.common.FolderGuard
import java.io.File
import java.nio.file.Paths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultRulesProviderTest {

  @get:Rule val tempFolder = TemporaryFolder()

  @Test
  fun buildsExpectedEightRulesPassingFolderGuard() {
    val storageRoot = "/storage/emulated/0"
    val downloads = "/storage/emulated/0/Download"
    val rules =
      DefaultRulesProvider.buildDefaultRules(
        storageRootPath = storageRoot,
        downloadsPath = downloads,
      )

    assertEquals(8, rules.size)
    assertEquals(
      listOf("APKs", "PDFs", "Backups", "Music", "Archive", "Images", "Notes", "Videos"),
      rules.map { it.name },
    )
    assertEquals(8, rules.map { it.id }.toSet().size)

    val byName = rules.associateBy { it.name }
    assertEquals("$storageRoot/APKS", byName["APKs"]!!.destinationFolder)
    assertEquals("$storageRoot/Documents", byName["PDFs"]!!.destinationFolder)
    assertEquals("$storageRoot/Backup files", byName["Backups"]!!.destinationFolder)
    assertEquals("$storageRoot/Music", byName["Music"]!!.destinationFolder)
    assertEquals("$storageRoot/Archive", byName["Archive"]!!.destinationFolder)
    assertEquals("$storageRoot/Pictures", byName["Images"]!!.destinationFolder)
    assertEquals("$storageRoot/Notes", byName["Notes"]!!.destinationFolder)
    assertEquals("$storageRoot/Videos", byName["Videos"]!!.destinationFolder)
    assertNotEquals(downloads, byName["Images"]!!.destinationFolder)

    val storageRoots = setOf(Paths.get(storageRoot))
    for (rule in rules) {
      assertTrue(rule.enabled)
      assertTrue(rule.recursive)
      assertEquals(ConflictPolicy.RENAME, rule.conflictPolicy)
      assertEquals(listOf(downloads), rule.sourceFolders)
      for (src in rule.sourceFolders) {
        assertTrue(
          "Source $src should pass FolderGuard",
          FolderGuard.check(Paths.get(src), storageRoots).allowed,
        )
      }
      assertTrue(
        "Destination ${rule.destinationFolder} should pass FolderGuard",
        FolderGuard.check(Paths.get(rule.destinationFolder), storageRoots).allowed,
      )
    }

    assertEquals(
      setOf("apk", "xapk", "apks", "aab"),
      (byName["APKs"]!!.conditions.single() as Condition.ExtensionIn).extensions,
    )
    assertEquals(
      setOf("bak", "nlb"),
      (byName["Backups"]!!.conditions.single() as Condition.ExtensionIn).extensions,
    )
    assertEquals(
      setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "svg", "dng"),
      (byName["Images"]!!.conditions.single() as Condition.ExtensionIn).extensions,
    )
  }

  @Test
  fun seedDefaultsIfNeededSeedsOnceAndDoesNotReseedAfterDelete() = runTest {
    val dsFile = File(tempFolder.root, "test_rules.preferences_pb")
    val scopeJob = SupervisorJob()
    val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + scopeJob)
    try {
      val dataStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { dsFile })
      val repo =
        DataStoreRuleRepository(
          dataStore = dataStore,
          defaultRulesProvider = {
            DefaultRulesProvider.buildDefaultRules(
              storageRootPath = "/storage/emulated/0",
              downloadsPath = "/storage/emulated/0/Download",
            )
          },
        )

      repo.seedDefaultsIfNeeded()
      val initial = repo.rules.first()
      assertEquals(8, initial.size)

      // Delete one default rule and simulate app restart calling seedDefaultsIfNeeded() again.
      val removedId = initial.first { it.name == "APKs" }.id
      repo.delete(removedId)
      assertEquals(7, repo.rules.first().size)

      repo.seedDefaultsIfNeeded()
      val afterRestart = repo.rules.first()
      assertEquals(7, afterRestart.size)
      assertFalse(afterRestart.any { it.name == "APKs" })
    } finally {
      scope.cancel()
      scopeJob.join()
    }
  }

  @Test
  fun seedDefaultsIfNeededSkipsInsertWhenRulesAlreadyExist() = runTest {
    val dsFile = File(tempFolder.root, "existing_rules.preferences_pb")
    val scopeJob = SupervisorJob()
    val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + scopeJob)
    try {
      val dataStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { dsFile })
      val repo =
        DataStoreRuleRepository(
          dataStore = dataStore,
          defaultRulesProvider = {
            DefaultRulesProvider.buildDefaultRules(
              storageRootPath = "/storage/emulated/0",
              downloadsPath = "/storage/emulated/0/Download",
            )
          },
        )

      val existingRule =
        Rule(
          id = "custom-1",
          name = "Custom Rule",
          enabled = true,
          sourceFolders = listOf("/storage/emulated/0/Download"),
          recursive = false,
          conditions = listOf(Condition.ExtensionIn(setOf("pdf"))),
          destinationFolder = "/storage/emulated/0/Documents",
          conflictPolicy = ConflictPolicy.RENAME,
        )
      repo.upsert(existingRule)

      repo.seedDefaultsIfNeeded()
      val afterSeed = repo.rules.first()
      assertEquals(1, afterSeed.size)
      assertEquals("Custom Rule", afterSeed.single().name)

      // Even if user later deletes their custom rule, defaults should not be seeded.
      repo.delete("custom-1")
      repo.seedDefaultsIfNeeded()
      assertTrue(repo.rules.first().isEmpty())
    } finally {
      scope.cancel()
      scopeJob.join()
    }
  }
}
