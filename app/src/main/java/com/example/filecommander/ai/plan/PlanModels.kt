package com.example.filecommander.ai.plan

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
)

@Serializable
data class RawPlanResponse(
  val summary: String? = null,
  val folders: List<String> = emptyList(),
  val actions: List<RawPlanAction>,
  val unrecognized: List<RawUnrecognized> = emptyList(),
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
