package com.example.filecommander.ai.chat

import com.example.filecommander.ai.FileEntry
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatContextTest {

  @Test
  fun smallFolderIncludesAllFilesAndComputesStats() {
    val root = Paths.get("/storage/emulated/0/Download")
    val entries =
      listOf(
        FileEntry(1, root.resolve("report.pdf"), "report.pdf", 10_000L, 1_700_000_000_000L),
        FileEntry(2, root.resolve("Docs/2024/a.pdf"), "Docs/2024/a.pdf", 50_000L, 1_710_000_000_000L),
        FileEntry(3, root.resolve("Docs/2024/sub/b.JPG"), "Docs/2024/sub/b.JPG", 5_000L, 1_720_000_000_000L),
        FileEntry(4, root.resolve("README"), "README", 100L, 1_690_000_000_000L),
      )

    val context = ChatContextBuilder.fromEntries(root, recursive = true, entries = entries, scannedAt = 123L)

    assertEquals(4, context.totalFiles)
    assertEquals(65_100L, context.totalSizeBytes)
    assertFalse(context.filesTruncated)
    assertEquals(4, context.filesSample.size)
    assertFalse(context.rootLabel.contains("/storage"))
    assertEquals("pdf" to 2, context.extensionBreakdown.first())
    assertTrue(context.extensionBreakdown.contains("jpg" to 1))
    assertTrue(context.extensionBreakdown.contains("(none)" to 1))
    // Folder breakdown caps depth at 2
    assertEquals(listOf("(root)" to 2, "Docs/2024" to 2), context.folderBreakdown)
    assertEquals("Docs/2024/a.pdf", context.largestFiles.first().relativePath)
    assertEquals("Docs/2024/sub/b.JPG", context.recentlyModified.first().relativePath)
  }

  @Test
  fun largeFolderCapsSampleAt200AndMarksTruncated() {
    val root = Paths.get("/tmp/big")
    val entries =
      (1..550).map { i ->
        val name = "folder_${i % 25}/sub_${i % 3}/file_%04d.txt".format(i)
        FileEntry(
          id = i,
          path = root.resolve(name),
          relativePath = name,
          sizeBytes = (i * 1_000L),
          modifiedMillis = 1_700_000_000_000L + (i * 1_000L),
        )
      }

    val context = ChatContextBuilder.fromEntries(root, recursive = true, entries = entries, scannedAt = 999L)

    assertEquals(550, context.totalFiles)
    assertTrue(context.filesTruncated)
    assertEquals(200, context.filesSample.size)
    assertEquals(20, context.largestFiles.size)
    assertEquals(20, context.recentlyModified.size)
    assertEquals(20, context.folderBreakdown.size)
    // Largest file is included
    assertTrue(context.filesSample.any { it.id == 550 })
    // First alphabetically is included
    assertTrue(context.filesSample.any { it.id == 25 }) // folder_0
  }

  @Test
  fun sanitizeRelativePathStripsAbsoluteStoragePaths() {
    val root = Paths.get("/storage/emulated/0/Download")
    val file = root.resolve("Invoices/jan.pdf")
    val sanitized = ChatContextBuilder.sanitizeRelativePath(file.toString(), root, file)
    assertEquals("Invoices/jan.pdf", sanitized)
    assertFalse(sanitized.contains("/storage"))
  }
}
