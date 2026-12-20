package com.example.filecommander.engine

import com.example.filecommander.data.Condition
import com.example.filecommander.data.Rule
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.FileTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule as JUnitRule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RuleEngineTest {

  @get:JUnitRule val tempFolder = TemporaryFolder()

  private fun createFile(root: Path, relativePath: String, content: ByteArray): Path {
    val file = root.resolve(relativePath)
    Files.createDirectories(file.parent)
    Files.write(file, content)
    return file.toAbsolutePath().normalize()
  }

  @Test
  fun `ExtensionIn matches extensions case-insensitively and skips hidden files`() {
    val source = tempFolder.newFolder("src_ext").toPath()
    val dest = tempFolder.newFolder("dst_ext").toPath()

    val pdf = createFile(source, "report.PDF", ByteArray(10))
    val nestedPng = createFile(source, "nested/image.png", ByteArray(20))
    createFile(source, "notes.txt", ByteArray(15))
    createFile(source, ".hidden.pdf", ByteArray(10))

    val rule =
      Rule(
        id = "ext-rule",
        name = "Docs and Images",
        sourceFolders = listOf(source.toString()),
        recursive = true,
        conditions = listOf(Condition.ExtensionIn(setOf("pdf", ".PNG"))),
        destinationFolder = dest.toString(),
      )

    val matches = scan(compileRule(rule))

    assertEquals(listOf(nestedPng, pdf).sorted(), matches)
    assertTrue(matches.all { it.isAbsolute })
  }

  @Test
  fun `SizeGreaterThan skips files below threshold and SizeLessThan skips larger files`() {
    val source = tempFolder.newFolder("src_size").toPath()
    val dest = tempFolder.newFolder("dst_size").toPath()

    createFile(source, "tiny.bin", ByteArray(50))
    createFile(source, "exact.bin", ByteArray(100))
    val medium = createFile(source, "medium.bin", ByteArray(250))
    val huge = createFile(source, "huge.bin", ByteArray(1000))

    val greaterRule =
      Rule(
        id = "size-gt",
        name = "Larger than 100 bytes",
        sourceFolders = listOf(source.toString()),
        conditions = listOf(Condition.SizeGreaterThan(100L)),
        destinationFolder = dest.toString(),
      )
    assertEquals(listOf(huge, medium).sorted(), scan(compileRule(greaterRule)))

    val rangeRule =
      Rule(
        id = "size-range",
        name = "Between 100 and 500 bytes",
        sourceFolders = listOf(source.toString()),
        conditions = listOf(Condition.SizeGreaterThan(100L), Condition.SizeLessThan(500L)),
        destinationFolder = dest.toString(),
      )
    assertEquals(listOf(medium), scan(compileRule(rangeRule)))
  }

  @Test
  fun `recursive false only scans top folder`() {
    val source = tempFolder.newFolder("src_nonrec").toPath()
    val dest = tempFolder.newFolder("dst_nonrec").toPath()

    val topFile = createFile(source, "top.log", ByteArray(12))
    createFile(source, "sub/deep.log", ByteArray(12))
    createFile(source, "sub/deeper/very_deep.log", ByteArray(12))

    val nonRecursiveRule =
      Rule(
        id = "non-rec",
        name = "Top folder only",
        sourceFolders = listOf(source.toString()),
        recursive = false,
        conditions = listOf(Condition.ExtensionIn(setOf("log"))),
        destinationFolder = dest.toString(),
      )

    assertEquals(listOf(topFile), scan(compileRule(nonRecursiveRule)))
  }

  @Test
  fun `NameContains and ModifiedAfter and ModifiedBefore filter accurately`() {
    val source = tempFolder.newFolder("src_meta").toPath()
    val dest = tempFolder.newFolder("dst_meta").toPath()

    val oldInvoice = createFile(source, "Invoice_2022.pdf", ByteArray(10))
    val targetInvoice = createFile(source, "INVOICE_2025.pdf", ByteArray(25))
    val futureInvoice = createFile(source, "invoice_2027.pdf", ByteArray(30))
    val otherFile = createFile(source, "summary_2025.pdf", ByteArray(40))

    Files.setLastModifiedTime(oldInvoice, FileTime.fromMillis(1_650_000_000_000L))
    Files.setLastModifiedTime(targetInvoice, FileTime.fromMillis(1_740_000_000_000L))
    Files.setLastModifiedTime(futureInvoice, FileTime.fromMillis(1_810_000_000_000L))
    Files.setLastModifiedTime(otherFile, FileTime.fromMillis(1_740_000_000_000L))

    val rule =
      Rule(
        id = "meta-rule",
        name = "2025 Invoices",
        sourceFolders = listOf(source.toString()),
        conditions =
          listOf(
            Condition.NameContains("invoice"),
            Condition.ModifiedAfter(1_700_000_000_000L),
            Condition.ModifiedBefore(1_800_000_000_000L),
          ),
        destinationFolder = dest.toString(),
      )

    assertEquals(listOf(targetInvoice), scan(compileRule(rule)))
  }

  @Test
  fun `scan skips missing folders gracefully and deduplicates overlapping sources`() {
    val source = tempFolder.newFolder("src_dup").toPath()
    val missing = source.resolve("does_not_exist")
    val dest = tempFolder.newFolder("dst_dup").toPath()
    val file = createFile(source, "sub/doc.txt", ByteArray(8))

    val rule =
      Rule(
        id = "dup-rule",
        name = "Overlap",
        sourceFolders = listOf(missing.toString(), source.toString(), source.resolve("sub").toString()),
        recursive = true,
        conditions = listOf(Condition.ExtensionIn(setOf("txt"))),
        destinationFolder = dest.toString(),
      )

    assertEquals(listOf(file), scan(compileRule(rule)))
  }

  @Test
  fun `predicate without size or mtime conditions works without touching filesystem`() {
    val rule =
      Rule(
        id = "pure-name",
        name = "Pure Name",
        sourceFolders = emptyList(),
        conditions = listOf(Condition.ExtensionIn(setOf("zip")), Condition.NameContains("backup")),
        destinationFolder = "/tmp/dst",
      )

    val compiled = compileRule(rule)
    assertTrue(compiled.predicate(Paths.get("/nonexistent/daily_backup.ZIP")))
    assertFalse(compiled.predicate(Paths.get("/nonexistent/daily_notes.zip")))
  }

  @Test
  fun `dryRun evaluates only enabled rules and reports counts and byte totals`() {
    val source = tempFolder.newFolder("src_dry").toPath()
    val dest = tempFolder.newFolder("dst_dry").toPath()

    createFile(source, "a.pdf", ByteArray(120))
    createFile(source, "b.pdf", ByteArray(380))
    createFile(source, "c.jpg", ByteArray(500))

    val enabledRule =
      Rule(
        id = "r-enabled",
        name = "PDFs",
        enabled = true,
        sourceFolders = listOf(source.toString()),
        conditions = listOf(Condition.ExtensionIn(setOf("pdf"))),
        destinationFolder = dest.toString(),
      )
    val disabledRule =
      Rule(
        id = "r-disabled",
        name = "Images",
        enabled = false,
        sourceFolders = listOf(source.toString()),
        conditions = listOf(Condition.ExtensionIn(setOf("jpg"))),
        destinationFolder = dest.toString(),
      )

    val summaries = dryRun(listOf(enabledRule, disabledRule))

    assertEquals(
      listOf(DryRunSummary(ruleId = "r-enabled", ruleName = "PDFs", matchCount = 2, totalBytes = 500L)),
      summaries,
    )
  }
}
