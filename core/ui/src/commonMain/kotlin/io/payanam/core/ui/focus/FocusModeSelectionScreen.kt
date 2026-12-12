//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.focus

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.payanam.core.ui.components.TestTags
import io.payanam.shared.logging.AppLogger
import io.payanam.core.ui.text.UiStrings
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.text.formatArgs
import io.payanam.shared.settings.FocusModePreset

/**
 * Focus Mode Selection Screen - shown during onboarding to help users
 * choose an initial preset that matches their workflow.
 *
 * @param onPresetSelected Callback invoked when user selects a preset and continues
 */
@Composable
fun FocusModeSelectionScreen(
    onPresetSelected: (FocusModePreset) -> Unit,
) {
    val strings = LocalUiStrings.current
    val logger = AppLogger.current
    var selectedPreset by remember { mutableStateOf(FocusModePreset.FULL_SUITE) }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(32.dp))

            // Icon
            Icon(
                imageVector = Icons.Default.Visibility,
                contentDescription = strings.focusModeTitle,
                modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(24.dp))

            // Title
            Text(
                text = strings.chooseYourFocus,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(12.dp))

            // Explanation
            Text(
                text = strings.focusModeExplanation,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(32.dp))

            // Preset Cards
            FocusModePreset.entries.forEach { preset ->
                PresetCard(
                    preset = preset,
                    isSelected = selectedPreset == preset,
                    onSelected = { selectedPreset = preset },
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
            Spacer(modifier = Modifier.height(24.dp))

            // Continue Button
            Button(
                onClick = {
                    logger.i(
                        "FocusModeSelectionScreen",
                        "User selected preset",
                        mapOf("preset" to selectedPreset.presetId),
                    )
                    onPresetSelected(selectedPreset)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag(TestTags.Onboarding.FOCUS_MODE_CONTINUE_BUTTON),
            ) {
                Text(
                    text = strings.locContinue,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))

            // Skip link
            TextButton(
                onClick = {
                    logger.i(
                        "FocusModeSelectionScreen",
                        "User skipped preset selection",
                        mapOf("defaultPreset" to FocusModePreset.FULL_SUITE.presetId),
                    )
                    onPresetSelected(FocusModePreset.FULL_SUITE)
                },
                modifier = Modifier.testTag(TestTags.Onboarding.FOCUS_MODE_SKIP_BUTTON),
            ) {
                Text(
                    text = strings.skipFocusMode,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
private fun PresetCard(
    preset: FocusModePreset,
    isSelected: Boolean,
    onSelected: () -> Unit,
) {
    val strings = LocalUiStrings.current
    val title = when (preset) {
        FocusModePreset.SIMPLE_TIME_HABITS -> strings.presetSimpleTimeHabits
        FocusModePreset.SIMPLE_JOURNAL -> strings.presetSimpleJournal
        FocusModePreset.SIMPLE_TASKS -> strings.presetSimpleTasks
        FocusModePreset.FULL_SUITE -> strings.presetFullSuite
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelected)
            .then(
                if (isSelected) {
                    Modifier.border(
                        width = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(12.dp),
                    )
                } else {
                    Modifier
                },
            ),
        colors = if (isSelected) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
            )
        } else {
            CardDefaults.cardColors()
        },
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The radio carries the name and the selected state; the card's clickable is a second
            // focus stop kept only for the wider tap area.
            RadioButton(
                selected = isSelected,
                onClick = { onSelected() },
                modifier =
                    Modifier.clearAndSetSemantics {
                        contentDescription = title
                        role = Role.RadioButton
                        selected = isSelected
                        onClick {
                            onSelected()
                            true
                        }
                    },
            )
            Spacer(modifier = Modifier.width(12.dp))

            // Text content
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when (preset) {
                            FocusModePreset.SIMPLE_TIME_HABITS -> strings.presetSimpleTimeHabitsDesc
                            FocusModePreset.SIMPLE_JOURNAL -> strings.presetSimpleJournalDesc
                            FocusModePreset.SIMPLE_TASKS -> strings.presetSimpleTasksDesc
                            FocusModePreset.FULL_SUITE -> strings.presetFullSuiteDesc
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )

                // Show visible tabs count
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = strings.locFocusTabsVisible.formatArgs(preset.visibleTabs.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            // Selected indicator
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}
