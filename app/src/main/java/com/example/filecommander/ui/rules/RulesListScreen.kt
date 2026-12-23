package com.example.filecommander.ui.rules

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.BuildConfig
import com.example.R
import com.example.filecommander.data.BackupImportResult
import com.example.filecommander.data.Rule
import com.example.filecommander.data.suggestedBackupFilename
import com.example.filecommander.ui.common.formatShortFolderPath
import com.example.filecommander.ui.common.toSummaryLabel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RulesListScreen(
  onCreateRule: () -> Unit,
  onEditRule: (String) -> Unit,
  modifier: Modifier = Modifier,
  viewModel: RulesListViewModel = viewModel(factory = RulesListViewModel.Factory),
) {
  val context = LocalContext.current
  val rules by viewModel.rules.collectAsStateWithLifecycle()
  val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
  val runningDryRunRuleId by viewModel.runningDryRunRuleId.collectAsStateWithLifecycle()
  val pendingImportDialog by viewModel.pendingImportDialog.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  var pendingDeleteRule by remember { mutableStateOf<Rule?>(null) }
  var topMenuExpanded by remember { mutableStateOf(false) }

  val exportEmptyMessage = stringResource(R.string.rules_export_empty)
  val exportFailedMessage = stringResource(R.string.rules_export_failed)
  val importFailedMessage = stringResource(R.string.rules_import_failed)

  val createDocumentLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
      if (uri != null) {
        viewModel.exportRules(
          contentResolver = context.contentResolver,
          uri = uri,
          formatSuccessMessage = { count -> context.getString(R.string.rules_export_success, count) },
          emptyMessage = exportEmptyMessage,
          errorMessage = exportFailedMessage,
        )
      }
    }

  val openDocumentLauncher =
    rememberLauncherForActivityResult(contract = ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        viewModel.importRulesFromUri(
          contentResolver = context.contentResolver,
          uri = uri,
          errorMessage = importFailedMessage,
        )
      }
    }

  LaunchedEffect(viewModel) {
    viewModel.snackbarMessages.collect { message ->
      snackbarHostState.showSnackbar(message)
    }
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = stringResource(R.string.rules_title),
            style = MaterialTheme.typography.headlineSmall,
          )
        },
        actions = {
          if (BuildConfig.DEBUG) {
            TextButton(
              onClick = { viewModel.seedSampleRules() },
              modifier = Modifier.heightIn(min = 48.dp).testTag("rules_sample_data_button"),
            ) {
              Text(text = stringResource(R.string.rules_sample_data))
            }
          }
          Box {
            IconButton(
              onClick = { topMenuExpanded = true },
              modifier = Modifier.testTag("rules_top_overflow_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.cd_rules_menu),
              )
            }
            DropdownMenu(
              expanded = topMenuExpanded,
              onDismissRequest = { topMenuExpanded = false },
            ) {
              DropdownMenuItem(
                text = { Text(text = stringResource(R.string.rules_export)) },
                leadingIcon = { Icon(Icons.Rounded.UploadFile, contentDescription = null) },
                onClick = {
                  topMenuExpanded = false
                  if (rules.isEmpty()) {
                    viewModel.notifyMessage(exportEmptyMessage)
                  } else {
                    createDocumentLauncher.launch(suggestedBackupFilename())
                  }
                },
                modifier = Modifier.testTag("rules_export_menu_item"),
              )
              DropdownMenuItem(
                text = { Text(text = stringResource(R.string.rules_import)) },
                leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                onClick = {
                  topMenuExpanded = false
                  openDocumentLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                modifier = Modifier.testTag("rules_import_menu_item"),
              )
            }
          }
        },
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
          ),
      )
    },
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    floatingActionButton = {
      FloatingActionButton(
        onClick = onCreateRule,
        modifier = Modifier.testTag("create_rule_fab"),
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
      ) {
        Icon(
          imageVector = Icons.Rounded.Add,
          contentDescription = stringResource(R.string.cd_new_rule),
        )
      }
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      when {
        isLoading -> {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.testTag("rules_loading_indicator"))
          }
        }
        rules.isEmpty() -> {
          EmptyRulesState(
            onCreateRule = onCreateRule,
            modifier = Modifier.widthIn(max = 600.dp).fillMaxSize().padding(24.dp),
          )
        }
        else -> {
        LazyColumn(
          modifier = Modifier.widthIn(max = 600.dp).fillMaxSize().testTag("rules_lazy_column"),
          contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          items(items = rules, key = { it.id }) { rule ->
            RuleCard(
              rule = rule,
              isDryRunning = runningDryRunRuleId == rule.id,
              dryRunDisabled = runningDryRunRuleId != null,
              onToggleEnabled = { enabled -> viewModel.toggleEnabled(rule.id, enabled) },
              onEdit = { onEditRule(rule.id) },
              onDuplicate = { viewModel.duplicateRule(rule) },
              onDelete = { pendingDeleteRule = rule },
              onDryRun = { viewModel.runDryRun(rule) },
            )
          }
        }
        }
      }
    }
  }

  pendingDeleteRule?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingDeleteRule = null },
      title = { Text(text = stringResource(R.string.rules_delete_title)) },
      text = { Text(text = stringResource(R.string.rules_delete_body, target.name)) },
      confirmButton = {
        Button(
          onClick = {
            viewModel.deleteRule(target.id)
            pendingDeleteRule = null
          },
          colors =
            ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.error,
              contentColor = MaterialTheme.colorScheme.onError,
            ),
          modifier = Modifier.testTag("confirm_delete_rule_button"),
        ) {
          Text(text = stringResource(R.string.rules_action_delete))
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDeleteRule = null }) {
          Text(text = stringResource(R.string.common_cancel))
        }
      },
    )
  }

  when (val importState = pendingImportDialog) {
    BackupImportResult.InvalidFile -> {
      AlertDialog(
        onDismissRequest = viewModel::dismissImportDialog,
        title = { Text(text = stringResource(R.string.rules_import_invalid_title)) },
        text = { Text(text = stringResource(R.string.rules_import_invalid_body)) },
        confirmButton = {
          TextButton(
            onClick = viewModel::dismissImportDialog,
            modifier = Modifier.testTag("rules_import_invalid_ok"),
          ) {
            Text(text = stringResource(R.string.common_ok))
          }
        },
      )
    }

    is BackupImportResult.Empty -> {
      AlertDialog(
        onDismissRequest = viewModel::dismissImportDialog,
        title = { Text(text = stringResource(R.string.rules_import_empty_title)) },
        text = { Text(text = stringResource(R.string.rules_import_empty_body)) },
        confirmButton = {
          TextButton(
            onClick = viewModel::dismissImportDialog,
            modifier = Modifier.testTag("rules_import_empty_ok"),
          ) {
            Text(text = stringResource(R.string.common_ok))
          }
        },
      )
    }

    is BackupImportResult.Ready -> {
      val importedCount = importState.rules.size
      val replacedMessage = stringResource(R.string.rules_import_replaced_snackbar, importedCount)
      val mergedMessage = stringResource(R.string.rules_import_merged_snackbar, importedCount)
      val bodyText =
        if (importState.skippedCount > 0) {
          stringResource(R.string.rules_import_confirm_body_skipped, importState.skippedCount)
        } else {
          stringResource(R.string.rules_import_confirm_body)
        }

      AlertDialog(
        onDismissRequest = viewModel::dismissImportDialog,
        title = { Text(text = stringResource(R.string.rules_import_confirm_title, importedCount)) },
        text = { Text(text = bodyText) },
        confirmButton = {
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            TextButton(
              onClick = viewModel::dismissImportDialog,
              modifier = Modifier.heightIn(min = 48.dp).testTag("rules_import_cancel_button"),
            ) {
              Text(text = stringResource(R.string.common_cancel))
            }
            FilledTonalButton(
              onClick = { viewModel.confirmImportMerge(importState.rules, mergedMessage) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("rules_import_merge_button"),
            ) {
              Text(text = stringResource(R.string.rules_import_merge))
            }
            Button(
              onClick = { viewModel.confirmImportReplace(importState.rules, replacedMessage) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("rules_import_replace_button"),
            ) {
              Text(text = stringResource(R.string.rules_import_replace_all))
            }
          }
        },
      )
    }

    null -> Unit
  }
}

