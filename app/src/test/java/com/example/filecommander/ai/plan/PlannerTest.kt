package com.example.filecommander.ai.plan

import com.example.filecommander.ai.FileEntry
import com.example.filecommander.data.Condition
import com.example.filecommander.data.ConflictPolicy
import com.example.filecommander.data.Rule as FileRule
import com.example.filecommander.util.FolderNoteStore
import com.example.filecommander.util.PathTokens
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlannerTest {

  @get:Rule val tempFolder = TemporaryFolder()

  @After
  fun tearDown() {
    PathTokens.setStorageRootForTest(null)
  }

  private fun createRealEntries(root: Path, count: Int): List<FileEntry> =
    (1..count).map { id ->
      val name = "file_%03d.pdf".format(id)
      val file = root.resolve(name)
      Files.write(file, "content-$id".toByteArray())
      FileEntry(id = id, path = file, relativePath = name, sizeBytes = 1024L, modifiedMillis = 1_700_000_000_000L)
    }

  @Test
  fun `response schema is valid JSON with required actions`() {
    val schema = Json.parseToJsonElement(PlannerPrompts.RESPONSE_SCHEMA_JSON).jsonObject
    assertEquals("OBJECT", schema["type"].toString().trim('"'))
    assertTrue(schema["required"].toString().contains("actions"))
  }

  @Test
  fun `plan calls fake generator, validates actions, computes unmentioned, and makes no fs changes`() =
    runTest {
      val root = tempFolder.newFolder("PlanRoot").toPath()
      val entries = createRealEntries(root, 3)
      val progress = mutableListOf<Pair<Int, Int>>()
      var capturedSystem = ""
      var capturedUser = ""
      var capturedSchema = ""

      val planner = Planner { system, user, schema ->
        capturedSystem = system
        capturedUser = user
        capturedSchema = schema
        Result.success(
          """
          {
            "summary": "Sorted PDFs into Documents.",
            "folders": [{"path": "Documents", "caption": "PDF documents"}],
            "actions": [
              {"id": 1, "action": "move", "dest": "Documents", "reason": "PDF document"},
              {"id": 2, "action": "rename", "newName": "Notes: Final?.pdf", "reason": "Clean title"},
              {"id": 999, "action": "trash", "reason": "Invented id"}
            ],
            "unrecognized": []
          }
          """
            .trimIndent()
        )
      }

      val plan =
        planner.plan(
          root = root,
          entries = entries,
          userInstruction = "Organize neatly",
          onBatch = { idx, total -> progress.add(idx to total) },
        )

      assertEquals(PlannerPrompts.SYSTEM_PROMPT, capturedSystem)
      assertEquals(PlannerPrompts.RESPONSE_SCHEMA_JSON, capturedSchema)
      assertTrue(capturedUser.contains("This is batch 1 of 1. Plan only the files in this batch."))
      assertEquals(listOf(1 to 1), progress)

      assertEquals("Sorted PDFs into Documents.", plan.summary)
      assertEquals(2, plan.actions.size)
      assertEquals(ActionType.MOVE, plan.actions[0].type)
      assertEquals("Notes Final", plan.actions[1].newNameBase)
      assertEquals(1, plan.rejections.size)
      assertEquals(listOf(3), plan.unmentioned)
      assertTrue(plan.failedBatches.isEmpty())

      // Zero filesystem changes
      assertEquals(3, Files.list(root).count())
      assertTrue(Files.exists(root.resolve("file_001.pdf")))
      assertTrue(Files.exists(root.resolve("file_002.pdf")))
      assertTrue(Files.exists(root.resolve("file_003.pdf")))
    }

  @Test
  fun `parse failure retries once with repair prompt and succeeds`() = runTest {
    val root = tempFolder.newFolder("RepairSuccess").toPath()
    val entries = createRealEntries(root, 1)
    val prompts = mutableListOf<String>()
    var callCount = 0

    val planner = Planner { _, user, _ ->
      callCount += 1
      prompts.add(user)
      if (callCount == 1) {
        Result.success("{not valid json")
      } else {
        Result.success("""{"summary":"Fixed","actions":[{"id":1,"action":"keep"}]}""")
      }
    }

    val plan = planner.plan(root, entries, "Sort")

    assertEquals(2, callCount)
    assertTrue(prompts[1].contains("Return valid JSON only matching the schema."))
    assertEquals(1, plan.actions.size)
    assertEquals(ActionType.KEEP, plan.actions[0].type)
    assertTrue(plan.failedBatches.isEmpty())
  }

  @Test
  fun `failed batch retried once then recorded while continuing remaining batches`() = runTest {
    val root = tempFolder.newFolder("MultiBatch").toPath()
    val entries = createRealEntries(root, 160) // 2 batches: 150 + 10
    val prompts = mutableListOf<String>()
    var batch1Calls = 0
    var batch2Calls = 0

    val planner = Planner { _, user, _ ->
      prompts.add(user)
      if (user.contains("This is batch 1 of 2.")) {
        batch1Calls += 1
        Result.success("broken json {{{")
      } else {
        batch2Calls += 1
        Result.success("""{"summary":"Batch 2 ok","actions":[{"id":151,"action":"keep"}]}""")
      }
    }

    val plan = planner.plan(root, entries, "Organize all")

    assertEquals(2, batch1Calls)
    assertEquals(1, batch2Calls)
    assertEquals(listOf(1), plan.failedBatches)
    assertEquals(listOf(151), plan.actions.map { it.fileId })
    assertEquals(159, plan.unmentioned.size)
    assertTrue(prompts[1].contains("Return valid JSON only matching the schema."))
  }

  @Test
  fun `cancellation stops processing before invoking generator`() = runTest {
    val root = tempFolder.newFolder("Cancelled").toPath()
    val entries = createRealEntries(root, 2)
    var calls = 0

    val planner = Planner { _, _, _ ->
      calls += 1
      Result.success("""{"actions":[]}""")
    }

    val plan = planner.plan(root, entries, "Sort", isCancelled = { true })

    assertEquals(0, calls)
    assertTrue(plan.actions.isEmpty())
    assertTrue(plan.failedBatches.isEmpty())
  }

  @Test
  fun `plan accepts STORAGE folder captions and resolves enabled ruleApplications deduped`() =
    runTest {
      val storage = tempFolder.newFolder("StoragePlanner").toPath().toAbsolutePath().normalize()
      val download = storage.resolve("Download")
      val scanExtra = storage.resolve("DocsSource")
      val pdfDest = storage.resolve("PDFs")
      Files.createDirectories(download)
      Files.createDirectories(scanExtra)
      Files.createDirectories(pdfDest)
      PathTokens.setStorageRootForTest(storage)

      val apkFile = download.resolve("myapp.apk")
      val existingPdf = download.resolve("already_planned.pdf")
      val extraPdf = scanExtra.resolve("rule_match.pdf")
      Files.writeString(apkFile, "apk")
      Files.writeString(existingPdf, "pdf1")
      Files.writeString(extraPdf, "pdf2")

      val entries =
        listOf(
          FileEntry(1, apkFile, "myapp.apk", 1024L, 0L),
          FileEntry(2, existingPdf, "already_planned.pdf", 1024L, 0L),
        )

      val enabledRule =
        FileRule(
          id = "r1",
          name = "PDFs",
          enabled = true,
          sourceFolders = listOf(download.toString(), scanExtra.toString()),
          recursive = true,
          destinationFolder = pdfDest.toString(),
          conflictPolicy = ConflictPolicy.SKIP,
          conditions = listOf(Condition.ExtensionIn(setOf("pdf"))),
        )
      val disabledRule =
        FileRule(
          id = "r2",
          name = "OldArchive",
          enabled = false,
          sourceFolders = listOf(download.toString()),
          destinationFolder = storage.resolve("Archive").toString(),
          conditions = listOf(Condition.ExtensionIn(setOf("zip"))),
        )

      var capturedPayload = ""
      val planner = Planner { _, user, _ ->
        capturedPayload = user.substringBefore("\n\nThis is batch")
        Result.success(
          """
          {
            "summary": "Grouped apps and applied PDFs rule.",
            "folders": [
              {"path": "{STORAGE}/APKs/Apps", "caption": "app installers grouped by type"}
            ],
            "folderCaptions": [],
            "ruleApplications": [
              {"ruleName": "PDFs", "reason": "Move PDFs via rule"},
              {"ruleName": "OldArchive", "reason": "Try disabled"},
              {"ruleName": "MissingRule", "reason": "Try missing"}
            ],
            "actions": [
              {"id": 1, "action": "move", "dest": "{STORAGE}/APKs/Apps", "reason": "APK file"},
              {"id": 2, "action": "keep", "reason": "Already handled by AI"}
            ],
            "unrecognized": []
          }
          """
            .trimIndent()
        )
      }

      val plan =
        planner.plan(
          root = download,
          entries = entries,
          userInstruction = "Apply PDFs rule and group APKs",
          existingRules = listOf(enabledRule, disabledRule),
          scanRule = { listOf(existingPdf, extraPdf) },
        )

      // existingRules (including disabled) included in payload
      val parsedPayload = Json.parseToJsonElement(capturedPayload).jsonObject
      val sentRuleNames =
        parsedPayload["existingRules"]!!.jsonArray.map {
          it.jsonObject["name"]!!.jsonPrimitive.content
        }
      assertEquals(listOf("PDFs", "OldArchive"), sentRuleNames)

      // Folder caption preserved
      assertEquals(
        "app installers grouped by type",
        plan.folderCaptions["{STORAGE}/APKs/Apps"],
      )

      // Enabled rule applied once, extra file injected, already_planned.pdf deduped
      assertEquals(listOf("PDFs"), plan.rulesApplied)
      assertEquals(1, plan.extraEntries.size)
      assertEquals(extraPdf, plan.extraEntries.single().path)

      val ruleAction = plan.actions.single { it.fromRuleName == "PDFs" }
      assertEquals(ActionType.MOVE, ruleAction.type)
      assertEquals("{STORAGE}/PDFs", ruleAction.destRelative)
      assertEquals(ConflictPolicy.SKIP, ruleAction.conflictPolicy)
      assertEquals(scanExtra.toString(), ruleAction.pruneBoundaryPath)
      assertEquals("from rule: PDFs", plan.folderCaptions["{STORAGE}/PDFs"])

      // Disabled and missing rules rejected cleanly
      assertEquals(2, plan.rejections.size)
      assertTrue(plan.rejections.any { it.reason.contains("disabled", ignoreCase = true) })
      assertTrue(plan.rejections.any { it.reason.contains("not found", ignoreCase = true) })

      // Verify FolderNoteStore round-trip
      FolderNoteStore.saveMerged(plan.folderCaptions)
      assertEquals(
        "app installers grouped by type",
        FolderNoteStore.getCaption("{STORAGE}/APKs/Apps"),
      )
    }
}
