package com.example.filecommander.ui.common

import java.nio.file.Paths
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderGuardTest {

  @After
  fun tearDown() {
    FolderGuard.setRegisteredRootsForTest(emptySet())
  }

  @Test
  fun rejectsFilesystemAndGenericStorageRoots() {
    val roots = setOf(Paths.get("/storage/emulated/0"))
    for (bad in listOf("/", "/storage", "/sdcard", "/storage/emulated", "/storage/emulated/0")) {
      val result = FolderGuard.check(Paths.get(bad), roots)
      assertFalse("Expected $bad to be rejected", result.allowed)
      assertTrue(result.isRootViolation)
      assertEquals(FolderGuard.REASON_ROOT, result.reason)
      assertEquals(FolderGuard.REASON_ROOT_PICKER, FolderGuard.pickerWarningFor(result))
    }
  }

  @Test
  fun rejectsCustomRegisteredSdCardRoot() {
    val sdRoot = Paths.get("/storage/1234-5678")
    val result = FolderGuard.check(sdRoot, setOf(sdRoot))
    assertFalse(result.allowed)
    assertTrue(result.isRootViolation)
    assertEquals(FolderGuard.REASON_ROOT, result.reason)
  }

  @Test
  fun rejectsAndroidDataAndObbAndNestedChildrenCaseInsensitively() {
    val roots = setOf(Paths.get("/storage/emulated/0"))
    val restricted =
      listOf(
        "/storage/emulated/0/Android/data",
        "/storage/emulated/0/Android/data/com.example.app/files",
        "/storage/emulated/0/android/DATA/sub",
        "/storage/emulated/0/Android/obb",
        "/storage/emulated/0/Android/OBB/com.game",
        "/storage/1234-5678/Android/data/foo",
      )
    for (bad in restricted) {
      val result = FolderGuard.check(Paths.get(bad), roots)
      assertFalse("Expected $bad to be rejected", result.allowed)
      assertTrue(result.isAndroidRestricted)
      assertEquals(FolderGuard.REASON_ANDROID_RESTRICTED, result.reason)
      assertEquals(
        FolderGuard.REASON_ANDROID_RESTRICTED_PICKER,
        FolderGuard.pickerWarningFor(result),
      )
    }
  }

  @Test
  fun rejectsUnifiedTrashFolderAndChildren() {
    val roots = setOf(Paths.get("/storage/emulated/0"))
    val badPaths =
      listOf(
        "/storage/emulated/0/.filecommander_trash",
        "/storage/emulated/0/.filecommander_trash/run-123",
        "/storage/emulated/0/.filecommander_trash/run-123/Documents",
        "/storage/1234-5678/.filecommander_trash",
      )
    for (bad in badPaths) {
      val result = FolderGuard.check(Paths.get(bad), roots)
      assertFalse("Expected $bad to be rejected", result.allowed)
      assertTrue(result.isTrashFolder)
      assertEquals(FolderGuard.REASON_TRASH_FOLDER, result.reason)
      assertEquals(FolderGuard.REASON_TRASH_FOLDER_PICKER, FolderGuard.pickerWarningFor(result))
    }
  }

  @Test
  fun allowsNormalSubfoldersAndAndroidMedia() {
    val roots = setOf(Paths.get("/storage/emulated/0"))
    val valid =
      listOf(
        "/storage/emulated/0/Download",
        "/storage/emulated/0/Documents/Work",
        "/storage/emulated/0/Archive",
        "/storage/emulated/0/Android/media/com.whatsapp",
        "/storage/emulated/0/Android",
        "/tmp/test_folder",
      )
    for (good in valid) {
      val result = FolderGuard.check(Paths.get(good), roots)
      assertTrue("Expected $good to be allowed", result.allowed)
      assertNull(result.reason)
      assertNull(FolderGuard.pickerWarningFor(result))
    }
  }
}
