//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.time
// no-test: covered by TimeStartSheetModeTest.kt

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.payanam.core.ui.components.DimensionCompactBadge
import io.payanam.core.ui.components.TestTags
import io.payanam.core.ui.model.DimensionIconCatalog
import io.payanam.core.ui.model.DimensionIconOption
import io.payanam.core.ui.platform.GateBackHandler
import io.payanam.core.ui.preferences.AppPreferencesState
import io.payanam.core.ui.preferences.DimensionOption
import io.payanam.core.ui.preferences.LocalAppPreferences
import io.payanam.core.ui.preferences.colorForDimensionId
import io.payanam.core.ui.preferences.iconOptionForDimensionId
import io.payanam.core.ui.preferences.labelForDimensionId
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.domain.model.DimensionTaxonomyCatalog
import io.payanam.domain.model.Task
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The list the start sheet shows: today's due habits, open tasks, or a free note. */
enum class StartSheetMode { HABIT, TASK, NOTE }

/**
 * The list the sheet opens on: habits when [dueHabitCount] is above zero, tasks otherwise.
 */
fun initialStartSheetMode(dueHabitCount: Int): StartSheetMode =
    if (dueHabitCount > 0) StartSheetMode.HABIT else StartSheetMode.TASK

/** A dimension as the sheet draws it: its option plus the visuals resolved from preferences. */
private data class StartSheetDimension(
    val option: DimensionOption,
    val label: String,
    val color: Color,
    val iconOption: DimensionIconOption,
)

private fun AppPreferencesState.startSheetDimension(option: DimensionOption): StartSheetDimension =
    StartSheetDimension(
        option = option,
        label = labelForDimensionId(option.id) ?: option.label,
        color = colorForDimensionId(option.id) ?: option.color,
        iconOption = iconOptionForDimensionId(option.id) ?: DimensionIconCatalog.resolve(option.iconKey, option.id),
    )

private const val SCRIM_ALPHA = 0.4f
private const val DIMENSION_TINT_ALPHA = 0.14f
private const val DIMENSION_BORDER_ALPHA = 0.4f
private const val HANDLE_ALPHA = 0.4f

/**
 * The unified start sheet: pick a life dimension, then a due habit, an open task or a note, and
 * start the session.
 */
@Composable
fun TimeStartSheet(
    dimensionOptions: List<DimensionOption>,
    tasks: List<Task>,
    dueTodayHabitTaskIds: Set<String>,
    onStart: (DimensionOption, String?, String?) -> Unit,
    onLogEarlier: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalUiStrings.current
    val prefs = LocalAppPreferences.current
    GateBackHandler(enabled = true, onBack = onDismiss)
    val fallbackDefinition = DimensionTaxonomyCatalog.WORK_LIVELIHOOD
    val firstOption =
        dimensionOptions.firstOrNull()
            ?: DimensionOption(
                id = fallbackDefinition.id,
                canonicalId = fallbackDefinition.id,
                label = fallbackDefinition.fallbackLabel,
                color = MaterialTheme.colorScheme.primary,
                isVisible = true,
                iconKey = fallbackDefinition.defaultIconKey,
            )
    var selectedDimension by remember { mutableStateOf(firstOption) }
    var selectedTaskId by remember { mutableStateOf<String?>(null) }
    var noteText by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var dimensionMenuExpanded by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(initialStartSheetMode(dueTodayHabitTaskIds.size)) }
    val dimensions = dimensionOptions.map { prefs.startSheetDimension(it) }
    val selected = prefs.startSheetDimension(selectedDimension)
    val dateFormatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val dueHabits =
        tasks
            .filter { it.id in dueTodayHabitTaskIds && taskMatchesDimension(it, selectedDimension) }
            .filter { it.title.contains(searchQuery.trim(), ignoreCase = true) }
    val openTasks =
        tasks
            .filter { it.status == "pending" && !it.recurrenceEnabled && taskMatchesDimension(it, selectedDimension) }
            .filter { it.title.contains(searchQuery.trim(), ignoreCase = true) }
            .sortedBy { it.title }

    fun switchMode(nextMode: StartSheetMode) {
        mode = nextMode
        selectedTaskId = null
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA))
                    .clickable(onClickLabel = strings.settingsActionCancel, onClick = onDismiss),
        )
        Surface(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .imePadding()
                    // Swallows taps on the card so they cannot fall through to the scrim beneath it.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { }
                    .testTag(TestTags.Time.START_SHEET),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = 8.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(32.dp)
                            .height(4.dp)
                            .background(
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = HANDLE_ALPHA),
                                RoundedCornerShape(2.dp),
                            ),
                )
                Text(
                    text = strings.locStartTracking,
                    style = MaterialTheme.typography.titleLarge,
                )
                StartSheetDimensionSelector(
                    selected = selected,
                    expanded = dimensionMenuExpanded,
                    dimensions = dimensions,
                    caption = strings.locLifeDimension,
                    onToggleMenu = { dimensionMenuExpanded = !dimensionMenuExpanded },
                    onDimensionSelected = { dimension ->
                        selectedDimension = dimension
                        selectedTaskId = null
                        dimensionMenuExpanded = false
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == StartSheetMode.HABIT,
                        onClick = { switchMode(StartSheetMode.HABIT) },
                        label = { Text(strings.locHabit) },
                        modifier = Modifier.testTag(TestTags.Time.START_SHEET_MODE_HABIT),
                    )
                    FilterChip(
                        selected = mode == StartSheetMode.TASK,
                        onClick = { switchMode(StartSheetMode.TASK) },
                        label = { Text(strings.locTask) },
                        modifier = Modifier.testTag(TestTags.Time.START_SHEET_MODE_TASK),
                    )
                    FilterChip(
                        selected = mode == StartSheetMode.NOTE,
                        onClick = { switchMode(StartSheetMode.NOTE) },
                        label = { Text(strings.locNote) },
                        modifier = Modifier.testTag(TestTags.Time.START_SHEET_MODE_NOTE),
                    )
                }
                when (mode) {
                    StartSheetMode.HABIT -> {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text(strings.locSearchHabits) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag(TestTags.Time.START_SHEET_SEARCH_HABIT),
                        )
                        dueHabits.forEach { task ->
                            DueHabitRow(
                                title = task.title,
                                color = selected.color,
                                selected = selectedTaskId == task.id,
                                onToggle = {
                                    selectedTaskId = if (selectedTaskId == task.id) null else task.id
                                },
                            )
                        }
                    }

                    StartSheetMode.TASK -> {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text(strings.locSearchTasks) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag(TestTags.Time.START_SHEET_SEARCH_TASK),
                        )
                        openTasks.forEach { task ->
                            OpenTaskRow(
                                title = task.title,
                                dimension = selected,
                                dueDate = task.dueDate,
                                selected = selectedTaskId == task.id,
                                dateFormatter = dateFormatter,
                                onToggle = {
                                    selectedTaskId = if (selectedTaskId == task.id) null else task.id
                                },
                            )
                        }
                    }

                    StartSheetMode.NOTE -> {
                        OutlinedTextField(
                            value = noteText,
                            onValueChange = { noteText = it },
                            label = { Text(strings.locNote) },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth().testTag(TestTags.Time.START_SHEET_NOTE),
                        )
                    }
                }
                Button(
                    onClick = {
                        val taskId = if (mode == StartSheetMode.NOTE) null else selectedTaskId
                        val note =
                            if (mode == StartSheetMode.NOTE) {
                                noteText.takeIf { it.isNotBlank() }
                            } else {
                                null
                            }
                        onStart(selectedDimension, taskId, note)
                    },
                    modifier = Modifier.fillMaxWidth().testTag(TestTags.Time.START_SHEET_START),
                ) {
                    Text(strings.locStart)
                }
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    TextButton(
                        onClick = onLogEarlier,
                        modifier = Modifier.testTag(TestTags.Time.START_SHEET_LOG_EARLIER),
                    ) {
                        Text(strings.locLogEarlier)
                    }
                }
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(strings.settingsActionCancel)
                    }
                }
            }
        }
    }
}

