//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.time

import io.payanam.core.ui.preferences.AppPreferencesState
import io.payanam.core.ui.preferences.labelForDimension
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.text.UiStrings
import io.payanam.domain.model.Task
import io.payanam.domain.model.TaskOccurrence
import io.payanam.domain.model.TimeEntry
import io.payanam.shared.logging.AppLogger
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * What the time-block modal was opened for; each case carries only what the trigger already knows.
 */
sealed interface TimeBlockModalTarget {
    /** Editing an existing tracked entry; a null `endedAt` means it is still running. */
    data class ExistingEntry(
        val entry: TimeEntry,
    ) : TimeBlockModalTarget

    /** Creating a fresh entry in a window ending now (today) or at the end of [selectedDate]. */
    data class ManualCreate(
        val selectedDate: LocalDate,
    ) : TimeBlockModalTarget

    /** Creating an entry that fills a detected timeline gap. */
    data class GapCreate(
        val gapStart: LocalDateTime,
        val gapEnd: LocalDateTime,
    ) : TimeBlockModalTarget

    /** Logging time against a task, optionally a completed occurrence. */
    data class TaskBlock(
        val task: Task,
        val occurrence: TaskOccurrence?,
    ) : TimeBlockModalTarget
}

/** Which copy the time-block modal titles itself with. */
enum class TimeBlockModalTitle {
    EDIT_ENTRY,
    ADD_ENTRY,
    ASSIGN_TIME,
}

/**
 * The title for this kind, from the generated copy table; a `when`, so a renamed string key fails.
 */
fun TimeBlockModalTitle.label(strings: UiStrings): String =
    when (this) {
        TimeBlockModalTitle.EDIT_ENTRY -> strings.locEditTimeEntry
        TimeBlockModalTitle.ADD_ENTRY -> strings.locAddTimeEntry
        TimeBlockModalTitle.ASSIGN_TIME -> strings.locAssignTime
    }

/**
 * The form state the modal opens with for one launch - a snapshot, not live state. Nullability is
 * the contract: a null [initialTaskId] means no task attached, a null [initialEnd] an open-ended
 * block the dialog must not read as midnight, and null [initialFocusRating] / [initialFocusNote]
 * nothing stored to show. [initialDimensionId] and [initialDimensionLabel] are never null.
 */
data class TimeBlockModalInitialContext(
    val titleKind: TimeBlockModalTitle,
    val initialDimensionId: String,
    val initialDimensionLabel: String,
    val initialTaskId: String?,
    val initialStart: LocalDateTime,
    val initialEnd: LocalDateTime?,
    val initialFocusRating: Double?,
    val initialFocusNote: String?,
)

/**
 * Derives the modal's opening form state from the trigger that opened it. The per-case differences
 * are deliberate: [TimeBlockModalTarget.ExistingEntry] restores the entry verbatim (a running entry
 * arrives with a null [TimeBlockModalInitialContext.initialEnd]);
 * [TimeBlockModalTarget.ManualCreate] opens a window ending now on today's date, or at the end of
 * the selected date otherwise - start is the latest `endedAt` in [dateEntries] before that end,
 * otherwise one hour before it; [TimeBlockModalTarget.GapCreate] takes its window from the gap; and
 * [TimeBlockModalTarget.TaskBlock] derives a window backwards from completion (occurrence timing
 * when present, otherwise centred on the due time, 30 minutes by default).
 */
