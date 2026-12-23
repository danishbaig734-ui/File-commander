package com.example.filecommander.engine.ops

import com.example.filecommander.data.ConflictPolicy
import java.nio.file.Path
import kotlinx.serialization.Serializable

const val TRASH_DIR_NAME = ".filecommander_trash"

/** Individual file operation generated from a reviewed AI plan. */
sealed class FileOp {
  abstract val source: Path
}

data class MoveOp(
  override val source: Path,
  val destDir: Path,
  val finalName: String,
  val conflictPolicy: ConflictPolicy = ConflictPolicy.RENAME,
  val root: Path? = null,
  val rawDestination: String? = null,
  val pruneBoundary: Path? = null,
) : FileOp()

data class RenameOp(
  override val source: Path,
  val finalName: String,
) : FileOp()

data class TrashOp(
  override val source: Path,
  val root: Path,
  val runId: String,
  val relativePath: String,
  val reason: String?,
) : FileOp()

/** Per-file progress update emitted by [OpExecutor.execute]. */
data class OpProgress(
  val total: Int,
  val done: Int,
  val currentFile: String,
  val moved: Int,
  val renamed: Int,
  val trashed: Int,
  val skipped: Int,
  val failed: Int,
  val foldersDeleted: Int,
)

/** Aggregate result returned after [OpExecutor.execute] finishes or is cancelled. */
data class OpSummary(
  val total: Int,
  val moved: Int,
  val renamed: Int,
  val trashed: Int,
  val skipped: Int,
  val failed: Int,
  val foldersDeleted: Int,
  val cancelled: Boolean,
  val durationMs: Long,
  val failures: List<Pair<Path, String>>,
)

@Serializable
data class TrashManifestEntry(
  val originalAbsolutePath: String = "",
  val originalRelativePath: String,
  val trashRelativePath: String = "",
  val name: String,
  val size: Long,
  val trashedAt: Long,
  val reason: String? = null,
)

@Serializable
data class TrashManifest(
  val runId: String,
  val rootName: String,
  val createdAt: Long,
  val entries: List<TrashManifestEntry>,
)
