package com.example.filecommander.ai

import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileScanTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private fun writeFile(base: Path, relative: String, content: String = "hello"): Path {
    val target = base.resolve(relative)
    Files.createDirectories(target.parent)
    Files.write(target, content.toByteArray())
    return target
  }

  @Test
  fun `scan skips trash directory, dotfiles, and hidden directories`() {
    val root = tempFolder.newFolder("Downloads").toPath()
    writeFile(root, "b_invoice.pdf", "pdfdata")
    writeFile(root, "a_photo.jpg", "imgdata")
    writeFile(root, ".hidden.txt")
    writeFile(root, ".nomedia")
    writeFile(root, ".hidden_dir/inside.pdf")
    writeFile(root, ".filecommander_trash/deleted.pdf")
    writeFile(root, ".filecommander_trash/nested/old.zip")
    writeFile(root, "sub/c_notes.md")

    val progressCounts = mutableListOf<Int>()
    val results = FileScan.scan(root = root, recursive = true) { progressCounts.add(it) }

    assertEquals(
      listOf("a_photo.jpg", "b_invoice.pdf", "sub/c_notes.md"),
      results.map { it.relativePath },
    )
    assertEquals(listOf(1, 2, 3), results.map { it.id })
    assertEquals(listOf(1, 2, 3), progressCounts)
    assertTrue(results.none { it.relativePath.contains(".filecommander_trash") })
    assertTrue(results.none { it.relativePath.startsWith(".") })
    assertEquals(7L, results[0].sizeBytes)
  }

  @Test
  fun `scan with recursive false scans only top folder`() {
    val root = tempFolder.newFolder("TopOnly").toPath()
    writeFile(root, "top1.txt")
    writeFile(root, "top2.pdf")
    writeFile(root, "nested/deep.txt")
    writeFile(root, "nested/deeper/file.png")

    val results = FileScan.scan(root = root, recursive = false)

    assertEquals(listOf("top1.txt", "top2.pdf"), results.map { it.relativePath })
    assertEquals(listOf(1, 2), results.map { it.id })
  }

  @Test
  fun `scan skips symbolic links`() {
    val root = tempFolder.newFolder("LinksRoot").toPath()
    val outside = tempFolder.newFolder("Outside").toPath()
    val outsideFile = writeFile(outside, "target.txt", "secret")
    writeFile(root, "regular.txt", "ok")

    try {
      Files.createSymbolicLink(root.resolve("link_to_file.txt"), outsideFile)
      Files.createSymbolicLink(root.resolve("link_to_dir"), outside)
    } catch (_: Exception) {
      // Environment does not allow creating symlinks; skip assertion.
      return
    }

    val results = FileScan.scan(root = root, recursive = true)
    assertEquals(listOf("regular.txt"), results.map { it.relativePath })
    assertFalse(results.any { it.relativePath.contains("link_") })
  }
}
