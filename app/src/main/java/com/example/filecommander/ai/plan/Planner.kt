package com.example.filecommander.ai.plan

import com.example.filecommander.ai.FileEntry
import com.example.filecommander.ai.GeminiClient
import com.example.filecommander.ai.PayloadBuilder
import com.example.filecommander.data.Rule
import com.example.filecommander.engine.CompiledRule
import com.example.filecommander.engine.compileRule
import com.example.filecommander.util.FolderNoteStore
import com.example.filecommander.util.PathTokens
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Locale
import kotlinx.serialization.json.Json

/**
 * Generates and strictly validates an [AiPlan] by calling Gemini sequentially for each batch
 * produced by [PayloadBuilder], merging folder captions and resolving any AI-requested
 * `ruleApplications`.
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
    existingRules: List<Rule> = emptyList(),
    scanRule: (CompiledRule) -> List<Path> = { compiled -> com.example.filecommander.engine.scan(compiled) },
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

    val batches = PayloadBuilder.buildBatches(root, entries, userInstruction, existingRules)
    val summaries = linkedSetOf<String>()
    val allFolderNotes = mutableListOf<RawFolderNote>()
    val allFolderCaptions = mutableListOf<RawFolderNote>()
    val allRuleApplications = mutableListOf<RawRuleApplication>()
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
        allFolderNotes.addAll(parsed.folders)
        allFolderCaptions.addAll(parsed.folderCaptions)
        allRuleApplications.addAll(parsed.ruleApplications)
        allActions.addAll(parsed.actions)
        allUnrecognized.addAll(parsed.unrecognized)
      } else {
        if (!isCancelled()) {
          failedBatches.add(batch.index)
        }
      }
    }

    val existingCaptions =
      FolderNoteStore.loadAllSync().mapValues { (_, note) -> note.caption }

    val basePlan =
      Validator.validate(
        root = root,
        entries = entries,
        summary = summaries.joinToString(" "),
        rawFolders = emptyList(),
        rawActions = allActions,
        rawUnrecognized = allUnrecognized,
        failedBatches = failedBatches,
        rawFolderNotes = allFolderNotes,
        rawFolderCaptions = allFolderCaptions,
        existingCaptions = existingCaptions,
      )

    if (allRuleApplications.isEmpty()) {
      return basePlan
    }

    return resolveRuleApplications(
      basePlan = basePlan,
      root = root,
      existingEntries = entries,
      existingRules = existingRules,
      existingCaptions = existingCaptions,
      requestedApps = allRuleApplications,
      scanRule = scanRule,
    )
  }

  private fun resolveRuleApplications(
    basePlan: AiPlan,
    root: Path,
    existingEntries: List<FileEntry>,
    existingRules: List<Rule>,
    existingCaptions: Map<String, String>,
    requestedApps: List<RawRuleApplication>,
    scanRule: (CompiledRule) -> List<Path>,
  ): AiPlan {
    val normRoot = root.toAbsolutePath().normalize()
    val storageRoot = PathTokens.storageRootOrNull()
    val rulesByLowerName =
      existingRules
        .filter { it.name.isNotBlank() }
        .associateBy { it.name.trim().lowercase(Locale.ROOT) }

    val mergedActions = basePlan.actions.toMutableList()
    val mergedFolders = LinkedHashSet(basePlan.folders)
    val mergedCaptions = basePlan.folderCaptions.toMutableMap()
    val mergedRejections = basePlan.rejections.toMutableList()
    val rulesApplied = LinkedHashSet<String>()
    val extraEntries = mutableListOf<FileEntry>()
    val seenRuleNames = mutableSetOf<String>()

    val entriesByAbsPath =
      existingEntries
        .associateBy { it.path.toAbsolutePath().normalize() }
        .toMutableMap()
    val actionFileIds = basePlan.actions.map { it.fileId }.toMutableSet()
    val unrecognizedIds = basePlan.unrecognized.map { it.fileId }.toSet()
    var nextId = (existingEntries.maxOfOrNull { it.id } ?: 0) + 1

    for (app in requestedApps) {
      val rawName = app.ruleName?.trim().orEmpty()
      if (rawName.isEmpty()) continue
      val key = rawName.lowercase(Locale.ROOT)
      if (!seenRuleNames.add(key)) continue

      val rule = rulesByLowerName[key]
      if (rule == null) {
        mergedRejections.add(
          PlanRejection(fileId = null, raw = rawName, reason = "Rule not found")
        )
        continue
      }
      if (!rule.enabled) {
        mergedRejections.add(
          PlanRejection(
            fileId = null,
            raw = rule.name,
            reason = "Rule '${rule.name}' is disabled",
          )
        )
        continue
      }

      val resolvedDest = Validator.resolveDestination(normRoot, rule.destinationFolder)
      if (resolvedDest == null) {
        mergedRejections.add(
          PlanRejection(
            fileId = null,
            raw = rule.name,
            reason = "Rule '${rule.name}' has invalid destination",
          )
        )
        continue
      }

      val expandedSources =
        rule.sourceFolders.mapNotNull { rawSrc ->
          val expanded = PathTokens.fromTokenized(rawSrc.trim())
          try {
            Paths.get(expanded).toAbsolutePath().normalize().toString()
          } catch (_: Exception) {
            null
          }
        }
      val normalizedRule =
        rule.copy(
          sourceFolders = expandedSources,
          destinationFolder = resolvedDest.toString(),
        )
      val compiled =
        try {
          compileRule(normalizedRule)
        } catch (e: Exception) {
          mergedRejections.add(
            PlanRejection(
              fileId = null,
              raw = rule.name,
              reason = e.message ?: "Failed to compile rule",
            )
          )
          continue
        }

      val matchedFiles =
        try {
          scanRule(compiled)
        } catch (e: Exception) {
          mergedRejections.add(
            PlanRejection(
              fileId = null,
              raw = rule.name,
              reason = e.message ?: "Failed to scan rule folders",
            )
          )
          continue
        }

      val destToken = PathTokens.toTokenized(resolvedDest)
      val noteKey = PathTokens.toNoteKey(destToken, normRoot) ?: destToken
      val reasonText =
        app.reason?.trim()?.takeIf { it.isNotEmpty() } ?: "Rule: ${rule.name}"

      var matchedAdded = 0
      for (matchedPath in matchedFiles) {
        val normFile = matchedPath.toAbsolutePath().normalize()
        if (normFile.parent == resolvedDest) continue // already in destination folder

        val entry =
          entriesByAbsPath[normFile]
            ?: run {
              val rel =
                when {
                  normFile.startsWith(normRoot) ->
                    normRoot.relativize(normFile).toString().replace('\\', '/')
                  storageRoot != null && normFile.startsWith(storageRoot) ->
                    storageRoot.relativize(normFile).toString().replace('\\', '/')
                  else -> normFile.fileName?.toString().orEmpty()
                }
              val size = runCatching { Files.size(normFile) }.getOrDefault(0L)
              val mod = runCatching { Files.getLastModifiedTime(normFile).toMillis() }.getOrDefault(0L)
              val created =
                FileEntry(
                  id = nextId++,
                  path = normFile,
                  relativePath = rel,
                  sizeBytes = size,
                  modifiedMillis = mod,
                )
              entriesByAbsPath[normFile] = created
              extraEntries.add(created)
              created
            }

        if (!actionFileIds.add(entry.id)) {
          continue // dedupe against existing AI or earlier rule actions
        }

        val pruneBoundary =
          compiled.sourceFolders
            .filter { src -> normFile.startsWith(src) }
            .maxByOrNull { it.nameCount }
            ?.toString()

        mergedActions.add(
          PlanAction(
            fileId = entry.id,
            type = ActionType.MOVE,
            destRelative = destToken,
            newNameBase = null,
            reason = reasonText,
            extensionChanged = false,
            fromAi = true,
            fromRuleName = rule.name,
            conflictPolicy = rule.conflictPolicy,
            pruneBoundaryPath = pruneBoundary,
          )
        )
        matchedAdded++
      }

      rulesApplied.add(rule.name)
      mergedFolders.add(destToken)
      if (noteKey !in mergedCaptions) {
        val defaultCaption =
          existingCaptions[noteKey]
            ?: FolderNoteStore.sanitizeCaption("from rule: ${rule.name}")
            ?: FolderNoteStore.fallbackCaption(destToken)
        mergedCaptions[noteKey] = defaultCaption
      }
      if (matchedAdded == 0 && matchedFiles.isEmpty()) {
        // Keep rule recorded in rulesApplied with zero actions so user can see AI honored it.
      }
    }

    val updatedUnmentioned =
      existingEntries
        .map { it.id }
        .filter { id -> id !in actionFileIds && id !in unrecognizedIds }

    return basePlan.copy(
      folders = mergedFolders.toList(),
      actions = mergedActions,
      unmentioned = updatedUnmentioned,
      rejections = mergedRejections,
      folderCaptions = mergedCaptions,
      rulesApplied = rulesApplied.toList(),
      extraEntries = extraEntries,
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
