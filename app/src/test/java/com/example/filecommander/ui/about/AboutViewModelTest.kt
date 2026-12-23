package com.example.filecommander.ui.about

import com.example.filecommander.update.ReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AboutViewModelTest {

  private val testDispatcher = StandardTestDispatcher()

  private fun sampleRelease(tagName: String) =
    ReleaseInfo(
      tagName = tagName,
      name = "Release $tagName",
      body = "Changes in $tagName",
      htmlUrl = "https://github.com/danishbaig734-ui/File-commander/releases/tag/$tagName",
      publishedAt = "2026-12-23T00:00:00Z",
      apkDownloadUrl = "https://example.com/$tagName.apk",
    )

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun initialStateIsIdleAndAutoCheckRunsOnlyOnce() = runTest(testDispatcher) {
    var callCount = 0
    val viewModel =
      AboutViewModel(
        fetchLatestRelease = {
          callCount += 1
          Result.success(sampleRelease("v1.0.0"))
        },
        currentVersion = "1.0.0",
      )

    assertEquals(UpdateState.Idle, viewModel.updateState.value)
    assertEquals("1.0.0", viewModel.currentVersion)

    viewModel.autoCheckIfNeeded()
    advanceUntilIdle()
    viewModel.autoCheckIfNeeded()
    advanceUntilIdle()

    assertEquals(1, callCount)
    assertEquals(UpdateState.UpToDate("1.0.0"), viewModel.updateState.value)
  }

  @Test
  fun semverNewerReleaseEmitsAvailableWithIsBuildTagFalse() = runTest(testDispatcher) {
    val release = sampleRelease("v1.2.0")
    val viewModel =
      AboutViewModel(
        fetchLatestRelease = { Result.success(release) },
        currentVersion = "1.0.0",
      )

    viewModel.checkForUpdates()
    advanceUntilIdle()

    val state = viewModel.updateState.value as UpdateState.Available
    assertEquals("1.0.0", state.currentVersion)
    assertEquals(release, state.release)
    assertFalse(state.isBuildTag)
  }

  @Test
  fun buildTagReleaseEmitsAvailableWithIsBuildTagTrue() = runTest(testDispatcher) {
    val release = sampleRelease("build-42")
    val viewModel =
      AboutViewModel(
        fetchLatestRelease = { Result.success(release) },
        currentVersion = "1.0.0",
      )

    viewModel.checkForUpdates()
    advanceUntilIdle()

    val state = viewModel.updateState.value as UpdateState.Available
    assertEquals("build-42", state.release.tagName)
    assertTrue(state.isBuildTag)
  }

  @Test
  fun olderOrEqualReleaseEmitsUpToDate() = runTest(testDispatcher) {
    val viewModel =
      AboutViewModel(
        fetchLatestRelease = { Result.success(sampleRelease("v0.9.5")) },
        currentVersion = "1.0.0",
      )

    viewModel.checkForUpdates()
    advanceUntilIdle()

    assertEquals(UpdateState.UpToDate("1.0.0"), viewModel.updateState.value)
  }

  @Test
  fun errorCanBeRetriedManuallyAndSucceed() = runTest(testDispatcher) {
    var attempt = 0
    val viewModel =
      AboutViewModel(
        fetchLatestRelease = {
          attempt += 1
          if (attempt == 1) {
            Result.failure(IllegalStateException("Offline — check your internet connection."))
          } else {
            Result.success(sampleRelease("v1.0.1"))
          }
        },
        currentVersion = "1.0.0",
      )

    viewModel.checkForUpdates()
    advanceUntilIdle()
    val errorState = viewModel.updateState.value as UpdateState.Error
    assertEquals("Offline — check your internet connection.", errorState.message)

    viewModel.checkForUpdates()
    advanceUntilIdle()
    val availableState = viewModel.updateState.value as UpdateState.Available
    assertEquals("v1.0.1", availableState.release.tagName)
  }
}
