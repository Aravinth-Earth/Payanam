//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.presentation.tasks

import com.google.common.truth.Truth.assertThat
import io.payanam.domain.model.Task
import io.payanam.presentation.flags.PlatformFeatureFlags
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** Impact state lifecycle: computed at load, no baseline writes, dimension filter and delta sorts. */
@ExperimentalCoroutinesApi
class TasksViewModelImpactTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var taskRepository: FakeTaskRepository
    private lateinit var taskOccurrenceRepository: FakeTaskOccurrenceRepository
    private lateinit var habitMetricRepository: FakeHabitMetricRepository
    private var loaderFails = false
    private var weights = mapOf<String, Double>()
    private lateinit var viewModel: TasksViewModel

    @Before
    fun setup() {
        PlatformFeatureFlags.resetForTests()
        taskRepository = FakeTaskRepository()
        taskOccurrenceRepository = FakeTaskOccurrenceRepository()
        habitMetricRepository = FakeHabitMetricRepository()
    }

    @After
    fun tearDown() {
        if (::viewModel.isInitialized) viewModel.dispose()
        PlatformFeatureFlags.resetForTests()
    }

    private fun createViewModel(
        loader: suspend (List<Task>, LocalDate) -> ImpactPreviewData = { habits, _ ->
            if (loaderFails) throw IllegalStateException("weights unavailable")
            val ids = habits.map { it.id }.toSet()
            ImpactPreviewData(
                occurrencesByHabit =
                    taskOccurrenceRepository.occurrences.value
                        .filter { it.taskId in ids }
                        .groupBy { it.taskId },
                dimensionWeights = weights,
            )
        },
    ): TasksViewModel =
        TasksViewModel(
            taskRepository = taskRepository,
            taskOccurrenceRepository = taskOccurrenceRepository,
            notificationScheduler = FakeReminderScheduler(),
            appSettingsRepository = FakeAppSettingsRepository(),
            recurrenceHandler = FakeRecurrenceHandler(),
            habitTimeEntryRecorder = FakeHabitTimeEntryRecorder(),
            scoreRollupTrigger = FakeScoreRollupTrigger(),
            habitMetricRepository = habitMetricRepository,
            scoreWindowRepository = FakeScoreWindowRepository(),
            scoreChangeStream = FakeScoreChangeStream(),
            tracer = FakePerformanceTracer(),
            impactDataLoader = loader,
            scope = CoroutineScope(testDispatcher),
        ).apply { shapingDispatcher = testDispatcher }

    private fun seedTwoHabits() {
        taskRepository.tasks.value = listOf(habit("h1", dimensionId = "d1"), habit("h2", dimensionId = "d2"))
        taskOccurrenceRepository.occurrences.value =
            listOf(
                occurrence("h1", TASKS_TEST_DAY.minusDays(1), "missed"),
                occurrence("h2", TASKS_TEST_DAY.minusDays(1), "missed"),
            )
        weights = mapOf("d1" to 2.0, "d2" to 1.0)
    }

    @Test
    fun `toggling impact exposes non-empty deltas without writing baseline rows`() =
        runTest(testDispatcher) {
            seedTwoHabits()
            val baselineOccurrences = taskOccurrenceRepository.occurrences.value
            val baselineL1 = mapOf("h1" to habitL1("h1", TASKS_TEST_DAY.minusDays(1).toString(), 0.0))
            habitMetricRepository.latestPerHabit = baselineL1

            viewModel = createViewModel()
            advanceUntilIdle()

            val preview = viewModel.impactState.value.impactByHabit
            assertThat(preview.keys).containsExactly("h1", "h2")
            assertThat(preview.getValue("h1").l1Score).isEqualTo(1.0)
            assertThat(preview.getValue("h1").l1Delta).isEqualTo(1.0)
            assertThat(preview.getValue("h1").l1RunningAvgDelta).isGreaterThan(0.0)
            assertThat(habitMetricRepository.latestPerHabit).isEqualTo(baselineL1)
            assertThat(taskOccurrenceRepository.occurrences.value).isEqualTo(baselineOccurrences)

            viewModel.setImpactEnabled(true)
            assertThat(viewModel.impactState.value.impactEnabled).isTrue()
            assertThat(viewModel.impactState.value.impactByHabit).isNotEmpty()
            viewModel.setImpactEnabled(false)
            assertThat(viewModel.impactState.value.impactEnabled).isFalse()
        }

    @Test
    fun `dimension selection narrows the visible habits only while impact is on`() =
        runTest(testDispatcher) {
            seedTwoHabits()
            viewModel = createViewModel()
            advanceUntilIdle()

            // Impact off: the selection is retained but must not narrow the list.
            viewModel.setImpactDimensionIds(setOf("d1"))
            assertThat(
                viewModel.uiState.value.visibleHabitRows
                    .map { it.id },
            ).containsExactly("h1", "h2")

            viewModel.setImpactEnabled(true)
            advanceUntilIdle()
            assertThat(
                viewModel.uiState.value.visibleHabitRows
                    .map { it.task.dimensionId },
            ).containsExactly("d1")
            assertThat(viewModel.impactState.value.selectedDimensionIds).containsExactly("d1")

            viewModel.setImpactEnabled(false)
            assertThat(
                viewModel.uiState.value.visibleHabitRows
                    .map { it.id },
            ).containsExactly("h1", "h2")

            viewModel.setImpactDimensionIds(emptySet())
            assertThat(
                viewModel.uiState.value.visibleHabitRows
                    .map { it.id },
            ).containsExactly("h1", "h2")
        }

    @Test
    fun `logging a habit refreshes its deltas only while impact is on`() =
        runTest(testDispatcher) {
            seedTwoHabits()
            viewModel = createViewModel()
            advanceUntilIdle()

            // Impact off: logging leaves the stored forecast untouched, however stale.
            viewModel.updateCheckmark("h2", TASKS_TEST_DAY, CheckmarkStatus.COMPLETED, "")
            advanceUntilIdle()
            assertThat(
                viewModel.impactState.value.impactByHabit
                    .getValue("h2")
                    .l1Delta,
            ).isEqualTo(1.0)

            // Enabling re-runs the forecast from the logged occurrences: h2 is now neutral.
            viewModel.setImpactEnabled(true)
            advanceUntilIdle()
            assertThat(
                viewModel.impactState.value.impactByHabit
                    .getValue("h2")
                    .l1Delta,
            ).isEqualTo(0.0)
            assertThat(
                viewModel.impactState.value.impactByHabit
                    .getValue("h1")
                    .l1Delta,
            ).isEqualTo(1.0)

            viewModel.updateCheckmark("h1", TASKS_TEST_DAY, CheckmarkStatus.COMPLETED, "")
            advanceUntilIdle()
            val h1 =
                viewModel.impactState.value.impactByHabit
                    .getValue("h1")
            assertThat(h1.l1Delta).isEqualTo(0.0)
            assertThat(h1.l1RunningAvgDelta).isEqualTo(0.0)
            assertThat(h1.l2Delta).isEqualTo(0.0)
            assertThat(h1.l3Delta).isEqualTo(0.0)
            assertThat(taskOccurrenceRepository.occurrences.value.count { it.taskId == "h1" && it.status == "completed" })
                .isEqualTo(1)
        }

    @Test
    fun `delta level selection drives the impact sort`() =
        runTest(testDispatcher) {
            seedTwoHabits()
            viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.setImpactDeltaLevel(ImpactDeltaLevel.L2)
            assertThat(viewModel.impactState.value.deltaLevel).isEqualTo(ImpactDeltaLevel.L2)
            val h1 =
                viewModel.impactState.value.impactByHabit
                    .getValue("h1")
            assertThat(h1.l2Delta).isGreaterThan(
                viewModel.impactState.value.impactByHabit
                    .getValue("h2")
                    .l2Delta,
            )
            assertThat(h1.deltaFor(ImpactDeltaLevel.L1)).isEqualTo(h1.l1RunningAvgDelta)
            assertThat(h1.deltaFor(ImpactDeltaLevel.L3)).isEqualTo(h1.l3RunningAvgDelta)

            viewModel.setHabitSortOption(HabitSortOption.IMPACT_L2_DESC)
            assertThat(
                viewModel.uiState.value.recurringTasks
                    .map { it.id },
            ).containsExactly("h1", "h2")
            viewModel.setHabitSortOption(HabitSortOption.IMPACT_L1_DESC)
            viewModel.setHabitSortOption(HabitSortOption.IMPACT_L3_DESC)
        }

    @Test
    fun `impact sort re-orders after logging a habit`() =
        runTest(testDispatcher) {
            seedTwoHabits()
            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.setImpactEnabled(true)
            advanceUntilIdle()
            viewModel.setHabitSortOption(HabitSortOption.IMPACT_L3_DESC)
            assertThat(
                viewModel.uiState.value.recurringTasks
                    .map { it.id },
            ).containsExactly("h1", "h2")

            viewModel.updateCheckmark("h1", TASKS_TEST_DAY, CheckmarkStatus.COMPLETED, "")
            advanceUntilIdle()

            assertThat(
                viewModel.impactState.value.impactByHabit
                    .getValue("h1")
                    .deltaFor(ImpactDeltaLevel.L3),
            ).isEqualTo(0.0)
            assertThat(
                viewModel.uiState.value.recurringTasks
                    .map { it.id },
            ).containsExactly("h2", "h1")
        }

    @Test
    fun `loader failure falls back to the checkmark occurrence payload`() =
        runTest(testDispatcher) {
            seedTwoHabits()
            loaderFails = true
            viewModel = createViewModel()
            advanceUntilIdle()

            assertThat(viewModel.impactState.value.impactByHabit.keys).containsExactly("h1", "h2")
        }

    @Test
    fun `a list with no recurring habits yields an empty preview`() =
        runTest(testDispatcher) {
            taskRepository.tasks.value = listOf(task(id = "plain"))
            viewModel = createViewModel()
            advanceUntilIdle()

            assertThat(viewModel.impactState.value.impactByHabit).isEmpty()
        }

    @Test
    fun `history older than the lookback keeps the full-history running average`() =
        runTest(testDispatcher) {
            // The real store answers last-N-days reads with a window; the fake must too,
            // otherwise a partial override would look harmless in this test.
            taskOccurrenceRepository.honorLookbackWindow = true
            taskRepository.tasks.value = listOf(habit("h1", dimensionId = "d1"), habit("h2", dimensionId = "d2"))
            taskOccurrenceRepository.occurrences.value =
                (1..100).flatMap { day ->
                    listOf(
                        occurrence("h1", TASKS_TEST_DAY.minusDays(day.toLong()), "missed"),
                        occurrence("h2", TASKS_TEST_DAY.minusDays(day.toLong()), "missed"),
                    )
                }
            weights = mapOf("d1" to 1.0, "d2" to 1.0)

            viewModel = createViewModel()
            advanceUntilIdle()

            // Baseline starts at the earliest occurrence, not 30 days back: 1 completed / 101 days.
            assertThat(
                viewModel.impactState.value.impactByHabit
                    .getValue("h1")
                    .l1RunningAvgDelta,
            ).isWithin(1e-9)
                .of(1.0 / 101.0)

            viewModel.setImpactEnabled(true)
            advanceUntilIdle()
            viewModel.updateCheckmark("h2", TASKS_TEST_DAY, CheckmarkStatus.MISSED, "")
            advanceUntilIdle()

            // The mutation refresh reloads full history for every habit; a 30-day override
            // slice would report 1/31 here instead.
            assertThat(
                viewModel.impactState.value.impactByHabit
                    .getValue("h2")
                    .l1RunningAvgDelta,
            ).isWithin(1e-9)
                .of(1.0 / 101.0)
            assertThat(
                viewModel.impactState.value.impactByHabit
                    .getValue("h1")
                    .l1RunningAvgDelta,
            ).isWithin(1e-9)
                .of(1.0 / 101.0)
        }
}
