//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.tasks

import io.payanam.core.ui.text.formatArgs
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.presentation.data.LocalDataLayer
import io.payanam.shared.logging.AppLogger
import io.payanam.presentation.platform.elapsedMillis
import io.payanam.core.ui.flags.LocalFeatureFlags
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Task
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.payanam.presentation.tasks.HabitImpactUiState
import io.payanam.presentation.tasks.HabitSortOption
import io.payanam.presentation.tasks.ImpactDeltaLevel
import io.payanam.presentation.tasks.TaskSortOption
import io.payanam.core.ui.components.MinimalModeTaskFilterRow
import io.payanam.presentation.tasks.TaskFilterCounts
import io.payanam.core.ui.components.CheckmarkDialog
import io.payanam.core.ui.components.CompletionDialog
import io.payanam.presentation.tasks.DayCheckmark
import io.payanam.core.ui.components.DayHeaderRow
import io.payanam.core.ui.components.DayMetricsStrip
import io.payanam.core.ui.components.HabitCard
import io.payanam.core.ui.components.ImpactHabitCard
import io.payanam.core.ui.components.TestTags
import io.payanam.core.ui.components.calculateButtonCount
import io.payanam.domain.model.Task
import io.payanam.presentation.habits.HabitDayMetricsState
import io.payanam.presentation.tasks.TaskFilter
import io.payanam.presentation.tasks.HabitRowUiModel
import io.payanam.presentation.tasks.TaskRowUiModel
import io.payanam.presentation.tasks.TasksViewModel
import io.payanam.presentation.tasks.matchesTaskSearch
/**
 * Tasks screen modes: combined tabs, tasks-only, or habits-only.
 */
enum class TasksScreenMode {
    COMBINED,
    TASKS_ONLY,
    HABITS_ONLY,
}

private data class TaskFilterInteractionTrace(
    val interactionId: String,
    val filter: TaskFilter,
    val tapMs: Long,
)

private data class TaskTabInteractionTrace(
    val interactionId: String,
    val tab: String,
    val tapMs: Long,
)

@Composable
private fun TraceTaskInteractionPhase(
    trace: TaskFilterInteractionTrace?,
    event: String,
    data: Map<String, Any?> = emptyMap(),
) {
    val tracer = LocalDataLayer.current.tracer
    var sent by remember(trace?.interactionId, event) { mutableStateOf(false) }
    SideEffect {
        if (trace != null && !sent) {
            tracer.markEvent(
                screen = "tasks",
                event = event,
                data = buildMap {
                    put("interactionId", trace.interactionId)
                    put("filter", trace.filter.key)
                    put("elapsedSinceTapMs", elapsedMillis() - trace.tapMs)
                    putAll(data)
                },
            )
            sent = true
        }
    }
}

