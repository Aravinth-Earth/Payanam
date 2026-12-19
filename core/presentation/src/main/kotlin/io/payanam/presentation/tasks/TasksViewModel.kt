//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
@file:Suppress("MagicNumber", "TooGenericExceptionCaught", "SwallowedException")

package io.payanam.presentation.tasks
import io.payanam.database.entity.TaskEntity
import io.payanam.database.entity.TaskOccurrenceEntity
import io.payanam.domain.model.MetricWindowRow
import io.payanam.domain.model.Task
import io.payanam.domain.model.TaskOccurrence
import io.payanam.domain.port.HabitTimeEntryRecorder
import io.payanam.domain.port.PerformanceTracer
import io.payanam.domain.port.ScoreChangeStream
import io.payanam.domain.port.ScoreRollupTrigger
import io.payanam.domain.port.TaskReminderScheduler
import io.payanam.domain.repository.AppSettingsRepository
import io.payanam.domain.repository.TaskOccurrenceRepository
import io.payanam.domain.repository.TaskRepository
import io.payanam.presentation.data.LocalDataLayer
import io.payanam.presentation.flags.PlatformFeatureFlags
import io.payanam.presentation.habits.DayMetricChipData
import io.payanam.presentation.habits.HabitDayMetricsState
import io.payanam.presentation.platform.elapsedMillis
import io.payanam.presentation.preferences.AppPreferenceKeys
import io.payanam.presentation.scoring.ScoreMetricColumn
import io.payanam.scoring.HabitImpactDelta
import io.payanam.scoring.HabitImpactPreview
import io.payanam.scoring.ordinalRankParts
import io.payanam.scoring.ordinalRankToday
import io.payanam.scoring.port.TaskRecurrenceHandler
import io.payanam.shared.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * State for the habits impact preview: whether the forecast is active, which
 * roll-up level and dimensions are selected, and one delta per habit.
 */
data class HabitImpactUiState(
    val impactEnabled: Boolean = false,
    val deltaLevel: ImpactDeltaLevel = ImpactDeltaLevel.L1,
    val selectedDimensionIds: Set<String> = emptySet(),
    val impactByHabit: Map<String, HabitImpactDelta> = emptyMap(),
)

/** Inputs the factory supplies for one impact preview computation. */
data class ImpactPreviewData(
    val occurrencesByHabit: Map<String, List<TaskOccurrence>> = emptyMap(),
    val dimensionWeights: Map<String, Double> = emptyMap(),
)

/**
 * ViewModel for the Tasks/Habits screen: loads and shapes the task + habit
 * lists (sort/filter/visibility toggles persisted), and drives habit
 * checkmark toggling, task complete/archive/delete, and the recomputation of
 * L1/L2/L3 self-governance metrics after each status change.
 */
