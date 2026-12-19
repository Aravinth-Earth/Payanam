//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.tasks

import io.payanam.core.ui.text.formatArgs
import androidx.compose.runtime.remember
import io.payanam.core.ui.components.TestTags
import io.payanam.core.ui.components.exposeTestTagsAsResourceIds
import io.payanam.core.ui.preferences.LocalAppPreferences
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.shared.logging.AppLogger
import io.payanam.core.ui.flags.LocalFeatureFlags
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import io.payanam.presentation.tasks.HabitSortOption
import io.payanam.presentation.tasks.TaskSortOption
import io.payanam.presentation.tasks.TasksChromeUiState

/** Test selectors owned by the habits impact view; stable strings shared with the black-box journeys. */
internal const val HABITS_IMPACT_TOGGLE_TAG = "habits.impact_toggle"
internal const val HABITS_DIMENSION_FILTER_TAG_PREFIX = "habits.dim_filter_"

internal fun habitDimensionFilterTag(dimensionId: String): String = HABITS_DIMENSION_FILTER_TAG_PREFIX + dimensionId

/**
 * Marks a filter-menu row as checked/unchecked in the semantics tree.
 *
 * The visual state lives in the `Checkbox` inside the row's `text` slot, and a
 * `Checkbox(onCheckedChange = null)` is inert by design: it draws itself but contributes no
 * toggleable state. That left the tagged `DropdownMenuItem` reporting `checked = false` forever,
 * which is wrong for screen readers and for UI automation. Declaring the state on the tagged row
 * keeps the row's existing click/touch target untouched.
 */