@Composable
private fun TraceTaskTabPhase(
    trace: TaskTabInteractionTrace?,
    event: String,
    data: Map<String, Any?> = emptyMap(),
) {
    val tracer = LocalDataLayer.current.tracer
    var sent by remember(trace?.interactionId, event) { mutableStateOf(false) }
    SideEffect {
        if (trace != null && !sent) {
            tracer.markEvent(
                screen = "tasks",
                event = event,
                data = buildMap {
                    put("interactionId", trace.interactionId)
                    put("tab", trace.tab)
                    put("elapsedSinceTapMs", elapsedMillis() - trace.tapMs)
                    putAll(data)
                },
            )
            sent = true
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(
    mode: TasksScreenMode = TasksScreenMode.COMBINED,
    viewModel: TasksViewModel,
    onNavigateToAddTask: (startAsRecurring: Boolean) -> Unit = {},
    onNavigateToTaskDetail: (String) -> Unit = {},
    onOpenDayDetail: () -> Unit = {},
) {
    val strings = LocalUiStrings.current
    val tracer = LocalDataLayer.current.tracer
    val logger = AppLogger.current
    val chromeState by viewModel.chromeUiState.collectAsState()
    val impactState by viewModel.impactState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val actionFailedReasonPlaceholder = "__TASKS_ERROR_REASON__"
    val actionFailedMessageTemplate = strings.locActionFailedWithReason.formatArgs(actionFailedReasonPlaceholder)
    var firstContentLogged by remember { mutableStateOf(false) }
    var selectedTabIndex by remember {
        mutableIntStateOf(
            when (mode) {
                TasksScreenMode.HABITS_ONLY -> 0
                TasksScreenMode.TASKS_ONLY -> 1
                TasksScreenMode.COMBINED -> 0
            },
        )
    }

    // Dialog state for checkmark editing
    var showCheckmarkDialog by remember { mutableStateOf(false) }
    var dialogTaskId by remember { mutableStateOf("") }
    var dialogCheckmark by remember { mutableStateOf<DayCheckmark?>(null) }

    // Menu state for Habits tab
    var showHabitSortMenu by remember { mutableStateOf(false) }
    var showHabitFilterMenu by remember { mutableStateOf(false) }

    // Search state for Habits tab (hidden by default; toggled from top bar icon)
    var habitSearchActive by remember { mutableStateOf(false) }
    var habitSearchQuery by remember { mutableStateOf("") }
    var habitSearchOpenElapsed by remember { mutableStateOf(0L) }
    var habitVisibleCount by remember { mutableStateOf(0) }

    // Menu state for Tasks tab
    var showTaskSortMenu by remember { mutableStateOf(false) }
    var pendingTabTrace by remember { mutableStateOf<TaskTabInteractionTrace?>(null) }
    val effectiveTabIndex = when (mode) {
        TasksScreenMode.HABITS_ONLY -> 0
        TasksScreenMode.TASKS_ONLY -> 1
        TasksScreenMode.COMBINED -> selectedTabIndex
    }
    val showTabRow = mode == TasksScreenMode.COMBINED

    // Hoisted here so tab switches can dismiss the keyboard even after the
    // Habits tab content (which owns the search field) leaves composition.
    val screenKeyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        tracer.markEvent(screen = "tasks", event = "screen_enter")
    }
    LaunchedEffect(chromeState.isLoading) {
        if (!chromeState.isLoading && !firstContentLogged) {
            firstContentLogged = true
            tracer.markEvent(screen = "tasks", event = "first_content")
            tracer.markEvent(screen = "habits", event = "first_content")
        }
    }
    // An empty list already renders this error in place below, so only a failed write on a populated
    // list becomes a snackbar; clearing it there would replace that message with the empty state.
    LaunchedEffect(chromeState.error) {
        val error = chromeState.error ?: return@LaunchedEffect
        if (chromeState.oneTimeTaskCount == 0 && chromeState.recurringTaskCount == 0) return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = actionFailedMessageTemplate.replace(actionFailedReasonPlaceholder, error),
            withDismissAction = true,
            duration = SnackbarDuration.Indefinite,
        )
        viewModel.clearError()
    }
    LaunchedEffect(effectiveTabIndex) {
        tracer.markEvent(
            screen = "tasks",
            event = "tab_selected",
            data = mapOf("tab" to if (effectiveTabIndex == 0) "habits" else "tasks"),
        )
        // Reset habit search when leaving the Habits tab so returning users
        // start from a clean list instead of a stale search mode. Keyboard is
        // dismissed here because the search field's content is leaving composition.
        if (effectiveTabIndex != 0 && habitSearchActive) {
            habitSearchActive = false
            habitSearchQuery = ""
            screenKeyboard?.hide()
        }
    }
    LaunchedEffect(effectiveTabIndex, pendingTabTrace?.interactionId) {
        val trace = pendingTabTrace ?: return@LaunchedEffect
        val expectedTab = if (effectiveTabIndex == 0) "habits" else "tasks"
        if (expectedTab != trace.tab) return@LaunchedEffect
        withFrameNanos {
            tracer.markEvent(
                screen = "tasks",
                event = "tab_interaction_first_frame",
                data = mapOf(
                    "interactionId" to trace.interactionId,
                    "tab" to trace.tab,
                    "elapsedSinceTapMs" to (elapsedMillis() - trace.tapMs),
                ),
            )
        }
        pendingTabTrace = null
    }
    Scaffold(
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    actionColor = MaterialTheme.colorScheme.inversePrimary,
                )
            }
        },
        topBar = {
            TasksTopBar(
                mode = mode,
                effectiveTabIndex = effectiveTabIndex,
                chromeState = chromeState,
                showHabitSortMenu = showHabitSortMenu,
                onShowHabitSortMenuChange = { showHabitSortMenu = it },
                showHabitFilterMenu = showHabitFilterMenu,
                onShowHabitFilterMenuChange = { showHabitFilterMenu = it },
                habitSearchActive = habitSearchActive,
                onToggleHabitSearch = {
                    val nowMs = elapsedMillis()
                    logger.d("TasksScreen.searchToggled", "Habit search toggled", mapOf("tab" to "habits", "active" to !habitSearchActive, "elapsedMs" to nowMs))
                    if (habitSearchActive) {
                        habitSearchQuery = ""
                    } else {
                        habitSearchOpenElapsed = nowMs
                    }
                    habitSearchActive = !habitSearchActive
                    tracer.markEvent(
                        screen = "habits",
                        event = if (habitSearchActive) "search_opened" else "search_closed",
                        data = mapOf("elapsedMs" to nowMs),
                    )
                },
                showTaskSortMenu = showTaskSortMenu,
                onShowTaskSortMenuChange = { showTaskSortMenu = it },
                onSetHabitSortOption = { option ->
                    viewModel.setHabitSortOption(option)
                    val level =
                        when (option) {
                            HabitSortOption.IMPACT_L1_DESC -> ImpactDeltaLevel.L1
                            HabitSortOption.IMPACT_L2_DESC -> ImpactDeltaLevel.L2
                            HabitSortOption.IMPACT_L3_DESC -> ImpactDeltaLevel.L3
                            else -> null
                        }
                    if (level != null) viewModel.setImpactDeltaLevel(level)
                },
                impactEnabled = impactState.impactEnabled,
                onToggleImpact = { viewModel.setImpactEnabled(!impactState.impactEnabled) },
                selectedDimensionIds = impactState.selectedDimensionIds,
                onToggleDimension = { dimensionId ->
                    val selected = impactState.selectedDimensionIds
                    viewModel.setImpactDimensionIds(
                        if (dimensionId in selected) selected - dimensionId else selected + dimensionId,
                    )
                },
                onToggleShowCompletedHabits = viewModel::toggleShowCompletedHabits,
                onToggleShowArchivedHabits = viewModel::toggleShowArchivedHabits,
                onToggleHideAllMarkedToday = viewModel::toggleHideAllMarkedToday,
                onToggleDueTodayOnly = viewModel::toggleDueTodayOnly,
                onSetTaskSortOption = viewModel::setSortOption,
                habitVisibleCount = habitVisibleCount,
                habitSearchQuery = habitSearchQuery,
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    logger.i("TasksScreen", "Add task FAB clicked", mapOf("recurring" to (effectiveTabIndex == 0)))
                    onNavigateToAddTask(effectiveTabIndex == 0)
                },
                modifier = Modifier.testTag(TestTags.Tasks.ADD_BUTTON),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = if (effectiveTabIndex == 0) strings.locAddHabit else strings.locAddTask,
                )
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            if (showTabRow) {
                // Tab row: Habits vs Tasks
                TabRow(
                    selectedTabIndex = selectedTabIndex,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Tab(
                        selected = selectedTabIndex == 0,
                        onClick = {
                            logger.d("TasksScreen.tabSelected", "Tab selected", mapOf("tab" to "habits"))
                            val tapMs = elapsedMillis()
                            pendingTabTrace = TaskTabInteractionTrace(
                                interactionId = "tasks_tab_habits_$tapMs",
                                tab = "habits",
                                tapMs = tapMs,
                            )
                            tracer.markEvent(
                                screen = "tasks",
                                event = "tab_interaction_start",
                                data = mapOf(
                                    "interactionId" to pendingTabTrace?.interactionId,
                                    "tab" to "habits",
                                    "tapMs" to tapMs,
                                ),
                            )
                            selectedTabIndex = 0
                        },
                        text = {
                            Text(
                                strings.locHabitsCount.formatArgs(chromeState.recurringTaskCount,
                                ),
                            )
                        },
                        icon = { Icon(Icons.Default.Repeat, contentDescription = null) },
                    )
                    Tab(
                        selected = selectedTabIndex == 1,
                        onClick = {
                            logger.d("TasksScreen.tabSelected", "Tab selected", mapOf("tab" to "tasks"))
                            val tapMs = elapsedMillis()
                            pendingTabTrace = TaskTabInteractionTrace(
                                interactionId = "tasks_tab_tasks_$tapMs",
                                tab = "tasks",
                                tapMs = tapMs,
                            )
                            tracer.markEvent(
                                screen = "tasks",
                                event = "tab_interaction_start",
                                data = mapOf(
                                    "interactionId" to pendingTabTrace?.interactionId,
                                    "tab" to "tasks",
                                    "tapMs" to tapMs,
                                ),
                            )
                            selectedTabIndex = 1
                        },
                        text = {
                            Text(
                                strings.locTasksCount.formatArgs(chromeState.oneTimeTaskCount,
                                ),
                            )
                        },
                        icon = { Icon(Icons.Default.Task, contentDescription = null) },
                    )
                }
            }

            when {
                chromeState.isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                // Only preempts the list when nothing loaded, so a failed write on a populated list still shows it.
                chromeState.error != null && chromeState.oneTimeTaskCount == 0 && chromeState.recurringTaskCount == 0 -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = chromeState.error ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }

                effectiveTabIndex == 0 -> {
                    HabitsTabRoute(
                        viewModel = viewModel,
                        impactState = impactState,
                        searchActive = habitSearchActive,
                        searchQuery = habitSearchQuery,
                        onSearchQueryChange = { newQuery ->
                            habitSearchQuery = newQuery
                            logger.d(
                                "TasksScreen.searchQueryChanged",
                                "Habit search query changed",
                                mapOf(
                                    "queryLength" to newQuery.length,
                                    "elapsedSinceOpenMs" to (elapsedMillis() - habitSearchOpenElapsed),
                                ),
                            )
                        },
                        onCloseSearch = {
                            val closeMs = elapsedMillis()
                            logger.d(
                                "TasksScreen.searchClosed",
                                "Habit search closed",
                                mapOf(
                                    "queryLength" to habitSearchQuery.length,
                                    "elapsedSinceOpenMs" to (closeMs - habitSearchOpenElapsed),
                                ),
                            )
                            tracer.markEvent(
                                screen = "habits",
                                event = "search_closed",
                                data = mapOf("elapsedSinceOpenMs" to (closeMs - habitSearchOpenElapsed)),
                            )
                            habitSearchQuery = ""
                            habitSearchActive = false
                        },
                        onVisibleCountChange = { habitVisibleCount = it },
                        onCardClick = { task ->
                            logger.i("TasksScreen", "Habit card clicked", mapOf("taskId" to task.id, "taskTitle" to task.title))
                            onNavigateToTaskDetail(task.id)
                        },
                        onCheckmarkClick = { taskId, checkmark ->
                            viewModel.toggleCheckmark(taskId, checkmark.date)
                        },
                        onCheckmarkLongClick = { taskId, checkmark ->
                            dialogTaskId = taskId
                            dialogCheckmark = checkmark
                            showCheckmarkDialog = true
                        },
                        onOpenDayDetail = onOpenDayDetail,
                    )
                }

                else -> {
                    TasksTabRoute(
                        viewModel = viewModel,
                        pendingTabTrace = pendingTabTrace,
                        onTaskClick = {
                            logger.i("TasksScreen", "Task card clicked", mapOf("taskId" to it.id, "taskTitle" to it.title))
                            onNavigateToTaskDetail(it.id)
                        },
                    )
                }
            }
        }
    }

    // Checkmark dialog
    if (showCheckmarkDialog && dialogCheckmark != null) {
        CheckmarkDialog(
            date = dialogCheckmark!!.date,
            currentStatus = dialogCheckmark!!.status,
            currentNote = dialogCheckmark!!.note.orEmpty(),
            onDismiss = {
                logger.d("TasksScreen.dialogDismissed", "Dialog dismissed", mapOf("dialog" to "checkmark"))
                showCheckmarkDialog = false
                dialogCheckmark = null
            },
            onSave = { status, note ->
                logger.d("TasksScreen.dialogConfirmed", "Dialog confirmed", mapOf("dialog" to "checkmark"))
                viewModel.updateCheckmark(
                    taskId = dialogTaskId,
                    date = dialogCheckmark!!.date,
                    status = status,
                    note = note,
                )
                showCheckmarkDialog = false
                dialogCheckmark = null
            },
        )
    }

    // Completion dialog for recurring tasks
    if (chromeState.showCompletionDialog && chromeState.completionDialogTask != null) {
        CompletionDialog(
            taskTitle = chromeState.completionDialogTask!!.title,
            plannedDurationMinutes = chromeState.completionDialogTask!!.durationMinutes,
            plannedCompletedAt = chromeState.completionDialogTask!!.dueDate,
            onDismiss = {
                logger.d("TasksScreen.dialogDismissed", "Dialog dismissed", mapOf("dialog" to "completion"))
                viewModel.dismissCompletionDialog()
            },
            onSave = { actualCompletedAt, actualDurationMinutes ->
                logger.d("TasksScreen.dialogConfirmed", "Dialog confirmed", mapOf("dialog" to "completion"))
                viewModel.confirmCompletion(actualCompletedAt, actualDurationMinutes)
            },
        )
    }
}

