package com.example.filecommander.util

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FolderNoteStoreTest {

  @get:Rule val tempFolder = TemporaryFolder()

  @After
  fun tearDown() {
    PathTokens.setStorageRootForTest(null)
  }

  @Test
  fun `sanitizeCaption trims, strips newlines, caps words and chars`() {
    assertNull(FolderNoteStore.sanitizeCaption(null))
    assertNull(FolderNoteStore.sanitizeCaption("   \n\t  "))
    assertEquals(
      "app installers grouped by type",
      FolderNoteStore.sanitizeCaption("  app installers\ngrouped\tby   type  "),
    )
    assertEquals(
      "one two three four five six seven eight nine ten",
      FolderNoteStore.sanitizeCaption("one two three four five six seven eight nine ten eleven twelve"),
    )
    val longWord = "a".repeat(80)
    val capped = FolderNoteStore.sanitizeCaption(longWord)!!
    assertEquals(FolderNoteStore.MAX_CAPTION_CHARS, capped.length)
    assertEquals(
      "app installers",
      FolderNoteStore.sanitizeCaption("  #**app installers!!..  "),
    )
    assertEquals("apps", FolderNoteStore.fallbackCaption("{STORAGE}/APKs/Apps"))
    assertEquals("organized folder", FolderNoteStore.fallbackCaption(""))
  }

  @Test
  fun `loadAll returns empty on missing or corrupt file`() = runTest {
    val storage = tempFolder.newFolder("Storage").toPath()
    PathTokens.setStorageRootForTest(storage)

    assertTrue(FolderNoteStore.loadAll().isEmpty())

    Files.writeString(PathTokens.folderNotesFile(), "{ not valid json", StandardCharsets.UTF_8)
    assertTrue(FolderNoteStore.loadAll().isEmpty())
  }

  @Test
  fun `saveMerged writes atomically and merges entries`() = runTest {
    val storage = tempFolder.newFolder("Storage").toPath()
    PathTokens.setStorageRootForTest(storage)

    FolderNoteStore.saveMerged(
      mapOf(
        "{STORAGE}/APKs/Apps" to "app installers grouped by type",
        storage.resolve("PDFs").toString() to "all saved pdf documents",
      ),
      nowMillis = 1000L,
    )

    assertEquals("app installers grouped by type", FolderNoteStore.getCaption("{STORAGE}/APKs/Apps"))
    assertEquals("all saved pdf documents", FolderNoteStore.getCaption("{STORAGE}/PDFs"))

    // Second merge preserves existing entry and adds new one
    FolderNoteStore.saveMerged(
      mapOf("{STORAGE}/Images/Memes" to "saved memes and reaction pics"),
      nowMillis = 2000L,
    )

    val all = FolderNoteStore.loadAll()
    assertEquals(3, all.size)
    assertEquals("app installers grouped by type", all["{STORAGE}/APKs/Apps"]?.caption)
    assertEquals("saved memes and reaction pics", all["{STORAGE}/Images/Memes"]?.caption)

    // File is pretty-printed JSON with no leftover temp file
    val raw = Files.readString(PathTokens.folderNotesFile(), StandardCharsets.UTF_8)
    assertTrue(raw.contains("\n"))
    assertTrue(!Files.exists(storage.resolve(".${PathTokens.FOLDER_NOTES_FILE_NAME}.tmp")))
    assertEquals("app installers grouped by type", FolderNoteStore.getCachedCaption("{STORAGE}/APKs/Apps"))

    // Saving blank via saveSingle removes the entry and refreshes cache
    FolderNoteStore.saveSingle("{STORAGE}/PDFs", "   ")
    assertNull(FolderNoteStore.getCaption("{STORAGE}/PDFs"))
    assertNull(FolderNoteStore.getCachedCaption("{STORAGE}/PDFs"))
  }
}
