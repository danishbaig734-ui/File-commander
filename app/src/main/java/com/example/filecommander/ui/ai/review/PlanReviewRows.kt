package com.example.filecommander.ui.ai.review

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.filecommander.ai.plan.ActionType
import com.example.filecommander.ai.plan.Validator

@Composable
internal fun SectionHeader(
  title: String,
  count: Int,
  modifier: Modifier = Modifier,
  isDestructive: Boolean = false,
) {
  Row(
    modifier = modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium,
      color =
        if (isDestructive) {
          MaterialTheme.colorScheme.error
        } else {
          MaterialTheme.colorScheme.onBackground
        },
      fontWeight = FontWeight.SemiBold,
      modifier = Modifier.weight(1f),
    )
    Surface(
      shape = MaterialTheme.shapes.small,
      color =
        if (isDestructive) {
          MaterialTheme.colorScheme.errorContainer
        } else {
          MaterialTheme.colorScheme.secondaryContainer
        },
    ) {
      Text(
        text = count.toString(),
        style = MaterialTheme.typography.labelMedium,
        color =
          if (isDestructive) {
            MaterialTheme.colorScheme.onErrorContainer
          } else {
            MaterialTheme.colorScheme.onSecondaryContainer
          },
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActionItemRow(
  item: ReviewItem,
  planFolders: List<String>,
  showDestinationChip: Boolean,
  onToggleChecked: (Boolean) -> Unit,
  onSelectFolder: (String) -> Unit,
  onBrowseFolder: () -> Unit,
  onRenameClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var showDestMenu by remember { mutableStateOf(false) }

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    modifier = modifier.fillMaxWidth().testTag("review_item_${item.fileId}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
      verticalAlignment = Alignment.Top,
    ) {
      Checkbox(
        checked = item.checked,
        onCheckedChange = onToggleChecked,
        modifier = Modifier.testTag("review_check_${item.fileId}"),
      )
      Column(
        modifier = Modifier.weight(1f).padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = item.entry.relativePath,
          style = MaterialTheme.typography.bodyMedium,
          color =
            if (item.checked) {
              MaterialTheme.colorScheme.onSurface
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )

        if (!item.newNameBase.isNullOrBlank()) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = stringResource(R.string.review_rename_preview, item.newNameBase),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.primary,
              fontWeight = FontWeight.Medium,
            )
            if (item.originalExtension.isNotEmpty()) {
              Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
              ) {
                Text(
                  text = item.originalExtension,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                  modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
              }
            }
            if (item.extensionChanged) {
              Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = stringResource(R.string.review_extension_warning),
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(16.dp),
              )
            }
          }
          if (item.extensionChanged) {
            Text(
              text = stringResource(R.string.review_extension_warning),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.error,
            )
          }
        }

        if (!item.reason.isNullOrBlank()) {
          Text(
            text = item.reason,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        if (showDestinationChip && !item.destRelative.isNullOrBlank()) {
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Box {
              AssistChip(
                onClick = { showDestMenu = true },
                label = {
                  Text(
                    text = item.destRelative,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                },
                trailingIcon = {
                  Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                  )
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("review_dest_chip_${item.fileId}"),
              )
              DropdownMenu(
                expanded = showDestMenu,
                onDismissRequest = { showDestMenu = false },
              ) {
                planFolders.forEach { folder ->
                  DropdownMenuItem(
                    text = { Text(text = folder) },
                    leadingIcon = {
                      Icon(imageVector = Icons.Rounded.Folder, contentDescription = null)
                    },
                    onClick = {
                      showDestMenu = false
                      onSelectFolder(folder)
                    },
                  )
                }
                if (planFolders.isNotEmpty()) {
                  HorizontalDivider()
                }
                DropdownMenuItem(
                  text = { Text(text = stringResource(R.string.review_choose_folder_ellipsis)) },
                  leadingIcon = {
                    Icon(imageVector = Icons.Rounded.FolderOpen, contentDescription = null)
                  },
                  onClick = {
                    showDestMenu = false
                    onBrowseFolder()
                  },
                )
              }
            }
          }
        }
      }

      IconButton(
        onClick = onRenameClick,
        modifier = Modifier.testTag("review_rename_btn_${item.fileId}"),
      ) {
        Icon(
          imageVector = Icons.Outlined.DriveFileRenameOutline,
          contentDescription = stringResource(R.string.review_rename_action),
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(20.dp),
        )
      }
    }
  }
}

