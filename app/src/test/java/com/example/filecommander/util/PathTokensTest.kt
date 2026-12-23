package com.example.filecommander.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PathTokensTest {

  @get:Rule val tempFolder = TemporaryFolder()

  @After
  fun tearDown() {
    PathTokens.setStorageRootForTest(null)
  }

  @Test
  fun `toTokenized and fromTokenized round trip under storage root`() {
    val storage = tempFolder.newFolder("Storage").toPath().toAbsolutePath().normalize()
    PathTokens.setStorageRootForTest(storage)

    val apks = storage.resolve("APKs/Apps")
    assertEquals("{STORAGE}/APKs/Apps", PathTokens.toTokenized(apks))
    assertEquals("{STORAGE}", PathTokens.toTokenized(storage))

    val expanded = PathTokens.fromTokenized("{STORAGE}/APKs/Apps")
    assertEquals(apks.toString().replace('\\', '/'), expanded)
    assertEquals(storage.toString().replace('\\', '/'), PathTokens.fromTokenized("{STORAGE}"))
  }

  @Test
  fun `toTokenized keeps absolute path outside storage root`() {
    val storage = tempFolder.newFolder("Storage").toPath().toAbsolutePath().normalize()
    val other = tempFolder.newFolder("Other").toPath().toAbsolutePath().normalize()
    PathTokens.setStorageRootForTest(storage)

    assertEquals(other.resolve("Foo").toString().replace('\\', '/'), PathTokens.toTokenized(other.resolve("Foo")))
    assertEquals("/data/local/tmp", PathTokens.fromTokenized("/data/local/tmp"))
  }

  @Test
  fun `displayDestination formats relative, storage, and outside paths`() {
    val storage = tempFolder.newFolder("Storage").toPath().toAbsolutePath().normalize()
    val selected = storage.resolve("Download")
    val outside = tempFolder.newFolder("Outside").toPath().toAbsolutePath().normalize()
    PathTokens.setStorageRootForTest(storage)

    assertEquals("Documents/Invoices", PathTokens.displayDestination("Documents/Invoices", selected))
    assertEquals("Documents/Invoices", PathTokens.displayDestination("{STORAGE}/Download/Documents/Invoices", selected))
    assertEquals("Storage/PDFs", PathTokens.displayDestination("{STORAGE}/PDFs", selected))
    assertEquals(
      outside.resolve("Box").toString().replace('\\', '/'),
      PathTokens.displayDestination(outside.resolve("Box").toString(), selected),
    )
    assertTrue(PathTokens.unifiedTrashRoot().endsWith(".filecommander_trash"))
    assertTrue(PathTokens.folderNotesFile().endsWith(".filecommander_folders.json"))
  }
}
