package com.example.filecommander.ai.plan

import com.example.filecommander.ai.FileEntry
import com.example.filecommander.data.ConflictPolicy
import java.nio.file.Path
import kotlinx.serialization.Serializable

enum class ActionType {
  MOVE,
  RENAME,
  TRASH,
  KEEP,
}

data class PlanAction(
  val fileId: Int,
  val type: ActionType,
  val destRelative: String? = null,
  val newNameBase: String? = null,
  val reason: String? = null,
  val extensionChanged: Boolean = false,
  val fromAi: Boolean = true,
  val fromRuleName: String? = null,
  val conflictPolicy: ConflictPolicy? = null,
  val pruneBoundaryPath: String? = null,
)

data class Unrecognized(
  val fileId: Int,
  val reason: String?,
  val fallbackCategory: String,
)

data class PlanRejection(
  val fileId: Int?,
  val raw: String,
  val reason: String,
)

data class AiPlan(
  val root: Path,
  val summary: String,
  val folders: List<String>,
  val actions: List<PlanAction>,
  val unrecognized: List<Unrecognized>,
  val unmentioned: List<Int>,
  val rejections: List<PlanRejection>,
  val failedBatches: List<Int>,
  val folderCaptions: Map<String, String> = emptyMap(),
  val rulesApplied: List<String> = emptyList(),
  val extraEntries: List<FileEntry> = emptyList(),
)

@Serializable
data class RawPlanResponse(
  val summary: String? = null,
  val folders: List<RawFolderNote> = emptyList(),
  val folderCaptions: List<RawFolderNote> = emptyList(),
  val ruleApplications: List<RawRuleApplication> = emptyList(),
  val actions: List<RawPlanAction>,
  val unrecognized: List<RawUnrecognized> = emptyList(),
)

@Serializable
data class RawFolderNote(
  val path: String? = null,
  val caption: String? = null,
)

@Serializable
data class RawRuleApplication(
  val ruleName: String? = null,
  val reason: String? = null,
)

@Serializable
data class RawPlanAction(
  val id: Int? = null,
  val action: String? = null,
  val dest: String? = null,
  val newName: String? = null,
  val reason: String? = null,
)

@Serializable
data class RawUnrecognized(
  val id: Int? = null,
  val reason: String? = null,
)
