//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.ui.screens

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.payanam.common.logging.UnifiedLogger
import io.payanam.core.ui.preferences.AppPreferencesState
import io.payanam.core.ui.preferences.DimensionPreference
import io.payanam.core.ui.time.TimeBlockModalTarget
import io.payanam.core.ui.time.TimeBlockModalTitle
import io.payanam.core.ui.time.buildTimeBlockModalInitialContext
import io.payanam.domain.model.LifeDimension
import io.payanam.domain.model.Task
import io.payanam.domain.model.TaskOccurrence
import io.payanam.domain.model.TimeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
class TimeBlockModalInitialContextTest {

    private val logger: UnifiedLogger by lazy {
        val context = ApplicationProvider.getApplicationContext<Application>()
        UnifiedLogger.initialize(context, "test", 0)
    }

    @Before
    fun setUp() {
        logger
    }

    @Test
    fun manualCreate_withoutEntries_opensTheLastHourEndingNow() {
        val selectedDate = LocalDate.now()
        val before = LocalDateTime.now()
        val context = buildTimeBlockModalInitialContext(
            target = TimeBlockModalTarget.ManualCreate(selectedDate),
            selectedDate = selectedDate,
            appPreferences = AppPreferencesState(),
            fallbackDimensionId = LifeDimension.CAREER_WORK.id,
            fallbackDimensionLabel = LifeDimension.CAREER_WORK.displayName,
        )
        val after = LocalDateTime.now()

        logger.i("TimeBlockModalInitialContextTest", "Validated manual-create defaults")
        assertEquals(TimeBlockModalTitle.ADD_ENTRY, context.titleKind)
        assertNull(context.initialTaskId)
        val end = context.initialEnd ?: error("manual-create must open with an end time")
        // The window ends now, so it starts exactly one hour earlier.
        assertEquals(end.minusHours(1), context.initialStart)
        assertFalse("end=$end predates the call", end.isBefore(before))
        assertFalse("end=$end postdates the call", end.isAfter(after))
    }

    @Test
    fun manualCreate_withFinishedEntries_startsAtTheMostRecentEnd() {
        val selectedDate = LocalDate.now()
        val before = LocalDateTime.now()
        // Kept in the past so the recent end is always a usable start: a start at or after now is not.
        val recentEnd = before.minusHours(3)
        val context = buildTimeBlockModalInitialContext(
            target = TimeBlockModalTarget.ManualCreate(selectedDate),
            selectedDate = selectedDate,
            appPreferences = AppPreferencesState(),
            fallbackDimensionId = LifeDimension.CAREER_WORK.id,
            fallbackDimensionLabel = LifeDimension.CAREER_WORK.displayName,
            dateEntries = listOf(finishedEntry(recentEnd.minusHours(4)), finishedEntry(recentEnd)),
        )
        val after = LocalDateTime.now()

        assertEquals(TimeBlockModalTitle.ADD_ENTRY, context.titleKind)
        assertEquals(recentEnd, context.initialStart)
        val end = context.initialEnd ?: error("manual-create must open with an end time")
        assertFalse("end=$end predates the call", end.isBefore(before))
        assertFalse("end=$end postdates the call", end.isAfter(after))
    }

    @Test
    fun manualCreate_onAPastDate_opensWindowOnThatDate() {
        val selectedDate = LocalDate.now().minusDays(2)
        val validEnd = selectedDate.atTime(12, 0)
        val context =
            buildTimeBlockModalInitialContext(
                target = TimeBlockModalTarget.ManualCreate(selectedDate),
                selectedDate = selectedDate,
                appPreferences = AppPreferencesState(),
                fallbackDimensionId = LifeDimension.CAREER_WORK.id,
                fallbackDimensionLabel = LifeDimension.CAREER_WORK.displayName,
                dateEntries =
                    listOf(
                        finishedEntry(selectedDate.atTime(10, 0)),
                        finishedEntry(validEnd),
                        finishedEntry(selectedDate.plusDays(1).atTime(1, 0)),
                    ),
            )

        assertEquals(selectedDate.atTime(LocalTime.MAX), context.initialEnd)
        assertEquals(validEnd, context.initialStart)
        assertTrue(context.initialStart.isBefore(context.initialEnd))
    }

    @Test
    fun manualCreate_onAPastDateWithoutEntries_startsOneHourBeforeDayEnd() {
        val selectedDate = LocalDate.now().minusDays(2)
        val context =
            buildTimeBlockModalInitialContext(
                target = TimeBlockModalTarget.ManualCreate(selectedDate),
                selectedDate = selectedDate,
                appPreferences = AppPreferencesState(),
                fallbackDimensionId = LifeDimension.CAREER_WORK.id,
                fallbackDimensionLabel = LifeDimension.CAREER_WORK.displayName,
            )

        assertEquals(selectedDate.atTime(LocalTime.MAX), context.initialEnd)
        assertEquals(selectedDate.atTime(LocalTime.MAX).minusHours(1), context.initialStart)
    }