fun buildTimeBlockModalInitialContext(
    target: TimeBlockModalTarget,
    selectedDate: LocalDate,
    appPreferences: AppPreferencesState,
    fallbackDimensionId: String,
    fallbackDimensionLabel: String,
    dateEntries: List<TimeEntry> = emptyList(),
): TimeBlockModalInitialContext {
    val logger = AppLogger.current
    val context =
        when (target) {
            is TimeBlockModalTarget.ExistingEntry -> {
                val entryDimensionId = target.entry.dimensionId ?: fallbackDimensionId
                val entryDimensionLabel =
                    appPreferences.labelForDimension(
                        dimensionId = target.entry.dimensionId,
                        dimensionName = target.entry.lifeIntentionCategory,
                    )
                        ?: fallbackDimensionLabel
                TimeBlockModalInitialContext(
                    titleKind = TimeBlockModalTitle.EDIT_ENTRY,
                    initialDimensionId = entryDimensionId,
                    initialDimensionLabel = entryDimensionLabel,
                    initialTaskId = target.entry.taskId,
                    initialStart = target.entry.startedAt,
                    initialEnd = target.entry.endedAt,
                    initialFocusRating = target.entry.focusRating,
                    initialFocusNote = target.entry.focusNote,
                )
            }

            is TimeBlockModalTarget.ManualCreate -> {
                val now = LocalDateTime.now()
                val windowEnd =
                    if (target.selectedDate == now.toLocalDate()) {
                        now
                    } else {
                        target.selectedDate.atTime(LocalTime.MAX)
                    }
                // Ends at or after the window end are filtered out first, so a future end cannot hide a valid one.
                val latestFinishedEnd =
                    dateEntries
                        .mapNotNull { it.endedAt }
                        .filter { it.isBefore(windowEnd) }
                        .maxOrNull()
                val start = latestFinishedEnd ?: windowEnd.minusHours(1)
                TimeBlockModalInitialContext(
                    titleKind = TimeBlockModalTitle.ADD_ENTRY,
                    initialDimensionId = fallbackDimensionId,
                    initialDimensionLabel = fallbackDimensionLabel,
                    initialTaskId = null,
                    initialStart = start,
                    initialEnd = windowEnd,
                    initialFocusRating = null,
                    initialFocusNote = null,
                )
            }

            is TimeBlockModalTarget.GapCreate -> {
                TimeBlockModalInitialContext(
                    titleKind = TimeBlockModalTitle.ASSIGN_TIME,
                    initialDimensionId = fallbackDimensionId,
                    initialDimensionLabel = fallbackDimensionLabel,
                    initialTaskId = null,
                    initialStart = target.gapStart,
                    initialEnd = target.gapEnd,
                    initialFocusRating = null,
                    initialFocusNote = null,
                )
            }

            is TimeBlockModalTarget.TaskBlock -> {
                val taskDimensionId = target.task.dimensionId ?: fallbackDimensionId
                val taskDimensionLabel =
                    appPreferences.labelForDimension(
                        dimensionId = target.task.dimensionId,
                        dimensionName = target.task.lifeIntentionCategory,
                    )
                        ?: fallbackDimensionLabel
                val defaultDurationMinutes = target.task.durationMinutes.takeIf { it > 0 } ?: 30
                val completionEnd =
                    target.occurrence?.actualCompletedAt
                        ?: target.task.dueDate
                        ?: LocalDateTime.of(selectedDate, LocalTime.of(12, 0))
                val completionDuration =
                    target.occurrence
                        ?.actualDurationMinutes
                        ?.takeIf { it > 0 }
                        ?: defaultDurationMinutes
                val start =
                    if (target.occurrence != null) {
                        completionEnd.minusMinutes(completionDuration.toLong())
                    } else {
                        completionEnd.minusMinutes((defaultDurationMinutes / 2).toLong())
                    }
                val end =
                    if (target.occurrence != null) {
                        completionEnd
                    } else {
                        start.plusMinutes(defaultDurationMinutes.toLong())
                    }
                TimeBlockModalInitialContext(
                    titleKind = TimeBlockModalTitle.EDIT_ENTRY,
                    initialDimensionId = taskDimensionId,
                    initialDimensionLabel = taskDimensionLabel,
                    initialTaskId = target.task.id,
                    initialStart = start,
                    initialEnd = end,
                    initialFocusRating = target.task.focusRequired,
                    initialFocusNote = null,
                )
            }
        }
    logger.d(
        "TimeScreenModalContext.buildTimeBlockModalInitialContext",
        "Built modal context",
        mapOf(
            "target" to target::class.simpleName.orEmpty(),
            "titleKind" to context.titleKind.toString(),
            "hasTaskId" to (context.initialTaskId != null).toString(),
        ),
    )
    return context
}
