package com.example.filecommander.ai

import java.nio.file.Files
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PayloadBuilderTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private fun sampleEntries(count: Int, root: java.nio.file.Path, pathPrefix: String = ""): List<FileEntry> {
    val millis = Instant.parse("2024-03-02T12:00:00Z").toEpochMilli()
    return (1..count).map { id ->
      val rel = "${pathPrefix}file_%03d.pdf".format(id)
      FileEntry(
        id = id,
        path = root.resolve(rel),
        relativePath = rel,
        sizeBytes = 234L * 1024L,
        modifiedMillis = millis,
      )
    }
  }

  @Test
  fun `400 entries split into 3 batches under char limit with unique preserved ids`() {
    val root = tempFolder.newFolder("Downloads").toPath()
    val entries = sampleEntries(400, root)

    val batches = PayloadBuilder.buildBatches(root, entries, "Organize by type")

    assertEquals(3, batches.size)
    assertEquals(listOf(1, 2, 3), batches.map { it.index })
    assertTrue(batches.all { it.totalBatches == 3 })
    assertEquals(listOf(150, 150, 100), batches.map { it.entries.size })

    val allIds = batches.flatMap { batch -> batch.entries.map { it.id } }
    assertEquals((1..400).toList(), allIds)
    assertEquals(400, allIds.toSet().size)

    val absRoot = root.toAbsolutePath().toString()
    for (batch in batches) {
      assertTrue(
        "Batch ${batch.index} length ${batch.payloadJson.length} exceeded limit",
        batch.payloadJson.length <= PayloadBuilder.MAX_PAYLOAD_CHARS,
      )
      assertFalse(batch.payloadJson.contains(absRoot))

      val parsed = Json.parseToJsonElement(batch.payloadJson).jsonObject
      assertEquals("Downloads", parsed["rootName"]!!.jsonPrimitive.content)
      assertEquals(batch.index, parsed["batchIndex"]!!.jsonPrimitive.int)
      assertEquals(3, parsed["batchCount"]!!.jsonPrimitive.int)
      assertEquals("Organize by type", parsed["userInstruction"]!!.jsonPrimitive.content)

      val files = parsed["files"]!!.jsonArray
      assertEquals(batch.entries.size, files.size)
      val firstFile = files[0].jsonObject
      assertEquals(batch.entries.first().id, firstFile["id"]!!.jsonPrimitive.int)
      assertEquals(batch.entries.first().relativePath, firstFile["path"]!!.jsonPrimitive.content)
      assertEquals(234L, firstFile["sizeKb"]!!.jsonPrimitive.long)
      assertEquals("2024-03-02", firstFile["modified"]!!.jsonPrimitive.content)
    }
  }

  @Test
  fun `char limit splits batches before 150 files when paths are long`() {
    val root = tempFolder.newFolder("Documents").toPath()
    val longPrefix = "very/deeply/nested/folder/structure/".repeat(4)
    val entries = sampleEntries(120, root, pathPrefix = longPrefix)

    val batches = PayloadBuilder.buildBatches(root, entries, "Sort")

    assertTrue("Expected multiple batches due to char limit", batches.size > 1)
    assertTrue(batches.all { it.payloadJson.length <= PayloadBuilder.MAX_PAYLOAD_CHARS })
    assertEquals((1..120).toList(), batches.flatMap { b -> b.entries.map { it.id } })
  }

  @Test
  fun `existingFolders includes depth 1 and 2 relative dirs up to 40 and excludes hidden and trash`() {
    val root = tempFolder.newFolder("MyRoot").toPath()
    Files.createDirectories(root.resolve(".hidden/sub"))
    Files.createDirectories(root.resolve(".filecommander_trash/deleted"))
    Files.createDirectories(root.resolve("Alpha/NestedDepth2/TooDeepDepth3"))
    for (i in 1..45) {
      Files.createDirectories(root.resolve("Dir_%02d".format(i)))
    }

    val entries = sampleEntries(1, root)
    val batch = PayloadBuilder.buildBatches(root, entries, "Keep folders").single()
    val parsed = Json.parseToJsonElement(batch.payloadJson).jsonObject
    assertEquals("{STORAGE}", parsed["storageRoot"]!!.jsonPrimitive.content)
    val folders =
      parsed["existingFolders"]!!
        .jsonArray
        .map { it.jsonObject["path"]!!.jsonPrimitive.content }

    assertEquals(40, folders.size)
    assertTrue(folders.contains("Alpha"))
    assertTrue(folders.contains("Alpha/NestedDepth2"))
    assertFalse(folders.any { it.contains("TooDeepDepth3") })
    assertFalse(folders.any { it.startsWith(".") })
    assertFalse(folders.any { it.contains(".filecommander_trash") })
  }

  @Test
  fun `existingFolders includes tokenized storage folders and saved captions and skips Android and hidden`() =
    kotlinx.coroutines.test.runTest {
      val storage = tempFolder.newFolder("StorageRoot").toPath().toAbsolutePath().normalize()
      val root = storage.resolve("Download")
      Files.createDirectories(root)
      Files.createDirectories(storage.resolve("PDFs"))
      Files.createDirectories(storage.resolve("APKs/Apps"))
      Files.createDirectories(storage.resolve("Android/data"))
      Files.createDirectories(storage.resolve(".filecommander_trash/run1"))
      Files.createDirectories(storage.resolve(".hidden"))
      Files.writeString(storage.resolve(".filecommander_folders.json"), "{}")
      Files.writeString(root.resolve("doc.pdf"), "pdf")
      Files.writeString(root.resolve(".filecommander_folders.json"), "{}")

      com.example.filecommander.util.PathTokens.setStorageRootForTest(storage)
      try {
        com.example.filecommander.util.FolderNoteStore.saveMerged(
          mapOf("{STORAGE}/APKs/Apps" to "app installers grouped by type")
        )

        val entries = sampleEntries(1, root)
        val batch = PayloadBuilder.buildBatches(root, entries, "Sort").single()
        val parsed = Json.parseToJsonElement(batch.payloadJson).jsonObject
        assertEquals("{STORAGE}", parsed["storageRoot"]!!.jsonPrimitive.content)

        val folderObjs = parsed["existingFolders"]!!.jsonArray.map { it.jsonObject }
        val byPath = folderObjs.associate {
          it["path"]!!.jsonPrimitive.content to it["caption"]?.jsonPrimitive?.content
        }

        assertEquals("app installers grouped by type", byPath["{STORAGE}/APKs/Apps"])
        assertTrue(byPath.containsKey("{STORAGE}/PDFs"))
        assertFalse(byPath.keys.any { it.contains("Android") })
        assertFalse(byPath.keys.any { it.contains(".filecommander_trash") })
        assertFalse(byPath.keys.any { it.contains(".filecommander_folders.json") })
        assertFalse(byPath.keys.any { it.contains(".hidden") })

        // Verify FileScan and FileScanner skip both .filecommander_folders.json and .filecommander_trash
        val scannedAi = FileScan.scan(storage, recursive = true)
        assertFalse(scannedAi.any { it.relativePath.contains(".filecommander_folders.json") })
        assertFalse(scannedAi.any { it.relativePath.contains(".filecommander_trash") })

        val rule =
          com.example.filecommander.data.Rule(
            id = "r1",
            name = "All",
            enabled = true,
            sourceFolders = listOf(storage.toString()),
            recursive = true,
            destinationFolder = storage.resolve("PDFs").toString(),
            conditions = listOf(com.example.filecommander.data.Condition.ExtensionIn(setOf("pdf", "json"))),
          )
        val compiled = com.example.filecommander.engine.compileRule(rule)
        val scannedEngine = com.example.filecommander.engine.scan(compiled)
        assertFalse(scannedEngine.any { it.fileName.toString() == ".filecommander_folders.json" })
        assertFalse(scannedEngine.any { it.toString().contains(".filecommander_trash") })
      } finally {
        com.example.filecommander.util.PathTokens.setStorageRootForTest(null)
      }
    }

  @Test
  fun `existingRules serializes up to 40 rules including disabled with tokenized paths and capped conditions`() {
    val storage = tempFolder.newFolder("StorageRules").toPath().toAbsolutePath().normalize()
    val root = storage.resolve("Download")
    java.nio.file.Files.createDirectories(root)
    com.example.filecommander.util.PathTokens.setStorageRootForTest(storage)
    try {
      val manyExtensions = (1..40).map { "ext$it" }.toSet()
      val rules =
        (1..45).map { idx ->
          com.example.filecommander.data.Rule(
            id = "r$idx",
            name = "Rule $idx",
            enabled = idx % 2 == 1,
            sourceFolders = listOf(storage.resolve("Download").toString()),
            recursive = idx % 2 == 0,
            destinationFolder = storage.resolve("Sorted/R$idx").toString(),
            conflictPolicy =
              if (idx == 1) com.example.filecommander.data.ConflictPolicy.SKIP
              else com.example.filecommander.data.ConflictPolicy.RENAME,
            conditions = listOf(com.example.filecommander.data.Condition.ExtensionIn(manyExtensions)),
          )
        }
      val batch =
        PayloadBuilder.buildBatches(root, sampleEntries(1, root), "Apply rules", rules).single()
      val parsed = Json.parseToJsonElement(batch.payloadJson).jsonObject
      val ruleArr = parsed["existingRules"]!!.jsonArray
      assertEquals(PayloadBuilder.MAX_EXISTING_RULES, ruleArr.size)

      val first = ruleArr[0].jsonObject
      assertEquals("Rule 1", first["name"]!!.jsonPrimitive.content)
      assertEquals("true", first["enabled"]!!.jsonPrimitive.content)
      assertEquals("{STORAGE}/Download", first["sourceFolders"]!!.jsonArray[0].jsonPrimitive.content)
      assertEquals("{STORAGE}/Sorted/R1", first["destination"]!!.jsonPrimitive.content)
      assertEquals("false", first["recursive"]!!.jsonPrimitive.content)
      assertEquals("SKIP", first["conflictPolicy"]!!.jsonPrimitive.content)
      assertTrue(
        first["conditions"]!!.jsonPrimitive.content.length <= PayloadBuilder.MAX_RULE_CONDITION_CHARS
      )

      val second = ruleArr[1].jsonObject
      assertEquals("false", second["enabled"]!!.jsonPrimitive.content)
      assertEquals("true", second["recursive"]!!.jsonPrimitive.content)
    } finally {
      com.example.filecommander.util.PathTokens.setStorageRootForTest(null)
    }
  }

  @Test
  fun `empty entries returns empty batches`() {
    val root = tempFolder.newFolder("Empty").toPath()
    assertTrue(PayloadBuilder.buildBatches(root, emptyList(), "Anything").isEmpty())
  }
}
