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
import org.junit.Assert.assertNull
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
      folderFlow.value = path.trim().takeIf { it.isNotEmpty() }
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

    override suspend fun setApiKey(key: String) {
      keyFlow.value = key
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

  private val validMixedAiJson =
    """
    {
      "summary": "Sorted docs, renamed photo, trashed installer",
      "folders": [{"path": "Documents", "caption": "PDF documents"}],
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
  fun doubleTapReviewOnlyOpensOnceAndBackingOutRevertsToPending() = runTest(testDispatcher) {
    val root = Paths.get("/tmp/mixed")
    val entries = sampleEntries(root)
    val sessionHolder = AiPlanSessionHolder()
    val events = mutableListOf<AiChatEvent>()
    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = root.toString()),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = sessionHolder,
        generateJson = { _, _, _ -> Result.success(validMixedAiJson) },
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

    val planBubble = vm.messages.value[1] as ChatMessage.AiPlan
    assertEquals(PlanBubbleStatus.PENDING, planBubble.status)

    // Rapid double-tap must emit OpenReview only once.
    vm.openPlanReview(planBubble.id)
    vm.openPlanReview(planBubble.id)
    runCurrent()

    assertEquals(listOf(AiChatEvent.OpenReview), events)
    assertTrue(vm.isApplying.value)
    assertEquals(
      PlanBubbleStatus.APPLYING,
      (vm.messages.value[1] as ChatMessage.AiPlan).status,
    )
    assertNotNull(sessionHolder.current.value)

    // Backing out without confirming reverts to PENDING so it can be re-opened.
    vm.onReviewDismissedWithoutApply()
    runCurrent()

    assertFalse(vm.isApplying.value)
    assertEquals(
      PlanBubbleStatus.PENDING,
      (vm.messages.value[1] as ChatMessage.AiPlan).status,
    )

    // Re-open succeeds once.
    vm.openPlanReview(planBubble.id)
    runCurrent()
    assertEquals(2, events.size)
    assertEquals(
      PlanBubbleStatus.APPLYING,
      (vm.messages.value[1] as ChatMessage.AiPlan).status,
    )
    job.cancel()
  }

  @Test
  fun applyingAndFinishingUpdatesPlanBubbleInPlaceWithoutDuplicateInfoAndBlocksReapply() =
    runTest(testDispatcher) {
      val root = Paths.get("/tmp/mixed")
      val entries = sampleEntries(root)
      val applyFlow = MutableStateFlow<AiApplyState>(AiApplyState.Idle)
      val events = mutableListOf<AiChatEvent>()
      val vm =
        AiChatViewModel(
          uiPreferences = FakeAiUiPreferences(initialFolder = root.toString()),
          settingsRepository = FakeAiSettingsRepository(),
          planSessionHolder = AiPlanSessionHolder(),
          generateJson = { _, _, _ -> Result.success(validMixedAiJson) },
          scanFolder = { _, _, _ -> entries },
          buildBatches = ::singleBatch,
          applyStateFlow = applyFlow,
          ioDispatcher = testDispatcher,
        )
      val job = launch { vm.events.collect { events.add(it) } }
      runCurrent()

      vm.onInputChanged("Sort my documents")
      vm.sendPrompt()
      runCurrent()

      val planBubble = vm.messages.value.filterIsInstance<ChatMessage.AiPlan>().single()
      vm.openPlanReview(planBubble.id)
      vm.markApplyConfirmed()
      vm.onReviewDismissedWithoutApply() // ignored after confirm
      runCurrent()

      assertEquals(
        PlanBubbleStatus.APPLYING,
        vm.messages.value.filterIsInstance<ChatMessage.AiPlan>().single().status,
      )

      applyFlow.value =
        AiApplyState.Running(
          runId = "run-42",
          total = 3,
          done = 1,
          currentFile = "report.pdf",
          moved = 1,
          renamed = 0,
          trashed = 0,
          skipped = 0,
          failed = 0,
          foldersDeleted = 0,
        )
      runCurrent()

      // Still no duplicate AiProgress bubble created.
      assertTrue(vm.messages.value.none { it is ChatMessage.AiProgress })

      applyFlow.value =
        AiApplyState.Finished(
          runId = "run-42",
          summary =
            OpSummary(
              total = 3,
              moved = 0,
              renamed = 0,
              trashed = 2,
              skipped = 1,
              failed = 0,
              foldersDeleted = 0,
              cancelled = false,
              durationMs = 200L,
              failures = emptyList(),
            ),
        )
      runCurrent()

      assertFalse(vm.isApplying.value)
      // No duplicate AiInfo bubble added.
      assertTrue(vm.messages.value.none { it is ChatMessage.AiInfo })
      val appliedBubble = vm.messages.value.filterIsInstance<ChatMessage.AiPlan>().single()
      assertEquals(PlanBubbleStatus.APPLIED, appliedBubble.status)
      assertEquals("moved 0, renamed 0, trashed 2", appliedBubble.appliedSummary)

      // Cannot re-apply an APPLIED bubble.
      events.clear()
      vm.openPlanReview(appliedBubble.id)
      runCurrent()
      assertTrue(events.isEmpty())
      job.cancel()
    }

  @Test
  fun applyErrorMarksPlanBubbleAppliedWithFailureAndPreventsReapply() = runTest(testDispatcher) {
    val root = Paths.get("/tmp/mixed")
    val entries = sampleEntries(root)
    val applyFlow = MutableStateFlow<AiApplyState>(AiApplyState.Idle)
    val events = mutableListOf<AiChatEvent>()
    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = root.toString()),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ -> Result.success(validMixedAiJson) },
        scanFolder = { _, _, _ -> entries },
        buildBatches = ::singleBatch,
        applyStateFlow = applyFlow,
        ioDispatcher = testDispatcher,
      )
    val job = launch { vm.events.collect { events.add(it) } }
    runCurrent()

    vm.onInputChanged("Sort my documents")
    vm.sendPrompt()
    runCurrent()

    val planBubble = vm.messages.value.filterIsInstance<ChatMessage.AiPlan>().single()
    vm.openPlanReview(planBubble.id)
    vm.markApplyConfirmed()
    applyFlow.value = AiApplyState.Error("Permission denied")
    runCurrent()

    assertFalse(vm.isApplying.value)
    val updated = vm.messages.value.filterIsInstance<ChatMessage.AiPlan>().single()
    assertEquals(PlanBubbleStatus.APPLIED, updated.status)
    assertEquals("Failed: Permission denied", updated.appliedSummary)

    events.clear()
    vm.openPlanReview(updated.id)
    runCurrent()
    assertTrue(events.isEmpty())
    job.cancel()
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
        "folders": [{"path": "Docs", "caption": "Organized docs"}],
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
    val plan = vm.messages.value.filterIsInstance<ChatMessage.AiPlan>().single()
    assertEquals(PlanBubbleStatus.PENDING, plan.status)
    assertNull(plan.appliedSummary)
    assertTrue(vm.messages.value.none { it is ChatMessage.AiError })
  }

  @Test
  fun selectingForbiddenFolderDoesNotSaveAndAddsInfoBubble() = runTest(testDispatcher) {
    val prefs = FakeAiUiPreferences(initialFolder = "/storage/emulated/0/Download")
    val vm =
      AiChatViewModel(
        uiPreferences = prefs,
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ -> Result.success("{}") },
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
      )
    runCurrent()

    vm.onFolderSelected("/storage/emulated/0/Android/data/com.example")
    runCurrent()

    assertEquals("/storage/emulated/0/Download", vm.selectedFolder.value)
    val info = vm.messages.value.single() as ChatMessage.AiInfo
    assertEquals(com.example.filecommander.ui.common.FolderGuard.REASON_ANDROID_RESTRICTED, info.text)

    vm.onFolderSelected("/storage/emulated/0")
    runCurrent()
    assertEquals("/storage/emulated/0/Download", vm.selectedFolder.value)
    assertEquals(2, vm.messages.value.size)
  }

  @Test
  fun forbiddenSavedFolderIsClearedBeforePlanningAndOpensPicker() = runTest(testDispatcher) {
    val events = mutableListOf<AiChatEvent>()
    val prefs = FakeAiUiPreferences(initialFolder = "/storage/emulated/0")
    val vm =
      AiChatViewModel(
        uiPreferences = prefs,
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

    assertNull(vm.selectedFolder.value)
    assertEquals(listOf(AiChatEvent.OpenFolderPicker), events)
    val info = vm.messages.value.single() as ChatMessage.AiInfo
    assertEquals(AiChatViewModel.MSG_CHOOSE_VALID_SUBFOLDER, info.text)
    job.cancel()
  }

  @Test
  fun planAndChatModesKeepSeparateHistoriesAndPreserveInputText() = runTest(testDispatcher) {
    val root = Paths.get("/tmp/docs")
    val entries = listOf(FileEntry(1, root.resolve("a.pdf"), "a.pdf", 100L, 1_700_000_000_000L))
    var contextBuilds = 0
    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = root.toString()),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ -> Result.success(validMixedAiJson) },
        scanFolder = { _, _, _ -> entries },
        buildBatches = ::singleBatch,
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
        buildChatContext = { r, rec, _ ->
          contextBuilds += 1
          com.example.filecommander.ai.chat.ChatContextBuilder.fromEntries(r, rec, entries)
        },
        chatWithContext = { history, contextJson, userMessage ->
          assertTrue(contextJson.contains("a.pdf"))
          assertTrue(history.isEmpty())
          Result.success("You asked: $userMessage\n- Item one")
        },
      )
    runCurrent()

    assertEquals(com.example.filecommander.ai.AiMode.PLAN, vm.mode.value)
    vm.onInputChanged("Organize files")
    vm.sendPrompt()
    runCurrent()

    assertTrue(vm.messagesPlan.value.any { it is ChatMessage.AiPlan })
    assertTrue(vm.messagesChat.value.isEmpty())

    // Preserve draft input when switching modes
    vm.onInputChanged("What takes the most space?")
    vm.setMode(com.example.filecommander.ai.AiMode.CHAT)
    assertEquals("What takes the most space?", vm.input.value)
    assertTrue(vm.messages.value.isEmpty())

    vm.sendChatPrompt()
    runCurrent()

    assertEquals(1, contextBuilds)
    assertEquals("", vm.input.value)
    assertEquals(2, vm.chatHistory.value.size)
    assertEquals(com.example.filecommander.ai.ChatRole.USER, vm.chatHistory.value[0].role)
    assertEquals(com.example.filecommander.ai.ChatRole.MODEL, vm.chatHistory.value[1].role)
    val readyInfo = vm.messages.value.filterIsInstance<ChatMessage.AiInfo>().single()
    assertEquals("Ready — 1 files. Ask anything.", readyInfo.text)
    val reply = vm.messages.value.filterIsInstance<ChatMessage.AiText>().single()
    assertTrue(reply.text.contains("Item one"))
    assertEquals(com.example.filecommander.ai.AiMode.CHAT, reply.mode)

    // Switching back to Plan shows only Plan history
    vm.setMode(com.example.filecommander.ai.AiMode.PLAN)
    assertTrue(vm.messages.value.any { it is ChatMessage.AiPlan })
    assertTrue(vm.messages.value.none { it is ChatMessage.AiText })
  }

  @Test
  fun changingFolderOrRefreshingResetsChatHistoryAndAddsContextResetBubble() = runTest(testDispatcher) {
    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = "/storage/emulated/0/Download"),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ -> Result.success("{}") },
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
        buildChatContext = { r, rec, _ ->
          com.example.filecommander.ai.chat.ChatContextBuilder.fromEntries(r, rec, emptyList())
        },
        chatWithContext = { _, _, _ -> Result.success("Answer") },
      )
    runCurrent()

    vm.setMode(com.example.filecommander.ai.AiMode.CHAT)
    vm.onInputChanged("Hello")
    vm.sendChatPrompt()
    runCurrent()
    assertEquals(2, vm.chatHistory.value.size)
    assertNotNull(vm.chatContext.value)

    vm.onFolderSelected("/storage/emulated/0/Documents")
    runCurrent()

    assertTrue(vm.chatHistory.value.isEmpty())
    assertNull(vm.chatContext.value)
    val resetInfo = vm.messagesChat.value.last() as ChatMessage.AiInfo
    assertEquals("Context reset for Documents", resetInfo.text)
    assertEquals(com.example.filecommander.ai.AiMode.CHAT, resetInfo.mode)

    vm.resetChatContext()
    val refreshedInfo = vm.messagesChat.value.last() as ChatMessage.AiInfo
    assertEquals("Context reset for Documents", refreshedInfo.text)
  }

  @Test
  fun chatContextReusedUntilRecursiveChangesAndHistoryCappedAt10AndRetryDoesNotDuplicate() =
    runTest(testDispatcher) {
      val root = Paths.get("/tmp/chat-ops")
      val entries = listOf(FileEntry(1, root.resolve("video.mp4"), "video.mp4", 9999L, 1_700_000_000_000L))
      var scans = 0
      var calls = 0
      val vm =
        AiChatViewModel(
          uiPreferences = FakeAiUiPreferences(initialFolder = root.toString()),
          settingsRepository = FakeAiSettingsRepository(),
          planSessionHolder = AiPlanSessionHolder(),
          generateJson = { _, _, _ -> Result.success("{}") },
          applyStateFlow = MutableStateFlow(AiApplyState.Idle),
          ioDispatcher = testDispatcher,
          buildChatContext = { r, rec, _ ->
            scans += 1
            com.example.filecommander.ai.chat.ChatContextBuilder.fromEntries(r, rec, entries)
          },
          chatWithContext = { _, _, msg ->
            calls += 1
            if (calls == 2) {
              Result.failure(IllegalStateException("Network error"))
            } else {
              Result.success("Reply to $msg")
            }
          },
        )
      runCurrent()

      vm.setMode(com.example.filecommander.ai.AiMode.CHAT)

      // First message builds context
      vm.onInputChanged("m1")
      vm.sendChatPrompt()
      runCurrent()
      assertEquals(1, scans)

      // Second message fails; retry succeeds without duplicating User bubble
      vm.onInputChanged("m2")
      vm.sendChatPrompt()
      runCurrent()
      assertEquals(1, scans)
      val err = vm.messagesChat.value.filterIsInstance<ChatMessage.AiError>().single()
      assertTrue(err.retryable)
      assertEquals(2, vm.messagesChat.value.count { it is ChatMessage.User })

      vm.retry(err.id)
      runCurrent()
      assertEquals(1, scans)
      assertEquals(2, vm.messagesChat.value.count { it is ChatMessage.User })

      // Toggle recursive -> rebuilds context
      vm.onRecursiveChanged(true)
      runCurrent()
      vm.onInputChanged("m3")
      vm.sendChatPrompt()
      runCurrent()
      assertEquals(2, scans)

      // Push past 10 turns (5 more exchanges)
      for (i in 4..8) {
        vm.onInputChanged("m$i")
        vm.sendChatPrompt()
        runCurrent()
      }
      assertEquals(10, vm.chatHistory.value.size)
    }

  @Test
  fun chatPlanIntentSetsSuggestionAndHandoffSwitchesWithoutAutoSend() = runTest(testDispatcher) {
    val root = Paths.get("/tmp/handoff")
    val entries = listOf(FileEntry(1, root.resolve("doc.pdf"), "doc.pdf", 2048L, 1_700_000_000_000L))
    var planCalls = 0
    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = root.toString()),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ ->
          planCalls += 1
          Result.success("{}")
        },
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
        buildChatContext = { r, rec, _ ->
          com.example.filecommander.ai.chat.ChatContextBuilder.fromEntries(r, rec, entries)
        },
        chatWithContext = { _, _, _ ->
          Result.success("I'm read-only — switch to Plan mode to make changes.")
        },
      )
    runCurrent()

    assertFalse(AiChatViewModel.hasPlanIntent("summarize this folder"))
    assertFalse(AiChatViewModel.hasPlanIntent("what can I remove later?"))
    assertTrue(AiChatViewModel.hasPlanIntent("move all pdfs to PDFs"))
    assertTrue(AiChatViewModel.hasPlanIntent("Apply rules to Downloads"))

    vm.setMode(com.example.filecommander.ai.AiMode.CHAT)
    vm.onInputChanged("summarize this folder")
    vm.sendChatPrompt()
    runCurrent()
    assertNull(vm.messagesChat.value.filterIsInstance<ChatMessage.AiText>().last().planSuggestion)

    val movePrompt = "move all pdfs to PDFs"
    vm.onInputChanged(movePrompt)
    vm.sendChatPrompt()
    runCurrent()
    val suggestionBubble = vm.messagesChat.value.filterIsInstance<ChatMessage.AiText>().last()
    assertEquals(movePrompt, suggestionBubble.planSuggestion)

    vm.handoffToPlan(suggestionBubble.planSuggestion!!)
    runCurrent()

    assertEquals(com.example.filecommander.ai.AiMode.PLAN, vm.mode.value)
    assertEquals(movePrompt, vm.input.value)
    assertEquals(0, planCalls)
    val info = vm.messagesPlan.value.last() as ChatMessage.AiInfo
    assertEquals(AiChatViewModel.MSG_SWITCHED_FROM_CHAT, info.text)
  }

  @Test
  fun switchingModeWhileInFlightCancelsRequestAndAddsInfoBubble() = runTest(testDispatcher) {
    val root = Paths.get("/tmp/cancel-switch")
    val entries = listOf(FileEntry(1, root.resolve("a.pdf"), "a.pdf", 1024L, 1_700_000_000_000L))
    val gate = kotlinx.coroutines.CompletableDeferred<Result<String>>()
    val vm =
      AiChatViewModel(
        uiPreferences = FakeAiUiPreferences(initialFolder = root.toString()),
        settingsRepository = FakeAiSettingsRepository(),
        planSessionHolder = AiPlanSessionHolder(),
        generateJson = { _, _, _ -> gate.await() },
        scanFolder = { _, _, _ -> entries },
        buildBatches = ::singleBatch,
        applyStateFlow = MutableStateFlow(AiApplyState.Idle),
        ioDispatcher = testDispatcher,
        buildChatContext = { r, rec, _ ->
          com.example.filecommander.ai.chat.ChatContextBuilder.fromEntries(r, rec, entries)
        },
        chatWithContext = { _, _, _ -> gate.await() },
      )
    runCurrent()

    vm.setMode(com.example.filecommander.ai.AiMode.CHAT)
    vm.onInputChanged("Hello")
    vm.sendChatPrompt()
    runCurrent()
    assertTrue(vm.isChatResponding.value)

    vm.setMode(com.example.filecommander.ai.AiMode.PLAN)
    runCurrent()
    assertFalse(vm.isChatResponding.value)
    assertTrue(
      vm.messagesChat.value.any {
        it is ChatMessage.AiInfo && it.text == AiChatViewModel.MSG_CHAT_CANCELLED_SWITCH
      }
    )

    vm.onInputChanged("Sort files")
    vm.sendPrompt()
    runCurrent()
    assertTrue(vm.isPlanning.value)

    vm.setMode(com.example.filecommander.ai.AiMode.CHAT)
    runCurrent()
    assertFalse(vm.isPlanning.value)
    assertTrue(
      vm.messagesPlan.value.any {
        it is ChatMessage.AiInfo && it.text == AiChatViewModel.MSG_PLAN_CANCELLED_SWITCH
      }
    )
  }
}


