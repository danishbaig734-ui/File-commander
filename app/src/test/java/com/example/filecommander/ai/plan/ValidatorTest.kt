package com.example.filecommander.ai.plan

import com.example.filecommander.ai.FileEntry
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ValidatorTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private fun entry(root: Path, id: Int, rel: String): FileEntry =
    FileEntry(id = id, path = root.resolve(rel), relativePath = rel, sizeBytes = 1024L, modifiedMillis = 0L)

  @Test
  fun `valid actions mapped, invalid and duplicate ids dropped to rejections`() {
    val root = tempFolder.newFolder("Downloads").toPath()
    val entries =
      listOf(
        entry(root, 1, "doc.pdf"),
        entry(root, 2, "old.tmp"),
        entry(root, 3, "mystery.xyz"),
        entry(root, 4, "img.png"),
        entry(root, 5, "leftover.txt"),
      )

    val plan =
      Validator.validate(
        root = root,
        entries = entries,
        summary = "Organize files",
        rawFolders = listOf("Documents/Marksheets", "../../bad", "/abs", "Documents/Marksheets"),
        rawActions =
          listOf(
            RawPlanAction(1, "move", dest = "Documents/Marksheets", reason = "Move PDF"),
            RawPlanAction(1, "trash", reason = "Duplicate id should be dropped"),
            RawPlanAction(99, "trash", reason = "Unknown id"),
            RawPlanAction(2, "trash", reason = "Obsolete temp file"),
            RawPlanAction(3, "keep", reason = "Unclear file"),
            RawPlanAction(4, "rename", newName = "Sunset Photo.png", reason = "Clean name"),
          ),
        rawUnrecognized =
          listOf(
            RawUnrecognized(3, "Unknown format"),
            RawUnrecognized(123, "Should be dropped"),
          ),
      )

    assertEquals(4, plan.actions.size)
    assertEquals(ActionType.MOVE, plan.actions[0].type)
    assertEquals("Documents/Marksheets", plan.actions[0].destRelative)
    assertEquals(ActionType.TRASH, plan.actions[1].type)
    assertEquals(ActionType.KEEP, plan.actions[2].type)
    assertEquals(ActionType.RENAME, plan.actions[3].type)
    assertEquals("Sunset Photo", plan.actions[3].newNameBase)
    assertFalse(plan.actions[3].extensionChanged)

    assertEquals(2, plan.rejections.size)
    assertEquals(1, plan.rejections[0].fileId)
    assertEquals(99, plan.rejections[1].fileId)

    assertEquals(listOf("Documents/Marksheets"), plan.folders)
    assertEquals(1, plan.unrecognized.size)
    assertEquals(3, plan.unrecognized[0].fileId)
    assertEquals("Other", plan.unrecognized[0].fallbackCategory)
    assertEquals(listOf(5), plan.unmentioned)
  }

  @Test
  fun `dest validation rejects traversal and absolute paths and accepts nested relative`() {
    val root = tempFolder.newFolder("Root").toPath()

    assertNull(Validator.sanitizeDestRelative(root, "../../etc"))
    assertNull(Validator.sanitizeDestRelative(root, "/abs/path"))
    assertNull(Validator.sanitizeDestRelative(root, "C:\\Windows\\System32"))
    assertNull(Validator.sanitizeDestRelative(root, "Documents//Broken"))
    assertNull(Validator.sanitizeDestRelative(root, "Documents/../Escape"))
    assertNull(Validator.sanitizeDestRelative(root, "."))
    assertNull(Validator.sanitizeDestRelative(root, "   "))

    assertEquals("Documents/Marksheets", Validator.sanitizeDestRelative(root, "Documents/Marksheets"))
    assertEquals("Documents/Marksheets", Validator.sanitizeDestRelative(root, "Documents\\Marksheets\\"))
  }

  @Test
  fun `newName sanitization removes illegal chars and preserves original extension`() {
    val sanitized = Validator.sanitizeNewNameBase("Physics: Notes?.pdf", "scan_001.pdf")
    assertNotNull(sanitized)
    assertEquals("Physics Notes", sanitized!!.base)
    assertFalse(sanitized.extensionChanged)
    assertEquals("Physics Notes.pdf", Validator.finalFileName(sanitized.base, "scan_001.pdf"))

    val illegalOnly = Validator.sanitizeNewNameBase("<>:\"/\\|?*   ", "scan_001.pdf")
    assertNull(illegalOnly)
  }

  @Test
  fun `newName with different extension flags extensionChanged and keeps original`() {
    val sanitized = Validator.sanitizeNewNameBase("Converted.txt", "invoice.pdf")
    assertNotNull(sanitized)
    assertEquals("Converted", sanitized!!.base)
    assertTrue(sanitized.extensionChanged)
    assertEquals("Converted.pdf", Validator.finalFileName(sanitized.base, "invoice.pdf"))
  }

  @Test
  fun `move with invalid dest is rejected and becomes unmentioned`() {
    val root = tempFolder.newFolder("MoveReject").toPath()
    val entries = listOf(entry(root, 1, "a.pdf"))
    val plan =
      Validator.validate(
        root = root,
        entries = entries,
        summary = "",
        rawFolders = emptyList(),
        rawActions = listOf(RawPlanAction(1, "move", dest = "../../etc")),
        rawUnrecognized = emptyList(),
      )

    assertTrue(plan.actions.isEmpty())
    assertEquals(1, plan.rejections.size)
    assertEquals(listOf(1), plan.unmentioned)
  }

  @Test
  fun `move with empty sanitized newName ignores newName and keeps move`() {
    val root = tempFolder.newFolder("MoveKeep").toPath()
    val entries = listOf(entry(root, 1, "report.pdf"))
    val plan =
      Validator.validate(
        root = root,
        entries = entries,
        summary = "",
        rawFolders = emptyList(),
        rawActions = listOf(RawPlanAction(1, "move", dest = "Docs", newName = "???...")),
        rawUnrecognized = emptyList(),
      )

    assertEquals(1, plan.actions.size)
    assertEquals(ActionType.MOVE, plan.actions[0].type)
    assertEquals("Docs", plan.actions[0].destRelative)
    assertNull(plan.actions[0].newNameBase)
    assertTrue(plan.rejections.isEmpty())
  }

  @Test
  fun `resolveDestination accepts STORAGE subfolder and rejects unsafe destinations`() {
    val storage = tempFolder.newFolder("Storage").toPath().toAbsolutePath().normalize()
    val root = storage.resolve("Download")
    com.example.filecommander.util.PathTokens.setStorageRootForTest(storage)
    try {
      val resolved = Validator.resolveDestination(root, "{STORAGE}/PDFs")
      assertEquals(storage.resolve("PDFs"), resolved)
      assertEquals("{STORAGE}/PDFs", Validator.sanitizeDestination(root, "{STORAGE}/PDFs"))

      assertNull(Validator.resolveDestination(root, "../x"))
      assertNull(Validator.resolveDestination(root, "/data/data/com.example"))
      assertNull(Validator.resolveDestination(root, "{STORAGE}"))
      assertNull(Validator.resolveDestination(root, "{STORAGE}/Android/data/x"))
      assertNull(Validator.resolveDestination(root, "{STORAGE}/Android/obb/x"))
      assertNull(Validator.resolveDestination(root, "{STORAGE}/.filecommander_trash/x"))
      assertNull(Validator.resolveDestination(root, "{STORAGE}/.filecommander_folders.json"))
      assertNull(Validator.resolveDestination(root, "{STORAGE}/.hidden/x"))
      assertNull(Validator.resolveDestination(root, "Sub/.hidden"))
      assertNull(Validator.resolveDestination(root, storage.toString()))
    } finally {
      com.example.filecommander.util.PathTokens.setStorageRootForTest(null)
    }
  }

  @Test
  fun `validate populates sanitized folderCaptions for valid destinations only`() {
    val storage = tempFolder.newFolder("StorageNotes").toPath().toAbsolutePath().normalize()
    val root = storage.resolve("Download")
    com.example.filecommander.util.PathTokens.setStorageRootForTest(storage)
    try {
      val entries = listOf(entry(root, 1, "app.apk"))
      val plan =
        Validator.validate(
          root = root,
          entries = entries,
          summary = "Group apps",
          rawFolders = listOf("{STORAGE}/APKs/Apps"),
          rawActions = listOf(RawPlanAction(1, "move", dest = "{STORAGE}/APKs/Apps")),
          rawUnrecognized = emptyList(),
          rawFolderNotes =
            listOf(
              RawFolderNote("{STORAGE}/APKs/Apps", "app installers\ngrouped by type"),
              RawFolderNote("{STORAGE}/Android/data/bad", "should be rejected"),
              RawFolderNote("{STORAGE}/.filecommander_trash/x", "should be rejected"),
            ),
        )

      assertEquals(mapOf("{STORAGE}/APKs/Apps" to "app installers grouped by type"), plan.folderCaptions)
      assertEquals(listOf("{STORAGE}/APKs/Apps"), plan.folders)
    } finally {
      com.example.filecommander.util.PathTokens.setStorageRootForTest(null)
    }
  }

  @Test
  fun `validate merges folderCaptions precedence and supplies fallback for blank caption`() {
    val storage = tempFolder.newFolder("StorageMerge").toPath().toAbsolutePath().normalize()
    val root = storage.resolve("Download")
    com.example.filecommander.util.PathTokens.setStorageRootForTest(storage)
    try {
      val entries =
        listOf(
          entry(root, 1, "a.apk"),
          entry(root, 2, "b.pdf"),
          entry(root, 3, "c.zip"),
        )
      val plan =
        Validator.validate(
          root = root,
          entries = entries,
          summary = "Merge",
          rawFolders = emptyList(),
          rawActions =
            listOf(
              RawPlanAction(1, "move", dest = "{STORAGE}/APKs"),
              RawPlanAction(2, "move", dest = "{STORAGE}/PDFs"),
              RawPlanAction(3, "move", dest = "{STORAGE}/Archives"),
            ),
          rawUnrecognized = emptyList(),
          rawFolderNotes =
            listOf(
              RawFolderNote("{STORAGE}/APKs", "from folders array"),
              RawFolderNote("{STORAGE}/Archives", "   "),
            ),
          rawFolderCaptions =
            listOf(
              RawFolderNote("{STORAGE}/APKs", "should not override folders"),
              RawFolderNote("{STORAGE}/PDFs", "from extra captions"),
            ),
          existingCaptions =
            mapOf(
              "{STORAGE}/PDFs" to "existing pdf tag",
              "{STORAGE}/Archives" to "saved archive tag",
            ),
        )

      assertEquals("from folders array", plan.folderCaptions["{STORAGE}/APKs"])
      assertEquals("from extra captions", plan.folderCaptions["{STORAGE}/PDFs"])
      assertEquals("saved archive tag", plan.folderCaptions["{STORAGE}/Archives"])
    } finally {
      com.example.filecommander.util.PathTokens.setStorageRootForTest(null)
    }
  }
}