class TasksViewModel(
    private val taskRepository: TaskRepository,
    private val taskOccurrenceRepository: TaskOccurrenceRepository,
    private val notificationScheduler: TaskReminderScheduler,
    private val appSettingsRepository: AppSettingsRepository,
    private val recurrenceHandler: TaskRecurrenceHandler,
    private val habitTimeEntryRecorder: HabitTimeEntryRecorder,
    private val scoreRollupTrigger: ScoreRollupTrigger,
    private val habitMetricRepository: io.payanam.domain.repository.HabitMetricRepository,
    private val scoreWindowRepository: io.payanam.domain.repository.ScoreWindowRepository,
    private val scoreChangeStream: ScoreChangeStream,
    private val tracer: PerformanceTracer,
    private val impactDataLoader: suspend (List<Task>, LocalDate) -> ImpactPreviewData = { _, _ -> ImpactPreviewData() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val logger = AppLogger.current
    private val _uiState = MutableStateFlow(TasksUiState())
    val uiState: StateFlow<TasksUiState> = _uiState.asStateFlow()

    /** Synthetic-completion forecast, kept separate from the persisted list state. */
    private val _impactState = MutableStateFlow(HabitImpactUiState())
    val impactState: StateFlow<HabitImpactUiState> = _impactState.asStateFlow()

    /**
     * Dispatcher for the list-shaping pass. Injectable so tests can run the shaping on the test
     * scheduler: the default pool is not tracked by test dispatchers, so the shaping result could
     * land after the assertions had already read the state (a wall-clock race).
     */
    internal var shapingDispatcher: CoroutineDispatcher = Dispatchers.Default

    val chromeUiState: StateFlow<TasksChromeUiState> =
        uiState
            .map { state ->
                TasksChromeUiState(
                    isLoading = state.isLoading,
                    error = state.error,
                    recurringTaskCount = state.recurringTasks.size,
                    oneTimeTaskCount = state.oneTimeTasks.size,
                    habitSortOption = state.habitSortOption,
                    currentSort = state.currentSort,
                    showArchivedHabits = state.showArchivedHabits,
                    showCompletedHabits = state.showCompletedHabits,
                    hideAllMarkedToday = state.hideAllMarkedToday,
                    dueTodayOnly = state.dueTodayOnly,
                    showCompletionDialog = state.showCompletionDialog,
                    completionDialogTask = state.completionDialogTask,
                    completionDialogDate = state.completionDialogDate,
                )
            }.stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = TasksChromeUiState(),
            )
    val habitsTabUiState: StateFlow<HabitsTabUiState> =
        uiState
            .map { state ->
                HabitsTabUiState(
                    rows = state.visibleHabitRows,
                    totalHabitCount = state.recurringTasks.size,
                )
            }.stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = HabitsTabUiState(),
            )

    /** Habits day-metrics strip state (7 cascade chips atop the Habits listing). */
    private val _dayMetricsState = MutableStateFlow(HabitDayMetricsState(isLoading = true))
    val dayMetricsState: StateFlow<HabitDayMetricsState> = _dayMetricsState.asStateFlow()
    val tasksTabUiState: StateFlow<TasksTabUiState> =
        uiState
            .map { state ->
                TasksTabUiState(
                    rows = state.filteredTaskRows,
                    currentFilter = state.currentFilter,
                    filterCounts = state.taskFilterCounts,
                    overdueCount = state.overdueCount,
                )
            }.stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = TasksTabUiState(),
            )
    private var tasksLoadJob: Job? = null

    /** Due count as of the last published strip; guards redundant refreshes on unrelated uiState emissions. */
    private var lastPublishedDueChipCount: Int = -1

    init {
        // Sequenced: persisted preferences must be in state BEFORE the first
        // list shaping. Parallel launches raced loadTasks' shaping snapshot
        // against the visibility-toggle load, leaving the persisted
        // hide-all-marked filter unapplied on launch (rows were shaped with
        // the default flags and clobbered the flag-only update).
        scope.launch {
            loadSavedSortOption()
            loadSavedFilterOption()
            loadSavedHabitSortOption()
            loadSavedVisibilityToggles()
            loadTasks()
        }
        // Day-metrics strip: load once, then refresh whenever the cascade
        // recomputes (same bus LensHabitScoreViewModel listens to) or when the
        // due-today map is published/changed by loadTasks. collectLatest cancels
        // an in-flight refresh when a newer trigger arrives, so an older read can
        // never overwrite a newer strip result.
        scope.launch {
            loadHabitDayMetrics()
            scoreChangeStream.events.collectLatest { changeDate ->
                val isBackfill = changeDate != LocalDate.now()
                logger.d(
                    "TasksViewModel",
                    "Score change event; refreshing day metrics strip",
                    mapOf(
                        "changeDate" to changeDate.toString(),
                        "isBackfill" to isBackfill,
                        "triggersListReload" to isBackfill,
                    ),
                )
                loadHabitDayMetrics()
                // Back-fill (non-today change) alters due-today state + visibility
                // for the edited habit's recurrence window; the listing reads
                // dueTodayByTaskId built by loadTasks, so re-run it to re-render
                // show/hide correctly. Today-changes already flow through loadTasks
                // via the normal toggle path, so only back-fill needs the explicit
                // reload here.
                if (isBackfill) loadTasks()
            }
        }
        scope.launch {
            uiState.collectLatest { state ->
                val dueCount = state.dueTodayByTaskId.count { it.value }
                if (dueCount != lastPublishedDueChipCount) {
                    logger.d("TasksViewModel", "Due map changed; refreshing day metrics strip", mapOf("dueCount" to dueCount))
                    loadHabitDayMetrics()
                }
            }
        }
    }

    /**
     * Loads the 7-chip Habits day-metrics strip: the 6 cascade metrics from the
     * DAY row (score / runningAvg / progress / streakPos / streakNet / posContinue)
     * plus the due-today count, each with its ordinal "X/Y" rank computed across
     * the DAY row's full history of distinct values. Due rank is a placeholder
     * (no due-count history model yet) — only its count is real.
     *
     * Reuses [scoreWindowRepository] (same source as the Lenses matrix) and the
     * already-computed due-today map from [loadHabits]. Ranks use the shared
     * [io.payanam.scoring.ordinalRankToday] helper so both surfaces stay identical.
     */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun loadHabitDayMetrics() {
        scope.launch {
            try {
                val today = LocalDate.now()
                val todayStr = today.format(DateTimeFormatter.ISO_LOCAL_DATE)
                val earliest = scoreWindowRepository.earliestDayKey() ?: todayStr
                // Today's DAY row → 6 metric values.
                val dayToday =
                    scoreWindowRepository
                        .getDayWindow(todayStr, todayStr)
                        .maxByOrNull { it.dayKey }
                // Full DAY history → ordinal ranks per metric.
                val dayHist = scoreWindowRepository.getDayWindow(earliest, todayStr)
                val chips = buildDayMetricChips(dayToday, dayHist)
                _dayMetricsState.value = HabitDayMetricsState(isLoading = false, chips = chips)
                lastPublishedDueChipCount =
                    chips
                        .lastOrNull()
                        ?.label
                        ?.equals("Due", ignoreCase = true)
                        ?.let { chips.last().value.toIntOrNull() }
                        ?: lastPublishedDueChipCount
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("TasksViewModel.loadHabitDayMetrics", "Failed to load day metrics strip", e)
                _dayMetricsState.value = HabitDayMetricsState(isLoading = false, chips = emptyList())
            }
        }
    }

    /**
     * Builds the 7 chips in natural cascade order (S/A/P/sp/sn/pc, then Due).
     * [dayToday] supplies today's values; [dayHist] supplies the history for
     * ordinal ranks. Due count comes from the cached due-today map (real); its
     * rank is a placeholder until a due-count history model exists.
     */
    private fun buildDayMetricChips(
        dayToday: MetricWindowRow?,
        dayHist: List<MetricWindowRow>,
    ): List<DayMetricChipData> {
        val histByMetric: Map<ScoreMetricColumn, List<Double>> = buildDayHistorySeries(dayHist)
        // Due count: read the map loadHabits already computed into uiState.
        val dueMap = _uiState.value.dueTodayByTaskId
        val dueCount = dueMap.count { it.value }.coerceAtLeast(0)
        val metrics: List<Pair<ScoreMetricColumn, String>> =
            listOf(
                ScoreMetricColumn.SCORE to "Day Score",
                ScoreMetricColumn.RUNNING_AVG to "Run Avg",
                ScoreMetricColumn.PROGRESS to "Avg Prog",
                ScoreMetricColumn.STREAK_POS to "Pos Streak",
                ScoreMetricColumn.STREAK_NET to "Net Streak",
                ScoreMetricColumn.POS_CONTINUE to "Cont Streak",
            )
        val cascadeChips =
            metrics.map { (metric, label) ->
                val value = dayToday?.let { metricValueForChip(it, metric) } ?: "—"
                val series = histByMetric[metric].orEmpty()
                val rank = ordinalRankToday(series)
                // The same rank, kept as numbers, so the strip can scale each chip by its OWN rank.
                val parts = ordinalRankParts(series)
                DayMetricChipData(
                    value = value,
                    rank = rank,
                    label = label,
                    column = metric,
                    rankNumber = parts?.rank,
                    rankTotal = parts?.total,
                )
            }
        // Due chip: real count, placeholder rank — there is no numeric rank behind a
        // placeholder, so rankNumber/rankTotal stay null and the strip keeps it neutral.
        val dueChip =
            DayMetricChipData(
                value = dueCount.toString(),
                rank = "—",
                label = "Due",
                isPlaceholderRank = true,
            )
        return cascadeChips + dueChip
    }

    /** Extracts [metric]'s value from a DAY row as a display string. */
    private fun metricValueForChip(
        row: MetricWindowRow,
        metric: ScoreMetricColumn,
    ): String {
        val v: Double? =
            when (metric) {
                ScoreMetricColumn.SCORE -> row.score
                ScoreMetricColumn.RUNNING_AVG -> row.runningAvg
                ScoreMetricColumn.PROGRESS -> row.progress
                ScoreMetricColumn.STREAK_POS -> row.streakPos.toDouble()
                ScoreMetricColumn.STREAK_NET -> row.streakNet.toDouble()
                ScoreMetricColumn.POS_CONTINUE -> row.posContinue.toDouble()
            }
        if (v == null) return "—"
        return when (metric) {
            ScoreMetricColumn.SCORE, ScoreMetricColumn.RUNNING_AVG -> {
                String.format(Locale.US, "%.5f", v.coerceIn(0.0, 1.0))
            }

            ScoreMetricColumn.PROGRESS -> {
                if (v > 0.0) "+${String.format(Locale.US, "%.5f", v)}" else String.format(Locale.US, "%.5f", v)
            }

            else -> {
                v.toLong().toString()
            }
        }
    }

    /** Groups the full DAY history into a per-metric value list for ordinal ranking. */
    private fun buildDayHistorySeries(hist: List<MetricWindowRow>): Map<ScoreMetricColumn, List<Double>> {
        val out = mutableMapOf<ScoreMetricColumn, MutableList<Double>>()
        hist.forEach { row ->
            out.accumulate(ScoreMetricColumn.SCORE, row.score)
            out.accumulate(ScoreMetricColumn.RUNNING_AVG, row.runningAvg)
            out.accumulate(ScoreMetricColumn.PROGRESS, row.progress)
            out.accumulate(ScoreMetricColumn.STREAK_POS, row.streakPos.toDouble())
            out.accumulate(ScoreMetricColumn.STREAK_NET, row.streakNet.toDouble())
            out.accumulate(ScoreMetricColumn.POS_CONTINUE, row.posContinue.toDouble())
        }
        return out
    }

    private fun MutableMap<ScoreMetricColumn, MutableList<Double>>.accumulate(
        metric: ScoreMetricColumn,
        v: Double,
    ) {
        getOrPut(metric) { mutableListOf() }.add(v)
    }

    /** Persisted visibility toggles: showArchived / showCompleted / hideAllMarked. */
    private suspend fun loadSavedVisibilityToggles() {
        try {
            val showArchived =
                appSettingsRepository
                    .getSetting(AppPreferenceKeys.KEY_SHOW_ARCHIVED_HABITS) == "true"
            val showCompleted =
                appSettingsRepository
                    .getSetting(AppPreferenceKeys.KEY_SHOW_COMPLETED_HABITS) == "true"
            val hideAllMarked =
                appSettingsRepository
                    .getSetting(AppPreferenceKeys.KEY_HIDE_ALL_MARKED_TODAY) == "true"
            val dueTodayOnly =
                appSettingsRepository
                    .getSetting(AppPreferenceKeys.KEY_DUE_TODAY_ONLY) == "true"
            logger.d(
                "TasksViewModel.loadSavedVisibilityToggles",
                "Loaded persisted visibility toggles",
                mapOf(
                    "showArchived" to showArchived,
                    "showCompleted" to showCompleted,
                    "hideAllMarked" to hideAllMarked,
                    "dueTodayOnly" to dueTodayOnly,
                ),
            )
            _uiState.update { state ->
                state
                    .copy(
                        showArchivedHabits = showArchived,
                        showCompletedHabits = showCompleted,
                        hideAllMarkedToday = hideAllMarked,
                        dueTodayOnly = dueTodayOnly,
                    ).applyVisibilityRows()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e("TasksViewModel.loadSavedVisibilityToggles", "Failed to load visibility toggles", e)
        }
    }

    private suspend fun loadSavedSortOption() {
        try {
            val savedSortKey = appSettingsRepository.getSetting(AppPreferenceKeys.KEY_TASK_SORT_OPTION)
            val sortOption = TaskSortOption.fromKey(savedSortKey)
            _uiState.update { state ->
                val filtered =
                    if (state.tasks.isNotEmpty()) {
                        filterAndSortTasks(state.tasks, state.currentFilter, sortOption)
                    } else {
                        state.filteredTasks
                    }
                state.copy(
                    currentSort = sortOption,
                    filteredTasks = filtered,
                    filteredOneTimeTasks = filtered.filterNot { it.recurrenceEnabled },
                    filteredTaskRows = TasksRowCacheManager.buildTaskRows(filtered.filterNot { it.recurrenceEnabled }),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e("TasksViewModel.loadSavedSortOption", "Failed to load sort option", e)
        }
    }

    private suspend fun loadSavedFilterOption() {
        try {
            val savedFilterKey = appSettingsRepository.getSetting(AppPreferenceKeys.KEY_TASK_FILTER_OPTION)
            val filterOption = TaskFilter.fromKey(savedFilterKey)
            _uiState.update { state ->
                val filtered =
                    if (state.tasks.isNotEmpty()) {
                        filterAndSortTasks(state.tasks, filterOption, state.currentSort)
                    } else {
                        state.filteredTasks
                    }
                state.copy(
                    currentFilter = filterOption,
                    filteredTasks = filtered,
                    filteredOneTimeTasks = filtered.filterNot { it.recurrenceEnabled },
                    filteredTaskRows = TasksRowCacheManager.buildTaskRows(filtered.filterNot { it.recurrenceEnabled }),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e("TasksViewModel.loadSavedFilterOption", "Failed to load filter option", e)
        }
    }

    private suspend fun loadSavedHabitSortOption() {
        try {
            val savedHabitSortKey = appSettingsRepository.getSetting(AppPreferenceKeys.KEY_HABIT_SORT_OPTION)
            val habitSortOption = HabitSortOption.fromKey(savedHabitSortKey)
            _uiState.update { it.copy(habitSortOption = habitSortOption) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e("TasksViewModel.loadSavedHabitSortOption", "Failed to load habit sort option", e)
        }
    }

    private fun loadTasks() {
        tasksLoadJob?.cancel()
        val startTime = System.currentTimeMillis()
        tracer.markEvent(screen = "tasks", event = "load_tasks_start")
        logger.d("TasksViewModel.loadTasks", "Loading tasks from repository")
        tasksLoadJob =
            scope.launch {
                tracer.incrementQuery(screen = "tasks", source = "getAllTasks")
                // Wrapped in flow: getAllTasks() throws on a closed session before .catch is installed.
                flow { emitAll(taskRepository.getAllTasks()) }
                    .catch { e ->
                        logger.e("TasksViewModel.loadTasks", "Failed to load tasks", e)
                        _uiState.update { it.copy(isLoading = false, error = e.message) }
                    }.collect { tasks ->
                        val today = LocalDate.now()
                        val state = _uiState.value
                        val activeTasks = tasks.filter { it.status != "archived" }
                        val recurringSource =
                            if (PlatformFeatureFlags.current.minimalModeEnabled) {
                                emptyList()
                            } else if (state.showArchivedHabits) {
                                tasks.filter { it.recurrenceEnabled }
                            } else {
                                activeTasks.filter { it.recurrenceEnabled }
                            }
                        val oneTime = tasks.filter { !it.recurrenceEnabled }
                        val activeOneTime = activeTasks.filter { !it.recurrenceEnabled }
                        val todayCount =
                            activeOneTime.count { task ->
                                task.dueDate?.toLocalDate() == today &&
                                    task.status != "completed" && task.status != "archived"
                            }
                        val overdueCount =
                            activeOneTime.count { task ->
                                task.dueDate?.toLocalDate()?.isBefore(today) == true &&
                                    task.status != "completed" && task.status != "archived"
                            }
                        val futureCount =
                            activeOneTime.count {
                                it.status != "completed" && it.status != "archived" &&
                                    (it.dueDate == null || it.dueDate?.toLocalDate()?.isAfter(today) == true)
                            }
                        logger.i(
                            "TasksViewModel.loadTasks",
                            "Tasks loaded successfully",
                            mapOf(
                                "total" to tasks.size,
                                "recurring" to recurringSource.size,
                                "oneTime" to oneTime.size,
                                "today" to todayCount,
                                "overdue" to overdueCount,
                                "future" to futureCount,
                            ),
                        )
                        val checkmarkBuildStart = System.currentTimeMillis()
                        val taskIds = recurringSource.map { it.id }
                        // Inc 4: latest L1 score roll-up state per habit (sort + card ring).
                        // Fetched on the real load path (loadTasks), not the dead
                        // refreshRecurringTasksList path.
                        val latestL1 =
                            runCatching { habitMetricRepository.getLatestPerHabit() }
                                .onFailure { failure ->
                                    logger.e(
                                        "TasksViewModel.loadTasks",
                                        "Failed to read latest habit metrics; scores fall back to unknown",
                                        failure,
                                    )
                                }.getOrDefault(emptyMap())
                        val occurrencesMap =
                            if (taskIds.isNotEmpty()) {
                                tracer.incrementQuery(screen = "habits", source = "getOccurrencesForTasksInLastNDays")
                                taskOccurrenceRepository.getOccurrencesForTasksInLastNDays(taskIds, HABIT_OCCURRENCE_LOOKBACK_DAYS)
                            } else {
                                emptyMap()
                            }
                        val checkmarkPayload =
                            buildHabitCheckmarkPayload(
                                tasks = recurringSource,
                                occurrencesMap = occurrencesMap,
                                today = today,
                                days = HABIT_CHECKMARK_HISTORY_DAYS,
                            )
                        // Due-today evaluation for the filter; frequency habits with
                        // a denominator beyond the lookback window fetch full history.
                        val dueTodayByTaskId =
                            buildDueTodayByTaskId(
                                tasks = recurringSource,
                                occurrencesMap = occurrencesMap,
                                today = today,
                                fetchFullHistory = { taskOccurrenceRepository.getOccurrencesByTaskId(it.id) },
                            )
                        refreshImpactPreview(recurringSource, today)
                        tracer.markEvent(
                            screen = "habits",
                            event = "checkmark_payload_prepared",
                            data =
                                mapOf(
                                    "habitCount" to recurringSource.size,
                                    "durationMs" to (System.currentTimeMillis() - checkmarkBuildStart),
                                ),
                        )
                        val listShapingStart = System.currentTimeMillis()
                        val preparedState =
                            withContext(shapingDispatcher) {
                                // Fresh read: the pre-suspension snapshot (`state`) may
                                // predate persisted-preference updates applied while the
                                // DB queries above were in flight.
                                val shapingState = _uiState.value
                                val filteredSorted = filterAndSortTasks(tasks, shapingState.currentFilter, shapingState.currentSort)
                                val sortedRecurring =
                                    sortHabits(
                                        habits = recurringSource,
                                        option = shapingState.habitSortOption,
                                        taskCheckmarks = checkmarkPayload.taskCheckmarks,
                                        todayStatusByTaskId = checkmarkPayload.todayStatusByTaskId,
                                        latestL1ByHabit = latestL1,
                                        impactByHabit = _impactState.value.impactByHabit,
                                    )
                                val dimensionFiltered = filterHabitsByDimension(sortedRecurring, activeImpactDimensionIds())
                                val visibleRecurring =
                                    visibleHabitsForDisplay(
                                        habits = dimensionFiltered,
                                        todayStatusByTaskId = checkmarkPayload.todayStatusByTaskId,
                                        showCompletedHabits = shapingState.showCompletedHabits,
                                        hideAllMarkedToday = shapingState.hideAllMarkedToday,
                                        dueTodayOnly = shapingState.dueTodayOnly,
                                        dueTodayByTaskId = dueTodayByTaskId,
                                    )
                                val filteredOneTime = filteredSorted.filterNot { it.recurrenceEnabled }
                                val visibleHabitRows =
                                    TasksRowCacheManager.buildHabitRows(
                                        tasks = dimensionFiltered,
                                        checkmarksByTaskId = checkmarkPayload.taskCheckmarks,
                                        todayStatusByTaskId = checkmarkPayload.todayStatusByTaskId,
                                        showCompletedHabits = shapingState.showCompletedHabits,
                                        hideAllMarkedToday = shapingState.hideAllMarkedToday,
                                        dueTodayOnly = shapingState.dueTodayOnly,
                                        dueTodayByTaskId = dueTodayByTaskId,
                                        latestL1ByHabit = latestL1,
                                    )
                                val filteredTaskRows = TasksRowCacheManager.buildTaskRows(filteredOneTime)
                                val filterCounts =
                                    buildTaskFilterCounts(
                                        oneTimeTasks = oneTime,
                                        todayCount = todayCount,
                                        overdueCount = overdueCount,
                                        futureCount = futureCount,
                                    )
                                PreparedTaskState(
                                    filteredTasks = filteredSorted,
                                    filteredOneTimeTasks = filteredOneTime,
                                    recurringTasks = sortedRecurring,
                                    visibleRecurringTasks = visibleRecurring,
                                    visibleHabitRows = visibleHabitRows,
                                    filteredTaskRows = filteredTaskRows,
                                    filterCounts = filterCounts,
                                )
                            }
                        tracer.markEvent(
                            screen = "tasks",
                            event = "list_shaping_prepared",
                            data =
                                mapOf(
                                    "durationMs" to (System.currentTimeMillis() - listShapingStart),
                                    "filteredTaskCount" to preparedState.filteredTaskRows.size,
                                    "visibleHabitCount" to preparedState.visibleHabitRows.size,
                                ),
                        )
                        _uiState.update { currentState ->
                            logger.d(
                                "TasksViewModel.loadTasks",
                                "Applying initial filter and sort",
                                mapOf(
                                    "currentFilter" to currentState.currentFilter.displayName,
                                    "currentSort" to currentState.currentSort.displayName,
                                    "totalTasks" to tasks.size,
                                ),
                            )
                            currentState
                                .copy(
                                    tasks = tasks,
                                    filteredTasks = preparedState.filteredTasks,
                                    filteredOneTimeTasks = preparedState.filteredOneTimeTasks,
                                    recurringTasks = preparedState.recurringTasks,
                                    visibleRecurringTasks = preparedState.visibleRecurringTasks,
                                    visibleHabitRows = preparedState.visibleHabitRows,
                                    oneTimeTasks = oneTime,
                                    filteredTaskRows = preparedState.filteredTaskRows,
                                    taskFilterCounts = preparedState.filterCounts,
                                    taskCheckmarks = checkmarkPayload.taskCheckmarks,
                                    latestL1ByHabit = latestL1,
                                    todayHabitStatusByTaskId = checkmarkPayload.todayStatusByTaskId,
                                    dueTodayByTaskId = dueTodayByTaskId,
                                    isLoading = false,
                                    error = null,
                                    todayCount = todayCount,
                                    overdueCount = overdueCount,
                                ).applyVisibilityRows()
                        }
                        val endTime = System.currentTimeMillis()
                        logger.i(
                            "TasksViewModel.loadTasks",
                            "Complete task loading finished",
                            mapOf(
                                "totalLoadTimeMs" to (endTime - startTime),
                                "taskCount" to tasks.size,
                                "recurringTaskCount" to recurringSource.size,
                            ),
                        )
                        tracer.markEvent(
                            screen = "tasks",
                            event = "load_tasks_complete",
                            data =
                                mapOf(
                                    "durationMs" to (endTime - startTime),
                                    "taskCount" to tasks.size,
                                    "habitCount" to recurringSource.size,
                                ),
                        )
                    }
            }
    }

    /** Recomputes the synthetic-completion forecast for the habits in the current list. */
    private suspend fun refreshImpactPreview(
        habits: List<Task>,
        today: LocalDate,
    ) {
        val recurring = habits.filter { it.recurrenceEnabled }
        if (recurring.isEmpty()) {
            _impactState.update { it.copy(impactByHabit = emptyMap()) }
            return
        }
        // The loader reads full, fresh history: a DB write has already committed before a
        // refresh, so a caller-supplied slice must never replace it (it would truncate the
        // baseline's first due day).
        val data =
            runCatching { impactDataLoader(recurring, today) }
                .onFailure { failure ->
                    if (failure is CancellationException) throw failure
                    logger.e("TasksViewModel.refreshImpactPreview", "Failed to load impact inputs", failure)
                }.getOrNull()
        if (data == null) {
            // Never forecast from missing history: an empty payload inflates every gain.
            // Clear the stale preview; the next successful refresh restores it.
            _impactState.update { it.copy(impactByHabit = emptyMap()) }
            return
        }
        val preview =
            HabitImpactPreview.preview(
                habits = recurring.map { it.toImpactEntity() },
                occurrencesByHabit = data.occurrencesByHabit.mapValues { (_, rows) -> rows.map { it.toImpactEntity() } },
                dimWeights = data.dimensionWeights,
                today = today,
            )
        currentCoroutineContext().ensureActive()
        _impactState.update { it.copy(impactByHabit = preview) }
        // Impact sorts read the deltas just refreshed, so re-apply the order before rows are shaped.
        val sortOption = _uiState.value.habitSortOption
        if (sortOption == HabitSortOption.IMPACT_L1_DESC ||
            sortOption == HabitSortOption.IMPACT_L2_DESC ||
            sortOption == HabitSortOption.IMPACT_L3_DESC
        ) {
            _uiState.update { state ->
                state
                    .copy(
                        recurringTasks =
                            sortHabits(
                                habits = state.recurringTasks,
                                option = sortOption,
                                taskCheckmarks = state.taskCheckmarks,
                                todayStatusByTaskId = state.todayHabitStatusByTaskId,
                                latestL1ByHabit = state.latestL1ByHabit,
                                impactByHabit = preview,
                            ),
                    ).applyVisibilityRows()
            }
        }
    }

    private fun Task.toImpactEntity(): TaskEntity =
        TaskEntity(
            id = id,
            title = title,
            createdAt = createdAt.toString(),
            updatedAt = updatedAt.toString(),
            recurrenceEnabled = if (recurrenceEnabled) 1 else 0,
            recurrenceRule = recurrenceRule,
            dimensionId = dimensionId,
        )

    private fun TaskOccurrence.toImpactEntity(): TaskOccurrenceEntity =
        TaskOccurrenceEntity(
            id = id,
            taskId = taskId,
            dueDate = dueDate?.toString() ?: occurrenceDate,
            status = status,
            createdAt = createdAt?.toString() ?: occurrenceDate,
        )

    /** Enables or hides the impact forecast without touching the persisted list state. */
    fun setImpactEnabled(enabled: Boolean) {
        _impactState.update { it.copy(impactEnabled = enabled) }
        _uiState.update { it.applyVisibilityRows() }
        if (enabled) {
            scope.launch {
                // The loader re-reads full history, so a habit logged while impact was
                // off still reads as completed today.
                refreshImpactPreview(
                    habits = _uiState.value.recurringTasks,
                    today = LocalDate.now(),
                )
            }
        }
    }

    /** Dimensions the list narrows to: only while the impact view is on. */
    private fun activeImpactDimensionIds(): Set<String> =
        if (_impactState.value.impactEnabled) _impactState.value.selectedDimensionIds else emptySet()

    /** Selects the roll-up level whose delta is shown and used by impact sorts. */
    fun setImpactDeltaLevel(level: ImpactDeltaLevel) {
        _impactState.update { it.copy(deltaLevel = level) }
    }

    /** Narrows the habits list to [dimensionIds]; an empty set shows all dimensions. */
    fun setImpactDimensionIds(dimensionIds: Set<String>) {
        _impactState.update { it.copy(selectedDimensionIds = dimensionIds) }
        _uiState.update { it.applyVisibilityRows() }
    }

    /**
     * Toggles the completion status of [taskId] on [date]: cycles pending→completed→
     * missed, recording the occurrence and recomputing L1/L2/L3 metrics; for a
     * recurring task the first completed toggle opens the completion dialog.
     */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun toggleCheckmark(
        taskId: String,
        date: LocalDate,
    ) {
        logger.i(
            "TasksViewModel.toggleCheckmark",
            "CHECKMARK_TOGGLE_START",
            mapOf(
                "taskId" to taskId,
                "date" to date.toString(),
            ),
        )
        scope.launch {
            try {
                val currentCheckmarks = _uiState.value.taskCheckmarks[taskId] ?: return@launch
                val checkmark = currentCheckmarks.find { it.date == date } ?: return@launch
                val newStatus =
                    when (checkmark.status) {
                        CheckmarkStatus.PENDING, CheckmarkStatus.UNKNOWN -> "completed"
                        CheckmarkStatus.COMPLETED -> "missed"
                        CheckmarkStatus.MISSED -> "completed"
                        CheckmarkStatus.SKIPPED -> "completed"
                    }
                logger.d(
                    "TasksViewModel.toggleCheckmark",
                    "STATUS_CALCULATED",
                    mapOf(
                        "taskId" to taskId,
                        "date" to date.toString(),
                        "currentStatus" to checkmark.status.toString(),
                        "newStatus" to newStatus,
                    ),
                )
                val task = _uiState.value.tasks.find { it.id == taskId }
                logger.d(
                    "TasksViewModel.toggleCheckmark",
                    "TASK_LOOKUP",
                    mapOf(
                        "taskId" to taskId,
                        "taskFound" to (task != null).toString(),
                        "isRecurring" to (task?.recurrenceEnabled?.toString() ?: "null"),
                    ),
                )
                if (task?.recurrenceEnabled == true && newStatus == "completed") {
                    logger.i(
                        "TasksViewModel.toggleCheckmark",
                        "RECURRING_TASK_COMPLETION_DIALOG_SHOWN",
                        mapOf(
                            "taskId" to taskId,
                        ),
                    )
                    _uiState.update {
                        it.copy(
                            showCompletionDialog = true,
                            completionDialogTask = task,
                            completionDialogDate = date,
                        )
                    }
                    return@launch
                }
                logger.d(
                    "TasksViewModel.toggleCheckmark",
                    "PROCEEDING_WITH_DIRECT_TOGGLE",
                    mapOf(
                        "taskId" to taskId,
                        "newStatus" to newStatus,
                    ),
                )
                val occurrence =
                    taskOccurrenceRepository.toggleOccurrence(
                        taskId = taskId,
                        date = date,
                        newStatus = newStatus,
                        note = null,
                        actualCompletedAt = null,
                        actualDurationMinutes = null,
                    )
                logger.i(
                    "TasksViewModel.toggleCheckmark",
                    "CHECKMARK_TOGGLED_SUCCESS",
                    mapOf(
                        "taskId" to taskId,
                        "date" to date.toString(),
                        "newStatus" to newStatus,
                    ),
                )
                // Recompute L1/L2/L3 FIRST so refreshed rows carry the
                // just-updated metrics (refresh-before-cascade showed stale).
                scoreRollupTrigger.recalcForStatusChange(taskId, date)
                refreshCheckmarksForTask(taskId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e(
                    "TasksViewModel.toggleCheckmark",
                    "CHECKMARK_TOGGLE_FAILED",
                    e,
                    mapOf(
                        "taskId" to taskId,
                        "date" to date.toString(),
                    ),
                )
            }
        }
    }

    /**
     * Dismisses the recurring-task completion dialog without recording anything.
     */
    fun dismissCompletionDialog() {
        _uiState.update {
            it.copy(
                showCompletionDialog = false,
                completionDialogTask = null,
                completionDialogDate = null,
            )
        }
    }

    /**
     * Confirms the pending completion dialog: records the occurrence with the
     * supplied timing, recomputes metrics, creates the linked time entry, and
     * closes the dialog.
     */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun confirmCompletion(
        actualCompletedAt: LocalDateTime?,
        actualDurationMinutes: Int?,
    ) {
        val task = _uiState.value.completionDialogTask ?: return
        val date = _uiState.value.completionDialogDate ?: return
        scope.launch {
            try {
                val occurrence =
                    taskOccurrenceRepository.toggleOccurrence(
                        taskId = task.id,
                        date = date,
                        newStatus = "completed",
                        note = null,
                        actualCompletedAt = actualCompletedAt,
                        actualDurationMinutes = actualDurationMinutes,
                    )
                logger.i(
                    "TasksViewModel.confirmCompletion",
                    "Completion confirmed",
                    mapOf(
                        "taskId" to task.id,
                        "date" to date.toString(),
                        "actualCompletedAt" to actualCompletedAt?.toString(),
                        "actualDurationMinutes" to actualDurationMinutes?.toString(),
                    ),
                )
                // Recompute L1/L2/L3 FIRST so refreshed rows carry the just-updated metrics
                // (refresh-before-cascade showed the stale ring and streak).
                scoreRollupTrigger.recalcForStatusChange(task.id, date)
                refreshCheckmarksForTask(task.id)
                habitTimeEntryRecorder(task, actualCompletedAt, actualDurationMinutes)
                dismissCompletionDialog()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e(
                    "TasksViewModel.confirmCompletion",
                    "Failed to confirm completion",
                    e,
                    mapOf(
                        "taskId" to task.id,
                        "date" to date.toString(),
                    ),
                )
            }
        }
    }

    /**
     * Sets [taskId]'s checkmark on [date] to [status] (pending clears it); records
     * the occurrence and recomputes L1/L2/L3 metrics.
     */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun updateCheckmark(
        taskId: String,
        date: LocalDate,
        status: CheckmarkStatus,
        note: String,
    ) {
        scope.launch {
            try {
                if (status == CheckmarkStatus.PENDING) {
                    taskOccurrenceRepository.deleteOccurrence(taskId, date)
                    logger.i(
                        "TasksViewModel.updateCheckmark",
                        "Checkmark cleared (deleted)",
                        mapOf(
                            "taskId" to taskId,
                            "date" to date.toString(),
                        ),
                    )
                } else {
                    val statusStr =
                        when (status) {
                            CheckmarkStatus.COMPLETED -> "completed"
                            CheckmarkStatus.SKIPPED -> "skipped"
                            CheckmarkStatus.MISSED -> "missed"
                            else -> return@launch
                        }
                    taskOccurrenceRepository.toggleOccurrence(
                        taskId = taskId,
                        date = date,
                        newStatus = statusStr,
                        note = note.takeIf { it.isNotBlank() },
                    )
                    logger.i(
                        "TasksViewModel.updateCheckmark",
                        "Checkmark updated",
                        mapOf(
                            "taskId" to taskId,
                            "date" to date.toString(),
                            "status" to statusStr,
                            "hasNote" to note.isNotBlank(),
                        ),
                    )
                }
                // Recompute L1/L2/L3 FIRST so refreshed rows carry the
                // just-updated metrics (refresh-before-cascade showed stale).
                scoreRollupTrigger.recalcForStatusChange(taskId, date)
                refreshCheckmarksForTask(taskId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("TasksViewModel.updateCheckmark", "Failed to update checkmark", e)
            }
        }
    }

    private suspend fun refreshCheckmarksForTask(taskId: String) {
        try {
            val today = LocalDate.now()
            val occurrences = taskOccurrenceRepository.getOccurrencesForLastNDays(taskId, HABIT_OCCURRENCE_LOOKBACK_DAYS)
            val checkmarks = buildCheckmarksForTask(occurrences = occurrences, today = today, days = HABIT_CHECKMARK_HISTORY_DAYS)
            val todayStatus = checkmarks.firstOrNull()?.status ?: CheckmarkStatus.UNKNOWN
            // Inc 4: refresh the L1 map after a toggle so the ring/sort follow
            // the just-updated metric.
            val fallbackL1 = _uiState.value.latestL1ByHabit
            val latestL1 =
                runCatching { habitMetricRepository.getLatestPerHabit() }
                    .onFailure { failure ->
                        logger.e(
                            "TasksViewModel.refreshCheckmarksForTask",
                            "Failed to read latest habit metrics; keeping the current values",
                            failure,
                        )
                    }.getOrDefault(fallbackL1)
            // E1: recompute the due-today flag after every mark — a FREQUENCY
            // habit whose quota just became satisfied is no longer due.
            val task = _uiState.value.recurringTasks.find { it.id == taskId }
            val dueToday =
                if (task != null) {
                    computeDueTodayForTask(
                        task = task,
                        occurrences = occurrences,
                        today = today,
                        fetchFullHistory = { taskOccurrenceRepository.getOccurrencesByTaskId(it.id) },
                    )
                } else {
                    _uiState.value.dueTodayByTaskId[taskId] ?: true
                }
            // Keep the forecast in step with the just-logged occurrence; in-memory only, no writes.
            // The loader re-reads full history, so no per-habit override is needed here.
            if (_impactState.value.impactEnabled) {
                refreshImpactPreview(
                    habits = _uiState.value.recurringTasks,
                    today = today,
                )
            }
            _uiState.update { state ->
                val updatedCheckmarks = state.taskCheckmarks + (taskId to checkmarks)
                val updatedTodayStatus = state.todayHabitStatusByTaskId + (taskId to todayStatus)
                val updatedDueToday = state.dueTodayByTaskId + (taskId to dueToday)
                val sortedRecurring =
                    sortHabits(
                        habits = state.recurringTasks,
                        option = state.habitSortOption,
                        taskCheckmarks = updatedCheckmarks,
                        todayStatusByTaskId = updatedTodayStatus,
                        latestL1ByHabit = latestL1,
                        impactByHabit = _impactState.value.impactByHabit,
                    )
                val dimensionFiltered = filterHabitsByDimension(sortedRecurring, activeImpactDimensionIds())
                state.copy(
                    latestL1ByHabit = latestL1,
                    taskCheckmarks = updatedCheckmarks,
                    todayHabitStatusByTaskId = updatedTodayStatus,
                    dueTodayByTaskId = updatedDueToday,
                    recurringTasks = sortedRecurring,
                    visibleRecurringTasks =
                        visibleHabitsForDisplay(
                            habits = dimensionFiltered,
                            todayStatusByTaskId = updatedTodayStatus,
                            showCompletedHabits = state.showCompletedHabits,
                            hideAllMarkedToday = state.hideAllMarkedToday,
                            dueTodayOnly = state.dueTodayOnly,
                            dueTodayByTaskId = updatedDueToday,
                        ),
                    visibleHabitRows =
                        TasksRowCacheManager.buildHabitRows(
                            tasks = dimensionFiltered,
                            checkmarksByTaskId = updatedCheckmarks,
                            todayStatusByTaskId = updatedTodayStatus,
                            showCompletedHabits = state.showCompletedHabits,
                            hideAllMarkedToday = state.hideAllMarkedToday,
                            dueTodayOnly = state.dueTodayOnly,
                            dueTodayByTaskId = updatedDueToday,
                            latestL1ByHabit = latestL1,
                        ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e("TasksViewModel.refreshCheckmarksForTask", "Failed to refresh checkmarks", e)
        }
    }

    private suspend fun refreshRecurringTasksList() {
        try {
            tracer.incrementQuery(screen = "habits", source = "refresh_getAllTasks")
            val allTasks = taskRepository.getAllTasks().first()
            val recurring =
                if (_uiState.value.showArchivedHabits) {
                    allTasks.filter { it.recurrenceEnabled }
                } else {
                    allTasks.filter { it.status != "archived" && it.recurrenceEnabled }
                }
            // Inc 4: latest L1 score roll-up state per habit (sort + card ring)
            val latestL1 =
                runCatching { habitMetricRepository.getLatestPerHabit() }
                    .onFailure { failure ->
                        logger.e(
                            "TasksViewModel.refreshRecurringTasksList",
                            "Failed to read latest habit metrics; scores fall back to unknown",
                            failure,
                        )
                    }.getOrDefault(emptyMap())
            // Refresh the in-memory forecast from the mutated list; the loader re-reads, nothing is written.
            if (_impactState.value.impactEnabled) {
                refreshImpactPreview(
                    habits = recurring,
                    today = LocalDate.now(),
                )
            }
            _uiState.update { state ->
                val sortedRecurring =
                    sortHabits(
                        habits = recurring,
                        option = state.habitSortOption,
                        taskCheckmarks = state.taskCheckmarks,
                        todayStatusByTaskId = state.todayHabitStatusByTaskId,
                        latestL1ByHabit = latestL1,
                        impactByHabit = _impactState.value.impactByHabit,
                    )
                val dimensionFiltered = filterHabitsByDimension(sortedRecurring, activeImpactDimensionIds())
                state.copy(
                    latestL1ByHabit = latestL1,
                    recurringTasks = sortedRecurring,
                    visibleRecurringTasks =
                        visibleHabitsForDisplay(
                            habits = dimensionFiltered,
                            todayStatusByTaskId = state.todayHabitStatusByTaskId,
                            showCompletedHabits = state.showCompletedHabits,
                            hideAllMarkedToday = state.hideAllMarkedToday,
                            dueTodayOnly = state.dueTodayOnly,
                            dueTodayByTaskId = state.dueTodayByTaskId,
                        ),
                    visibleHabitRows =
                        TasksRowCacheManager.buildHabitRows(
                            tasks = dimensionFiltered,
                            checkmarksByTaskId = state.taskCheckmarks,
                            todayStatusByTaskId = state.todayHabitStatusByTaskId,
                            showCompletedHabits = state.showCompletedHabits,
                            hideAllMarkedToday = state.hideAllMarkedToday,
                            dueTodayOnly = state.dueTodayOnly,
                            dueTodayByTaskId = state.dueTodayByTaskId,
                            latestL1ByHabit = latestL1,
                        ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e("TasksViewModel.refreshRecurringTasksList", "Failed to refresh", e)
        }
    }

    /**
     * Changes the one-time task sort order, persists it, and re-shapes the list.
     */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun setSortOption(sortOption: TaskSortOption) {
        scope.launch {
            try {
                logger.d("TasksViewModel.setSortOption", "Saving sort option to DB", mapOf("key" to sortOption.key))
                appSettingsRepository.setSetting(AppPreferenceKeys.KEY_TASK_SORT_OPTION, sortOption.key)
                logger.i("TasksViewModel.setSortOption", "Sort option saved to DB successfully")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("TasksViewModel.setSortOption", "Failed to save sort option to DB", e)
            }
        }
        _uiState.update { state ->
            val sorted = filterAndSortTasks(state.tasks, state.currentFilter, sortOption)
            state.copy(
                currentSort = sortOption,
                filteredTasks = sorted,
                filteredOneTimeTasks = sorted.filterNot { it.recurrenceEnabled },
                filteredTaskRows = TasksRowCacheManager.buildTaskRows(sorted.filterNot { it.recurrenceEnabled }),
            )
        }
    }

    /**
     * Changes the task filter (today/overdue/all/...), persists it, re-shapes the
     * list, and emits perf telemetry for the interaction.
     */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun setFilter(
        filter: TaskFilter,
        interactionId: String? = null,
        interactionStartMs: Long? = null,
    ) {
        val computeStartMs = elapsedMillis()
        logger.d(
            "TasksViewModel.setFilter",
            "Filter changed",
            mapOf(
                "filter" to filter.displayName,
                "interactionId" to interactionId,
                "interactionStartMs" to interactionStartMs,
            ),
        )
        if (interactionId != null) {
            tracer.markEvent(
                screen = "tasks",
                event = "filter_interaction_compute_start",
                data =
                    mapOf(
                        "interactionId" to interactionId,
                        "filter" to filter.key,
                        "interactionStartMs" to interactionStartMs,
                        "elapsedSinceTapMs" to interactionStartMs?.let { computeStartMs - it },
                    ),
            )
        }
        scope.launch {
            try {
                appSettingsRepository.setSetting(AppPreferenceKeys.KEY_TASK_FILTER_OPTION, filter.key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("TasksViewModel.setFilter", "Failed to save filter option", e)
            }
        }
        _uiState.update { state ->
            val filtered = filterAndSortTasks(state.tasks, filter, state.currentSort)
            val computeEndMs = elapsedMillis()
            val computeDurationMs = computeEndMs - computeStartMs
            logger.d(
                "TasksViewModel.setFilter",
                "Tasks filtered",
                mapOf(
                    "resultCount" to filtered.size,
                    "interactionId" to interactionId,
                    "computeDurationMs" to computeDurationMs,
                ),
            )
            if (interactionId != null) {
                tracer.markEvent(
                    screen = "tasks",
                    event = "filter_interaction_compute_end",
                    data =
                        mapOf(
                            "interactionId" to interactionId,
                            "filter" to filter.key,
                            "resultCount" to filtered.size,
                            "computeDurationMs" to computeDurationMs,
                            "elapsedSinceTapMs" to interactionStartMs?.let { computeEndMs - it },
                        ),
                )
            }
            state.copy(
                currentFilter = filter,
                filteredTasks = filtered,
                filteredOneTimeTasks = filtered.filterNot { it.recurrenceEnabled },
                filteredTaskRows = TasksRowCacheManager.buildTaskRows(filtered.filterNot { it.recurrenceEnabled }),
            )
        }
        if (interactionId != null) {
            val stateAppliedMs = elapsedMillis()
            tracer.markEvent(
                screen = "tasks",
                event = "filter_interaction_state_applied",
                data =
                    mapOf(
                        "interactionId" to interactionId,
                        "filter" to filter.key,
                        "elapsedSinceTapMs" to interactionStartMs?.let { stateAppliedMs - it },
                    ),
            )
        }
    }

    /**
     * Changes the habit sort order, persists it, and re-sorts/reshapes habits.
     */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun setHabitSortOption(option: HabitSortOption) {
        logger.i(
            "TasksViewModel.setHabitSortOption",
            "User changed habit sort option",
            mapOf(
                "newHabitSort" to option.displayName,
                "newHabitSortKey" to option.key,
                "previousHabitSort" to _uiState.value.habitSortOption.displayName,
            ),
        )
        scope.launch {
            try {
                logger.d("TasksViewModel.setHabitSortOption", "Saving habit sort option to DB", mapOf("key" to option.key))
                appSettingsRepository.setSetting(AppPreferenceKeys.KEY_HABIT_SORT_OPTION, option.key)
                logger.i("TasksViewModel.setHabitSortOption", "Habit sort option saved to DB successfully")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("TasksViewModel.setHabitSortOption", "Failed to save habit sort option to DB", e)
            }
        }
        _uiState.update { state ->
            val sorted =
                sortHabits(
                    habits = state.recurringTasks,
                    option = option,
                    taskCheckmarks = state.taskCheckmarks,
                    todayStatusByTaskId = state.todayHabitStatusByTaskId,
                    latestL1ByHabit = state.latestL1ByHabit,
                    impactByHabit = _impactState.value.impactByHabit,
                )
            val dimensionFiltered = filterHabitsByDimension(sorted, activeImpactDimensionIds())
            state.copy(
                habitSortOption = option,
                recurringTasks = sorted,
                visibleRecurringTasks =
                    visibleHabitsForDisplay(
                        habits = dimensionFiltered,
                        todayStatusByTaskId = state.todayHabitStatusByTaskId,
                        showCompletedHabits = state.showCompletedHabits,
                        hideAllMarkedToday = state.hideAllMarkedToday,
                        dueTodayOnly = state.dueTodayOnly,
                        dueTodayByTaskId = state.dueTodayByTaskId,
                    ),
                visibleHabitRows =
                    TasksRowCacheManager.buildHabitRows(
                        tasks = dimensionFiltered,
                        checkmarksByTaskId = state.taskCheckmarks,
                        todayStatusByTaskId = state.todayHabitStatusByTaskId,
                        showCompletedHabits = state.showCompletedHabits,
                        hideAllMarkedToday = state.hideAllMarkedToday,
                        dueTodayOnly = state.dueTodayOnly,
                        dueTodayByTaskId = state.dueTodayByTaskId,
                        latestL1ByHabit = state.latestL1ByHabit,
                    ),
            )
        }
    }

    /**
     * Toggles whether archived habits are shown, persists it, and reloads.
     */
    fun toggleShowArchivedHabits() {
        _uiState.update { state ->
            val newValue = !state.showArchivedHabits
            logger.d("TasksViewModel.toggleShowArchivedHabits", "Toggled", mapOf("showArchived" to newValue))
            state.copy(showArchivedHabits = newValue)
        }
        persistVisibilityToggle(AppPreferenceKeys.KEY_SHOW_ARCHIVED_HABITS) { it.showArchivedHabits }
        loadTasks()
    }

    /**
     * Toggles whether completed habits are shown and reshapes the habit rows.
     */
    fun toggleShowCompletedHabits() {
        _uiState.update { state ->
            val newValue = !state.showCompletedHabits
            logger.d("TasksViewModel.toggleShowCompletedHabits", "Toggled", mapOf("showCompleted" to newValue))
            val dimensionFiltered = filterHabitsByDimension(state.recurringTasks, activeImpactDimensionIds())
            state.copy(
                showCompletedHabits = newValue,
                visibleRecurringTasks =
                    visibleHabitsForDisplay(
                        habits = dimensionFiltered,
                        todayStatusByTaskId = state.todayHabitStatusByTaskId,
                        showCompletedHabits = newValue,
                        hideAllMarkedToday = state.hideAllMarkedToday,
                        dueTodayOnly = state.dueTodayOnly,
                        dueTodayByTaskId = state.dueTodayByTaskId,
                    ),
                visibleHabitRows =
                    TasksRowCacheManager.buildHabitRows(
                        tasks = dimensionFiltered,
                        checkmarksByTaskId = state.taskCheckmarks,
                        todayStatusByTaskId = state.todayHabitStatusByTaskId,
                        showCompletedHabits = newValue,
                        hideAllMarkedToday = state.hideAllMarkedToday,
                        dueTodayOnly = state.dueTodayOnly,
                        dueTodayByTaskId = state.dueTodayByTaskId,
                        latestL1ByHabit = state.latestL1ByHabit,
                    ),
            )
        }
        persistVisibilityToggle(AppPreferenceKeys.KEY_SHOW_COMPLETED_HABITS) { it.showCompletedHabits }
    }

    /** Persist one visibility toggle value as "true"/"false". */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    private fun persistVisibilityToggle(key: String, valueOf: (TasksUiState) -> Boolean) {
        scope.launch {
            try {
                appSettingsRepository.setSetting(key, valueOf(_uiState.value).toString())
                logger.d("TasksViewModel.persistVisibilityToggle", "Visibility toggle saved", mapOf("key" to key))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("TasksViewModel.persistVisibilityToggle", "Failed to save visibility toggle", e, mapOf("key" to key))
            }
        }
    }

    /**
     * Toggles the "hide all habits already marked today" filter and reshapes rows.
     */
    fun toggleHideAllMarkedToday() {
        _uiState.update { state ->
            val newValue = !state.hideAllMarkedToday
            logger.d("TasksViewModel.toggleHideAllMarkedToday", "Toggled", mapOf("hideAllMarked" to newValue))
            state.copy(hideAllMarkedToday = newValue).applyVisibilityRows()
        }
        persistVisibilityToggle(AppPreferenceKeys.KEY_HIDE_ALL_MARKED_TODAY) { it.hideAllMarkedToday }
    }

    /**
     * Toggles the "due today only" habit filter and reshapes rows.
     */
    fun toggleDueTodayOnly() {
        _uiState.update { state ->
            val newValue = !state.dueTodayOnly
            logger.d("TasksViewModel.toggleDueTodayOnly", "Toggled", mapOf("dueTodayOnly" to newValue))
            state.copy(dueTodayOnly = newValue).applyVisibilityRows()
        }
        persistVisibilityToggle(AppPreferenceKeys.KEY_DUE_TODAY_ONLY) { it.dueTodayOnly }
    }

    /**
     * Recomputes the flag-dependent habit visibility rows (visibleRecurringTasks
     * + visibleHabitRows) from the current state. Must only run inside a
     * non-suspending _uiState.update lambda — MutableStateFlow.update retries
     * with the latest value on contention, so the rows always derive from the
     * current flags. Never compute these from a snapshot captured before a
     * suspension (that was the launch race: persisted hide-all-marked loaded
     * after list shaping captured the default flags and got clobbered).
     */
    private fun TasksUiState.applyVisibilityRows(): TasksUiState {
        val dimensionFiltered = filterHabitsByDimension(recurringTasks, activeImpactDimensionIds())
        return copy(
            visibleRecurringTasks =
                visibleHabitsForDisplay(
                    habits = dimensionFiltered,
                    todayStatusByTaskId = todayHabitStatusByTaskId,
                    showCompletedHabits = showCompletedHabits,
                    hideAllMarkedToday = hideAllMarkedToday,
                    dueTodayOnly = dueTodayOnly,
                    dueTodayByTaskId = dueTodayByTaskId,
                ),
            visibleHabitRows =
                TasksRowCacheManager.buildHabitRows(
                    tasks = dimensionFiltered,
                    checkmarksByTaskId = taskCheckmarks,
                    todayStatusByTaskId = todayHabitStatusByTaskId,
                    showCompletedHabits = showCompletedHabits,
                    hideAllMarkedToday = hideAllMarkedToday,
                    dueTodayOnly = dueTodayOnly,
                    dueTodayByTaskId = dueTodayByTaskId,
                    latestL1ByHabit = latestL1ByHabit,
                ),
        )
    }

    /**
     * Completes [taskId] (records the occurrence for recurring tasks, reschedules
     * the next reminder, and recomputes metrics), then reloads.
     */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun completeTask(
        taskId: String,
        note: String? = null,
    ) {
        logger.i("TasksViewModel.completeTask", "Completing task", mapOf("taskId" to taskId, "hasNote" to (note != null)))
        scope.launch {
            try {
                val task = taskRepository.getTaskById(taskId)
                if (task == null) {
                    logger.w("TasksViewModel.completeTask", "Task not found", mapOf("taskId" to taskId))
                    return@launch
                }
                val isFrequencyHabit = task.recurrenceEnabled && recurrenceHandler.isFrequencyHabit(task)
                if (!isFrequencyHabit) {
                    taskRepository.completeTask(taskId, note)
                }
                if (task.recurrenceEnabled) {
                    if (PlatformFeatureFlags.current.minimalModeEnabled) {
                        logger.i(
                            "TasksViewModel.completeTask",
                            "Minimal mode: skipping recurrence processing for recurring task",
                            mapOf("taskId" to taskId),
                        )
                        notificationScheduler.cancelForTask(taskId)
                        logger.i("TasksViewModel.completeTask", "Task completed successfully", mapOf("taskId" to taskId))
                        return@launch
                    }
                    val occurrence =
                        TaskOccurrence(
                            id =
                                java.util.UUID
                                    .randomUUID()
                                    .toString(),
                            taskId = taskId,
                            occurrenceDate = LocalDate.now().toString(),
                            status = "completed",
                            statusNote = note,
                            statusReason = "tasks_tab_action",
                            completedAt = LocalDateTime.now().toString(),
                        )
                    taskOccurrenceRepository.recordOccurrence(occurrence)
                    recurrenceHandler.onTaskCompleted(task, note = note, reason = "tasks_tab_action", nextDueStrategy = null)
                    val updatedTask = taskRepository.getTaskById(taskId)
                    if (updatedTask != null && updatedTask.recurrenceEnabled) {
                        try {
                            notificationScheduler.scheduleForTask(updatedTask)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logger.e(
                                "TasksViewModel.completeTask",
                                "Failed to schedule next recurring reminder",
                                e,
                                mapOf(
                                    "taskId" to taskId,
                                ),
                            )
                        }
                    }
                    scoreRollupTrigger.recalcForStatusChange(taskId, LocalDate.now())
                    refreshCheckmarksForTask(taskId)
                } else {
                    notificationScheduler.cancelForTask(taskId)
                }
                logger.i("TasksViewModel.completeTask", "Task completed successfully", mapOf("taskId" to taskId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("TasksViewModel.completeTask", "Failed to complete task", e, mapOf("taskId" to taskId))
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    /**
     * Archives [taskId] (and cancels its reminders), removing it from active lists.
     */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun archiveTask(taskId: String) {
        logger.i("TasksViewModel.archiveTask", "Archiving task", mapOf("taskId" to taskId))
        scope.launch {
            try {
                taskRepository.archiveTask(taskId)
                try {
                    notificationScheduler.cancelForTask(taskId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.e(
                        "TasksViewModel.archiveTask",
                        "Failed to cancel reminders",
                        e,
                        mapOf(
                            "taskId" to taskId,
                        ),
                    )
                }
                logger.i("TasksViewModel.archiveTask", "Task archived successfully", mapOf("taskId" to taskId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("TasksViewModel.archiveTask", "Failed to archive task", e, mapOf("taskId" to taskId))
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    /**
     * Permanently deletes [taskId] (canceling its reminders).
     */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun deleteTask(taskId: String) {
        logger.w("TasksViewModel.deleteTask", "Deleting task", mapOf("taskId" to taskId))
        scope.launch {
            try {
                try {
                    notificationScheduler.cancelForTask(taskId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.e(
                        "TasksViewModel.deleteTask",
                        "Failed to cancel reminders",
                        e,
                        mapOf(
                            "taskId" to taskId,
                        ),
                    )
                }
                taskRepository.deleteTask(taskId)
                logger.i("TasksViewModel.deleteTask", "Task deleted successfully", mapOf("taskId" to taskId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("TasksViewModel.deleteTask", "Failed to delete task", e, mapOf("taskId" to taskId))
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    /**
     * Clears the current error message shown on the screen.
     */
    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    /**
     * Releases the coroutine scope this ViewModel created.
     *
     * `onCleared` used to do this: it was the androidx lifecycle hook that ran when the framework dropped the
     * ViewModel, and this class no longer has one. The platform calls this at the same point - Android through
     * the release action it registers when it retains the ViewModel, the desktop from a `DisposableEffect`.
     */
    fun dispose() {
        scope.cancel()
    }
}

/**
 * The one-line entry point a platform's destination body calls to get the TasksViewModel.
 *
 * Every collaborator comes from [LocalDataLayer], which the platform installed at startup with its own
 * implementation, so a call site on either platform contains no wiring and cannot supply a different data
 * source by accident.
 */
fun tasksViewModel(scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)): TasksViewModel =
    TasksViewModel(
        taskRepository = LocalDataLayer.current.tasks,
        taskOccurrenceRepository = LocalDataLayer.current.taskOccurrences,
        notificationScheduler = LocalDataLayer.current.reminderScheduler,
        appSettingsRepository = LocalDataLayer.current.appSettings,
        recurrenceHandler = LocalDataLayer.current.recurrenceHandler,
        habitTimeEntryRecorder = LocalDataLayer.current.habitTimeEntryRecorder,
        scoreRollupTrigger = LocalDataLayer.current.scoreRollupTrigger,
        habitMetricRepository = LocalDataLayer.current.habitMetrics,
        scoreWindowRepository = LocalDataLayer.current.scoreWindows,
        scoreChangeStream = LocalDataLayer.current.scoreChanges,
        tracer = LocalDataLayer.current.tracer,
        impactDataLoader = { habits, _ ->
            // Full history per habit: the preview's baseline starts at the earliest
            // occurrence, so a lookback slice would misprice habits older than it.
            val occurrences =
                habits
                    .filter { it.recurrenceEnabled }
                    .associate { habit ->
                        habit.id to LocalDataLayer.current.taskOccurrences.getOccurrencesByTaskId(habit.id)
                    }
            ImpactPreviewData(
                occurrencesByHabit = occurrences,
                dimensionWeights =
                    LocalDataLayer.current.lifeDimensions
                        .observeAllDimensions()
                        .first()
                        .associate { it.id to it.weight },
            )
        },
        scope = scope,
    )
