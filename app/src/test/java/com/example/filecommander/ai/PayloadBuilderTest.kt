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
    val folders =
      Json.parseToJsonElement(batch.payloadJson)
        .jsonObject["existingFolders"]!!
        .jsonArray
        .map { it.jsonPrimitive.content }

    assertEquals(40, folders.size)
    assertTrue(folders.contains("Alpha"))
    assertTrue(folders.contains("Alpha/NestedDepth2"))
    assertFalse(folders.any { it.contains("TooDeepDepth3") })
    assertFalse(folders.any { it.startsWith(".") })
    assertFalse(folders.any { it.contains(".filecommander_trash") })
  }

  @Test
  fun `empty entries returns empty batches`() {
    val root = tempFolder.newFolder("Empty").toPath()
    assertTrue(PayloadBuilder.buildBatches(root, emptyList(), "Anything").isEmpty())
  }
}