@Composable
private fun StartSheetDimensionSelector(
    selected: StartSheetDimension,
    expanded: Boolean,
    dimensions: List<StartSheetDimension>,
    caption: String,
    onToggleMenu: () -> Unit,
    onDimensionSelected: (DimensionOption) -> Unit,
) {
    Surface(
        onClick = onToggleMenu,
        modifier =
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .testTag(TestTags.Time.START_SHEET_DIMENSION)
                .semantics {
                    role = Role.Button
                    stateDescription = selected.label
                },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, selected.color.copy(alpha = DIMENSION_BORDER_ALPHA)),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(selected.color.copy(alpha = DIMENSION_TINT_ALPHA)),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DimensionCircle(
                    color = selected.color,
                    iconOption = selected.iconOption,
                    size = 36.dp,
                    iconSize = 20.dp,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = selected.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (expanded) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
            ) {
                dimensions.forEach { dimension ->
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .selectable(
                                    selected = dimension.option.id == selected.option.id,
                                    onClick = { onDimensionSelected(dimension.option) },
                                    role = Role.RadioButton,
                                )
                                .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DimensionCircle(
                            color = dimension.color,
                            iconOption = dimension.iconOption,
                            size = 32.dp,
                            iconSize = 18.dp,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = dimension.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (dimension.option.id == selected.option.id) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DimensionCircle(
    color: Color,
    iconOption: DimensionIconOption,
    size: Dp,
    iconSize: Dp,
) {
    Surface(
        modifier = Modifier.size(size),
        shape = CircleShape,
        color = color,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = iconOption.imageVector,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun DueHabitRow(
    title: String,
    color: Color,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(
                    selected = selected,
                    onClick = onToggle,
                    role = Role.RadioButton,
                )
                .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .width(2.dp)
                    .height(28.dp)
                    .background(color),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        // Inert: the row's selectable owns the toggle, so the row stays one merged accessibility node.
        RadioButton(selected = selected, onClick = null)
    }
}

@Composable
private fun OpenTaskRow(
    title: String,
    dimension: StartSheetDimension,
    dueDate: LocalDateTime?,
    selected: Boolean,
    dateFormatter: DateTimeFormatter,
    onToggle: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(
                    selected = selected,
                    onClick = onToggle,
                    role = Role.RadioButton,
                )
                .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.width(8.dp))
        DimensionCompactBadge(
            label = dimension.label,
            color = dimension.color,
            iconOption = dimension.iconOption,
            size = 24.dp,
        )
        if (dueDate != null) {
            Text(
                text = dueDate.toLocalDate().format(dateFormatter),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        // Inert: the row's selectable owns the toggle, so the row stays one merged accessibility node.
        RadioButton(selected = selected, onClick = null)
    }
}
