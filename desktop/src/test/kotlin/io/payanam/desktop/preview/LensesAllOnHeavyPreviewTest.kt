//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.desktop.preview

import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.payanam.core.ui.navigation.PayanamTab
import io.payanam.desktop.DesktopAppJourneyHarness
import io.payanam.domain.model.DimensionTaxonomyCatalog
import org.junit.Test
import java.sql.Connection
import java.time.LocalDate

/**
 * A visual snapshot of the Lenses tab with every insights toggle on and a heavy fixture.
 * Test-only: frames are written into the harness run directory beside the journey frames.
 */
@OptIn(ExperimentalTestApi::class)
class LensesAllOnHeavyPreviewTest : DesktopAppJourneyHarness() {
    @Test
    fun `the Lenses tab renders every chart over a heavy fixture`() =
        runAtTheAppWindowSize {
            installProductionFixtureLayer()
            session.withSerializedAccess { connection -> seedHeavyData(connection) }

            val prefs =
                loadedPreferences().copy(
                    chartTimeModuleEnabled = true,
                    chartTimeOverallSnapshotEnabled = true,
                    chartTaskModuleEnabled = true,
                    chartHabitModuleEnabled = true,
                    chartJournalModuleEnabled = true,
                    chartNoteModuleEnabled = true,
                )

            mountShell(configuredState(), isLandingReady = true, preferences = prefs)
            onAllNodesWithText(PayanamTab.Lenses.title(strings)).onFirst().performClick()
            waitForIdle()

            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
                onAllNodesWithTag(TIME_OVERVIEW_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            capture(this, "00-lenses-top", strings.locLenses, "the Lenses tab at the top, before any scroll", scroll = false)
            capture(this, "01-overall-snapshot", strings.locLensOverallSnapshot, "the overall snapshot card")

            scrollToTag(this, TIME_OVERVIEW_TAG)
            frame("02-time-overview-top", "the top of the Time module's overview card", copy = strings.locLensTimeOverviewByDay)
            scrollToText(this, strings.locLensTimeOverviewByDay)
            frame("03-time-overview-bars", "the by-day stacked column chart", copy = strings.locLensTimeOverviewByDay)

            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
                onAllNodesWithTag(TIME_OVERVIEW_ROW_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            scrollToTag(this, TIME_OVERVIEW_ROW_TAG)
            frame("04-time-overview-ranked-list", "the ranked time list", copy = strings.locLensTimeOverviewByDay)

            onAllNodesWithTag(TIME_OVERVIEW_ROW_TAG).onFirst().performClick()
            waitForIdle()
            runCatching {
                waitUntil(timeoutMillis = 2_000L) {
                    onAllNodesWithText(strings.locLensTimeScoreRankLabel).fetchSemanticsNodes().isNotEmpty()
                }
            }
            scrollToTag(this, TIME_OVERVIEW_ROW_TAG)
            frame("05-time-overview-expanded-row", "a ranked row expanded with its detail cells", copy = strings.locLensTimeOverviewByDay)

            runCatching {
                onAllNodesWithText(strings.locLensTimeOverviewByTimeOfDay).onFirst().performScrollTo()
                onAllNodesWithText(strings.locLensTimeOverviewByTimeOfDay).onFirst().performClick()
                waitForIdle()
            }
            scrollToTag(this, TIME_OVERVIEW_TAG)
            frame("06-time-overview-time-of-day", "the Time card in by-time-of-day mode", copy = strings.locLensTimeOverviewByTimeOfDay)

            capture(this, "12-task-module", strings.settingsDatabaseTasks, "the task module card title")
            runCatching {
                onAllNodesWithText(strings.settingsActionExpand).onFirst().performClick()
                waitForIdle()
            }
            capture(this, "12-task-module-expanded", strings.locLensGroupByDimension, "the expanded task module's by-dimension section")
            val habitsMatrixReady = {
                onAllNodesWithText(strings.locDimension).fetchSemanticsNodes().isNotEmpty() ||
                    onAllNodesWithText(strings.locLensRadarTitle).fetchSemanticsNodes().isNotEmpty()
            }
            val habitsOpened =
                runCatching {
                    val habitsExpand = onAllNodesWithText(strings.settingsActionExpand)[1]
                    habitsExpand.performScrollTo()
                    habitsExpand.performClick()
                    waitForIdle()
                    waitUntil(timeoutMillis = 2_000L) { habitsMatrixReady() }
                }.isSuccess
            if (!habitsOpened && !habitsMatrixReady()) {
                runCatching {
                    onAllNodesWithText(strings.settingsActionCollapse).onFirst().performScrollTo()
                    onAllNodesWithText(strings.settingsActionCollapse).onFirst().performClick()
                    waitForIdle()
                    val habitsExpand = onAllNodesWithText(strings.settingsActionExpand)[2]
                    habitsExpand.performScrollTo()
                    habitsExpand.performClick()
                    waitForIdle()
                    waitUntil(timeoutMillis = 2_000L) { habitsMatrixReady() }
                }
            }
            capture(this, "13-habit-module", strings.locHabits, "the habit module card title")
            capture(this, "13-habit-module-expanded", strings.locDimension, "the expanded habit module's score matrix")
            capture(this, "13b-habit-radar", strings.locLensRadarTitle, "the habit module's dimension radar")
            capture(this, "14-journal-notes", strings.locJournalNotes, "the journal and notes module card titles")
        }

    /** Scrolls an anchor into view when it composed, then records the frame at that scroll position. */
    private fun capture(
        ui: DesktopComposeUiTest,
        name: String,
        anchor: String,
        screen: String,
        scroll: Boolean = true,
    ) {
        if (scroll) {
            scrollToText(ui, anchor)
        }
        ui.frame(name, screen, copy = anchor)
    }

    private fun scrollToText(
        ui: DesktopComposeUiTest,
        text: String,
    ) {
        val matches = ui.onAllNodesWithText(text)
        if (matches.fetchSemanticsNodes().isNotEmpty()) {
            runCatching { matches.onFirst().performScrollTo() }
            ui.waitForIdle()
        }
    }

    private fun scrollToTag(
        ui: DesktopComposeUiTest,
        tag: String,
    ) {
        val matches = ui.onAllNodesWithTag(tag)
        if (matches.fetchSemanticsNodes().isNotEmpty()) {
            runCatching { matches.onFirst().performScrollTo() }
            ui.waitForIdle()
        }
    }

    private fun seedHeavyData(connection: Connection) {
        val today = LocalDate.now()
        val days = (0 until DAY_COUNT).map { today.minusDays((DAY_COUNT - 1 - it).toLong()) }
        val stamp = "${days.first()}T00:00:00"
        val dimensionIds = DimensionTaxonomyCatalog.entries.map { it.id } + (1..EXTRA_DIMENSIONS).map { "custom-dim-$it" }
        val habitIds = (0 until HABIT_COUNT).map { "heavy-habit-$it" }

        connection
            .prepareStatement(
                """
                INSERT INTO life_dimensions
                    (id, `key`, label, description, color, icon, sortOrder, isActive, weight, createdAt, updatedAt)
                VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, '$stamp', '$stamp')
                """.trimIndent(),
            ).use { statement ->
                (1..EXTRA_DIMENSIONS).forEach { index ->
                    statement.setString(1, "custom-dim-$index")
                    statement.setString(2, "custom_$index")
                    statement.setString(3, "Custom Dimension $index")
                    statement.setString(4, "Heavy fixture dimension $index")
                    statement.setString(5, "#78909c")
                    statement.setString(6, "category")
                    statement.setInt(7, DimensionTaxonomyCatalog.entries.size + index - 1)
                    statement.setDouble(8, 1.0)
                    statement.addBatch()
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO tasks
                    (id, title, status, createdAt, updatedAt, recurrenceEnabled, recurrenceRule,
                     durationMinutes, impactLevel, goalAlignment, energyLevel, controlLevel,
                     lifeIntentionCategory, dimension_id, day_key, dayBoundaryHour)
                VALUES (?, ?, 'pending', '$stamp', '$stamp', 1, '1/1', 30,
                        'medium', 'low', 'medium', 'high', 'health', ?, NULL, 0)
                """.trimIndent(),
            ).use { statement ->
                habitIds.forEachIndexed { index, habitId ->
                    statement.setString(1, habitId)
                    statement.setString(2, "Heavy habit $index")
                    statement.setString(3, dimensionIds[index % dimensionIds.size])
                    statement.addBatch()
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO tasks
                    (id, title, status, createdAt, updatedAt, recurrenceEnabled, durationMinutes,
                     impactLevel, goalAlignment, energyLevel, controlLevel, lifeIntentionCategory,
                     dimension_id, day_key, dayBoundaryHour)
                VALUES (?, ?, ?, '$stamp', '$stamp', 0, 45,
                        'medium', 'low', 'medium', 'high', 'health', ?, ?, 0)
                """.trimIndent(),
            ).use { statement ->
                repeat(REGULAR_TASK_COUNT) { index ->
                    val day = days[index % days.size]
                    statement.setString(1, "heavy-task-$index")
                    statement.setString(2, "Heavy task $index")
                    statement.setString(3, if (index % 3 == 0) "completed" else "pending")
                    statement.setString(4, dimensionIds[(index + 1) % dimensionIds.size])
                    statement.setString(5, day.toString())
                    statement.addBatch()
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO task_occurrences
                    (id, taskId, dueDate, completedAt, status, createdAt)
                VALUES (?, ?, ?, ?, 'completed', '$stamp')
                """.trimIndent(),
            ).use { statement ->
                habitIds.forEachIndexed { habitIndex, habitId ->
                    days.forEachIndexed { dayIndex, day ->
                        statement.setString(1, "heavy-occ-h-$habitIndex-$dayIndex")
                        statement.setString(2, habitId)
                        statement.setString(3, day.toString())
                        statement.setString(4, "${day}T08:00:00")
                        statement.addBatch()
                    }
                }
                repeat(REGULAR_TASK_COUNT) { taskIndex ->
                    val day = days[taskIndex % days.size]
                    statement.setString(1, "heavy-occ-t-$taskIndex")
                    statement.setString(2, "heavy-task-$taskIndex")
                    statement.setString(3, day.toString())
                    statement.setString(4, "${day}T10:00:00")
                    statement.addBatch()
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO habit_metrics
                    (habitId, dayKey, score, runningAvg, progress, streakPos, streakNet, posContinue)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { statement ->
                habitIds.forEachIndexed { habitIndex, habitId ->
                    days.forEachIndexed { dayIndex, day ->
                        val score = 0.5 + ((habitIndex + dayIndex) % 5) * 0.1
                        statement.setString(1, habitId)
                        statement.setString(2, day.toString())
                        statement.setDouble(3, score)
                        statement.setDouble(4, score)
                        statement.setDouble(5, ((dayIndex % 5) - 2) * 0.05)
                        statement.setInt(6, dayIndex)
                        statement.setInt(7, dayIndex)
                        statement.setInt(8, 1)
                        statement.addBatch()
                    }
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO dimension_metrics
                    (dimensionId, dayKey, score, runningAvg, progress, streakPos, streakNet, posContinue)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { statement ->
                dimensionIds.forEachIndexed { dimensionIndex, dimensionId ->
                    days.forEachIndexed { dayIndex, day ->
                        val score = 0.4 + ((dimensionIndex + dayIndex) % 6) * 0.1
                        statement.setString(1, dimensionId)
                        statement.setString(2, day.toString())
                        statement.setDouble(3, score)
                        statement.setDouble(4, score)
                        statement.setDouble(5, ((dayIndex % 4) - 2) * 0.1)
                        statement.setInt(6, dayIndex)
                        statement.setInt(7, dayIndex)
                        statement.setInt(8, 1)
                        statement.addBatch()
                    }
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO day_metrics
                    (dayKey, dayScore, runningAvg, progress, streakPos, streakNet, posContinue)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { statement ->
                days.forEachIndexed { dayIndex, day ->
                    statement.setString(1, day.toString())
                    statement.setDouble(2, 0.5 + (dayIndex % 5) * 0.1)
                    statement.setDouble(3, 0.5 + (dayIndex % 5) * 0.1)
                    statement.setDouble(4, ((dayIndex % 4) - 2) * 0.1)
                    statement.setInt(5, dayIndex)
                    statement.setInt(6, dayIndex)
                    statement.setInt(7, 1)
                    statement.addBatch()
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO time_entries
                    (id, lifeIntentionCategory, dimension_id, day_key, taskId, startedAt, endedAt,
                     focusRating, createdAt, updatedAt)
                VALUES (?, 'health', ?, ?, NULL, ?, ?, ?, '$stamp', '$stamp')
                """.trimIndent(),
            ).use { statement ->
                days.forEachIndexed { dayIndex, day ->
                    repeat(TIME_ENTRIES_PER_DAY) { slot ->
                        val hour = 8 + slot
                        statement.setString(1, "heavy-time-$dayIndex-$slot")
                        statement.setString(2, dimensionIds[(dayIndex + slot) % dimensionIds.size])
                        statement.setString(3, day.toString())
                        statement.setString(4, "${day}T${hour.toString().padStart(2, '0')}:00:00")
                        statement.setString(5, "${day}T${hour.toString().padStart(2, '0')}:45:00")
                        statement.setDouble(6, 0.5 + slot * 0.08)
                        statement.addBatch()
                    }
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO daily_insights
                    (id, day_key, module, dimension_id, planned_minutes, actual_minutes,
                     focused_minutes, completed_count, total_count, summary_json, generated_at)
                VALUES (?, ?, ?, NULL, ?, ?, ?, ?, ?, NULL, '$stamp')
                """.trimIndent(),
            ).use { statement ->
                days.forEachIndexed { dayIndex, day ->
                    listOf("time", "task", "habit").forEachIndexed { moduleIndex, module ->
                        statement.setString(1, "heavy-insight-$dayIndex-$moduleIndex")
                        statement.setString(2, day.toString())
                        statement.setString(3, module)
                        statement.setInt(4, 90 + dayIndex + moduleIndex * 10)
                        statement.setInt(5, 70 + dayIndex + moduleIndex * 5)
                        statement.setInt(6, 50 + dayIndex)
                        statement.setInt(7, 3 + (dayIndex % 4))
                        statement.setInt(8, 5 + (dayIndex % 3))
                        statement.addBatch()
                    }
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO lens_reflections
                    (id, day_key, dimension_id, reflection_type, title, description, gap_minutes,
                     related_entity_id, is_addressed, user_note, created_at)
                VALUES (?, ?, ?, 'gap', ?, ?, ?, NULL, ?, NULL, '$stamp')
                """.trimIndent(),
            ).use { statement ->
                days.forEachIndexed { dayIndex, day ->
                    statement.setString(1, "heavy-reflection-$dayIndex")
                    statement.setString(2, day.toString())
                    statement.setString(3, dimensionIds[dayIndex % dimensionIds.size])
                    statement.setString(4, "Heavy reflection $dayIndex")
                    statement.setString(5, "A heavy fixture reflection")
                    statement.setInt(6, 10 + dayIndex)
                    statement.setInt(7, if (dayIndex % 2 == 0) 1 else 0)
                    statement.addBatch()
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO day_journal_entries (id, entryDate, createdAt, updatedAt)
                VALUES (?, ?, '$stamp', '$stamp')
                """.trimIndent(),
            ).use { statement ->
                days.forEachIndexed { index, day ->
                    statement.setString(1, "heavy-journal-$index")
                    statement.setString(2, day.toString())
                    statement.addBatch()
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO day_journal_responses
                    (id, entryId, scope, dimensionKey, dimension_id, promptKey, responseText, createdAt, updatedAt)
                VALUES (?, ?, 'day', ?, ?, 'reflection', ?, '$stamp', '$stamp')
                """.trimIndent(),
            ).use { statement ->
                days.forEachIndexed { dayIndex, day ->
                    statement.setString(1, "heavy-response-$dayIndex")
                    statement.setString(2, "heavy-journal-$dayIndex")
                    statement.setString(3, "custom_${(dayIndex % EXTRA_DIMENSIONS) + 1}")
                    statement.setString(4, dimensionIds[dayIndex % dimensionIds.size])
                    statement.setString(5, "Heavy journal response for $day")
                    statement.addBatch()
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO notes
                    (id, title, details, lifeIntentionCategory, dimension_id, day_key, createdAt, updatedAt)
                VALUES (?, ?, ?, 'health', ?, ?, '$stamp', '$stamp')
                """.trimIndent(),
            ).use { statement ->
                repeat(NOTE_COUNT) { index ->
                    val day = days[index % days.size]
                    statement.setString(1, "heavy-note-$index")
                    statement.setString(2, "Heavy note $index")
                    statement.setString(3, "A heavy fixture note")
                    statement.setString(4, dimensionIds[index % dimensionIds.size])
                    statement.setString(5, day.toString())
                    statement.addBatch()
                }
                statement.executeBatch()
            }

        connection
            .prepareStatement(
                """
                INSERT INTO journal_notes
                    (id, title, details, lifeIntentionCategory, dimension_id, day_key, created_at, updated_at)
                VALUES (?, ?, ?, 'health', ?, ?, '$stamp', '$stamp')
                """.trimIndent(),
            ).use { statement ->
                repeat(NOTE_COUNT) { index ->
                    val day = days[index % days.size]
                    statement.setString(1, "heavy-journal-note-$index")
                    statement.setString(2, "Heavy journal note $index")
                    statement.setString(3, "A heavy fixture journal note")
                    statement.setString(4, dimensionIds[(index + 1) % dimensionIds.size])
                    statement.setString(5, day.toString())
                    statement.addBatch()
                }
                statement.executeBatch()
            }
    }

    private companion object {
        const val UI_STATE_TIMEOUT_MS = 10_000L
        const val TIME_OVERVIEW_TAG = "lenses_time_overview"
        const val TIME_OVERVIEW_ROW_TAG = "lenses_time_overview_row"
        const val EXTRA_DIMENSIONS = 11
        const val HABIT_COUNT = 70
        const val REGULAR_TASK_COUNT = 14
        const val DAY_COUNT = 14
        const val TIME_ENTRIES_PER_DAY = 5
        const val NOTE_COUNT = 10
    }
}
