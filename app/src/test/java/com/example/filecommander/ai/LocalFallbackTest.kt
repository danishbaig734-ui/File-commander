package com.example.filecommander.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalFallbackTest {

  @Test
  fun `suggestCategory maps known extensions case-insensitively`() {
    assertEquals("Images", LocalFallback.suggestCategory("vacation.JPG"))
    assertEquals("Images", LocalFallback.suggestCategory("shot.heic"))
    assertEquals("Images", LocalFallback.suggestCategory("anim.webp"))

    assertEquals("Videos", LocalFallback.suggestCategory("movie.mp4"))
    assertEquals("Videos", LocalFallback.suggestCategory("clip.MKV"))
    assertEquals("Videos", LocalFallback.suggestCategory("phone.3gp"))

    assertEquals("Audio", LocalFallback.suggestCategory("track.mp3"))
    assertEquals("Audio", LocalFallback.suggestCategory("voice.opus"))
    assertEquals("Audio", LocalFallback.suggestCategory("song.FLAC"))

    assertEquals("Documents", LocalFallback.suggestCategory("invoice.pdf"))
    assertEquals("Documents", LocalFallback.suggestCategory("sheet.xlsx"))
    assertEquals("Documents", LocalFallback.suggestCategory("readme.MD"))
    assertEquals("Documents", LocalFallback.suggestCategory("data.csv"))

    assertEquals("Archives", LocalFallback.suggestCategory("backup.zip"))
    assertEquals("Archives", LocalFallback.suggestCategory("source.tar.gz"))
    assertEquals("Archives", LocalFallback.suggestCategory("pack.7z"))

    assertEquals("Installers", LocalFallback.suggestCategory("app-release.apk"))
    assertEquals("Installers", LocalFallback.suggestCategory("bundle.aab"))
    assertEquals("Installers", LocalFallback.suggestCategory("split.apks"))
    assertEquals("Installers", LocalFallback.suggestCategory("game.xapk"))
  }

  @Test
  fun `suggestCategory returns Other for unknown, missing, or dotfile names`() {
    assertEquals("Other", LocalFallback.suggestCategory("unknown.xyz"))
    assertEquals("Other", LocalFallback.suggestCategory("README"))
    assertEquals("Other", LocalFallback.suggestCategory(".gitignore"))
    assertEquals("Other", LocalFallback.suggestCategory("trailing."))
    assertEquals("Other", LocalFallback.suggestCategory(""))
  }
}
