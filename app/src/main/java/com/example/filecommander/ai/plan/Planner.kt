package com.example.filecommander.ai.plan

import com.example.filecommander.ai.FileEntry
import com.example.filecommander.ai.GeminiClient
import com.example.filecommander.ai.PayloadBuilder
import java.nio.file.Path
import kotlinx.serialization.json.Json

/**
 * Generates and strictly validates an [AiPlan] by calling Gemini sequentially for each batch
 * produced by [PayloadBuilder].
 *
 * Performs zero filesystem mutations.
 */
class Planner(
  private val generateJson: suspend (
    systemPrompt: String,
    userPrompt: String,
    responseSchemaJson: String,
  ) -> Result<String>,
) {
  constructor(geminiClient: GeminiClient) : this(geminiClient::generateJson)

  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  suspend fun plan(
    root: Path,
    entries: List<FileEntry>,
    userInstruction: String,
    onBatch: (Int, Int) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): AiPlan {
    if (entries.isEmpty()) {
      return AiPlan(
        root = root,
        summary = "",
        folders = emptyList(),
        actions = emptyList(),
        unrecognized = emptyList(),
        unmentioned = emptyList(),
        rejections = emptyList(),
        failedBatches = emptyList(),
      )
    }

    val batches = PayloadBuilder.buildBatches(root, entries, userInstruction)
    val summaries = linkedSetOf<String>()
    val allFolders = mutableListOf<String>()
    val allActions = mutableListOf<RawPlanAction>()
    val allUnrecognized = mutableListOf<RawUnrecognized>()
    val failedBatches = mutableListOf<Int>()

    for (batch in batches) {
      if (isCancelled()) {
        break
      }
      onBatch(batch.index, batch.totalBatches)

      val baseUserPrompt =
        "${batch.payloadJson}\n\nThis is batch ${batch.index} of ${batch.totalBatches}. Plan only the files in this batch."

      val parsed = executeBatchWithRepair(baseUserPrompt = baseUserPrompt, isCancelled = isCancelled)
      if (parsed != null) {
        parsed.summary?.trim()?.takeIf { it.isNotEmpty() }?.let { summaries.add(it) }
        allFolders.addAll(parsed.folders)
        allActions.addAll(parsed.actions)
        allUnrecognized.addAll(parsed.unrecognized)
      } else {
        if (!isCancelled()) {
          failedBatches.add(batch.index)
        }
      }
    }

    return Validator.validate(
      root = root,
      entries = entries,
      summary = summaries.joinToString(" "),
      rawFolders = allFolders,
      rawActions = allActions,
      rawUnrecognized = allUnrecognized,
      failedBatches = failedBatches,
    )
  }

  private suspend fun executeBatchWithRepair(
    baseUserPrompt: String,
    isCancelled: () -> Boolean,
  ): RawPlanResponse? {
    val firstResult =
      generateJson(
        PlannerPrompts.SYSTEM_PROMPT,
        baseUserPrompt,
        PlannerPrompts.RESPONSE_SCHEMA_JSON,
      )
    val firstRaw = firstResult.getOrNull() ?: return null

    val firstParse = parseResponse(firstRaw)
    if (firstParse.isSuccess) {
      return firstParse.getOrNull()
    }

    if (isCancelled()) {
      return null
    }

    val parseError = firstParse.exceptionOrNull()?.message?.take(300) ?: "JSON parse error"
    val repairPrompt =
      "$baseUserPrompt\n\nPrevious response failed to parse: $parseError\nReturn valid JSON only matching the schema."

    val retryResult =
      generateJson(
        PlannerPrompts.SYSTEM_PROMPT,
        repairPrompt,
        PlannerPrompts.RESPONSE_SCHEMA_JSON,
      )
    val retryRaw = retryResult.getOrNull() ?: return null
    return parseResponse(retryRaw).getOrNull()
  }

  private fun parseResponse(rawJson: String): Result<RawPlanResponse> = runCatching {
    json.decodeFromString(RawPlanResponse.serializer(), rawJson)
  }
}