@Composable
private fun HabitsTabRoute(
    viewModel: TasksViewModel,
    impactState: HabitImpactUiState,
    searchActive: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onVisibleCountChange: (Int) -> Unit,
    onCardClick: (Task) -> Unit,
    onCheckmarkClick: (String, DayCheckmark) -> Unit,
    onCheckmarkLongClick: (String, DayCheckmark) -> Unit,
    onOpenDayDetail: () -> Unit = {},
) {
    val habitsTabState by viewModel.habitsTabUiState.collectAsState()
    val chromeState by viewModel.chromeUiState.collectAsState()
    val dayMetricsState by viewModel.dayMetricsState.collectAsState()
    HabitsTabContent(
        rows = habitsTabState.rows,
        impactState = impactState,
        totalHabitCount = habitsTabState.totalHabitCount,
        dueTodayOnly = chromeState.dueTodayOnly,
        searchActive = searchActive,
        searchQuery = searchQuery,
        onSearchQueryChange = onSearchQueryChange,
        onCloseSearch = onCloseSearch,
        onVisibleCountChange = onVisibleCountChange,
        onCardClick = onCardClick,
        onCheckmarkClick = onCheckmarkClick,
        onCheckmarkLongClick = onCheckmarkLongClick,
        dayMetricsState = dayMetricsState,
        onOpenDayDetail = onOpenDayDetail,
    )
}

