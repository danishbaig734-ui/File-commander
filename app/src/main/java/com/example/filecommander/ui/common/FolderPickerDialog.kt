package com.example.filecommander.ui.common

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.R
import com.example.filecommander.util.FolderNote
import com.example.filecommander.util.FolderNoteStore
import com.example.filecommander.util.PathTokens
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reusable full-screen directory picker starting at [Environment.getExternalStorageDirectory].
 * Displays interactive breadcrumbs, lists child directories off the main thread, and handles
 * revoked storage permissions gracefully.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderPickerDialog(
  title: String,
  initialPath: String? = null,
  rootPath: String? = null,
  allowSelectingRoot: Boolean = true,
  onDismiss: () -> Unit,
  onFolderSelected: (String) -> Unit,
) {
  val context = LocalContext.current
  remember(context) {
    FolderGuard.registerStorageRoots(context)
  }
  val hasStorageAccess = remember {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      Environment.isExternalStorageManager()
    } else {
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED
    }
  }

  val rootDir = remember(rootPath) {
    val constrained = rootPath?.takeIf { it.isNotBlank() }?.let { File(it) }
    if (constrained != null && constrained.exists() && constrained.isDirectory) {
      constrained.canonicalFile
    } else {
      Environment.getExternalStorageDirectory().canonicalFile
    }
  }
  var currentDir by remember(initialPath, rootDir) {
    val candidate = initialPath?.takeIf { it.isNotBlank() }?.let { runCatching { File(it).canonicalFile }.getOrNull() }
    val valid =
      if (
        candidate != null &&
          candidate.exists() &&
          candidate.isDirectory &&
          isSameOrChild(candidate, rootDir) &&
          !FolderGuard.check(candidate).isAndroidRestricted
      ) {
        candidate
      } else {
        rootDir
      }
    mutableStateOf(valid)
  }

  var childDirs by remember { mutableStateOf<List<File>>(emptyList()) }
  var isLoading by remember { mutableStateOf(false) }
  var readError by remember { mutableStateOf(false) }
  var savedCaptions by remember { mutableStateOf<Map<String, FolderNote>>(emptyMap()) }

  LaunchedEffect(rootDir) {
    savedCaptions = withContext(Dispatchers.IO) { FolderNoteStore.loadAll() }
  }

  LaunchedEffect(currentDir, hasStorageAccess) {
    if (!hasStorageAccess) {
      childDirs = emptyList()
      readError = false
      return@LaunchedEffect
    }
    isLoading = true
    readError = false
    val result =
      withContext(Dispatchers.IO) {
        runCatching {
          currentDir
            .listFiles()
            ?.filter {
              it.isDirectory &&
                !it.name.startsWith(".") &&
                FolderGuard.check(it).allowed
            }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
        }
      }
    isLoading = false
    result
      .onSuccess { childDirs = it }
      .onFailure {
        childDirs = emptyList()
        readError = true
      }
  }

  val breadcrumbs = remember(currentDir, rootDir) { buildBreadcrumbs(currentDir, rootDir) }
  val canGoUp =
    currentDir.absolutePath != rootDir.absolutePath &&
      currentDir.parentFile?.let { isSameOrChild(it, rootDir) } == true
  val currentGuardResult = remember(currentDir) { FolderGuard.check(currentDir) }
  val currentWarning = remember(currentGuardResult) { FolderGuard.pickerWarningFor(currentGuardResult) }
  val canSelectCurrent =
    (allowSelectingRoot || currentDir.absolutePath != rootDir.absolutePath) &&
      currentGuardResult.allowed

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true),
  ) {
    Scaffold(
      modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
      containerColor = MaterialTheme.colorScheme.background,
      topBar = {
        TopAppBar(
          title = {
            Text(
              text = title,
              style = MaterialTheme.typography.titleLarge,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          },
          navigationIcon = {
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("folder_picker_close")) {
              Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.cd_navigate_back),
              )
            }
          },
          actions = {
            if (canGoUp && hasStorageAccess) {
              IconButton(
                onClick = { currentDir.parentFile?.let { currentDir = it } },
                modifier = Modifier.testTag("folder_picker_up"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.ArrowUpward,
                  contentDescription = stringResource(R.string.folder_picker_parent),
                )
              }
            }
          },
          colors =
            TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
      },
      bottomBar = {
        if (hasStorageAccess) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp,
            shadowElevation = 6.dp,
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              if (currentWarning != null) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  modifier =
                    Modifier.fillMaxWidth().testTag("folder_picker_restricted_warning"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                  )
                  Text(
                    text = currentWarning,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                  )
                }
              }
              Text(
                text = currentDir.absolutePath,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              Button(
                onClick = {
                  val check = FolderGuard.check(currentDir)
                  if (check.allowed) {
                    onFolderSelected(currentDir.absolutePath)
                  } else {
                    Toast.makeText(
                      context,
                      FolderGuard.pickerWarningFor(check) ?: check.reason.orEmpty(),
                      Toast.LENGTH_SHORT,
                    ).show()
                  }
                },
                enabled = canSelectCurrent,
                modifier =
                  Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("folder_picker_select"),
                shape = RoundedCornerShape(14.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Check,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.folder_picker_select))
              }
            }
          }
        }
      },
    ) { innerPadding ->
      Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (!hasStorageAccess) {
          PickerMessageState(
            icon = Icons.Rounded.Lock,
            title = stringResource(R.string.folder_picker_permission_title),
            body = stringResource(R.string.folder_picker_permission_body),
            modifier = Modifier.fillMaxSize(),
          )
        } else {
          // Breadcrumb trail
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            breadcrumbs.forEachIndexed { index, dir ->
              val isCurrent = index == breadcrumbs.lastIndex
              val label =
                if (dir.absolutePath == rootDir.absolutePath) {
                  if (rootPath != null) {
                    dir.name.ifEmpty { stringResource(R.string.folder_picker_storage_root) }
                  } else {
                    stringResource(R.string.folder_picker_storage_root)
                  }
                } else {
                  dir.name.ifEmpty { dir.absolutePath }
                }
              FilterChip(
                selected = isCurrent,
                onClick = { currentDir = dir },
                label = { Text(text = label, maxLines = 1) },
              )
              if (!isCurrent) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(16.dp),
                )
              }
            }
          }

          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

          when {
            isLoading -> {
              Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
              }
            }

            readError -> {
              PickerMessageState(
                icon = Icons.Rounded.FolderOff,
                title = stringResource(R.string.folder_picker_error_title),
                body = stringResource(R.string.folder_picker_error_body),
                modifier = Modifier.fillMaxSize(),
              )
            }

            childDirs.isEmpty() -> {
              PickerMessageState(
                icon = Icons.Rounded.Folder,
                title = stringResource(R.string.folder_picker_empty_title),
                body = stringResource(R.string.folder_picker_empty_body),
                modifier = Modifier.fillMaxSize(),
              )
            }

            else -> {
              LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("folder_picker_list"),
                contentPadding = PaddingValues(vertical = 8.dp),
              ) {
                items(items = childDirs, key = { it.absolutePath }) { folder ->
                  Row(
                    modifier =
                      Modifier.fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable {
                          val check = FolderGuard.check(folder)
                          if (check.allowed) {
                            currentDir = folder
                          } else {
                            Toast.makeText(
                              context,
                              FolderGuard.pickerWarningFor(check) ?: check.reason.orEmpty(),
                              Toast.LENGTH_SHORT,
                            ).show()
                          }
                        }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Folder,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(24.dp),
                    )
                    val caption =
                      remember(folder.absolutePath, savedCaptions) {
                        val key = PathTokens.toNoteKey(folder.absolutePath)
                        if (key != null) savedCaptions[key]?.caption else null
                      }
                    Column(
                      modifier = Modifier.weight(1f),
                      verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                      Text(
                        text = folder.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      if (!caption.isNullOrBlank()) {
                        Text(
                          text = caption,
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                        )
                      }
                    }
                    Icon(
                      imageVector = Icons.Rounded.ChevronRight,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(20.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PickerMessageState(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  title: String,
  body: String,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.padding(32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(44.dp),
    )
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onSurface,
      textAlign = TextAlign.Center,
    )
    Text(
      text = body,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
  }
}

private fun isSameOrChild(candidate: File, root: File): Boolean {
  val rootPath = root.toPath().toAbsolutePath().normalize()
  val candidatePath = candidate.toPath().toAbsolutePath().normalize()
  return candidatePath.startsWith(rootPath)
}

private fun buildBreadcrumbs(current: File, root: File): List<File> {
  val chain = mutableListOf<File>()
  var pointer: File? = current
  while (pointer != null) {
    chain.add(pointer)
    if (pointer.absolutePath == root.absolutePath) break
    pointer = pointer.parentFile
  }
  return chain.reversed()
}
