package com.example.filecommander.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import java.util.Locale

/** UI-only definition of a one-tap file type preset group for extension selection. */
data class FileTypePreset(
  val name: String,
  val extensions: Set<String>,
)

val FILE_TYPE_PRESETS: List<FileTypePreset> =
  listOf(
    FileTypePreset(
      name = "Photos",
      extensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "dng", "raw"),
    ),
    FileTypePreset(
      name = "Videos",
      extensions = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "m4v", "flv", "ts"),
    ),
    FileTypePreset(
      name = "Music",
      extensions = setOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "opus", "wma"),
    ),
    FileTypePreset(
      name = "PDF",
      extensions = setOf("pdf"),
    ),
    FileTypePreset(
      name = "Text",
      extensions = setOf("txt", "md", "rtf", "csv", "log", "json", "xml"),
    ),
    FileTypePreset(
      name = "ZIP / Archives",
      extensions = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz"),
    ),
    FileTypePreset(
      name = "APK / Apps",
      extensions = setOf("apk", "xapk", "apks", "aab"),
    ),
  )

/** Result of parsing and validating custom extension input entered by the user. */
data class ParsedExtensionsResult(
  val valid: Set<String>,
  val hasInvalid: Boolean,
)

private val EXTENSION_SPLIT_REGEX = Regex("[,\\s]+")
private val EXTENSION_TOKEN_REGEX = Regex("^[a-z0-9]+$")
const val MAX_EXTENSION_LENGTH: Int = 12

/**
 * Splits [raw] on commas/whitespace, normalizes tokens by trimming, lowercasing, and stripping
 * leading dots, and accepts only ASCII alphanumeric tokens of length 1..[MAX_EXTENSION_LENGTH].
 */
fun parseCustomExtensions(raw: String): ParsedExtensionsResult {
  val valid = linkedSetOf<String>()
  var hasInvalid = false
  for (part in raw.split(EXTENSION_SPLIT_REGEX)) {
    val trimmed = part.trim()
    if (trimmed.isEmpty()) continue
    val normalized = trimmed.lowercase(Locale.ROOT).trimStart('.')
    if (
      normalized.isEmpty() ||
        normalized.length > MAX_EXTENSION_LENGTH ||
        !EXTENSION_TOKEN_REGEX.matches(normalized)
    ) {
      hasInvalid = true
    } else {
      valid.add(normalized)
    }
  }
  return ParsedExtensionsResult(valid = valid, hasInvalid = hasInvalid)
}

/**
 * Inline chip-based editor for [com.example.filecommander.data.Condition.ExtensionIn], combining
 * one-tap [FILE_TYPE_PRESETS], removable selected extension chips, and custom extension entry.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtensionsEditor(
  extensions: Set<String>,
  onChange: (Set<String>) -> Unit,
  modifier: Modifier = Modifier,
  onInvalidInput: () -> Unit = {},
) {
  var customInput by remember { mutableStateOf("") }
  val sortedExtensions = remember(extensions) { extensions.sorted() }

  val submitCustomInput: () -> Unit = {
    if (customInput.isNotBlank()) {
      val result = parseCustomExtensions(customInput)
      if (result.valid.isNotEmpty()) {
        onChange(extensions + result.valid)
      }
      customInput = ""
      if (result.hasInvalid) {
        onInvalidInput()
      }
    }
  }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Section header: Quick presets
    Text(
      text = stringResource(R.string.extensions_quick_presets),
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // 2. Preset FilterChip FlowRow
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      FILE_TYPE_PRESETS.forEach { preset ->
        val selected = preset.extensions.all { it in extensions }
        val presetTag =
          "ext_preset_" + preset.name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_')
        FilterChip(
          selected = selected,
          onClick = {
            val next =
              if (selected) {
                extensions - preset.extensions
              } else {
                extensions + preset.extensions
              }
            onChange(next)
          },
          label = { Text(text = preset.name, maxLines = 1) },
          leadingIcon =
            if (selected) {
              {
                Icon(
                  imageVector = Icons.Rounded.Check,
                  contentDescription = null,
                  modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
              }
            } else {
              null
            },
          modifier = Modifier.testTag(presetTag),
        )
      }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

    // 3. Section header: Selected extensions (N) + Clear all
    Row(
      modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = stringResource(R.string.extensions_selected_count, extensions.size),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      AnimatedVisibility(
        visible = extensions.isNotEmpty(),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
      ) {
        TextButton(
          onClick = { onChange(emptySet()) },
          modifier = Modifier.heightIn(min = 48.dp).testTag("extensions_clear_all_button"),
        ) {
          Text(
            text = stringResource(R.string.extensions_clear_all),
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    }

    // 4. Selected extension InputChip FlowRow or empty helper text
    if (sortedExtensions.isEmpty()) {
      Text(
        text = stringResource(R.string.extensions_empty_helper),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp).testTag("extensions_empty_helper"),
      )
    } else {
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        sortedExtensions.forEach { ext ->
          InputChip(
            selected = false,
            onClick = { onChange(extensions - ext) },
            label = { Text(text = ext, maxLines = 1) },
            trailingIcon = {
              Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.cd_remove_extension, ext),
                modifier = Modifier.size(16.dp),
              )
            },
            modifier = Modifier.testTag("ext_chip_$ext"),
          )
        }
      }
    }

    // 5. Custom extension entry row
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      OutlinedTextField(
        value = customInput,
        onValueChange = { customInput = it },
        placeholder = { Text(text = stringResource(R.string.extensions_custom_placeholder)) },
        singleLine = true,
        keyboardOptions =
          KeyboardOptions(
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Done,
          ),
        keyboardActions = KeyboardActions(onDone = { submitCustomInput() }),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.weight(1f).testTag("extensions_custom_input"),
      )

      Button(
        onClick = submitCustomInput,
        enabled = customInput.isNotBlank(),
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = Modifier.heightIn(min = 52.dp).testTag("extensions_add_button"),
      ) {
        Text(text = stringResource(R.string.extensions_add_button))
      }
    }
  }
}
