package com.example.filecommander.ai.chat

import com.example.filecommander.ai.FileEntry
import java.nio.file.Paths
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPayloadTest {

  @Test
  fun buildsExpectedCompactJsonFieldsWithoutAbsolutePaths() {
    val root = Paths.get("/storage/emulated/0/Download")
    val entries =
      listOf(
        FileEntry(1, root.resolve("movie.mp4"), "movie.mp4", 440_401_920L, 1_714_521_600_000L), // 2024-05-01
        FileEntry(2, root.resolve("Photos/pic.jpg"), "Photos/pic.jpg", 2_048L, 1_709_337_600_000L), // 2024-03-02
      )
    val context = ChatContextBuilder.fromEntries(root, recursive = true, entries = entries)

    val jsonText = ChatPayload.build(context)
    assertFalse(jsonText.contains("/storage/"))

    val obj = Json.parseToJsonElement(jsonText).jsonObject
    assertEquals("Download", obj["folder"]!!.jsonPrimitive.content)
    assertTrue(obj["recursive"]!!.jsonPrimitive.boolean)
    assertEquals(2, obj["totalFiles"]!!.jsonPrimitive.content.toInt())
    assertFalse(obj["truncated"]!!.jsonPrimitive.boolean)
    assertNotNull(obj["extensions"]?.jsonArray)
    assertNotNull(obj["folders"]?.jsonArray)
    assertNotNull(obj["largestFiles"]?.jsonArray)
    assertNotNull(obj["recentFiles"]?.jsonArray)
    assertNotNull(obj["files"]?.jsonArray)
    assertNull(obj["sampleNote"])
    assertEquals(
      "2024-05-01",
      obj["largestFiles"]!!.jsonArray[0].jsonObject["modified"]!!.jsonPrimitive.content,
    )
  }

  @Test
  fun largeFolderPayloadStaysUnder14000CharsAndNotesTruncation() {
    val root = Paths.get("/tmp/huge")
    val entries =
      (1..600).map { i ->
        val rel = "very_long_folder_name_${i % 15}/nested_directory_name/another_segment/file_with_descriptive_name_%04d.pdf".format(i)
        FileEntry(i, root.resolve(rel), rel, i * 1024L, 1_700_000_000_000L + i * 10_000L)
      }
    val context = ChatContextBuilder.fromEntries(root, recursive = true, entries = entries)

    val jsonText = ChatPayload.build(context, maxChars = 14_000)
    assertTrue("Expected <= 14000 chars, got ${jsonText.length}", jsonText.length <= 14_000)

    val obj = Json.parseToJsonElement(jsonText).jsonObject
    assertTrue(obj["truncated"]!!.jsonPrimitive.boolean)
    assertNotNull(obj["sampleNote"]?.jsonPrimitive?.content)
    assertNotNull(obj["extensions"]?.jsonArray)
    assertNotNull(obj["folders"]?.jsonArray)
    // With very long filenames, `files` should have been dropped to fit under 14k.
    assertNull(obj["files"])
  }

  @Test
  fun includesReadOnlyFolderCaptionsWhenPresent() {
    val root = Paths.get("/storage/emulated/0/Download")
    val context =
      ChatContextBuilder.fromEntries(
        root = root,
        recursive = false,
        entries = listOf(FileEntry(1, root.resolve("PDFs/bill.pdf"), "PDFs/bill.pdf", 1024L, 1_700_000_000_000L)),
        folderCaptions = mapOf("PDFs" to "monthly bills and invoices"),
      )

    val obj = Json.parseToJsonElement(ChatPayload.build(context)).jsonObject
    val captions = obj["folderCaptions"]!!.jsonObject
    assertEquals("monthly bills and invoices", captions["PDFs"]!!.jsonPrimitive.content)
  }
}

