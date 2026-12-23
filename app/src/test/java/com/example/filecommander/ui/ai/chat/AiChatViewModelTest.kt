package com.example.filecommander.ui.ai.chat

import com.example.filecommander.ai.AiSettingsRepository
import com.example.filecommander.ai.AiUiPreferences
import com.example.filecommander.ai.FileEntry
import com.example.filecommander.ai.PayloadBuilder
import com.example.filecommander.ai.plan.AiPlanSessionHolder
import com.example.filecommander.engine.ops.OpSummary
import com.example.filecommander.service.AiApplyState
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiChatViewModelTest {

  private val testDispatcher = StandardTestDispatcher()

  private class FakeAiUiPreferences(
    initialFolder: String? = null,
    initialRecursive: Boolean = false,
  ) : AiUiPreferences {
    private val folderFlow = MutableStateFlow(initialFolder)
    private val recursiveFlow = MutableStateFlow(initialRecursive)

    override val lastFolder: Flow<String?> = folderFlow
    override val recursive: Flow<Boolean> = recursiveFlow

    override suspend fun setLastFolder(path: String) {
      folderFlow.value = path
    }

    override suspend fun setRecursive(recursive: Boolean) {
      recursiveFlow.value = recursive
    }
  }

  private class FakeAiSettingsRepository(
    initialKey: String? = "test-api-key",
    initialModel: String = AiSettingsRepository.DEFAULT_MODEL,
  ) : AiSettingsRepository {
    private val keyFlow = MutableStateFlow(initialKey)
    private val modelFlow = MutableStateFlow(initialModel)

    override val apiKey: Flow<String?> = keyFlow
    override val model: Flow<String> = modelFlow

    override suspend fun setApiKey(apiKey: String) {
      keyFlow.value = apiKey
    }

    override suspend fun setModel(model: String) {
      modelFlow.value = model
    }

    override suspend fun clearKey() {
      keyFlow.value = null
    }
  }

  private fun sampleEntries(root: Path): List<FileEntry> =
    listOf(
      FileEntry(1, root.resolve("report.pdf"), "report.pdf", 2048L, 1_700_000_000_000L),
      FileEntry(2, root.resolve("IMG_1234.jpg"), "IMG_1234.jpg", 4096L, 1_700_000_000_000L),
      FileEntry(3, root.resolve("setup.apk"), "setup.apk", 8192L, 1_700_000_000_000L),
      FileEntry(4, root.resolve("notes.xyz"), "notes.xyz", 512L, 1_700_000_000_000L),
      FileEntry(5, root.resolve("extra.bin"), "extra.bin", 256L, 1_700_000_000_000L),
    )

  private fun singleBatch(
    root: Path,
    entries: List<FileEntry>,
    instruction: String,
  ): List<PayloadBuilder.Batch> =
    listOf(PayloadBuilder.Batch(index = 1, totalBatches = 1, entries = entries, payloadJson = "{}"))

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun noFolderSelectedAddsInfoAndEmitsPickerEvent() = runTest(testDispatcher) {
    val events = mutableListOf<AiChatEvent>()
    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = null),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ -> Result.success("{}") },
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
      )
    val job = launch { vm.events.collect { events.add(it) } }
    runCurrent()

    vm.onInputChanged("Sort my documents")
    vm.sendPrompt()
    runCurrent()

    assertEquals(listOf(AiChatEvent.OpenFolderPicker), events)
    val info = vm.messages.value.single() as ChatMessage.AiInfo
    assertEquals(AiChatViewModel.MSG_CHOOSE_FOLDER_FIRST, info.text)
    job.cancel()
  }

  @Test
  fun missingApiKeyAddsInfoAndEmitsSettingsEvent() = runTest(testDispatcher) {
    val events = mutableListOf<AiChatEvent>()
    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = "/tmp/docs"),
        settingsRepository = FakeAiSettingsRepository(initialKey = ""),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ -> Result.success("{}") },
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
      )
    val job = launch { vm.events.collect { events.add(it) } }
    runCurrent()

    vm.onInputChanged("Sort my documents")
    vm.sendPrompt()
    runCurrent()

    assertEquals(listOf(AiChatEvent.OpenSettings), events)
    val info = vm.messages.value.single() as ChatMessage.AiInfo
    assertEquals(AiChatViewModel.MSG_ADD_API_KEY, info.text)
    job.cancel()
  }

  @Test
  fun emptyFolderReplacesProgressWithInfoMessage() = runTest(testDispatcher) {
    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = "/tmp/empty"),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ -> Result.success("{}") },
        scanFolder = { _, _, _ -> emptyList() },
        buildBatches = ::singleBatch,
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
      )
    runCurrent()

    vm.onInputChanged("Sort my documents")
    vm.sendPrompt()
    runCurrent()

    assertFalse(vm.isPlanning.value)
    assertEquals(2, vm.messages.value.size)
    assertTrue(vm.messages.value[0] is ChatMessage.User)
    val info = vm.messages.value[1] as ChatMessage.AiInfo
    assertEquals(AiChatViewModel.MSG_NO_FILES_FOUND, info.text)
  }

  @Test
  fun validPlanProducesCountsAndOpensReviewSession() = runTest(testDispatcher) {
    val root = Paths.get("/tmp/mixed")
    val entries = sampleEntries(root)
    val sessionHolder = AiPlanSessionHolder()
    val events = mutableListOf<AiChatEvent>()
    val aiJson =
      """
      {
        "summary": "Sorted docs, renamed photo, trashed installer",
        "folders": ["Documents"],
        "actions": [
          {"id": 1, "action": "move", "dest": "Documents", "reason": "PDF doc"},
          {"id": 2, "action": "rename", "newName": "holiday_photo", "reason": "Cleaner name"},
          {"id": 3, "action": "trash", "reason": "Old installer"}
        ],
        "unrecognized": [
          {"id": 4, "reason": "Unknown type"}
        ]
      }
      """.trimIndent()

    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = root.toString()),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = sessionHolder,
        generateJson = { _, _, _ -> Result.success(aiJson) },
        scanFolder = { _, _, _ -> entries },
        buildBatches = ::singleBatch,
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
      )
    val job = launch { vm.events.collect { events.add(it) } }
    runCurrent()

    vm.onInputChanged("Sort my documents")
    vm.sendPrompt()
    runCurrent()

    assertFalse(vm.isPlanning.value)
    assertEquals("", vm.input.value)
    assertEquals(2, vm.messages.value.size)
    val planBubble = vm.messages.value[1] as ChatMessage.AiPlan
    assertEquals("Sorted docs, renamed photo, trashed installer", planBubble.summary)
    assertEquals(1, planBubble.moveCount)
    assertEquals(1, planBubble.renameCount)
    assertEquals(1, planBubble.trashCount)
    // id 4 unrecognized + id 5 unmentioned = 2
    assertEquals(2, planBubble.unrecognizedCount)
    assertEquals(1, planBubble.folderCount)

    vm.openPlanReview(planBubble.id)
    runCurrent()

    assertEquals(listOf(AiChatEvent.OpenReview), events)
    assertNotNull(sessionHolder.current.value)
    assertEquals(entries.size, sessionHolder.current.value?.entries?.size)
    job.cancel()
  }

  @Test
  fun nothingToDoShowsInfoBubbleInsteadOfPlanCard() = runTest(testDispatcher) {
    val root = Paths.get("/tmp/tidy")
    val entries = listOf(FileEntry(1, root.resolve("a.txt"), "a.txt", 100L, 1_700_000_000_000L))
    val aiJson = """{"summary": "Already tidy", "folders": [], "actions": [], "unrecognized": []}"""

    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = root.toString()),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ -> Result.success(aiJson) },
        scanFolder = { _, _, _ -> entries },
        buildBatches = ::singleBatch,
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
      )
    runCurrent()

    vm.onInputChanged("Tidy up")
    vm.sendPrompt()
    runCurrent()

    val info = vm.messages.value.last() as ChatMessage.AiInfo
    assertEquals(AiChatViewModel.MSG_NOTHING_TO_DO, info.text)
  }

  @Test
  fun invalidKeyErrorIsNotRetryableAndExposesOpenSettings() = runTest(testDispatcher) {
    val root = Paths.get("/tmp/docs")
    val entries = listOf(FileEntry(1, root.resolve("a.pdf"), "a.pdf", 100L, 1_700_000_000_000L))

    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = root.toString()),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ ->
          Result.failure(IllegalStateException("Invalid API key or request"))
        },
        scanFolder = { _, _, _ -> entries },
        buildBatches = ::singleBatch,
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
      )
    runCurrent()

    vm.onInputChanged("Sort my documents")
    vm.sendPrompt()
    runCurrent()

    val error = vm.messages.value.last() as ChatMessage.AiError
    assertEquals("Invalid API key or request", error.text)
    assertFalse(error.retryable)
    assertTrue(error.openSettings)
  }

  @Test
  fun retryAfterRateLimitDoesNotDuplicateUserBubble() = runTest(testDispatcher) {
    val root = Paths.get("/tmp/docs")
    val entries = listOf(FileEntry(1, root.resolve("a.pdf"), "a.pdf", 100L, 1_700_000_000_000L))
    var attempt = 0
    val successJson =
      """
      {
        "summary": "Moved PDF",
        "folders": ["Docs"],
        "actions": [{"id": 1, "action": "move", "dest": "Docs"}],
        "unrecognized": []
      }
      """.trimIndent()

    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = root.toString()),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ ->
          attempt += 1
          if (attempt == 1) {
            Result.failure(IllegalStateException("Rate limited, try again"))
          } else {
            Result.success(successJson)
          }
        },
        scanFolder = { _, _, _ -> entries },
        buildBatches = ::singleBatch,
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
      )
    runCurrent()

    vm.onInputChanged("Sort my documents")
    vm.sendPrompt()
    runCurrent()

    val error = vm.messages.value.filterIsInstance<ChatMessage.AiError>().single()
    assertTrue(error.retryable)
    assertFalse(error.openSettings)
    assertEquals(1, vm.messages.value.count { it is ChatMessage.User })

    vm.retry(error.id)
    runCurrent()

    assertEquals(1, vm.messages.value.count { it is ChatMessage.User })
    assertTrue(vm.messages.value.any { it is ChatMessage.AiPlan })
    assertTrue(vm.messages.value.none { it is ChatMessage.AiError })
  }

  @Test
  fun applyTrackerRunningAndFinishedUpdatesBubbleInPlace() = runTest(testDispatcher) {
    val applyFlow = MutableStateFlow<AiApplyState>(AiApplyState.Idle)
    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = "/tmp/docs"),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ -> Result.success("{}") },
        applyStateFlow = applyFlow,
        ioDispatcher = testDispatcher,
      )
    runCurrent()

    applyFlow.value =
      AiApplyState.Running(
        runId = "run-1",
        total = 5,
        done = 1,
        currentFile = "a.pdf",
        moved = 1,
        renamed = 0,
        trashed = 0,
        skipped = 0,
        failed = 0,
        foldersDeleted = 0,
      )
    runCurrent()

    val progress = vm.messages.value.single() as ChatMessage.AiProgress
    assertEquals(AiChatViewModel.MSG_APPLYING_PLAN, progress.text)

    applyFlow.value =
      AiApplyState.Finished(
        runId = "run-1",
        summary =
          OpSummary(
            total = 5,
            moved = 3,
            renamed = 1,
            trashed = 1,
            skipped = 0,
            failed = 0,
            foldersDeleted = 0,
            cancelled = false,
            durationMs = 250L,
            failures = emptyList(),
          ),
      )
    runCurrent()

    val done = vm.messages.value.single() as ChatMessage.AiInfo
    assertEquals(progress.id, done.id)
    assertEquals("Applied: moved 3, renamed 1, trashed 1", done.text)
  }
}