@Composable
internal fun TrashItemRow(
  item: ReviewItem,
  onToggleChecked: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
    modifier = modifier.fillMaxWidth().testTag("review_trash_item_${item.fileId}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
      verticalAlignment = Alignment.Top,
    ) {
      Checkbox(
        checked = item.checked,
        onCheckedChange = onToggleChecked,
        modifier = Modifier.testTag("review_check_${item.fileId}"),
      )
      Column(
        modifier = Modifier.weight(1f).padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = item.entry.relativePath,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onErrorContainer,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        if (!item.reason.isNullOrBlank()) {
          Text(
            text = item.reason,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f),
          )
        }
      }
      Icon(
        imageVector = Icons.Rounded.DeleteOutline,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(top = 12.dp).size(20.dp),
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UnassignedItemRow(
  item: ReviewItem,
  noteText: String?,
  planFolders: List<String>,
  onToggleChecked: (Boolean) -> Unit,
  onAssignFolder: (String) -> Unit,
  onAssignBrowseFolder: () -> Unit,
  onAssignRename: () -> Unit,
  onAssignTrash: () -> Unit,
  onAssignKeep: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var showAssignMenu by remember { mutableStateOf(false) }

  val assignmentLabel =
    when {
      !item.hasAssignment -> null
      item.actionType == ActionType.MOVE -> "→ ${item.destRelative.orEmpty()}"
      item.actionType == ActionType.RENAME ->
        "Rename → ${Validator.finalFileName(item.newNameBase.orEmpty(), item.originalFileName)}"
      item.actionType == ActionType.TRASH -> stringResource(R.string.review_assign_trash)
      else -> stringResource(R.string.review_assign_keep)
    }

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    modifier = modifier.fillMaxWidth().testTag("review_unassigned_item_${item.fileId}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
      verticalAlignment = Alignment.Top,
    ) {
      Checkbox(
        checked = item.checked,
        onCheckedChange = { checked ->
          if (checked && !item.hasAssignment) {
            showAssignMenu = true
          } else {
            onToggleChecked(checked)
          }
        },
        modifier = Modifier.testTag("review_check_${item.fileId}"),
      )
      Column(
        modifier = Modifier.weight(1f).padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = item.originalFileName,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        if (!noteText.isNullOrBlank()) {
          Text(
            text = noteText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (!item.reason.isNullOrBlank()) {
          Text(
            text = item.reason,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
          itemVerticalAlignment = Alignment.CenterVertically,
        ) {
          if (!item.fallbackCategory.isNullOrBlank()) {
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
            ) {
              Text(
                text = item.fallbackCategory,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
          if (assignmentLabel != null) {
            Surface(
              shape = MaterialTheme.shapes.small,
              color =
                if (item.actionType == ActionType.TRASH) {
                  MaterialTheme.colorScheme.errorContainer
                } else {
                  MaterialTheme.colorScheme.primaryContainer
                },
            ) {
              Text(
                text = assignmentLabel,
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (item.actionType == ActionType.TRASH) {
                    MaterialTheme.colorScheme.onErrorContainer
                  } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                  },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
          Box {
            OutlinedButton(
              onClick = { showAssignMenu = true },
              modifier = Modifier.heightIn(min = 48.dp).testTag("review_assign_btn_${item.fileId}"),
            ) {
              Text(text = stringResource(R.string.review_assign_button))
              Spacer(modifier = Modifier.width(4.dp))
              Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
            }
            DropdownMenu(
              expanded = showAssignMenu,
              onDismissRequest = { showAssignMenu = false },
            ) {
              planFolders.forEach { folder ->
                DropdownMenuItem(
                  text = { Text(text = folder) },
                  leadingIcon = {
                    Icon(imageVector = Icons.Rounded.Folder, contentDescription = null)
                  },
                  onClick = {
                    showAssignMenu = false
                    onAssignFolder(folder)
                  },
                )
              }
              DropdownMenuItem(
                text = { Text(text = stringResource(R.string.review_assign_move)) },
                leadingIcon = {
                  Icon(imageVector = Icons.Rounded.FolderOpen, contentDescription = null)
                },
                onClick = {
                  showAssignMenu = false
                  onAssignBrowseFolder()
                },
              )
              HorizontalDivider()
              DropdownMenuItem(
                text = { Text(text = stringResource(R.string.review_assign_rename)) },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Outlined.DriveFileRenameOutline,
                    contentDescription = null,
                  )
                },
                onClick = {
                  showAssignMenu = false
                  onAssignRename()
                },
              )
              DropdownMenuItem(
                text = { Text(text = stringResource(R.string.review_assign_trash)) },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                  )
                },
                onClick = {
                  showAssignMenu = false
                  onAssignTrash()
                },
              )
              DropdownMenuItem(
                text = { Text(text = stringResource(R.string.review_assign_keep)) },
                onClick = {
                  showAssignMenu = false
                  onAssignKeep()
                },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun RenameFileDialog(
  item: ReviewItem,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  val initialBase =
    item.newNameBase
      ?: Validator.splitNameAndExtension(item.originalFileName).first
  var draftBase by remember(item.fileId, initialBase) { mutableStateOf(initialBase) }
  val staticExt = item.originalExtension

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(text = stringResource(R.string.review_rename_dialog_title)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = item.entry.relativePath,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        OutlinedTextField(
          value = draftBase,
          onValueChange = { draftBase = it },
          label = { Text(text = stringResource(R.string.review_rename_dialog_label)) },
          suffix =
            if (staticExt.isNotEmpty()) {
              { Text(text = staticExt) }
            } else {
              null
            },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("review_rename_input"),
        )
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onConfirm(draftBase) },
        enabled = draftBase.isNotBlank(),
        modifier = Modifier.testTag("review_rename_confirm"),
      ) {
        Text(text = stringResource(R.string.common_ok))
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.testTag("review_rename_cancel"),
      ) {
        Text(text = stringResource(R.string.common_cancel))
      }
    },
  )
}
