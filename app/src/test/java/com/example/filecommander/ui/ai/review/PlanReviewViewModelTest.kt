package com.example.filecommander.ui.ai.review

import com.example.filecommander.ai.FileEntry
import com.example.filecommander.ai.plan.ActionType
import com.example.filecommander.ai.plan.AiPlan
import com.example.filecommander.ai.plan.AiPlanSession
import com.example.filecommander.ai.plan.AiPlanSessionHolder
import com.example.filecommander.ai.plan.PlanAction
import com.example.filecommander.ai.plan.PlanRejection
import com.example.filecommander.ai.plan.Planner
import com.example.filecommander.ai.plan.Unrecognized
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class PlanReviewViewModelTest {

  @get:Rule val tempFolder = TemporaryFolder()
  private val testDispatcher = UnconfinedTestDispatcher()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun buildSession(root: Path): AiPlanSession {
    val entries =
      listOf(
        FileEntry(1, root.resolve("marksheet.pdf"), "marksheet.pdf", 1024L, 0L),
        FileEntry(2, root.resolve("IMG_1234.jpg"), "IMG_1234.jpg", 2048L, 0L),
        FileEntry(3, root.resolve("old_setup.apk"), "old_setup.apk", 4096L, 0L),
        FileEntry(4, root.resolve("mystery.bin"), "mystery.bin", 512L, 0L),
        FileEntry(5, root.resolve("forgotten.txt"), "forgotten.txt", 256L, 0L),
      )
    val plan =
      AiPlan(
        root = root,
        summary = "Organize 5 files",
        folders = listOf("Documents/Marksheets"),
        actions =
          listOf(
            PlanAction(1, ActionType.MOVE, destRelative = "Documents/Marksheets", reason = "Academic"),
            PlanAction(2, ActionType.RENAME, newNameBase = "Beach", reason = "Clean", extensionChanged = true),
            PlanAction(3, ActionType.TRASH, reason = "Old installer"),
            PlanAction(4, ActionType.KEEP, reason = "Ambiguous"),
          ),
        unrecognized = listOf(Unrecognized(4, "Ambiguous", "Other")),
        unmentioned = listOf(5),
        rejections = listOf(PlanRejection(99, "{id:99}", "Unknown file id")),
        failedBatches = listOf(2),
      )
    return AiPlanSession(plan, entries, "Organize", recursive = false)
  }

  @Test
  fun `sections and counts initialize accurately and update on edits`() {
    val root = tempFolder.newFolder("Downloads").toPath()
    val holder = AiPlanSessionHolder()
    holder.setSession(buildSession(root))
    val vm = PlanReviewViewModel(holder, Planner { _, _, _ -> Result.failure(Exception("unused")) }, testDispatcher)

    val initial = vm.uiState.value
    assertEquals(1, initial.moveCount)
    assertEquals(1, initial.renameCount)
    assertEquals(1, initial.trashCount)
    assertEquals(1, initial.unrecognizedCount)
    assertEquals(1, initial.unmentionedCount)
    assertEquals(3, initial.applyCount)
    assertEquals(2, initial.skippedCount)

    // Unchecking trash updates counts
    vm.toggleChecked(3, false)
    assertEquals(0, vm.uiState.value.trashCount)
    assertEquals(2, vm.uiState.value.applyCount)
    assertTrue(vm.uiState.value.hasModifications)

    // Unrecognized cannot be checked without assignment
    vm.toggleChecked(4, true)
    assertFalse(vm.uiState.value.items[4]!!.checked)

    // Assigning Keep removes from unassigned count without incrementing applyCount
    vm.assignKeep(4)
    assertEquals(0, vm.uiState.value.unrecognizedCount)
    assertEquals(1, vm.uiState.value.keepCount)
    assertEquals(2, vm.uiState.value.applyCount)

    // Assigning Move to unmentioned checks it and increments applyCount
    assertTrue(vm.setMoveDestination(5, "Notes"))
    assertEquals(0, vm.uiState.value.unmentionedCount)
    assertEquals(2, vm.uiState.value.moveCount)
    assertEquals(3, vm.uiState.value.applyCount)
  }

  @Test
  fun `removing folder chip warns when checked moves still reference it`() {
    val root = tempFolder.newFolder("WarnRoot").toPath()
    val holder = AiPlanSessionHolder()
    holder.setSession(buildSession(root))
    val vm = PlanReviewViewModel(holder, Planner { _, _, _ -> Result.failure(Exception("unused")) }, testDispatcher)

    vm.removeFolderChip("Documents/Marksheets")

    assertTrue(vm.uiState.value.folders.isEmpty())
    assertEquals(listOf("Documents/Marksheets"), vm.uiState.value.removedFoldersStillUsed)
    assertEquals(1, vm.uiState.value.moveCount) // action was NOT auto-removed
  }

  @Test
  fun `destination outside root is rejected`() {
    val root = tempFolder.newFolder("SafeRoot").toPath()
    val outside = tempFolder.newFolder("Outside").toPath()
    val holder = AiPlanSessionHolder()
    holder.setSession(buildSession(root))
    val vm = PlanReviewViewModel(holder, Planner { _, _, _ -> Result.failure(Exception("unused")) }, testDispatcher)

    assertFalse(vm.setMoveDestination(1, "../../etc"))
    assertFalse(vm.setMoveDestination(1, "/abs/path"))
    assertFalse(vm.setMoveDestinationAbsolute(1, outside.toAbsolutePath().toString()))
    assertFalse(vm.setMoveDestinationAbsolute(1, root.toAbsolutePath().toString()))
    assertEquals("Documents/Marksheets", vm.uiState.value.items[1]!!.destRelative)
  }

  @Test
  fun `editing rename base preserves original extension and clears extensionChanged warning`() {
    val root = tempFolder.newFolder("RenameRoot").toPath()
    val holder = AiPlanSessionHolder()
    holder.setSession(buildSession(root))
    val vm = PlanReviewViewModel(holder, Planner { _, _, _ -> Result.failure(Exception("unused")) }, testDispatcher)

    assertTrue(vm.uiState.value.items[2]!!.extensionChanged)
    vm.setRenameBase(2, "Sunset: View?.png")

    val updated = vm.uiState.value.items[2]!!
    assertEquals("Sunset View", updated.newNameBase)
    assertEquals(".jpg", updated.originalExtension)
    assertFalse(updated.extensionChanged)
  }

  @Test
  fun `storage destination outside selected root is accepted and captions persist`() =
    kotlinx.coroutines.test.runTest {
      val storage = tempFolder.newFolder("StorageVm").toPath().toAbsolutePath().normalize()
      val root = storage.resolve("Download")
      val pdfs = storage.resolve("PDFs")
      java.nio.file.Files.createDirectories(root)
      java.nio.file.Files.createDirectories(pdfs)

      com.example.filecommander.util.PathTokens.setStorageRootForTest(storage)
      try {
        val holder = AiPlanSessionHolder()
        holder.setSession(buildSession(root))
        val vm = PlanReviewViewModel(holder, Planner { _, _, _ -> Result.failure(Exception("unused")) }, testDispatcher)

        assertTrue(vm.setMoveDestinationAbsolute(1, pdfs.toString()))
        assertEquals("{STORAGE}/PDFs", vm.uiState.value.items[1]!!.destRelative)

        // Unsafe destinations rejected
        assertFalse(vm.setMoveDestination(1, "{STORAGE}"))
        assertFalse(vm.setMoveDestination(1, "{STORAGE}/Android/data/x"))
        assertFalse(vm.setMoveDestination(1, "{STORAGE}/.filecommander_trash/x"))
        assertFalse(vm.setMoveDestination(1, "{STORAGE}/.filecommander_folders.json"))

        // Caption update stays in memory until Apply (persistFolderCaptions)
        vm.updateFolderCaption("{STORAGE}/PDFs", "all saved pdf documents")
        assertEquals("all saved pdf documents", vm.uiState.value.captionFor("{STORAGE}/PDFs"))
        assertEquals(
          null,
          com.example.filecommander.util.FolderNoteStore.getCaption("{STORAGE}/PDFs"),
        )
        vm.persistFolderCaptions()

        assertEquals(
          "all saved pdf documents",
          com.example.filecommander.util.FolderNoteStore.getCaption("{STORAGE}/PDFs"),
        )

        val moveOps =
          vm.buildFileOps("run-1").filterIsInstance<com.example.filecommander.engine.ops.MoveOp>()
        assertEquals(1, moveOps.size)
        assertEquals(pdfs, moveOps.single().destDir)
        assertEquals("{STORAGE}/PDFs", moveOps.single().rawDestination)
      } finally {
        com.example.filecommander.util.PathTokens.setStorageRootForTest(null)
      }
    }

  @Test
  fun `rule extraEntries and metadata are merged and preserved in MoveOp`() =
    kotlinx.coroutines.test.runTest {
      val storage = tempFolder.newFolder("RuleVmStorage").toPath().toAbsolutePath().normalize()
      val root = storage.resolve("Download")
      val otherSource = storage.resolve("Documents")
      val pdfs = storage.resolve("PDFs")
      java.nio.file.Files.createDirectories(root)
      java.nio.file.Files.createDirectories(otherSource)
      java.nio.file.Files.createDirectories(pdfs)
      com.example.filecommander.util.PathTokens.setStorageRootForTest(storage)
      try {
        val extraEntry =
          FileEntry(10, otherSource.resolve("tax.pdf"), "tax.pdf", 2048L, 0L)
        val plan =
          AiPlan(
            root = root,
            summary = "Rule applied",
            folders = listOf("{STORAGE}/PDFs"),
            folderCaptions = mapOf("{STORAGE}/PDFs" to "from rule: PDFs"),
            rulesApplied = listOf("PDFs"),
            extraEntries = listOf(extraEntry),
            actions =
              listOf(
                PlanAction(
                  fileId = 10,
                  type = ActionType.MOVE,
                  destRelative = "{STORAGE}/PDFs",
                  reason = "Rule: PDFs",
                  fromRuleName = "PDFs",
                  conflictPolicy = com.example.filecommander.data.ConflictPolicy.SKIP,
                  pruneBoundaryPath = otherSource.toString(),
                )
              ),
            unrecognized = emptyList(),
            unmentioned = emptyList(),
            rejections = emptyList(),
            failedBatches = emptyList(),
          )
        val holder = AiPlanSessionHolder()
        holder.setSession(AiPlanSession(plan, emptyList(), "Apply PDFs", recursive = false))
        val vm = PlanReviewViewModel(holder, Planner { _, _, _ -> Result.failure(Exception("unused")) }, testDispatcher)

        val item = vm.uiState.value.items[10]!!
        assertEquals("PDFs", item.fromRuleName)
        assertEquals("from rule: PDFs", vm.uiState.value.captionFor("{STORAGE}/PDFs"))

        val moveOp =
          vm.buildFileOps("run-rule")
            .filterIsInstance<com.example.filecommander.engine.ops.MoveOp>()
            .single()
        assertEquals(extraEntry.path, moveOp.source)
        assertEquals(pdfs, moveOp.destDir)
        assertEquals(com.example.filecommander.data.ConflictPolicy.SKIP, moveOp.conflictPolicy)
        assertEquals(otherSource, moveOp.pruneBoundary)
      } finally {
        com.example.filecommander.util.PathTokens.setStorageRootForTest(null)
      }
    }
}