@Composable
private fun EmptyRulesState(onCreateRule: () -> Unit, modifier: Modifier = Modifier) {
  Column(
    modifier = modifier,
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
  ) {
    Image(
      painter = painterResource(id = R.drawable.img_rules_empty),
      contentDescription = stringResource(R.string.cd_rules_empty_art),
      contentScale = ContentScale.Crop,
      modifier =
        Modifier.widthIn(max = 280.dp)
          .fillMaxWidth()
          .aspectRatio(4f / 3f)
          .clip(RoundedCornerShape(24.dp)),
    )

    Text(
      text = stringResource(R.string.rules_empty_title),
      style = MaterialTheme.typography.titleLarge,
      color = MaterialTheme.colorScheme.onBackground,
      textAlign = TextAlign.Center,
    )

    Text(
      text = stringResource(R.string.rules_empty_body),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )

    Button(
      onClick = onCreateRule,
      modifier = Modifier.heightIn(min = 50.dp).testTag("rules_empty_create_button"),
      shape = RoundedCornerShape(14.dp),
      contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.Add,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(text = stringResource(R.string.rules_empty_cta))
    }
  }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun RuleCard(
  rule: Rule,
  isDryRunning: Boolean,
  dryRunDisabled: Boolean,
  onToggleEnabled: (Boolean) -> Unit,
  onEdit: () -> Unit,
  onDuplicate: () -> Unit,
  onDelete: () -> Unit,
  onDryRun: () -> Unit,
) {
  var menuExpanded by remember { mutableStateOf(false) }
  val sourceCount = rule.sourceFolders.size
  val flowSummary =
    if (sourceCount == 1) {
      stringResource(
        R.string.rules_flow_summary_singular,
        formatShortFolderPath(rule.destinationFolder),
      )
    } else {
      stringResource(
        R.string.rules_flow_summary_plural,
        sourceCount,
        formatShortFolderPath(rule.destinationFolder),
      )
    }

  Surface(
    modifier =
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(20.dp))
        .combinedClickable(onClick = onEdit, onLongClick = onEdit)
        .testTag("rule_card_${rule.id}"),
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = if (rule.enabled) 2.dp else 0.dp,
    border =
      BorderStroke(
        width = 1.dp,
        color =
          if (rule.enabled) {
            MaterialTheme.colorScheme.outlineVariant
          } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
          },
      ),
  ) {
    Column(
      modifier = Modifier.padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      // Name + Enabled Switch
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = rule.name,
            style = MaterialTheme.typography.titleMedium,
            color =
              if (rule.enabled) {
                MaterialTheme.colorScheme.onSurface
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = flowSummary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        Switch(
          checked = rule.enabled,
          onCheckedChange = onToggleEnabled,
          modifier = Modifier.testTag("rule_switch_${rule.id}"),
        )
      }

      // Condition summary chips
      if (rule.conditions.isNotEmpty()) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          rule.conditions.forEach { condition ->
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
              Text(
                text = condition.toSummaryLabel(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
        }
      }

      // Bottom bar: Dry run button + overflow menu
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        FilledTonalButton(
          onClick = onDryRun,
          enabled = !dryRunDisabled,
          modifier = Modifier.heightIn(min = 48.dp).testTag("rule_dry_run_${rule.id}"),
          shape = RoundedCornerShape(10.dp),
          contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) {
          if (isDryRunning) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Icon(
              imageVector = Icons.Rounded.Science,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
          }
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = stringResource(R.string.rules_dry_run),
            style = MaterialTheme.typography.labelMedium,
          )
        }

        Box {
          IconButton(
            onClick = { menuExpanded = true },
            modifier = Modifier.testTag("rule_overflow_${rule.id}"),
          ) {
            Icon(
              imageVector = Icons.Rounded.MoreVert,
              contentDescription = stringResource(R.string.cd_rule_options),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(
              text = { Text(stringResource(R.string.rules_action_edit)) },
              leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
              onClick = {
                menuExpanded = false
                onEdit()
              },
            )
            DropdownMenuItem(
              text = { Text(stringResource(R.string.rules_action_duplicate)) },
              leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
              onClick = {
                menuExpanded = false
                onDuplicate()
              },
            )
            DropdownMenuItem(
              text = {
                Text(
                  text = stringResource(R.string.rules_action_delete),
                  color = MaterialTheme.colorScheme.error,
                )
              },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Rounded.Delete,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.error,
                )
              },
              onClick = {
                menuExpanded = false
                onDelete()
              },
            )
          }
        }
      }
    }
  }
}