@Composable
private fun TasksTabRoute(
    viewModel: TasksViewModel,
    pendingTabTrace: TaskTabInteractionTrace?,
    onTaskClick: (Task) -> Unit,
) {
    val tasksTabState by viewModel.tasksTabUiState.collectAsState()
    TraceTaskTabPhase(
        trace = pendingTabTrace?.takeIf { it.tab == "tasks" },
        event = "tab_interaction_tasks_content_composed",
        data = mapOf(
            "rowCount" to tasksTabState.rows.size,
            "currentFilter" to tasksTabState.currentFilter.key,
        ),
    )
    TasksTabContent(
        rows = tasksTabState.rows,
        currentFilter = tasksTabState.currentFilter,
        filterCounts = tasksTabState.filterCounts,
        overdueCount = tasksTabState.overdueCount,
        onFilterChange = { filter, interactionId, interactionStartMs ->
            viewModel.setFilter(
                filter = filter,
                interactionId = interactionId,
                interactionStartMs = interactionStartMs,
            )
        },
        onTaskClick = onTaskClick,
    )
}

/**
 * Habits tab showing recurring tasks in HabitCard style.
 * Includes date header row like uHabits.
 */
@Composable
private fun HabitsTabContent(
    rows: List<HabitRowUiModel>,
    impactState: HabitImpactUiState = HabitImpactUiState(),
    totalHabitCount: Int,
    dueTodayOnly: Boolean,
    searchActive: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onVisibleCountChange: (Int) -> Unit,
    onCardClick: (Task) -> Unit,
    onCheckmarkClick: (String, DayCheckmark) -> Unit,
    onCheckmarkLongClick: (String, DayCheckmark) -> Unit,
    dayMetricsState: io.payanam.presentation.habits.HabitDayMetricsState = io.payanam.presentation.habits.HabitDayMetricsState(),
    onOpenDayDetail: () -> Unit = {},
) {
    val strings = LocalUiStrings.current
    val tracer = LocalDataLayer.current.tracer
    val buttonCount = calculateButtonCount()
    val listState = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }
    val logger = remember { AppLogger.current }

    // Auto-focus + show keyboard when search opens, so the first keystroke is not
    // swallowed by the IME connection handshake (results appear from char 1).
    LaunchedEffect(searchActive) {
        if (searchActive) {
            searchFocusRequester.requestFocus()
            keyboard?.show()
        } else {
            keyboard?.hide()
        }
    }

    // Hide keyboard as soon as the user starts scrolling the results list.
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .collect { scrolling ->
                if (scrolling) keyboard?.hide()
            }
    }
    val displayRows = remember(rows, searchQuery) {
        val normalizedQuery = searchQuery.trim().lowercase()
        if (normalizedQuery.isBlank()) {
            rows
        } else {
            rows.filter { row -> row.task.matchesTaskSearch(normalizedQuery) }
        }
    }
    LaunchedEffect(displayRows.size, searchQuery) {
        onVisibleCountChange(displayRows.size)
        if (searchActive) {
            logger.d(
                "TasksScreen.habitSearchFiltered",
                "Habit search filter applied",
                mapOf(
                    "queryLength" to searchQuery.length,
                    "inputRows" to rows.size,
                    "matchedRows" to displayRows.size,
                ),
            )
            tracer.markEvent(
                screen = "habits",
                event = "search_filtered",
                data = mapOf(
                    "queryLength" to searchQuery.length,
                    "inputRows" to rows.size,
                    "matchedRows" to displayRows.size,
                ),
            )
        }
    }
    if (rows.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = when {
                        totalHabitCount == 0 -> strings.locNoHabitsYet
                        dueTodayOnly -> strings.locNoHabitsDueToday
                        else -> strings.locAllHabitsCompletedToday
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (totalHabitCount == 0) {
                        strings.locCreateRecurringTaskForHabits
                    } else {
                        strings.locGreatJobHabits
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            if (searchActive) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .focusRequester(searchFocusRequester)
                        .testTag(TestTags.Habits.SEARCH_FIELD),
                    singleLine = true,
                    label = { Text(strings.locSearchHabits) },
                    placeholder = { Text(strings.locSearchHabitsPlaceholder) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                        )
                    },
                    trailingIcon = {
                        IconButton(onClick = onCloseSearch) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = strings.locClearSearch,
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            // Live search on every keystroke; Enter just dismisses the keyboard.
                            keyboard?.hide()
                        },
                    ),
                )
            }
            if (impactState.impactEnabled) {
                Text(
                    text = strings.locImpact,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            if (displayRows.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = strings.locNoHabitsMatchSearch,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            } else {
                // Habits day-metrics strip: 7 cascade chips atop the listing.
                DayMetricsStrip(
                    chips = dayMetricsState.chips,
                    onChipClick = onOpenDayDetail,
                )
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    overscrollEffect = null,
                ) {
                    // Date header as sticky header (stays pinned on scroll)
                    if (!impactState.impactEnabled) {
                        stickyHeader(key = "day_header") {
                            DayHeaderRow(buttonCount = buttonCount)
                        }
                    }
                    items(
                        items = displayRows,
                        key = { it.id },
                        contentType = { "habit_row" },
                    ) { row ->
                        if (impactState.impactEnabled) {
                            ImpactHabitCard(
                                task = row.task,
                                l1 = row.latestL1,
                                impact = impactState.impactByHabit[row.id],
                                deltaLevel = impactState.deltaLevel,
                                impactEnabled = impactState.impactEnabled,
                                todayStatus = row.todayStatus,
                                onCardClick = { onCardClick(row.task) },
                            )
                        } else {
                            HabitCard(
                                task = row.task,
                                checkmarks = row.checkmarks,
                                onCardClick = { onCardClick(row.task) },
                                onCheckmarkClick = { checkmark ->
                                    onCheckmarkClick(row.id, checkmark)
                                },
                                onCheckmarkLongClick = { checkmark ->
                                    onCheckmarkLongClick(row.id, checkmark)
                                },
                                buttonCount = buttonCount,
                                latestL1RunningAvg = row.latestL1?.runningAvg,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tasks tab showing one-time tasks with filter chips.
 */
@Composable
private fun TasksTabContent(
    rows: List<TaskRowUiModel>,
    currentFilter: TaskFilter,
    filterCounts: TaskFilterCounts,
    overdueCount: Int = 0,
    onFilterChange: (TaskFilter, String, Long) -> Unit,
    onTaskClick: (Task) -> Unit,
) {
    val strings = LocalUiStrings.current
    val tracer = LocalDataLayer.current.tracer
    val logger = AppLogger.current
    val listState = rememberLazyListState()
    var pendingFilterTrace by remember { mutableStateOf<TaskFilterInteractionTrace?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    val displayTasks = remember(rows, currentFilter, searchQuery) {
        if (currentFilter != TaskFilter.ALL) {
            rows
        } else {
            val normalizedQuery = searchQuery.trim().lowercase()
            if (normalizedQuery.isBlank()) {
                rows
            } else {
                rows.filter { row -> row.task.matchesTaskSearch(normalizedQuery) }
            }
        }
    }
    TraceTaskInteractionPhase(
        trace = pendingFilterTrace?.takeIf { currentFilter == it.filter },
        event = "filter_interaction_tasks_tab_content_composed",
        data = mapOf("rowCount" to displayTasks.size),
    )
    /**
     * Records a filter tap for the perf trace (start event + pending phase).
     */
    fun traceFilterSelection(filter: TaskFilter) {
        val tapMs = elapsedMillis()
        val interactionId = "tasks_filter_${filter.key}_$tapMs"
        pendingFilterTrace = TaskFilterInteractionTrace(
            interactionId = interactionId,
            filter = filter,
            tapMs = tapMs,
        )
        tracer.markEvent(
            screen = "tasks",
            event = "filter_interaction_start",
            data = mapOf(
                "interactionId" to interactionId,
                "filter" to filter.key,
                "tapMs" to tapMs,
                "visibleRowCount" to displayTasks.size,
            ),
        )
        onFilterChange(filter, interactionId, tapMs)
    }
    LaunchedEffect(currentFilter, displayTasks.size, pendingFilterTrace?.interactionId) {
        val trace = pendingFilterTrace ?: return@LaunchedEffect
        if (currentFilter != trace.filter) return@LaunchedEffect
        val listReadyMs = elapsedMillis()
        tracer.markEvent(
            screen = "tasks",
            event = "filter_interaction_list_bound",
            data = mapOf(
                "interactionId" to trace.interactionId,
                "filter" to trace.filter.key,
                "rowCount" to displayTasks.size,
                "elapsedSinceTapMs" to (listReadyMs - trace.tapMs),
            ),
        )
        withFrameNanos {
            val firstFrameMs = elapsedMillis()
            tracer.markEvent(
                screen = "tasks",
                event = "filter_interaction_first_frame",
                data = mapOf(
                    "interactionId" to trace.interactionId,
                    "filter" to trace.filter.key,
                    "rowCount" to displayTasks.size,
                    "elapsedSinceTapMs" to (firstFrameMs - trace.tapMs),
                ),
            )
        }
        withFrameNanos {
            val stableFrameMs = elapsedMillis()
            tracer.markEvent(
                screen = "tasks",
                event = "filter_interaction_stable_frame",
                data = mapOf(
                    "interactionId" to trace.interactionId,
                    "filter" to trace.filter.key,
                    "rowCount" to displayTasks.size,
                    "elapsedSinceTapMs" to (stableFrameMs - trace.tapMs),
                ),
            )
        }
        logger.d(
            "TasksScreen.filterInteraction",
            "Filter interaction rendered",
            mapOf(
                "interactionId" to trace.interactionId,
                "filter" to trace.filter.key,
                "rowCount" to displayTasks.size,
                "elapsedSinceTapMs" to (elapsedMillis() - trace.tapMs),
            ),
        )
        pendingFilterTrace = null
    }
    Column(modifier = Modifier.fillMaxSize()) {
        if (LocalFeatureFlags.current.minimalModeEnabled) {
            TraceTaskInteractionPhase(
                trace = pendingFilterTrace?.takeIf { currentFilter == it.filter },
                event = "filter_interaction_filter_controls_composed",
                data = mapOf("mode" to "minimal", "rowCount" to displayTasks.size),
            )
            MinimalModeTaskFilterRow(
                filterCounts = filterCounts,
                currentFilter = currentFilter,
                overdueCount = overdueCount,
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                onFilterChange = ::traceFilterSelection,
            )
        } else {
            TraceTaskInteractionPhase(
                trace = pendingFilterTrace?.takeIf { currentFilter == it.filter },
                event = "filter_interaction_filter_controls_composed",
                data = mapOf("mode" to "full", "rowCount" to displayTasks.size),
            )
            MinimalModeTaskFilterRow(
                filterCounts = filterCounts,
                currentFilter = currentFilter,
                overdueCount = overdueCount,
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                onFilterChange = ::traceFilterSelection,
            )
        }
        if (displayTasks.isEmpty()) {
            TraceTaskInteractionPhase(
                trace = pendingFilterTrace?.takeIf { currentFilter == it.filter },
                event = "filter_interaction_empty_state_composed",
                data = mapOf("rowCount" to 0),
            )
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = when (currentFilter) {
                            TaskFilter.ALL -> if (searchQuery.isNotBlank()) {
                                strings.locNoTasksMatchSearch
                            } else {
                                strings.locNoTasksYet
                            }

                            TaskFilter.ACTIVE -> strings.locNoActiveTasks

                            TaskFilter.TODAY -> strings.locNoTasksDueToday

                            TaskFilter.OVERDUE -> strings.locNoOverdueTasks

                            TaskFilter.FUTURE -> strings.locNoFutureTasks

                            TaskFilter.COMPLETED -> strings.locNoCompletedTasks

                            TaskFilter.ARCHIVED -> strings.locNoArchivedTasks

                            TaskFilter.NOT_ACTIVE -> strings.locNoNotActiveTasks
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = strings.locTapAddCreateTask,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            TraceTaskInteractionPhase(
                trace = pendingFilterTrace?.takeIf { currentFilter == it.filter },
                event = "filter_interaction_non_empty_branch_composed",
                data = mapOf("rowCount" to displayTasks.size),
            )
            TraceTaskInteractionPhase(
                trace = pendingFilterTrace?.takeIf { currentFilter == it.filter },
                event = "filter_interaction_list_container_composed",
                data = mapOf("rowCount" to displayTasks.size),
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    items = displayTasks,
                    key = { _, item -> item.id },
                    contentType = { _, _ -> "task_row" },
                ) { index, row ->
                    val trace = pendingFilterTrace?.takeIf { currentFilter == it.filter && index == 0 }
                    TaskListRow(
                        task = row.task,
                        onClick = { onTaskClick(row.task) },
                        traceInteractionId = trace?.interactionId,
                        traceTapMs = trace?.tapMs,
                        tracePosition = index,
                    )
                }
            }
        }
    }
}
