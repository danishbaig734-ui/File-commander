package com.example.filecommander.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.filecommander.data.Condition
import com.example.filecommander.ui.common.formatEpochDate
import java.util.Locale

private enum class ConditionKind(val labelRes: Int) {
  EXTENSION(R.string.condition_type_extension),
  SIZE_GREATER(R.string.condition_type_size_gt),
  SIZE_LESS(R.string.condition_type_size_lt),
  NAME_CONTAINS(R.string.condition_type_name_contains),
  MODIFIED_AFTER(R.string.condition_type_modified_after),
  MODIFIED_BEFORE(R.string.condition_type_modified_before),
}

private enum class SizeUnit(val label: String, val multiplierBytes: Long) {
  KB("KB", 1024L),
  MB("MB", 1024L * 1024L),
  GB("GB", 1024L * 1024L * 1024L),
}

/** Bottom sheet allowing users to configure and append any [Condition] subtype. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddConditionBottomSheet(
  onDismiss: () -> Unit,
  onAddCondition: (Condition) -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var selectedKind by remember { mutableStateOf(ConditionKind.EXTENSION) }

  var extensionsInput by remember { mutableStateOf("") }
  var sizeInput by remember { mutableStateOf("") }
  var sizeUnit by remember { mutableStateOf(SizeUnit.MB) }
  var nameContainsInput by remember { mutableStateOf("") }
  var selectedEpochMillis by remember { mutableStateOf<Long?>(null) }
  var showDatePicker by remember { mutableStateOf(false) }

  val parsedCondition: Condition? =
    remember(selectedKind, extensionsInput, sizeInput, sizeUnit, nameContainsInput, selectedEpochMillis) {
      when (selectedKind) {
        ConditionKind.EXTENSION -> {
          val set =
            extensionsInput
              .split(",", " ", ";", "\n")
              .map { it.trim().removePrefix(".").lowercase(Locale.ROOT) }
              .filter { it.isNotEmpty() }
              .toSet()
          if (set.isEmpty()) null else Condition.ExtensionIn(set)
        }
        ConditionKind.SIZE_GREATER -> {
          val value = sizeInput.trim().toDoubleOrNull()
          if (value == null || value < 0.0) {
            null
          } else {
            Condition.SizeGreaterThan((value * sizeUnit.multiplierBytes).toLong())
          }
        }
        ConditionKind.SIZE_LESS -> {
          val value = sizeInput.trim().toDoubleOrNull()
          if (value == null || value <= 0.0) {
            null
          } else {
            Condition.SizeLessThan((value * sizeUnit.multiplierBytes).toLong())
          }
        }
        ConditionKind.NAME_CONTAINS -> {
          val text = nameContainsInput.trim()
          if (text.isEmpty()) null else Condition.NameContains(text)
        }
        ConditionKind.MODIFIED_AFTER -> {
          selectedEpochMillis?.let { Condition.ModifiedAfter(it) }
        }
        ConditionKind.MODIFIED_BEFORE -> {
          selectedEpochMillis?.let { Condition.ModifiedBefore(it) }
        }
      }
    }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp)
          .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Text(
        text = stringResource(R.string.condition_sheet_title),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
      )

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        ConditionKind.entries.forEach { kind ->
          FilterChip(
            selected = selectedKind == kind,
            onClick = { selectedKind = kind },
            label = { Text(text = stringResource(kind.labelRes)) },
            modifier = Modifier.testTag("condition_kind_${kind.name.lowercase(Locale.ROOT)}"),
          )
        }
      }

      when (selectedKind) {
        ConditionKind.EXTENSION -> {
          OutlinedTextField(
            value = extensionsInput,
            onValueChange = { extensionsInput = it },
            label = { Text(stringResource(R.string.condition_ext_label)) },
            placeholder = { Text(stringResource(R.string.condition_ext_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("condition_ext_input"),
          )
        }

        ConditionKind.SIZE_GREATER,
        ConditionKind.SIZE_LESS -> {
          OutlinedTextField(
            value = sizeInput,
            onValueChange = { sizeInput = it },
            label = { Text(stringResource(R.string.condition_size_label)) },
            placeholder = { Text("5") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().testTag("condition_size_input"),
          )
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SizeUnit.entries.forEachIndexed { index, unit ->
              SegmentedButton(
                selected = sizeUnit == unit,
                onClick = { sizeUnit = unit },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = SizeUnit.entries.size),
                label = { Text(unit.label) },
              )
            }
          }
        }

        ConditionKind.NAME_CONTAINS -> {
          OutlinedTextField(
            value = nameContainsInput,
            onValueChange = { nameContainsInput = it },
            label = { Text(stringResource(R.string.condition_name_label)) },
            placeholder = { Text(stringResource(R.string.condition_name_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("condition_name_input"),
          )
        }

        ConditionKind.MODIFIED_AFTER,
        ConditionKind.MODIFIED_BEFORE -> {
          OutlinedButton(
            onClick = { showDatePicker = true },
            modifier =
              Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("condition_pick_date_button"),
            shape = RoundedCornerShape(12.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.CalendarToday,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text =
                selectedEpochMillis?.let { formatEpochDate(it) }
                  ?: stringResource(R.string.condition_pick_date)
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      Button(
        onClick = {
          parsedCondition?.let { condition ->
            onAddCondition(condition)
            onDismiss()
          }
        },
        enabled = parsedCondition != null,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("condition_confirm_button"),
        shape = RoundedCornerShape(14.dp),
      ) {
        Text(text = stringResource(R.string.condition_add_button))
      }
    }
  }

  if (showDatePicker) {
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = selectedEpochMillis)
    DatePickerDialog(
      onDismissRequest = { showDatePicker = false },
      confirmButton = {
        TextButton(
          onClick = {
            selectedEpochMillis = datePickerState.selectedDateMillis
            showDatePicker = false
          }
        ) {
          Text(text = stringResource(R.string.common_ok))
        }
      },
      dismissButton = {
        TextButton(onClick = { showDatePicker = false }) {
          Text(text = stringResource(R.string.common_cancel))
        }
      },
    ) {
      DatePicker(state = datePickerState)
    }
  }
}
