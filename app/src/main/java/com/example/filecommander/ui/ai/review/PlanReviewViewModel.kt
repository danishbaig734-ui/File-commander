package com.example.filecommander.ui.ai.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.filecommander.ai.FileEntry
import com.example.filecommander.ai.PayloadBuilder
import com.example.filecommander.ai.plan.ActionType
import com.example.filecommander.ai.plan.AiPlan
import com.example.filecommander.ai.plan.AiPlanSession
import com.example.filecommander.ai.plan.AiPlanSessionHolder
import com.example.filecommander.ai.plan.PlanAction
import com.example.filecommander.ai.plan.PlanRejection
import com.example.filecommander.ai.plan.Planner
import com.example.filecommander.ai.plan.Validator
import com.example.filecommander.data.ServiceLocator
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Identifies which review section originally surfaced a file entry. */
enum class ReviewSection {
  MOVES,
  RENAMES,
  TRASH,
  KEEP_ONLY,
  UNRECOGNIZED,
  UNMENTIONED,
}

data class ReviewItem(
  val fileId: Int,
  val entry: FileEntry,
  val originSection: ReviewSection,
  val checked: Boolean,
  val actionType: ActionType,
  val destRelative: String? = null,
  val newNameBase: String? = null,
  val reason: String? = null,
  val extensionChanged: Boolean = false,
  val fallbackCategory: String? = null,
  val fromAi: Boolean = true,
  val hasAssignment: Boolean = true,
) {
  val originalFileName: String
    get() = entry.path.fileName?.toString() ?: entry.relativePath.substringAfterLast('/')

  val originalExtension: String
    get() = Validator.splitNameAndExtension(originalFileName).second
}

data class PlanReviewUiState(
  val hasSession: Boolean = false,
  val root: Path? = null,
  val userInstruction: String = "",
  val summary: String = "",
  val folders: List<String> = emptyList(),
  val removedFolders: Set<String> = emptySet(),
  val items: Map<Int, ReviewItem> = emptyMap(),
  val rejections: List<PlanRejection> = emptyList(),
  val failedBatches: List<Int> = emptyList(),
  val isRetryingBatches: Boolean = false,
  val hasModifications: Boolean = false,
  val showDiscardDialog: Boolean = false,
  val feedbackMessage: String? = null,
) {
  val moveItems: List<ReviewItem>
    get() =
      items.values
        .filter { it.originSection == ReviewSection.MOVES }
        .sortedWith(compareBy({ it.destRelative.orEmpty() }, { it.entry.relativePath }))

  val renameItems: List<ReviewItem>
    get() =
      items.values
        .filter { it.originSection == ReviewSection.RENAMES }
        .sortedBy { it.entry.relativePath }

  val trashItems: List<ReviewItem>
    get() =
      items.values
        .filter { it.originSection == ReviewSection.TRASH }
        .sortedBy { it.entry.relativePath }

  val unrecognizedItems: List<ReviewItem>
    get() =
      items.values
        .filter { it.originSection == ReviewSection.UNRECOGNIZED }
        .sortedBy { it.entry.relativePath }

  val unmentionedItems: List<ReviewItem>
    get() =
      items.values
        .filter { it.originSection == ReviewSection.UNMENTIONED }
        .sortedBy { it.entry.relativePath }

  val moveCount: Int
    get() = items.values.count { it.checked && it.actionType == ActionType.MOVE }

  val renameCount: Int
    get() = items.values.count { it.checked && it.actionType == ActionType.RENAME }

  val trashCount: Int
    get() = items.values.count { it.checked && it.actionType == ActionType.TRASH }

  val keepCount: Int
    get() =
      items.values.count {
        it.actionType == ActionType.KEEP &&
          (it.hasAssignment || it.originSection == ReviewSection.KEEP_ONLY)
      }

  val unrecognizedCount: Int
    get() = items.values.count { it.originSection == ReviewSection.UNRECOGNIZED && !it.hasAssignment }

  val unmentionedCount: Int
    get() = items.values.count { it.originSection == ReviewSection.UNMENTIONED && !it.hasAssignment }

  val applyCount: Int
    get() = moveCount + renameCount + trashCount

  val skippedCount: Int
    get() = rejections.size + failedBatches.size

  val removedFoldersStillUsed: List<String>
    get() {
      if (removedFolders.isEmpty()) return emptyList()
      val activeDestinations =
        items.values
          .filter { it.checked && it.actionType == ActionType.MOVE }
          .mapNotNull { it.destRelative }
          .toSet()
      return removedFolders.filter { it in activeDestinations }.sorted()
    }
}

/**
 * Holds editable review state for an [AiPlan]. Performs zero filesystem modifications.
 */