private fun Modifier.filterRowChecked(checked: Boolean): Modifier = semantics {
    toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TasksTopBar(
    mode: TasksScreenMode,
    effectiveTabIndex: Int,
    chromeState: TasksChromeUiState,
    showHabitSortMenu: Boolean,
    onShowHabitSortMenuChange: (Boolean) -> Unit,
    showHabitFilterMenu: Boolean,
    onShowHabitFilterMenuChange: (Boolean) -> Unit,
    habitSearchActive: Boolean,
    onToggleHabitSearch: () -> Unit,
    habitSearchQuery: String,
    habitVisibleCount: Int,
    showTaskSortMenu: Boolean,
    onShowTaskSortMenuChange: (Boolean) -> Unit,
    onSetHabitSortOption: (HabitSortOption) -> Unit,
    impactEnabled: Boolean = false,
    onToggleImpact: () -> Unit = {},
    selectedDimensionIds: Set<String> = emptySet(),
    onToggleDimension: (String) -> Unit = {},
    onToggleShowCompletedHabits: () -> Unit,
    onToggleShowArchivedHabits: () -> Unit,
    onToggleHideAllMarkedToday: () -> Unit,
    onToggleDueTodayOnly: () -> Unit,
    onSetTaskSortOption: (TaskSortOption) -> Unit,
) {
    val strings = LocalUiStrings.current
    val logger = AppLogger.current
    TopAppBar(
        windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        title = {
            Column {
                val title = when (mode) {
                    TasksScreenMode.HABITS_ONLY -> strings.locHabits
                    TasksScreenMode.TASKS_ONLY -> strings.settingsDatabaseTasks
                    TasksScreenMode.COMBINED -> strings.settingsDatabaseTasks
                }
                Text(text = title)
                val subtitle = if (effectiveTabIndex == 0) {
                    val dimensionFilterActive = impactEnabled && selectedDimensionIds.isNotEmpty()
                    val filterActive =
                        !chromeState.showCompletedHabits || chromeState.hideAllMarkedToday ||
                            chromeState.showArchivedHabits || chromeState.dueTodayOnly || dimensionFilterActive
                    // Show "x of y" only when search/filter actually narrows the list;
                    // blank search query or no filters -> plain count.
                    val searchNarrows = habitSearchActive && habitSearchQuery.isNotBlank()
                    if (searchNarrows || filterActive) {
                        strings.locHabitsCountFiltered.formatArgs(habitVisibleCount,
                            chromeState.recurringTaskCount,
                        )
                    } else {
                        strings.locHabitsCount.formatArgs(chromeState.recurringTaskCount)
                    }
                } else {
                    strings.locTasksCount.formatArgs(chromeState.oneTimeTaskCount)
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        actions = {
            if (effectiveTabIndex == 0) {
                androidx.compose.material3.IconButton(
                    onClick = {
                        logger.d("TasksScreen.impactToggled", "Impact view toggled", mapOf("tab" to "habits", "enabled" to !impactEnabled))
                        onToggleImpact()
                    },
                    modifier = Modifier
                        .testTag(HABITS_IMPACT_TOGGLE_TAG)
                        .semantics { toggleableState = if (impactEnabled) ToggleableState.On else ToggleableState.Off },
                ) {
                    Icon(
                        imageVector = if (impactEnabled) Icons.Default.TrendingUp else Icons.Default.AutoGraph,
                        contentDescription = strings.locImpact,
                    )
                }

                if (!habitSearchActive) {
                    Box {
                        androidx.compose.material3.IconButton(
                            onClick = {
                                onToggleHabitSearch()
                            },
                            modifier = Modifier.testTag(TestTags.Habits.SEARCH_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = strings.locSearchHabits,
                            )
                        }
                    }
                }

                Box {
                    androidx.compose.material3.IconButton(
                        onClick = {
                            logger.d("TasksScreen.sortMenuOpened", "Sort menu opened", mapOf("tab" to "habits"))
                            onShowHabitSortMenuChange(true)
                        },
                        modifier = Modifier.testTag(TestTags.Habits.SORT_BUTTON),
                    ) {
                        Icon(Icons.Default.Sort, contentDescription = strings.locSortHabits)
                    }
                    DropdownMenu(
                        expanded = showHabitSortMenu,
                        onDismissRequest = { onShowHabitSortMenuChange(false) },
                        modifier = Modifier.exposeTestTagsAsResourceIds(),
                    ) {
                        HabitSortOption.entries
                            .filter { LocalFeatureFlags.current.scoringEnabled || it.legacyCategory() }
                            .forEach { option ->
                                DropdownMenuItem(
                                    modifier = Modifier.testTag(TestTags.Habits.sortOption(option.name)),
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (chromeState.habitSortOption == option) {
                                                Icon(
                                                    Icons.Default.Check,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                            }
                                            Text(habitSortLabel(option))
                                        }
                                    },
                                    onClick = {
                                        logger.d("TasksScreen.sortOptionSelected", "Sort option selected", mapOf("tab" to "habits", "option" to option.name))
                                        onSetHabitSortOption(option)
                                        onShowHabitSortMenuChange(false)
                                    },
                                )
                            }
                    }
                }

                Box {
                    androidx.compose.material3.IconButton(
                        onClick = {
                            logger.d("TasksScreen.filterMenuOpened", "Filter menu opened", mapOf("tab" to "habits"))
                            onShowHabitFilterMenuChange(true)
                        },
                        modifier = Modifier.testTag(TestTags.Habits.FILTER_BUTTON),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Archive,
                            contentDescription = strings.locFilterHabits,
                        )
                    }
                    DropdownMenu(
                        expanded = showHabitFilterMenu,
                        onDismissRequest = { onShowHabitFilterMenuChange(false) },
                        modifier = Modifier.exposeTestTagsAsResourceIds(),
                    ) {
                        DropdownMenuItem(
                            modifier = Modifier
                                .testTag(TestTags.Habits.filterOption("hide_completed"))
                                .filterRowChecked(!chromeState.showCompletedHabits),
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    androidx.compose.material3.Checkbox(
                                        checked = !chromeState.showCompletedHabits,
                                        onCheckedChange = null,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(strings.locHideCompletedToday)
                                }
                            },
                            onClick = {
                                logger.d("TasksScreen.hideCompletedToggled", "Hide completed toggled", mapOf("tab" to "habits", "value" to chromeState.showCompletedHabits))
                                onToggleShowCompletedHabits()
                            },
                        )
                        DropdownMenuItem(
                            modifier = Modifier
                                .testTag(TestTags.Habits.filterOption("hide_all_marked"))
                                .filterRowChecked(chromeState.hideAllMarkedToday),
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    androidx.compose.material3.Checkbox(
                                        checked = chromeState.hideAllMarkedToday,
                                        onCheckedChange = null,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(strings.locHideAllMarkedToday)
                                }
                            },
                            onClick = {
                                logger.d("TasksScreen.hideAllMarkedToggled", "Hide all marked toggled", mapOf("tab" to "habits", "value" to chromeState.hideAllMarkedToday))
                                onToggleHideAllMarkedToday()
                            },
                        )
                        DropdownMenuItem(
                            modifier = Modifier
                                .testTag(TestTags.Habits.filterOption("due_today"))
                                .filterRowChecked(chromeState.dueTodayOnly),
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    androidx.compose.material3.Checkbox(
                                        checked = chromeState.dueTodayOnly,
                                        onCheckedChange = null,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(strings.locDueTodayOnly)
                                }
                            },
                            onClick = {
                                logger.d("TasksScreen.dueTodayToggled", "Due today only toggled", mapOf("tab" to "habits", "value" to chromeState.dueTodayOnly))
                                onToggleDueTodayOnly()
                            },
                        )
                        DropdownMenuItem(
                            modifier = Modifier
                                .testTag(TestTags.Habits.filterOption("show_archived"))
                                .filterRowChecked(chromeState.showArchivedHabits),
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    androidx.compose.material3.Checkbox(
                                        checked = chromeState.showArchivedHabits,
                                        onCheckedChange = null,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(strings.locShowArchived)
                                }
                            },
                            onClick = {
                                logger.d("TasksScreen.showArchivedToggled", "Show archived toggled", mapOf("tab" to "habits", "value" to !chromeState.showArchivedHabits))
                                onToggleShowArchivedHabits()
                            },
                        )
                        val dimensionOptions = LocalAppPreferences.current.dimensionPreferences.filter { it.isVisible }
                        if (dimensionOptions.isNotEmpty()) {
                            DropdownMenuItem(
                                enabled = false,
                                text = { Text(strings.locDimension) },
                                onClick = {},
                            )
                        }
                        dimensionOptions.forEach { dimension ->
                            val checked = dimension.id in selectedDimensionIds
                            DropdownMenuItem(
                                modifier = Modifier
                                    .testTag(habitDimensionFilterTag(dimension.id))
                                    .filterRowChecked(checked),
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        androidx.compose.material3.Checkbox(
                                            checked = checked,
                                            onCheckedChange = null,
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(dimension.label)
                                    }
                                },
                                onClick = {
                                    logger.d(
                                        "TasksScreen.habitDimensionToggled",
                                        "Habit dimension filter toggled",
                                        mapOf("tab" to "habits", "dimensionId" to dimension.id, "selected" to !checked),
                                    )
                                    onToggleDimension(dimension.id)
                                },
                            )
                        }
                    }
                }
            }
            if (effectiveTabIndex == 1) {
                Box {
                    androidx.compose.material3.IconButton(
                        onClick = {
                            logger.d("TasksScreen.sortMenuOpened", "Sort menu opened", mapOf("tab" to "tasks"))
                            onShowTaskSortMenuChange(true)
                        },
                        modifier = Modifier.testTag(TestTags.Tasks.SORT_BUTTON),
                    ) {
                        Icon(Icons.Default.Sort, contentDescription = strings.locSortTasks)
                    }
                    DropdownMenu(
                        expanded = showTaskSortMenu,
                        onDismissRequest = { onShowTaskSortMenuChange(false) },
                        modifier = Modifier.exposeTestTagsAsResourceIds(),
                    ) {
                        val scoringHiddenSorts = setOf(
                            TaskSortOption.SCORE_DESC,
                            TaskSortOption.SCORE_ASC,
                            TaskSortOption.IMPACT_DESC,
                            TaskSortOption.ENERGY_ASC,
                        )
                        TaskSortOption.entries
                            .filter { LocalFeatureFlags.current.scoringEnabled || it !in scoringHiddenSorts }
                            .forEach { option ->
                                DropdownMenuItem(
                                    modifier = Modifier.testTag(TestTags.Tasks.sortOption(option.name)),
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (chromeState.currentSort == option) {
                                                Icon(
                                                    Icons.Default.Check,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                            }
                                            Text(taskSortLabel(option))
                                        }
                                    },
                                    onClick = {
                                        logger.d("TasksScreen.sortOptionSelected", "Sort option selected", mapOf("tab" to "tasks", "option" to option.name))
                                        onSetTaskSortOption(option)
                                        onShowTaskSortMenuChange(false)
                                    },
                                )
                            }
                    }
                }
            }
        },
    )
}


