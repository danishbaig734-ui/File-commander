package com.example.filecommander.ui.editor

import com.example.filecommander.data.Condition
import com.example.filecommander.ui.common.toSummaryLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionsEditorTest {

  @Test
  fun `presets contain exact expected names and extensions`() {
    val presetMap = FILE_TYPE_PRESETS.associate { it.name to it.extensions }
    assertEquals(7, presetMap.size)
    assertEquals(
      setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "dng", "raw"),
      presetMap["Photos"],
    )
    assertEquals(
      setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "m4v", "flv", "ts"),
      presetMap["Videos"],
    )
    assertEquals(
      setOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "opus", "wma"),
      presetMap["Music"],
    )
    assertEquals(setOf("pdf"), presetMap["PDF"])
    assertEquals(setOf("txt", "md", "rtf", "csv", "log", "json", "xml"), presetMap["Text"])
    assertEquals(setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz"), presetMap["ZIP / Archives"])
    assertEquals(setOf("apk", "xapk", "apks", "aab"), presetMap["APK / Apps"])
  }

  @Test
  fun `parseCustomExtensions accepts valid tokens and normalizes case and leading dots`() {
    val result = parseCustomExtensions("psd, AI  .7z\n..WebP, ")
    assertEquals(setOf("psd", "ai", "7z", "webp"), result.valid)
    assertFalse(result.hasInvalid)
  }

  @Test
  fun `parseCustomExtensions rejects dots inside, symbols, and tokens longer than 12 chars`() {
    val dotResult = parseCustomExtensions("a.b")
    assertTrue(dotResult.valid.isEmpty())
    assertTrue(dotResult.hasInvalid)

    val longResult = parseCustomExtensions("a".repeat(20))
    assertTrue(longResult.valid.isEmpty())
    assertTrue(longResult.hasInvalid)

    val mixedResult = parseCustomExtensions("psd, bad!, 1234567890123, ai")
    assertEquals(setOf("psd", "ai"), mixedResult.valid)
    assertTrue(mixedResult.hasInvalid)

    val maxLengthResult = parseCustomExtensions("a".repeat(12))
    assertEquals(setOf("a".repeat(12)), maxLengthResult.valid)
    assertFalse(maxLengthResult.hasInvalid)

    val dotsOnlyResult = parseCustomExtensions("...")
    assertTrue(dotsOnlyResult.valid.isEmpty())
    assertTrue(dotsOnlyResult.hasInvalid)
  }

  @Test
  fun `Condition ExtensionIn toSummaryLabel abbreviates when more than 3 types`() {
    assertEquals("ext: none", Condition.ExtensionIn(emptySet()).toSummaryLabel())
    assertEquals("ext: pdf", Condition.ExtensionIn(setOf("pdf")).toSummaryLabel())
    assertEquals("ext: jpg, png", Condition.ExtensionIn(setOf("png", "jpg")).toSummaryLabel())
    assertEquals(
      "ext: gif, jpg, png",
      Condition.ExtensionIn(setOf("png", "jpg", "gif")).toSummaryLabel(),
    )
    assertEquals(
      "ext: 8 types",
      Condition.ExtensionIn(setOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "opus", "wma"))
        .toSummaryLabel(),
    )
  }
}
