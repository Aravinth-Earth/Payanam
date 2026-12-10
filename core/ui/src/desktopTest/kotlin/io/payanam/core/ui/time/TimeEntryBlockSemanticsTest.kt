//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.time

import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.payanam.core.ui.preferences.AppPreferencesState
import io.payanam.core.ui.preferences.DimensionPreference
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.text.UiLanguage
import io.payanam.core.ui.text.UiStrings
import io.payanam.domain.model.Task
import io.payanam.domain.model.TaskOccurrence
import io.payanam.domain.model.TimeEntry
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/**
 * The two clickable timeline blocks, rendered on the JVM target.
 *
 * The semantics tree is the only instrument: every icon passes `contentDescription = null` and the
 * visible text is a clipped fragment, so a block's name exists nowhere else.
 * A description is the label the block already draws, so expectations are computed through
 * [buildTimeBlockCompactLabel] and the copy table - a format change moves both sides together.
 * Every case asserts the click action and its OWN callback too: merging descendants can swallow a click.
 */
class TimeEntryBlockSemanticsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val strings: UiStrings = UiStrings.of(UiLanguage.ENGLISH)

    /** What [formatCompactFocusValue] renders for this fixture's 0.7 rating, not a literal. */
    private val focusLabel: String = formatCompactFocusValue(0.7, strings.locFocusValueCompact) ?: ""

    @Test
    fun `a tracked entry's block is named with the label it draws and is still clickable`() {
        val entry = entry(id = ENTRY_ID, startHour = 9, endHour = 10, endMinute = 20)
        // No task lookup, so no title is announced; the expectation comes from the same empty lookup.
        val taskLookup = emptyMap<String, Task>()
        val expected = entryLabel(taskLookup = taskLookup)
        var clicks = 0

        render(entries = listOf(entry), taskLookup = taskLookup, onEntryClick = { clicks++ })

        val block = composeRule.onNodeWithContentDescription(expected)
        block.assertHasClickAction()
        // Laid out below the fold is findable but not pressable: scroll first or the click lands nowhere.
        block.performScrollTo().performClick()
        assertEquals(1, clicks, "the entry block did not run its own click callback, or ran it twice")
        // Counted, so a description duplicated onto a second node cannot satisfy the finder above.
        composeRule.onAllNodesWithContentDescription(expected).assertCountEquals(1)
    }

    @Test
    fun `a past occurrence's block is named and is still clickable`() {
        val task = task(id = TASK_ID, title = TASK_TITLE)
        val occurrence = occurrence(taskId = TASK_ID, hour = 14)
        val expected = occurrenceLabel(task)

        var clicks = 0
        render(
            entries = emptyList(),
            pastOccurrences = listOf(occurrence),
            taskLookup = mapOf(TASK_ID to task),
            onOccurrenceClick = { _, _ -> clicks++ },
        )

        val block = composeRule.onNodeWithContentDescription(expected)
        block.assertHasClickAction()
        block.performScrollTo().performClick()
        assertEquals(1, clicks, "the occurrence block did not run its own click callback, or ran it twice")
    }

    /**
     * The block that is named is the block that is pressed: a description on the wrong block, or on
     * both, passes every name-only case above. Two non-overlapping blocks are therefore reached by
     * their own label with callbacks counted separately.
     */
    @Test
    fun `both blocks on one day are named distinctly and each fires only its own callback`() {
        val entry = entry(id = ENTRY_ID, startHour = 9, endHour = 10, endMinute = 20)
        val task = task(id = TASK_ID, title = TASK_TITLE)
        val occurrence = occurrence(taskId = TASK_ID, hour = 14)
        val taskLookup = mapOf(TASK_ID to task)
        val entryName = entryLabel(taskLookup = taskLookup)
        val occurrenceName = occurrenceLabel(task)
        // Equal labels make the finders below ambiguous, so equality is the fixture failure.
        assertNotEquals(entryName, occurrenceName, "the fixture no longer distinguishes the two blocks")

        val entryClicks = mutableListOf<String>()
        val occurrenceClicks = mutableListOf<String>()
        render(
            entries = listOf(entry),
            pastOccurrences = listOf(occurrence),
            taskLookup = taskLookup,
            onEntryClick = { entryClicks += it.id },
            onOccurrenceClick = { occ, _ -> occurrenceClicks += occ.id },
        )

        composeRule.onNodeWithContentDescription(entryName).performScrollTo().performClick()
        composeRule.onNodeWithContentDescription(occurrenceName).performScrollTo().performClick()

        assertEquals(listOf(ENTRY_ID), entryClicks, "the entry block answered for the occurrence, or not at all")
        assertEquals(listOf(OCCURRENCE_ID), occurrenceClicks, "the occurrence block answered for the entry")
    }

    /**
     * A deleted task leaves no title, so the block speaks `locUnknownTask` - its caption's own fallback -
     * matched as a substring because the rest of the label is not predictable here.
     */
    @Test
    fun `an occurrence whose task is gone is still named`() {
        val occurrence = occurrence(taskId = MISSING_TASK_ID, hour = 14)
        var clicks = 0

        render(
            entries = emptyList(),
            pastOccurrences = listOf(occurrence),
            taskLookup = emptyMap(),
            onOccurrenceClick = { _, _ -> clicks++ },
        )

        val orphan =
            composeRule.onAllNodes(hasContentDescription(strings.locUnknownTask, substring = true))
        orphan.assertCountEquals(1)
        orphan[0].assertHasClickAction()
        orphan[0].performScrollTo().performClick()
        assertEquals(1, clicks, "an orphaned occurrence block stopped being clickable")
    }

    private fun render(
        entries: List<TimeEntry>,
        pastOccurrences: List<TaskOccurrence> = emptyList(),
        taskLookup: Map<String, Task> = emptyMap(),
        onEntryClick: (TimeEntry) -> Unit = {},
        onOccurrenceClick: (TaskOccurrence, Task?) -> Unit = { _, _ -> },
    ) {
        composeRule.setContent {
            // LocalUiStrings has no default, so every case renders under the English table.
            CompositionLocalProvider(LocalUiStrings provides strings) {
                TimeCalendarView(
                    selectedDate = DAY,
                    entries = entries,
                    activeEntry = null,
                    plannedTasks = emptyList(),
                    pastOccurrences = pastOccurrences,
                    taskLookup = taskLookup,
                    hourHeightDp = HOUR_HEIGHT_DP,
                    currentTime = DAY.atTime(20, 0),
                    scrollState = rememberScrollState(),
                    use24Hour = true,
                    highlightedDimensionId = null,
                    preferences = preferences(),
                    onEntryClick = onEntryClick,
                    onPlannedTaskClick = {},
                    onPastOccurrenceClick = onOccurrenceClick,
                )
            }
        }
    }

    /**
     * The name an entry block carries, built the way the block builds its own caption: the dimension from
     * the preferences row the fixture registers (an unresolved dimension labels itself EMPTY, leaving a
     * stray separator) and the task segment from the same [taskLookup] the caller renders with.
     */
    private fun entryLabel(taskLookup: Map<String, Task>): String {
        val entry = entry(id = ENTRY_ID, startHour = 9, endHour = 10, endMinute = 20)
        val taskTitle = entry.taskId?.let { taskLookup[it]?.title }
        return buildTimeBlockCompactLabel(
            dimensionLabel = DIMENSION_LABEL,
            taskLabel = taskTitle,
            startLabel = START_LABEL,
            endLabel = "10:20",
            durationLabel = strings.locDurationHoursMinutesCompact.format(1, 20),
            focusValueLabel = focusLabel,
        )
    }

    /**
     * The occurrence name, from the same builder. The window is spelled out: the block centres a 30-minute
     * occurrence on its due time, so a task due at 14:00 draws as 13:45 - 14:15.
     */
    private fun occurrenceLabel(task: Task): String =
        buildTimeBlockCompactLabel(
            dimensionLabel = task.lifeIntentionCategory,
            taskLabel = task.title,
            startLabel = "13:45",
            endLabel = "14:15",
            durationLabel = strings.locDurationMinutesCompact.format(30),
            focusValueLabel = formatCompactFocusValue(task.focusRequired, strings.locFocusValueCompact),
        )

    /** One visible life dimension; the colour is irrelevant here and only there because the row needs one. */
    private fun preferences(): AppPreferencesState =
        AppPreferencesState(
            dimensionPreferences =
                listOf(
                    DimensionPreference(
                        key = DIMENSION_ID,
                        label = DIMENSION_LABEL,
                        color = Color(0xFF4CAF50),
                        isVisible = true,
                    ),
                ),
        )

    private fun entry(
        id: String,
        startHour: Int,
        endHour: Int,
        endMinute: Int,
    ): TimeEntry {
        val start = DAY.atTime(startHour, 0)
        val end = DAY.atTime(endHour, endMinute)
        return TimeEntry(
            id = id,
            lifeIntentionCategory = DIMENSION_LABEL,
            taskId = TASK_ID,
            startedAt = start,
            endedAt = end,
            focusRating = 0.7,
            createdAt = start,
            updatedAt = end,
            dimensionId = DIMENSION_ID,
        )
    }

    private fun occurrence(
        taskId: String,
        hour: Int,
    ): TaskOccurrence =
        TaskOccurrence(
            id = OCCURRENCE_ID,
            taskId = taskId,
            // The ISO instant is what places the block on this day, so it carries the hour.
            occurrenceDate = "${DAY}T${hour.toString().padStart(2, '0')}:00:00",
            status = "completed",
        )

    private fun task(
        id: String,
        title: String,
    ): Task {
        val stamp = DAY.atTime(8, 0)
        return Task(
            id = id,
            title = title,
            dueDate = DAY.atTime(14, 0),
            createdAt = stamp,
            updatedAt = stamp,
            durationMinutes = 30,
            lifeIntentionCategory = DIMENSION_LABEL,
            dimensionId = DIMENSION_ID,
        )
    }

    private companion object {
        /** A fixed day, so the timeline's arithmetic and the expectations cannot drift with the clock. */
        val DAY: LocalDate = LocalDate.of(2026, 3, 15)

        /** 60dp an hour, the shared default: tall enough that a 80-minute block is not a sliver. */
        const val HOUR_HEIGHT_DP = 60f

        const val ENTRY_ID = "entry-1"
        const val TASK_ID = "task-1"
        const val OCCURRENCE_ID = "occurrence-1"
        const val MISSING_TASK_ID = "task-deleted"

        const val TASK_TITLE = "Morning Run"
        const val DIMENSION_ID = "dim_health_wellness"
        const val DIMENSION_LABEL = "Health & Wellness"
        const val START_LABEL = "09:00"
    }
}
