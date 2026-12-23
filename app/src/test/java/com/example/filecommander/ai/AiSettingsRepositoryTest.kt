package com.example.filecommander.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiSettingsRepositoryTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private fun createRepo(scope: TestScope, file: File): DataStoreAiSettingsRepository {
    val dataStore = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { file }
    return DataStoreAiSettingsRepository(dataStore)
  }

  @Test
  fun `defaults return null apiKey and gemini-2_5-flash model`() =
    runTest(UnconfinedTestDispatcher()) {
      val file = File(tempFolder.newFolder(), "ai_settings.preferences_pb")
      val repo = createRepo(this, file)

      assertNull(repo.apiKey.first())
      assertEquals("gemini-2.5-flash", repo.model.first())
    }

  @Test
  fun `saving key and model trims values and persists across repository instances`() =
    runTest(UnconfinedTestDispatcher()) {
      val file = File(tempFolder.newFolder(), "ai_settings.preferences_pb")
      val job1 = kotlinx.coroutines.SupervisorJob()
      val scope1 = kotlinx.coroutines.CoroutineScope(UnconfinedTestDispatcher(testScheduler) + job1)
      val ds1 = PreferenceDataStoreFactory.create(scope = scope1) { file }
      val repo1 = DataStoreAiSettingsRepository(ds1)

      repo1.setApiKey("  test-secret-key  ")
      repo1.setModel("  gemini-2.5-pro  ")

      assertEquals("test-secret-key", repo1.apiKey.first())
      assertEquals("gemini-2.5-pro", repo1.model.first())

      // Wait for first DataStore instance to finish shutting down before reopening
      kotlinx.coroutines.Job(job1).cancel()
      job1.cancel()
      job1.join()

      val job2 = kotlinx.coroutines.SupervisorJob()
      val scope2 = kotlinx.coroutines.CoroutineScope(UnconfinedTestDispatcher(testScheduler) + job2)
      try {
        val ds2 = PreferenceDataStoreFactory.create(scope = scope2) { file }
        val repo2 = DataStoreAiSettingsRepository(ds2)
        assertEquals("test-secret-key", repo2.apiKey.first())
        assertEquals("gemini-2.5-pro", repo2.model.first())
      } finally {
        job2.cancel()
      }
    }

  @Test
  fun `clearKey removes apiKey while preserving selected model`() =
    runTest(UnconfinedTestDispatcher()) {
      val file = File(tempFolder.newFolder(), "ai_settings.preferences_pb")
      val repo = createRepo(this, file)

      repo.setApiKey("test-key")
      repo.setModel("gemini-2.5-pro")
      repo.clearKey()

      assertNull(repo.apiKey.first())
      assertEquals("gemini-2.5-pro", repo.model.first())
    }

  @Test
  fun `blank model falls back to default`() =
    runTest(UnconfinedTestDispatcher()) {
      val file = File(tempFolder.newFolder(), "ai_settings.preferences_pb")
      val repo = createRepo(this, file)

      repo.setModel("gemini-2.5-pro")
      repo.setModel("   ")

      assertEquals("gemini-2.5-flash", repo.model.first())
    }
}