class PlanReviewViewModel(
  private val sessionHolder: AiPlanSessionHolder,
  private val planner: Planner,
) : ViewModel() {

  private var allEntries: List<FileEntry> = emptyList()

  private val _uiState = MutableStateFlow(PlanReviewUiState())
  val uiState: StateFlow<PlanReviewUiState> = _uiState.asStateFlow()

  init {
    sessionHolder.current.value?.let { loadSession(it) }
  }

  fun loadSession(session: AiPlanSession) {
    allEntries = session.entries
    _uiState.value = buildInitialState(session)
  }

  fun toggleChecked(fileId: Int, checked: Boolean) {
    _uiState.update { state ->
      val item = state.items[fileId] ?: return@update state
      if (checked && !item.hasAssignment) {
        return@update state.copy(feedbackMessage = "Assign an action before checking this file.")
      }
      if (checked && item.actionType == ActionType.KEEP) {
        return@update state
      }
      val updated = item.copy(checked = checked)
      state.copy(
        items = state.items + (fileId to updated),
        hasModifications = true,
      )
    }
  }

  fun removeFolderChip(folder: String) {
    _uiState.update { state ->
      if (folder !in state.folders) return@update state
      state.copy(
        folders = state.folders.filterNot { it == folder },
        removedFolders = state.removedFolders + folder,
        hasModifications = true,
      )
    }
  }

  fun setMoveDestination(fileId: Int, destRelative: String): Boolean {
    val state = _uiState.value
    val root = state.root ?: return false
    val sanitized = Validator.sanitizeDestRelative(root, destRelative) ?: run {
      _uiState.update {
        it.copy(feedbackMessage = "Destination must stay inside the selected root folder.")
      }
      return false
    }

    _uiState.update { current ->
      val item = current.items[fileId] ?: return@update current
      val updated =
        item.copy(
          actionType = ActionType.MOVE,
          destRelative = sanitized,
          checked = true,
          hasAssignment = true,
        )
      val updatedFolders =
        if (sanitized in current.folders) current.folders else current.folders + sanitized
      current.copy(
        items = current.items + (fileId to updated),
        folders = updatedFolders,
        removedFolders = current.removedFolders - sanitized,
        hasModifications = true,
      )
    }
    return true
  }

  fun setMoveDestinationAbsolute(fileId: Int, absolutePath: String): Boolean {
    val root = _uiState.value.root ?: return false
    val normalizedRoot = root.toAbsolutePath().normalize()
    val picked =
      try {
        Paths.get(absolutePath).toAbsolutePath().normalize()
      } catch (_: Exception) {
        return false
      }
    if (!picked.startsWith(normalizedRoot) || picked == normalizedRoot) {
      _uiState.update {
        it.copy(feedbackMessage = "Destination must stay inside the selected root folder.")
      }
      return false
    }
    val relative = normalizedRoot.relativize(picked).toString().replace('\\', '/')
    return setMoveDestination(fileId, relative)
  }

  fun setRenameBase(fileId: Int, rawBaseName: String) {
    _uiState.update { state ->
      val item = state.items[fileId] ?: return@update state
      val sanitized = Validator.sanitizeNewNameBase(rawBaseName, item.originalFileName)
        ?: return@update state.copy(feedbackMessage = "Enter a valid file name.")

      val targetType =
        when {
          item.actionType == ActionType.MOVE && !item.destRelative.isNullOrBlank() -> ActionType.MOVE
          else -> ActionType.RENAME
        }

      val updated =
        item.copy(
          actionType = targetType,
          newNameBase = sanitized.base,
          extensionChanged = false,
          checked = true,
          hasAssignment = true,
        )
      state.copy(
        items = state.items + (fileId to updated),
        hasModifications = true,
      )
    }
  }

  fun assignTrash(fileId: Int) {
    _uiState.update { state ->
      val item = state.items[fileId] ?: return@update state
      val updated =
        item.copy(
          actionType = ActionType.TRASH,
          destRelative = null,
          newNameBase = null,
          extensionChanged = false,
          checked = true,
          hasAssignment = true,
        )
      state.copy(
        items = state.items + (fileId to updated),
        hasModifications = true,
      )
    }
  }

  fun assignKeep(fileId: Int) {
    _uiState.update { state ->
      val item = state.items[fileId] ?: return@update state
      val updated =
        item.copy(
          actionType = ActionType.KEEP,
          destRelative = null,
          newNameBase = null,
          extensionChanged = false,
          checked = false,
          hasAssignment = true,
        )
      state.copy(
        items = state.items + (fileId to updated),
        hasModifications = true,
      )
    }
  }

  fun retryFailedBatches() {
    val state = _uiState.value
    val root = state.root ?: return
    val targetIndices = state.failedBatches.toSet()
    if (targetIndices.isEmpty() || state.isRetryingBatches || allEntries.isEmpty()) return

    viewModelScope.launch {
      _uiState.update { it.copy(isRetryingBatches = true) }
      try {
        val originalBatches =
          withContext(Dispatchers.Default) {
            PayloadBuilder.buildBatches(root, allEntries, state.userInstruction)
          }
        val entriesToRetry =
          originalBatches
            .filter { it.index in targetIndices }
            .flatMap { it.entries }

        if (entriesToRetry.isEmpty()) {
          _uiState.update { it.copy(failedBatches = emptyList()) }
          return@launch
        }

        val retryPlan =
          withContext(Dispatchers.IO) {
            planner.plan(
              root = root,
              entries = entriesToRetry,
              userInstruction = state.userInstruction,
            )
          }

        mergeRetryResult(retryPlan, entriesToRetry)
      } catch (e: Exception) {
        _uiState.update {
          it.copy(feedbackMessage = e.message ?: "Failed to retry batches.")
        }
      } finally {
        _uiState.update { it.copy(isRetryingBatches = false) }
      }
    }
  }

  private fun mergeRetryResult(retryPlan: AiPlan, retriedEntries: List<FileEntry>) {
    val entriesById = retriedEntries.associateBy { it.id }
    val retryUnrecognizedMap = retryPlan.unrecognized.associateBy { it.fileId }
    val retryActionIds = retryPlan.actions.map { it.fileId }.toSet()

    _uiState.update { state ->
      val mutableItems = state.items.toMutableMap()

      for (action in retryPlan.actions) {
        val entry = entriesById[action.fileId] ?: continue
        val unrecognized = retryUnrecognizedMap[action.fileId]
        val existing = mutableItems[action.fileId]
        // Do not overwrite items the user already modified/assigned manually
        if (existing != null && existing.hasAssignment && existing.originSection != ReviewSection.UNMENTIONED) {
          continue
        }
        val section =
          when {
            unrecognized != null -> ReviewSection.UNRECOGNIZED
            action.type == ActionType.MOVE -> ReviewSection.MOVES
            action.type == ActionType.RENAME -> ReviewSection.RENAMES
            action.type == ActionType.TRASH -> ReviewSection.TRASH
            else -> ReviewSection.KEEP_ONLY
          }
        mutableItems[action.fileId] =
          ReviewItem(
            fileId = action.fileId,
            entry = entry,
            originSection = section,
            checked = unrecognized == null && action.type != ActionType.KEEP,
            actionType = action.type,
            destRelative = action.destRelative,
            newNameBase = action.newNameBase,
            reason = action.reason ?: unrecognized?.reason,
            extensionChanged = action.extensionChanged,
            fallbackCategory = unrecognized?.fallbackCategory,
            fromAi = true,
            hasAssignment = unrecognized == null,
          )
      }

      for (unrec in retryPlan.unrecognized) {
        if (unrec.fileId in retryActionIds) continue
        val entry = entriesById[unrec.fileId] ?: continue
        val existing = mutableItems[unrec.fileId]
        if (existing != null && existing.hasAssignment) continue
        mutableItems[unrec.fileId] =
          ReviewItem(
            fileId = unrec.fileId,
            entry = entry,
            originSection = ReviewSection.UNRECOGNIZED,
            checked = false,
            actionType = ActionType.KEEP,
            reason = unrec.reason,
            fallbackCategory = unrec.fallbackCategory,
            fromAi = true,
            hasAssignment = false,
          )
      }

      val mergedFolders = LinkedHashSet(state.folders)
      mergedFolders.addAll(retryPlan.folders.filter { it !in state.removedFolders })

      state.copy(
        items = mutableItems,
        folders = mergedFolders.toList(),
        rejections = state.rejections + retryPlan.rejections,
        failedBatches = retryPlan.failedBatches,
      )
    }
  }

  /** Returns checked actionable items converted into concrete [com.example.filecommander.engine.ops.FileOp]s. */
  fun buildFileOps(runId: String): List<com.example.filecommander.engine.ops.FileOp> {
    val root = _uiState.value.root ?: return emptyList()
    val normalizedRoot = root.toAbsolutePath().normalize()
    val ops = mutableListOf<com.example.filecommander.engine.ops.FileOp>()

    for (item in _uiState.value.items.values) {
      if (!item.checked || !item.hasAssignment || item.actionType == ActionType.KEEP) continue
      val source = item.entry.path
      val finalName =
        if (!item.newNameBase.isNullOrBlank()) {
          Validator.finalFileName(item.newNameBase, item.originalFileName)
        } else {
          item.originalFileName
        }

      when (item.actionType) {
        ActionType.MOVE -> {
          val safeDest = Validator.sanitizeDestRelative(normalizedRoot, item.destRelative) ?: continue
          val destDir = normalizedRoot.resolve(safeDest).normalize()
          if (!destDir.startsWith(normalizedRoot) || destDir == normalizedRoot) continue
          ops.add(
            com.example.filecommander.engine.ops.MoveOp(
              source = source,
              destDir = destDir,
              finalName = finalName,
              conflictPolicy = com.example.filecommander.data.ConflictPolicy.RENAME,
              root = normalizedRoot,
            )
          )
        }

        ActionType.RENAME -> {
          if (item.newNameBase.isNullOrBlank()) continue
          ops.add(
            com.example.filecommander.engine.ops.RenameOp(
              source = source,
              finalName = finalName,
            )
          )
        }

        ActionType.TRASH -> {
          ops.add(
            com.example.filecommander.engine.ops.TrashOp(
              source = source,
              root = normalizedRoot,
              runId = runId,
              relativePath = item.entry.relativePath,
              reason = item.reason,
            )
          )
        }

        ActionType.KEEP -> Unit
      }
    }
    return ops
  }

  /** Returns checked actionable items (MOVE, RENAME, TRASH) ready for the execution step. */
  fun buildSelectedActions(): List<PlanAction> =
    _uiState.value.items.values
      .filter { it.checked && it.actionType != ActionType.KEEP && it.hasAssignment }
      .map { item ->
        PlanAction(
          fileId = item.fileId,
          type = item.actionType,
          destRelative = item.destRelative,
          newNameBase = item.newNameBase,
          reason = item.reason,
          extensionChanged = item.extensionChanged,
          fromAi = item.fromAi,
        )
      }

  fun requestDiscard() {
    _uiState.update { it.copy(showDiscardDialog = true) }
  }

  fun dismissDiscardDialog() {
    _uiState.update { it.copy(showDiscardDialog = false) }
  }

  fun consumeFeedback() {
    _uiState.update { it.copy(feedbackMessage = null) }
  }

  private fun buildInitialState(session: AiPlanSession): PlanReviewUiState {
    val plan = session.plan
    val entriesById = session.entries.associateBy { it.id }
    val unrecognizedById = plan.unrecognized.associateBy { it.fileId }
    val items = linkedMapOf<Int, ReviewItem>()

    for (action in plan.actions) {
      val entry = entriesById[action.fileId] ?: continue
      val unrec = unrecognizedById[action.fileId]
      val section =
        when {
          unrec != null -> ReviewSection.UNRECOGNIZED
          action.type == ActionType.MOVE -> ReviewSection.MOVES
          action.type == ActionType.RENAME -> ReviewSection.RENAMES
          action.type == ActionType.TRASH -> ReviewSection.TRASH
          else -> ReviewSection.KEEP_ONLY
        }
      items[action.fileId] =
        ReviewItem(
          fileId = action.fileId,
          entry = entry,
          originSection = section,
          checked = unrec == null && action.type != ActionType.KEEP,
          actionType = action.type,
          destRelative = action.destRelative,
          newNameBase = action.newNameBase,
          reason = action.reason ?: unrec?.reason,
          extensionChanged = action.extensionChanged,
          fallbackCategory = unrec?.fallbackCategory,
          fromAi = action.fromAi,
          hasAssignment = unrec == null,
        )
    }

    for (unrec in plan.unrecognized) {
      if (unrec.fileId in items) continue
      val entry = entriesById[unrec.fileId] ?: continue
      items[unrec.fileId] =
        ReviewItem(
          fileId = unrec.fileId,
          entry = entry,
          originSection = ReviewSection.UNRECOGNIZED,
          checked = false,
          actionType = ActionType.KEEP,
          reason = unrec.reason,
          fallbackCategory = unrec.fallbackCategory,
          fromAi = true,
          hasAssignment = false,
        )
    }

    for (unmentionedId in plan.unmentioned) {
      if (unmentionedId in items) continue
      val entry = entriesById[unmentionedId] ?: continue
      items[unmentionedId] =
        ReviewItem(
          fileId = unmentionedId,
          entry = entry,
          originSection = ReviewSection.UNMENTIONED,
          checked = false,
          actionType = ActionType.KEEP,
          reason = null,
          fallbackCategory = com.example.filecommander.ai.LocalFallback.suggestCategory(
            entry.path.fileName?.toString() ?: entry.relativePath
          ),
          fromAi = false,
          hasAssignment = false,
        )
    }

    return PlanReviewUiState(
      hasSession = true,
      root = plan.root,
      userInstruction = session.userInstruction,
      summary = plan.summary,
      folders = plan.folders,
      items = items,
      rejections = plan.rejections,
      failedBatches = plan.failedBatches,
    )
  }

  companion object {
    val Factory: ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
          PlanReviewViewModel(
            sessionHolder = ServiceLocator.aiPlanSessionHolder,
            planner = Planner(ServiceLocator.geminiClient),
          )
            as T
      }
  }
}