@Composable
internal fun taskSortLabel(option: TaskSortOption): String {
    val strings = LocalUiStrings.current
    return when (option) {
        TaskSortOption.SCORE_DESC -> strings.locScoreHighToLow
        TaskSortOption.SCORE_ASC -> strings.locScoreLowToHigh
        TaskSortOption.DUE_DATE_ASC -> strings.locDueDateEarliest
        TaskSortOption.DUE_DATE_DESC -> strings.locDueDateLatest
        TaskSortOption.TITLE_ASC -> strings.locTitleAToZ
        TaskSortOption.TITLE_DESC -> strings.locTitleZToA
        TaskSortOption.CREATED_DESC -> strings.locCreatedNewest
        TaskSortOption.CREATED_ASC -> strings.locCreatedOldest
        TaskSortOption.IMPACT_DESC -> strings.locImpactHighToLow
        TaskSortOption.ENERGY_ASC -> strings.locEnergyLowToHigh
        TaskSortOption.DIMENSION -> strings.locLifeDimension
    }
}


@Composable
internal fun habitSortLabel(option: HabitSortOption): String {
    val strings = LocalUiStrings.current
    return when (option) {
        HabitSortOption.BY_NAME -> strings.locSortNameAToZ
        HabitSortOption.BY_NAME_REVERSE -> strings.locSortNameZToA
        HabitSortOption.BY_DUE_TIME -> strings.locSortDueTimeEarly
        HabitSortOption.BY_DUE_TIME_REVERSE -> strings.locSortDueTimeLate
        HabitSortOption.SCORE_HIGH_LOW -> strings.locSortScoreHighLow
        HabitSortOption.SCORE_LOW_HIGH -> strings.locSortScoreLowHigh
        HabitSortOption.IMPACT_L1_DESC -> strings.locImpactLevel.formatArgs("L1")
        HabitSortOption.IMPACT_L2_DESC -> strings.locImpactLevel.formatArgs("L2")
        HabitSortOption.IMPACT_L3_DESC -> strings.locImpactLevel.formatArgs("L3")
    }
}