    @Test
    fun manualCreate_ignoresAFutureFinishedEnd() {
        val selectedDate = LocalDate.now()
        val validEnd = LocalDateTime.now().minusHours(2)
        val context =
            buildTimeBlockModalInitialContext(
                target = TimeBlockModalTarget.ManualCreate(selectedDate),
                selectedDate = selectedDate,
                appPreferences = AppPreferencesState(),
                fallbackDimensionId = LifeDimension.CAREER_WORK.id,
                fallbackDimensionLabel = LifeDimension.CAREER_WORK.displayName,
                dateEntries =
                    listOf(
                        finishedEntry(validEnd),
                        finishedEntry(LocalDateTime.now().plusHours(3)),
                    ),
            )

        assertEquals(validEnd, context.initialStart)
        val end = context.initialEnd ?: error("manual-create must open with an end time")
        assertTrue(context.initialStart.isBefore(end))
    }

    /** A finished entry ending at [endedAt]; the rest of its fields do not reach the window rule. */
    private fun finishedEntry(endedAt: LocalDateTime) =
        TimeEntry(
            id = "finished-$endedAt",
            lifeIntentionCategory = LifeDimension.HEALTH_WELLNESS.displayName,
            startedAt = endedAt.minusHours(1),
            endedAt = endedAt,
            createdAt = endedAt,
            updatedAt = endedAt,
            dimensionId = LifeDimension.HEALTH_WELLNESS.id,
        )

    @Test
    fun existingEntry_usesEntryValues() {
        val startedAt = LocalDateTime.of(2026, 2, 15, 11, 0)
        val endedAt = LocalDateTime.of(2026, 2, 15, 12, 0)
        val entry = TimeEntry(
            id = "entry-1",
            lifeIntentionCategory = LifeDimension.HEALTH_WELLNESS.displayName,
            taskId = "task-1",
            startedAt = startedAt,
            endedAt = endedAt,
            focusRating = 0.75,
            focusNote = "Deep work",
            focusRatedAt = startedAt,
            createdAt = startedAt,
            updatedAt = startedAt,
            dimensionId = LifeDimension.HEALTH_WELLNESS.id,
        )
        val context = buildTimeBlockModalInitialContext(
            target = TimeBlockModalTarget.ExistingEntry(entry),
            selectedDate = LocalDate.of(2026, 2, 15),
            appPreferences = AppPreferencesState(
                dimensionPreferences = listOf(
                    DimensionPreference(
                        key = LifeDimension.HEALTH_WELLNESS.id,
                        label = "ஆரோக்கியம் & நலன்",
                        color = androidx.compose.ui.graphics.Color.Blue,
                        isVisible = true,
                    ),
                ),
            ),
            fallbackDimensionId = LifeDimension.CAREER_WORK.id,
            fallbackDimensionLabel = LifeDimension.CAREER_WORK.displayName,
        )
        assertEquals(TimeBlockModalTitle.EDIT_ENTRY, context.titleKind)
        assertEquals(LifeDimension.HEALTH_WELLNESS.id, context.initialDimensionId)
        assertEquals("ஆரோக்கியம் & நலன்", context.initialDimensionLabel)
        assertEquals("task-1", context.initialTaskId)
        assertEquals(startedAt, context.initialStart)
        assertEquals(endedAt, context.initialEnd)
        assertEquals(0.75, context.initialFocusRating)
        assertEquals("Deep work", context.initialFocusNote)
    }

    @Test
    fun completedTaskBlock_prefersOccurrenceTiming() {
        val due = LocalDateTime.of(2026, 2, 15, 18, 0)
        val task = Task(
            id = "habit-1",
            title = "Run",
            createdAt = due.minusDays(1),
            updatedAt = due.minusDays(1),
            dueDate = due,
            recurrenceEnabled = true,
            durationMinutes = 40,
            impactLevel = "Moderate Impact",
            goalAlignment = "Moderate Alignment",
            energyLevel = "Moderate",
            controlLevel = "Office/Colleagues Dependent",
            lifeIntentionCategory = LifeDimension.HEALTH_WELLNESS.displayName,
            dimensionId = LifeDimension.HEALTH_WELLNESS.id,
        )
        val actualCompletedAt = LocalDateTime.of(2026, 2, 15, 19, 15)
        val occurrence = TaskOccurrence(
            id = "occ-1",
            taskId = task.id,
            occurrenceDate = "2026-02-15",
            status = "completed",
            actualCompletedAt = actualCompletedAt,
            actualDurationMinutes = 35,
        )
        val context = buildTimeBlockModalInitialContext(
            target = TimeBlockModalTarget.TaskBlock(task, occurrence),
            selectedDate = LocalDate.of(2026, 2, 15),
            appPreferences = AppPreferencesState(
                dimensionPreferences = listOf(
                    DimensionPreference(
                        key = LifeDimension.HEALTH_WELLNESS.id,
                        label = "ஆரோக்கியம் & நலன்",
                        color = androidx.compose.ui.graphics.Color.Blue,
                        isVisible = true,
                    ),
                ),
            ),
            fallbackDimensionId = LifeDimension.CAREER_WORK.id,
            fallbackDimensionLabel = LifeDimension.CAREER_WORK.displayName,
        )
        assertEquals(LocalDateTime.of(2026, 2, 15, 18, 40), context.initialStart)
        assertEquals(actualCompletedAt, context.initialEnd)
        assertEquals(task.id, context.initialTaskId)
        assertEquals(LifeDimension.HEALTH_WELLNESS.id, context.initialDimensionId)
        assertEquals("ஆரோக்கியம் & நலன்", context.initialDimensionLabel)
    }
}
