package com.example.filecommander.update

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** App identity and GitHub release endpoints used by the About / Hub tab. */
object AppHubConstants {
  const val DEVELOPER_NAME = "Danish Baig"
  const val BRAND_NAME = "Pixel Softwares"
  const val GITHUB_USER = "danishbaig734-ui"
  const val PROFILE_URL = "https://github.com/danishbaig734-ui"
  const val REPO_URL = "https://github.com/danishbaig734-ui/File-commander"
  const val RELEASES_URL = "https://github.com/danishbaig734-ui/File-commander/releases"
  const val LATEST_RELEASE_API =
    "https://api.github.com/repos/danishbaig734-ui/File-commander/releases/latest"
}

/** Parsed subset of a GitHub Release response. */
data class ReleaseInfo(
  val tagName: String,
  val name: String,
  val body: String,
  val htmlUrl: String,
  val publishedAt: String,
  val apkDownloadUrl: String?,
)

@Serializable
internal data class GitHubReleaseDto(
  @SerialName("tag_name") val tagName: String = "",
  val name: String? = null,
  val body: String? = null,
  @SerialName("html_url") val htmlUrl: String = "",
  @SerialName("published_at") val publishedAt: String? = null,
  val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
internal data class GitHubAssetDto(
  val name: String = "",
  @SerialName("browser_download_url") val browserDownloadUrl: String = "",
)

/**
 * Checks GitHub's latest release API using the existing OkHttp dependency and kotlinx.serialization.
 */
class GitHubUpdateClient(
  private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
  private val endpointUrl: String = AppHubConstants.LATEST_RELEASE_API,
  private val json: Json = defaultJson,
) {

  suspend fun checkLatestRelease(): Result<ReleaseInfo> {
    val request =
      Request.Builder()
        .url(endpointUrl)
        .header("Accept", "application/vnd.github+json")
        .header("User-Agent", USER_AGENT)
        .get()
        .build()

    return try {
      executeCall(request)
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: IOException) {
      Result.failure(IllegalStateException(formatNetworkError(e)))
    } catch (e: Exception) {
      Result.failure(IllegalStateException(e.message ?: "Unable to check for updates"))
    }
  }

  private suspend fun executeCall(request: Request): Result<ReleaseInfo> =
    suspendCancellableCoroutine { continuation ->
      val call = okHttpClient.newCall(request)
      continuation.invokeOnCancellation { call.cancel() }

      call.enqueue(
        object : Callback {
          override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isActive) return
            continuation.resume(Result.failure(IllegalStateException(formatNetworkError(e))))
          }

          override fun onResponse(call: Call, response: Response) {
            val result =
              response.use { res ->
                val code = res.code
                val rawBody =
                  try {
                    res.body?.string().orEmpty()
                  } catch (e: IOException) {
                    return@use Result.failure(IllegalStateException(formatNetworkError(e)))
                  }

                when {
                  code in 200..299 -> parseRelease(rawBody)
                  code == 404 ->
                    Result.failure(IllegalStateException("No releases published yet."))
                  code == 403 || code == 429 ->
                    Result.failure(
                      IllegalStateException("GitHub rate limit reached. Try again later.")
                    )
                  else ->
                    Result.failure(IllegalStateException("GitHub API error (HTTP $code)."))
                }
              }

            if (continuation.isActive) {
              continuation.resume(result)
            }
          }
        }
      )
    }

  internal fun parseRelease(rawJson: String): Result<ReleaseInfo> = runCatching {
    val dto = json.decodeFromString(GitHubReleaseDto.serializer(), rawJson)
    if (dto.tagName.isBlank()) {
      throw IllegalStateException("Release response missing tag name.")
    }
    val apkUrl =
      dto.assets
        .firstOrNull {
          it.name.endsWith(".apk", ignoreCase = true) && it.browserDownloadUrl.isNotBlank()
        }
        ?.browserDownloadUrl
        ?: dto.htmlUrl.ifBlank { AppHubConstants.RELEASES_URL }

    ReleaseInfo(
      tagName = dto.tagName.trim(),
      name = dto.name?.trim()?.takeIf { it.isNotEmpty() } ?: dto.tagName.trim(),
      body = dto.body?.trim().orEmpty(),
      htmlUrl = dto.htmlUrl.trim().ifEmpty { AppHubConstants.RELEASES_URL },
      publishedAt = dto.publishedAt?.trim().orEmpty(),
      apkDownloadUrl = apkUrl,
    )
  }

  private fun formatNetworkError(e: IOException): String =
    when (e) {
      is UnknownHostException -> "Offline — check your internet connection."
      is SocketTimeoutException -> "Connection timed out. Please try again."
      else -> e.message?.takeIf { it.isNotBlank() } ?: "Network error while checking GitHub."
    }

  companion object {
    const val USER_AGENT = "FileCommander-Android"
    const val CONNECT_TIMEOUT_SECONDS = 15L
    const val READ_TIMEOUT_SECONDS = 20L

    private val defaultJson = Json { ignoreUnknownKeys = true }

    fun defaultOkHttpClient(): OkHttpClient =
      OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    /**
     * Parses the leading semver triple (major, minor, patch) from strings like `v1.2.3`, `1.2`,
     * or `v1.2.3-rc1`. Returns null for non-semver tags like `build-14`.
     */
    fun parseSemver(versionOrTag: String): Triple<Int, Int, Int>? {
      val cleaned = versionOrTag.trim().removePrefix("v").removePrefix("V")
      val match = Regex("^(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?").find(cleaned) ?: return null
      val major = match.groupValues[1].toIntOrNull() ?: return null
      val minor = match.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
      val patch = match.groupValues.getOrNull(3)?.takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
      return Triple(major, minor, patch)
    }

    /**
     * Returns true when [tagName] represents a newer release than [currentVersion].
     * For non-semver tags (such as `build-14`), returns true when the tag differs from
     * `v<currentVersion>` and `<currentVersion>`.
     */
    fun isUpdateAvailable(currentVersion: String, tagName: String): Boolean {
      val trimmedTag = tagName.trim()
      val trimmedCurrent = currentVersion.trim()
      val remoteSemver = parseSemver(trimmedTag)
      val localSemver = parseSemver(trimmedCurrent)

      if (remoteSemver != null && localSemver != null) {
        if (remoteSemver.first != localSemver.first) {
          return remoteSemver.first > localSemver.first
        }
        if (remoteSemver.second != localSemver.second) {
          return remoteSemver.second > localSemver.second
        }
        return remoteSemver.third > localSemver.third
      }

      return trimmedTag != "v$trimmedCurrent" && trimmedTag != trimmedCurrent
    }
  }
}
