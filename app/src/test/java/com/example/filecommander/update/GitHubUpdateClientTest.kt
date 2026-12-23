package com.example.filecommander.update

import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUpdateClientTest {

  private fun clientReturning(
    code: Int,
    body: String,
    onRequest: ((accept: String?, userAgent: String?) -> Unit)? = null,
  ): GitHubUpdateClient {
    val okHttp =
      OkHttpClient.Builder()
        .addInterceptor { chain ->
          val req = chain.request()
          onRequest?.invoke(req.header("Accept"), req.header("User-Agent"))
          Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
        }
        .build()
    return GitHubUpdateClient(okHttpClient = okHttp)
  }

  @Test
  fun parseSemverHandlesStandardPartialPrefixedAndNonSemverTags() {
    assertEquals(Triple(1, 0, 1), GitHubUpdateClient.parseSemver("v1.0.1"))
    assertEquals(Triple(1, 2, 0), GitHubUpdateClient.parseSemver("1.2"))
    assertEquals(Triple(2, 0, 0), GitHubUpdateClient.parseSemver("v2.0.0-rc1"))
    assertEquals(Triple(3, 4, 5), GitHubUpdateClient.parseSemver("V3.4.5"))
    assertNull(GitHubUpdateClient.parseSemver("build-14"))
    assertNull(GitHubUpdateClient.parseSemver("nightly"))
  }

  @Test
  fun isUpdateAvailableComparesSemverAndBuildTags() {
    assertTrue(GitHubUpdateClient.isUpdateAvailable("1.0.0", "v1.0.1"))
    assertTrue(GitHubUpdateClient.isUpdateAvailable("1.0.0", "1.1.0"))
    assertTrue(GitHubUpdateClient.isUpdateAvailable("1.0.0", "v2.0.0"))
    assertFalse(GitHubUpdateClient.isUpdateAvailable("1.0.0", "v1.0.0"))
    assertFalse(GitHubUpdateClient.isUpdateAvailable("1.0.0", "1.0.0"))
    assertFalse(GitHubUpdateClient.isUpdateAvailable("1.2.0", "v1.1.9"))
    assertTrue(GitHubUpdateClient.isUpdateAvailable("1.0.0", "build-14"))
    assertFalse(GitHubUpdateClient.isUpdateAvailable("build-14", "build-14"))
    assertTrue(GitHubUpdateClient.isUpdateAvailable("build-14", "build-15"))
  }

  @Test
  fun checkLatestReleaseSendsHeadersAndPicksApkAssetIgnoringUnknownFields() = runTest {
    var capturedAccept: String? = null
    var capturedUserAgent: String? = null
    val payload =
      """
      {
        "tag_name": "v1.2.0",
        "name": "File Commander 1.2.0",
        "body": "- Added Hub tab\n- Improved speed",
        "html_url": "https://github.com/danishbaig734-ui/File-commander/releases/tag/v1.2.0",
        "published_at": "2026-12-20T12:00:00Z",
        "draft": false,
        "unknown_extra_field": 123,
        "assets": [
          {
            "name": "notes.txt",
            "browser_download_url": "https://example.com/notes.txt"
          },
          {
            "name": "FileCommander-v1.2.0-release.apk",
            "browser_download_url": "https://example.com/FileCommander-v1.2.0-release.apk",
            "size": 999999
          }
        ]
      }
      """
        .trimIndent()

    val client =
      clientReturning(code = 200, body = payload) { accept, userAgent ->
        capturedAccept = accept
        capturedUserAgent = userAgent
      }

    val result = client.checkLatestRelease()

    assertEquals("application/vnd.github+json", capturedAccept)
    assertEquals(GitHubUpdateClient.USER_AGENT, capturedUserAgent)
    assertTrue(result.isSuccess)
    val release = result.getOrThrow()
    assertEquals("v1.2.0", release.tagName)
    assertEquals("File Commander 1.2.0", release.name)
    assertEquals("https://example.com/FileCommander-v1.2.0-release.apk", release.apkDownloadUrl)
    assertEquals(
      "https://github.com/danishbaig734-ui/File-commander/releases/tag/v1.2.0",
      release.htmlUrl,
    )
    assertEquals("2026-12-20T12:00:00Z", release.publishedAt)
    assertTrue(release.body.contains("Added Hub tab"))
  }

  @Test
  fun parseReleaseFallsBackToHtmlUrlWhenNoApkAsset() {
    val payload =
      """
      {
        "tag_name": "build-7",
        "html_url": "https://github.com/danishbaig734-ui/File-commander/releases/tag/build-7",
        "assets": [
          {
            "name": "source.zip",
            "browser_download_url": "https://example.com/source.zip"
          }
        ]
      }
      """
        .trimIndent()

    val client = GitHubUpdateClient()
    val release = client.parseRelease(payload).getOrThrow()
    assertEquals("build-7", release.tagName)
    assertEquals("build-7", release.name)
    assertEquals(
      "https://github.com/danishbaig734-ui/File-commander/releases/tag/build-7",
      release.apkDownloadUrl,
    )
  }

  @Test
  fun checkLatestReleaseMapsHttp404And429AndNetworkError() = runTest {
    val notFound = clientReturning(404, """{"message":"Not Found"}""").checkLatestRelease()
    assertTrue(notFound.isFailure)
    assertEquals("No releases published yet.", notFound.exceptionOrNull()?.message)

    val rateLimited = clientReturning(429, """{"message":"rate limit"}""").checkLatestRelease()
    assertTrue(rateLimited.isFailure)
    assertTrue(rateLimited.exceptionOrNull()?.message.orEmpty().contains("rate limit", ignoreCase = true))

    val failingClient =
      GitHubUpdateClient(
        okHttpClient =
          OkHttpClient.Builder()
            .addInterceptor { throw IOException("Connection reset") }
            .build()
      )
    val networkFailure = failingClient.checkLatestRelease()
    assertTrue(networkFailure.isFailure)
    assertNotNull(networkFailure.exceptionOrNull()?.message)
  }
}
