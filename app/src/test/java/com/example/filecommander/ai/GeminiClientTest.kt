package com.example.filecommander.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiClientTest {

  private class FakeAiSettingsRepository(
    initialKey: String? = "fake-api-key-12345",
    initialModel: String = "gemini-2.5-flash",
  ) : AiSettingsRepository {
    private val keyFlow = MutableStateFlow(initialKey)
    private val modelFlow = MutableStateFlow(initialModel)

    override val apiKey: Flow<String?> = keyFlow
    override val model: Flow<String> = modelFlow

    override suspend fun setApiKey(key: String) {
      keyFlow.value = key.trim().ifEmpty { null }
    }

    override suspend fun setModel(model: String) {
      modelFlow.value = model.trim().ifEmpty { AiSettingsRepository.DEFAULT_MODEL }
    }

    override suspend fun clearKey() {
      keyFlow.value = null
    }
  }

  private fun clientWithHandler(
    repo: AiSettingsRepository,
    delaysRecorded: MutableList<Long> = mutableListOf(),
    handler: (attempt: Int, request: Request, bodyText: String) -> Pair<Int, String>,
  ): GeminiClient {
    var attempts = 0
    val interceptor = Interceptor { chain ->
      attempts += 1
      val request = chain.request()
      val buffer = Buffer()
      request.body?.writeTo(buffer)
      val bodyText = buffer.readUtf8()
      val (code, jsonBody) = handler(attempts, request, bodyText)
      Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("HTTP $code")
        .body(jsonBody.toResponseBody("application/json; charset=utf-8".toMediaType()))
        .build()
    }
    val okHttp = OkHttpClient.Builder().addInterceptor(interceptor).build()
    return GeminiClient(
      settingsRepository = repo,
      okHttpClient = okHttp,
      delayFn = { ms -> delaysRecorded.add(ms) },
    )
  }

  @Test
  fun `default OkHttpClient uses 15s connect and 60s read timeouts`() {
    val client = GeminiClient.defaultOkHttpClient()
    assertEquals(15_000, client.connectTimeoutMillis)
    assertEquals(60_000, client.readTimeoutMillis)
  }

  @Test
  fun `generateJson returns Missing API key when key is blank`() = runTest {
    val repo = FakeAiSettingsRepository(initialKey = "   ")
    var called = false
    val client =
      clientWithHandler(repo) { _, _, _ ->
        called = true
        200 to "{}"
      }

    val result =
      client.generateJson(
        systemPrompt = "system",
        userPrompt = "user",
        responseSchemaJson = """{"type":"OBJECT"}""",
      )

    assertTrue(result.isFailure)
    assertEquals("Missing API key", result.exceptionOrNull()?.message)
    assertFalse(called)
  }

  @Test
  fun `generateJson builds expected request URL and JSON body and parses text`() = runTest {
    val repo = FakeAiSettingsRepository(initialKey = "secret-xyz", initialModel = "gemini-2.5-pro")
    var capturedUrl = ""
    var capturedMethod = ""
    var capturedBody = ""

    val client =
      clientWithHandler(repo) { _, request, body ->
        capturedUrl = request.url.toString()
        capturedMethod = request.method
        capturedBody = body
        200 to
          """
          {
            "candidates": [
              {
                "content": {
                  "parts": [{ "text": "{\"rules\":[]}" }]
                }
              }
            ]
          }
          """
            .trimIndent()
      }

    val result =
      client.generateJson(
        systemPrompt = "Return JSON only.",
        userPrompt = "Organize downloads",
        responseSchemaJson = """{"type":"OBJECT","properties":{"rules":{"type":"ARRAY"}}}""",
      )

    assertTrue(result.isSuccess)
    assertEquals("""{"rules":[]}""", result.getOrNull())
    assertEquals("POST", capturedMethod)
    assertEquals(
      "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-pro:generateContent?key=secret-xyz",
      capturedUrl,
    )

    val parsed = Json.parseToJsonElement(capturedBody).jsonObject
    assertEquals(
      "Return JSON only.",
      parsed["systemInstruction"]!!
        .jsonObject["parts"]!!
        .jsonArray[0]
        .jsonObject["text"]!!
        .jsonPrimitive
        .content,
    )
    val content = parsed["contents"]!!.jsonArray[0].jsonObject
    assertEquals("user", content["role"]!!.jsonPrimitive.content)
    assertEquals(
      "Organize downloads",
      content["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content,
    )
    val config = parsed["generationConfig"]!!.jsonObject
    assertEquals("application/json", config["responseMimeType"]!!.jsonPrimitive.content)
    assertEquals(0.2, config["temperature"]!!.jsonPrimitive.double, 0.0001)
    assertEquals("OBJECT", config["responseSchema"]!!.jsonObject["type"]!!.jsonPrimitive.content)
  }

  @Test
  fun `HTTP 400 returns Invalid API key or request without leaking key`() = runTest {
    val key = "super-secret-key"
    val repo = FakeAiSettingsRepository(initialKey = key)
    val client =
      clientWithHandler(repo) { _, _, _ -> 400 to """{"error":{"message":"API key not valid"}}""" }

    val result = client.testConnection()

    assertTrue(result.isFailure)
    val message = result.exceptionOrNull()?.message.orEmpty()
    assertEquals("Invalid API key or request", message)
    assertFalse(message.contains(key))
    assertFalse(message.contains("generativelanguage"))
  }

  @Test
  fun `HTTP 429 returns Rate limited, try again`() = runTest {
    val repo = FakeAiSettingsRepository()
    val client = clientWithHandler(repo) { _, _, _ -> 429 to "{}" }

    val result =
      client.generateJson("sys", "user", """{"type":"OBJECT"}""")

    assertTrue(result.isFailure)
    assertEquals("Rate limited, try again", result.exceptionOrNull()?.message)
  }

  @Test
  fun `HTTP 5xx retries once after 2 seconds and succeeds`() = runTest {
    val repo = FakeAiSettingsRepository()
    val delays = mutableListOf<Long>()
    var attempts = 0
    val client =
      clientWithHandler(repo, delaysRecorded = delays) { attempt, _, _ ->
        attempts = attempt
        if (attempt == 1) {
          503 to "{}"
        } else {
          200 to """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}"""
        }
      }

    val result = client.testConnection()

    assertTrue(result.isSuccess)
    assertEquals("OK", result.getOrNull())
    assertEquals(2, attempts)
    assertEquals(listOf(2_000L), delays)
  }

  @Test
  fun `HTTP 5xx fails after single retry`() = runTest {
    val repo = FakeAiSettingsRepository()
    val delays = mutableListOf<Long>()
    var attempts = 0
    val client =
      clientWithHandler(repo, delaysRecorded = delays) { attempt, _, _ ->
        attempts = attempt
        500 to "{}"
      }

    val result = client.testConnection()

    assertTrue(result.isFailure)
    assertEquals(2, attempts)
    assertEquals(listOf(2_000L), delays)
  }

  @Test
  fun `empty candidates returns failure`() = runTest {
    val repo = FakeAiSettingsRepository()
    val client = clientWithHandler(repo) { _, _, _ -> 200 to """{"candidates":[]}""" }

    val result =
      client.generateJson("sys", "user", """{"type":"OBJECT"}""")

    assertTrue(result.isFailure)
    assertEquals("Empty response from Gemini", result.exceptionOrNull()?.message)
  }

  @Test
  fun `testConnection sends exact OK prompt and fails when OK missing`() = runTest {
    val repo = FakeAiSettingsRepository()
    var sentText = ""
    val client =
      clientWithHandler(repo) { _, _, body ->
        val obj = Json.parseToJsonElement(body).jsonObject
        sentText =
          obj["contents"]!!
            .jsonArray[0]
            .jsonObject["parts"]!!
            .jsonArray[0]
            .jsonObject["text"]!!
            .jsonPrimitive
            .content
        200 to """{"candidates":[{"content":{"parts":[{"text":"Hello world"}]}}]}"""
      }

    val result = client.testConnection()

    assertEquals("Reply with the single word OK", sentText)
    assertTrue(result.isFailure)
  }

  @Test
  fun `chat injects context pair, caps history to last 8 turns, uses temp 0_4, and joins parts`() =
    runTest {
      val repo = FakeAiSettingsRepository()
      var capturedBody = ""
      val client =
        clientWithHandler(repo) { _, _, body ->
          capturedBody = body
          200 to
            """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "Hello " },
                      { "text": "from multiple parts." }
                    ]
                  }
                }
              ]
            }
            """.trimIndent()
        }

      val history =
        (1..10).map { i ->
          ChatTurn(if (i % 2 == 1) ChatRole.USER else ChatRole.MODEL, "turn-$i")
        }

      val result =
        client.chat(
          history = history,
          contextJson = """{"folder":"Download","totalFiles":5}""",
          userMessage = "What is largest?",
        )

      assertTrue(result.isSuccess)
      assertEquals("Hello from multiple parts.", result.getOrNull())

      val parsed = Json.parseToJsonElement(capturedBody).jsonObject
      val config = parsed["generationConfig"]!!.jsonObject
      assertEquals(0.4, config["temperature"]!!.jsonPrimitive.double, 0.0001)
      assertTrue(config["responseMimeType"] == null)
      assertTrue(config["responseSchema"] == null)

      val contents = parsed["contents"]!!.jsonArray
      // 2 priming turns + 8 history turns + 1 latest user turn = 11
      assertEquals(11, contents.size)
      assertEquals("user", contents[0].jsonObject["role"]!!.jsonPrimitive.content)
      assertTrue(
        contents[0].jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
          .contains("Folder context JSON:")
      )
      assertEquals("model", contents[1].jsonObject["role"]!!.jsonPrimitive.content)
      assertEquals(
        "Context loaded.",
        contents[1].jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content,
      )
      // Oldest turns 1 & 2 dropped; turn-3 is first kept history turn
      assertEquals(
        "turn-3",
        contents[2].jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content,
      )
      assertEquals(
        "turn-10",
        contents[9].jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content,
      )
      assertEquals(
        "What is largest?",
        contents[10].jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content,
      )
    }
}

