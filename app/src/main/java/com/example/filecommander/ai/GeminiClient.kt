package com.example.filecommander.ai

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Lightweight OkHttp REST client for the Gemini Developer API.
 *
 * Security notes:
 * - Reads the API key from app-private [AiSettingsRepository] only.
 * - Sends requests exclusively to `generativelanguage.googleapis.com`.
 * - Never logs request URLs or API keys and redacts any key occurrences from error messages.
 */
class GeminiClient(
  private val settingsRepository: AiSettingsRepository,
  private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
  private val json: Json = defaultJson,
  private val delayFn: suspend (Long) -> Unit = ::delay,
) {

  /**
   * Sends a structured JSON generation request using the configured API key and model.
   *
   * Returns `candidates[0].content.parts[0].text` on success or a descriptive failure on error.
   */
  suspend fun generateJson(
    systemPrompt: String,
    userPrompt: String,
    responseSchemaJson: String,
  ): Result<String> {
    val schemaElement =
      try {
        json.parseToJsonElement(responseSchemaJson)
      } catch (_: Exception) {
        return Result.failure(IllegalArgumentException("Invalid response schema JSON"))
      }

    val payload = buildJsonObject {
      put(
        "systemInstruction",
        buildJsonObject {
          put(
            "parts",
            buildJsonArray { add(buildJsonObject { put("text", systemPrompt) }) },
          )
        },
      )
      put(
        "contents",
        buildJsonArray {
          add(
            buildJsonObject {
              put("role", "user")
              put("parts", buildJsonArray { add(buildJsonObject { put("text", userPrompt) }) })
            }
          )
        },
      )
      put(
        "generationConfig",
        buildJsonObject {
          put("responseMimeType", "application/json")
          put("responseSchema", schemaElement)
          put("temperature", DEFAULT_TEMPERATURE)
        },
      )
    }

    return executeGenerateContent(payload)
  }

  /**
   * Sends a read-only conversational request grounded in [contextJson].
   *
   * Injects the folder metadata context as a priming user/model turn pair, keeps at most the last
   * [MAX_CHAT_HISTORY_TURNS] turns from [history], and ends with [userMessage].
   */
  suspend fun chat(
    history: List<ChatTurn>,
    contextJson: String,
    userMessage: String,
  ): Result<String> {
    val trimmedHistory = history.takeLast(MAX_CHAT_HISTORY_TURNS)
    val payload = buildJsonObject {
      put(
        "systemInstruction",
        buildJsonObject {
          put(
            "parts",
            buildJsonArray { add(buildJsonObject { put("text", CHAT_SYSTEM_PROMPT) }) },
          )
        },
      )
      put(
        "contents",
        buildJsonArray {
          add(
            buildJsonObject {
              put("role", "user")
              put(
                "parts",
                buildJsonArray {
                  add(buildJsonObject { put("text", "Folder context JSON:\n$contextJson") })
                },
              )
            }
          )
          add(
            buildJsonObject {
              put("role", "model")
              put(
                "parts",
                buildJsonArray { add(buildJsonObject { put("text", CHAT_CONTEXT_ACK) }) },
              )
            }
          )
          trimmedHistory.forEach { turn ->
            add(
              buildJsonObject {
                put("role", if (turn.role == ChatRole.USER) "user" else "model")
                put("parts", buildJsonArray { add(buildJsonObject { put("text", turn.text) }) })
              }
            )
          }
          add(
            buildJsonObject {
              put("role", "user")
              put(
                "parts",
                buildJsonArray { add(buildJsonObject { put("text", userMessage) }) },
              )
            }
          )
        },
      )
      put(
        "generationConfig",
        buildJsonObject {
          put("temperature", CHAT_TEMPERATURE)
        },
      )
    }

    return executeGenerateContent(payload)
  }

  /**
   * Sends a plain-text multi-turn chat request using the configured API key and model.
   */
  suspend fun generateChatText(
    systemPrompt: String,
    history: List<ChatTurn>,
  ): Result<String> {
    val payload = buildJsonObject {
      put(
        "systemInstruction",
        buildJsonObject {
          put(
            "parts",
            buildJsonArray { add(buildJsonObject { put("text", systemPrompt) }) },
          )
        },
      )
      put(
        "contents",
        buildJsonArray {
          history.forEach { turn ->
            add(
              buildJsonObject {
                put("role", if (turn.role == ChatRole.USER) "user" else "model")
                put("parts", buildJsonArray { add(buildJsonObject { put("text", turn.text) }) })
              }
            )
          }
        },
      )
      put(
        "generationConfig",
        buildJsonObject {
          put("temperature", DEFAULT_TEMPERATURE)
        },
      )
    }

    return executeGenerateContent(payload)
  }

  /**
   * Sends a minimal plain-text request asking Gemini to reply with `OK` and verifies the response.
   */
  suspend fun testConnection(): Result<String> {
    val payload = buildJsonObject {
      put(
        "contents",
        buildJsonArray {
          add(
            buildJsonObject {
              put("role", "user")
              put(
                "parts",
                buildJsonArray { add(buildJsonObject { put("text", TEST_PROMPT) }) },
              )
            }
          )
        },
      )
    }

    return executeGenerateContent(payload).fold(
      onSuccess = { text ->
        if (text.contains("OK", ignoreCase = true)) {
          Result.success("OK")
        } else {
          Result.failure(IllegalStateException("Unexpected response from Gemini"))
        }
      },
      onFailure = { error -> Result.failure(error) },
    )
  }

  private suspend fun executeGenerateContent(payload: JsonObject): Result<String> {
    val apiKey = settingsRepository.apiKey.first()?.trim().orEmpty()
    if (apiKey.isEmpty()) {
      return Result.failure(IllegalStateException(ERROR_MISSING_API_KEY))
    }

    val model =
      settingsRepository.model.first().trim().ifEmpty { AiSettingsRepository.DEFAULT_MODEL }

    val url = buildGenerateContentUrl(model = model, apiKey = apiKey)
    val requestBody = json.encodeToString(JsonObject.serializer(), payload).toRequestBody(JSON_TYPE)
    val request = Request.Builder().url(url).post(requestBody).build()

    var attempt = 0
    while (true) {
      attempt += 1
      val outcome =
        try {
          executeCall(request = request, model = model, apiKey = apiKey)
        } catch (ce: CancellationException) {
          throw ce
        } catch (e: IOException) {
          return Result.failure(IllegalStateException(formatNetworkError(e, apiKey)))
        } catch (e: Exception) {
          return Result.failure(
            IllegalStateException(sanitizeMessage(e.message, apiKey) ?: "Request failed")
          )
        }

      when (outcome) {
        is CallOutcome.Success -> return Result.success(outcome.text)
        is CallOutcome.Failure -> return Result.failure(IllegalStateException(outcome.message))
        is CallOutcome.ServerError -> {
          if (attempt == 1) {
            delayFn(SERVER_ERROR_RETRY_DELAY_MS)
          } else {
            return Result.failure(
              IllegalStateException("Server error (${outcome.code}), try again")
            )
          }
        }
      }
    }
  }

  private suspend fun executeCall(request: Request, model: String, apiKey: String): CallOutcome =
    suspendCancellableCoroutine { continuation ->
      val call = okHttpClient.newCall(request)
      continuation.invokeOnCancellation { call.cancel() }

      call.enqueue(
        object : Callback {
          override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isActive) return
            continuation.resume(CallOutcome.Failure(formatNetworkError(e, apiKey)))
          }

          override fun onResponse(call: Call, response: Response) {
            val outcome =
              response.use { res ->
                val code = res.code
                val bodyString =
                  try {
                    res.body?.string().orEmpty()
                  } catch (e: IOException) {
                    return@use CallOutcome.Failure(formatNetworkError(e, apiKey))
                  }

                when {
                  code in 200..299 -> parseCandidateText(bodyString, apiKey)
                  code == 400 -> CallOutcome.Failure(ERROR_INVALID_KEY_OR_REQUEST)
                  code == 401 || code == 403 -> CallOutcome.Failure(ERROR_INVALID_KEY_OR_REQUEST)
                  code == 404 -> CallOutcome.Failure("Model not found: $model")
                  code == 429 -> CallOutcome.Failure(ERROR_RATE_LIMITED)
                  code in 500..599 -> CallOutcome.ServerError(code)
                  else -> CallOutcome.Failure("Request failed (HTTP $code)")
                }
              }

            if (continuation.isActive) {
              continuation.resume(outcome)
            }
          }
        }
      )
    }

  private fun parseCandidateText(responseBody: String, apiKey: String): CallOutcome {
    val root =
      try {
        json.parseToJsonElement(responseBody).jsonObject
      } catch (_: Exception) {
        return CallOutcome.Failure(ERROR_INVALID_RESPONSE)
      }

    val candidates: JsonArray =
      (root["candidates"] as? JsonArray) ?: return CallOutcome.Failure(ERROR_EMPTY_CANDIDATES)
    if (candidates.isEmpty()) {
      return CallOutcome.Failure(ERROR_EMPTY_CANDIDATES)
    }

    val firstCandidate =
      candidates[0] as? JsonObject ?: return CallOutcome.Failure(ERROR_EMPTY_CANDIDATES)
    val content = firstCandidate["content"] as? JsonObject
      ?: return CallOutcome.Failure(ERROR_EMPTY_CANDIDATES)
    val parts = content["parts"] as? JsonArray ?: return CallOutcome.Failure(ERROR_EMPTY_CANDIDATES)
    if (parts.isEmpty()) {
      return CallOutcome.Failure(ERROR_EMPTY_CANDIDATES)
    }

    val combinedText =
      parts.mapNotNull { part ->
        val obj = part as? JsonObject ?: return@mapNotNull null
        val textElement: JsonElement? = obj["text"]
        (textElement as? JsonPrimitive)?.contentOrNull
      }.joinToString("")

    return if (combinedText.isBlank()) {
      CallOutcome.Failure(ERROR_EMPTY_CANDIDATES)
    } else {
      CallOutcome.Success(sanitizeMessage(combinedText, apiKey) ?: combinedText)
    }
  }

  private fun buildGenerateContentUrl(model: String, apiKey: String): HttpUrl =
    HttpUrl.Builder()
      .scheme("https")
      .host(GEMINI_HOST)
      .addPathSegments("v1beta/models")
      .addPathSegment("$model:generateContent")
      .addQueryParameter("key", apiKey)
      .build()

  private fun formatNetworkError(e: IOException, apiKey: String): String =
    when (e) {
      is UnknownHostException -> "Unable to reach Gemini. Check your internet connection."
      is SocketTimeoutException -> "Request timed out. Please try again."
      else -> sanitizeMessage(e.message, apiKey) ?: "Network error while contacting Gemini"
    }

  private fun sanitizeMessage(message: String?, apiKey: String): String? {
    if (message.isNullOrBlank()) return null
    val redacted =
      message
        .replace(apiKey, "[REDACTED]")
        .replace(Regex("key=[^&\\s]+"), "key=[REDACTED]")
    return redacted.takeIf { it.isNotBlank() }
  }

  private sealed interface CallOutcome {
    data class Success(val text: String) : CallOutcome

    data class Failure(val message: String) : CallOutcome

    data class ServerError(val code: Int) : CallOutcome
  }

  companion object {
    const val GEMINI_HOST = "generativelanguage.googleapis.com"
    const val TEST_PROMPT = "Reply with the single word OK"
    const val DEFAULT_TEMPERATURE = 0.2
    const val CHAT_TEMPERATURE = 0.4
    const val MAX_CHAT_HISTORY_TURNS = 8
    const val CHAT_CONTEXT_ACK = "Context loaded."
    const val CHAT_SYSTEM_PROMPT =
      "You are a read-only file assistant inside File Commander. " +
        "You only have access to folder metadata (file names, relative paths, sizes, modified dates, counts, and read-only folderCaptions explaining existing folders) — never file contents. " +
        "Reply in brief, practical plain text. Use short bullet lines starting with '- ' when listing files. " +
        "For questions about what files exist, summarize counts and notable names. " +
        "For questions about what is taking space, use largestFiles and extension totals. " +
        "You may reference folderCaptions when explaining what existing folders are for, but never edit them. " +
        "Never pretend to move, rename, delete, organize, or apply rules, and never output a JSON plan. " +
        "If the user's message asks to move, rename, delete, trash, organize, sort, or apply rules, briefly explain that making changes requires Plan mode and end the reply with nothing extra in text (the app will detect it). " +
        "Never invent filenames that are not in the provided metadata. " +
        "If truncated is true or sampleNote indicates omissions, acknowledge that honestly."
    const val CONNECT_TIMEOUT_SECONDS = 15L
    const val READ_TIMEOUT_SECONDS = 60L
    const val SERVER_ERROR_RETRY_DELAY_MS = 2_000L

    const val ERROR_MISSING_API_KEY = "Missing API key"
    const val ERROR_INVALID_KEY_OR_REQUEST = "Invalid API key or request"
    const val ERROR_RATE_LIMITED = "Rate limited, try again"
    const val ERROR_EMPTY_CANDIDATES = "Empty response from Gemini"
    const val ERROR_INVALID_RESPONSE = "Invalid response from Gemini"

    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    private val defaultJson = Json { ignoreUnknownKeys = true }

    fun defaultOkHttpClient(): OkHttpClient =
      OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()
  }
}
