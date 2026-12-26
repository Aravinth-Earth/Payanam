//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import io.payanam.core.ui.components.TestTags
import io.payanam.core.ui.navigation.PayanamTab
import io.payanam.core.ui.text.formatArgs
import io.payanam.domain.model.DimensionTaxonomyCatalog
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.math.abs

/**
 * Desktop habits impact-view journey driven only through UI taps: two habits
 * with different dimensions and past checkmark histories, toggle, L3-delta
 * sort, then a dimension filter. Three frames record each distinct state;
 * the composable is never called directly.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopHabitsImpactViewTest : DesktopAppJourneyHarness() {
    @Test
    fun `the habits impact view is toggled, sorted and dimension filtered`() =
        runAtTheAppWindowSize {
            installProductionFixtureLayer()
            mountShell(configuredState(), isLandingReady = true, preferences = loadedPreferences())

            // The production fixture seeds dimensions but no habits, so the two subjects are created
            // through Add Task in different dimensions and given different past days through the
            // checkmark panel - all through the UI a user drives.
            createHabit(HABIT_A)
            createHabit(HABIT_B, dimensionLabel = strings.locDimensionNameMentalHealth)

            val today = LocalDate.now()
            markYesterdayMissed(HABIT_A)
            markCompleted(HABIT_B, today.minusDays(2), daysAgo = 2)
            markYesterdayMissed(HABIT_B)

            onAllNodesWithText(PayanamTab.Habits.title(strings)).onFirst().performClick()
            waitForIdle()
            awaitNodeWithText(HABIT_A)
            awaitNodeWithText(HABIT_B)
            // Default SCORE_HIGH_LOW ranks B (0.5 running average) above A (0.0).
            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) { topOf(HABIT_B) < topOf(HABIT_A) }
            check(topOf(HABIT_B) < topOf(HABIT_A)) {
                "expected B above A under the default score sort before enabling the impact view"
            }

            // Impact view: both habits, no filter yet, default L1 delta level.
            onNodeWithTag(IMPACT_TOGGLE_TAG).performClick()
            awaitNodeWithText(strings.locImpact)
            awaitNodeWithText(HABIT_A)
            awaitNodeWithText(HABIT_B)
            frameOrFail("00-impact-default", "the impact list with both habits and no filter", copy = strings.locImpact)
            check(topOf(HABIT_B) < topOf(HABIT_A)) {
                "expected the default impact view to list B above A before sorting"
            }

            // Sort: the L3 branch of the habits sort menu. Physical Health's 0.9 weight outranks
            // B's 0.6-weighted Mental Health, so the order swaps.
            onNodeWithContentDescription(strings.locSortHabits).performClick()
            val sortTag = TestTags.Habits.sortOption("IMPACT_L3_DESC")
            awaitNodeWithTag(sortTag)
            onNodeWithTag(sortTag).performClick()
            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
                onAllNodesWithTag(sortTag).fetchSemanticsNodes().isEmpty()
            }
            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) { topOf(HABIT_A) < topOf(HABIT_B) }
            awaitNodeWithText(strings.locImpact)
            check(topOf(HABIT_A) < topOf(HABIT_B)) {
                "expected the L3 impact sort to put A above B"
            }
            frameOrFail(
                "01-impact-sorted",
                "the impact list after sorting by the L3 delta",
                copy = strings.locImpact,
            )

            // Dimension filter: select Mental Health, narrowing the list to B. Dimension rows are
            // multi-toggles and leave the menu open, so dismiss it by tapping the impact banner
            // outside the popup - a still-open popup owns a second root that frame() cannot capture.
            onNodeWithContentDescription(strings.locFilterHabits).performClick()
            val dimensionTag = DIMENSION_FILTER_TAG_PREFIX + DimensionTaxonomyCatalog.MENTAL_HEALTH.id
            awaitNodeWithTag(dimensionTag)
            onNodeWithTag(dimensionTag).performClick()
            onAllNodesWithText(strings.locImpact).onFirst().performClick()
            waitForIdle()
            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
                onAllNodesWithTag(dimensionTag).fetchSemanticsNodes().isEmpty()
            }
            val filteredCount = strings.locHabitsCountFiltered.formatArgs(1, 2)
            awaitNodeWithText(filteredCount)
            awaitNodeGone(HABIT_A)
            awaitNodeWithText(HABIT_B)
            check(onAllNodesWithText(HABIT_A).fetchSemanticsNodes().isEmpty()) {
                "the Mental Health dimension filter did not remove the Physical Health habit '$HABIT_A'"
            }
            check(onAllNodesWithText(HABIT_B).fetchSemanticsNodes().isNotEmpty()) {
                "the Mental Health dimension filter removed its own habit '$HABIT_B'"
            }
            frameOrFail(
                "02-impact-dimension-filter",
                "the impact list after selecting the Mental Health dimension",
                copy = filteredCount,
            )
        }

    @Test
    fun `the habits impact view renders in the dark theme with full screen chrome`() =
        runAtTheAppWindowSize {
            installProductionFixtureLayer()
            mountShell(
                configuredState(),
                isLandingReady = true,
                preferences = loadedPreferences(),
                darkTheme = true,
            )

            // Two daily habits in two dimensions, one with a missed day and one completed, so the
            // dark impact rows carry real L1/L3 deltas rather than an empty list.
            createHabit(HABIT_A)
            createHabit(HABIT_B, dimensionLabel = strings.locDimensionNameMentalHealth)
            markYesterdayMissed(HABIT_A)
            markCompleted(HABIT_B, LocalDate.now().minusDays(2), daysAgo = 2)

            onAllNodesWithText(PayanamTab.Habits.title(strings)).onFirst().performClick()
            waitForIdle()
            awaitNodeWithText(HABIT_A)
            awaitNodeWithText(HABIT_B)

            // Impact view in the dark theme: top app bar, metric strip, filters and bottom bar are
            // all part of the captured root, so one frame records the full chrome.
            onNodeWithTag(IMPACT_TOGGLE_TAG).performClick()
            awaitNodeWithText(strings.locImpact)
            awaitNodeWithText(HABIT_A)
            awaitNodeWithText(HABIT_B)
            frameOrFail(
                "10-impact-dark-default",
                "the impact list in the dark theme",
                copy = strings.locImpact,
            )

            onNodeWithContentDescription(strings.locSortHabits).performClick()
            val sortTag = TestTags.Habits.sortOption("IMPACT_L3_DESC")
            awaitNodeWithTag(sortTag)
            onNodeWithTag(sortTag).performClick()
            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
                onAllNodesWithTag(sortTag).fetchSemanticsNodes().isEmpty()
            }
            waitForIdle()
            awaitNodeWithText(strings.locImpact)
            frameOrFail(
                "11-impact-dark-sorted",
                "the impact list in the dark theme after sorting by the L3 delta",
                copy = strings.locImpact,
            )
        }

    /** Creates a daily habit through the Add Task screen, the way the habits CRUD journey does. */
    private fun DesktopComposeUiTest.createHabit(
        title: String,
        dimensionLabel: String? = null,
    ) {
        onAllNodesWithText(PayanamTab.Habits.title(strings)).onFirst().performClick()
        waitForIdle()
        onNodeWithContentDescription(strings.locAddHabit).performClick()
        awaitNodeWithText(strings.locSaveTask)
        onAllNodes(hasSetTextAction()).onFirst().performTextInput(title)
        onAllNodesWithText(strings.locRecurring).onFirst().performClick()
        waitForIdle()
        if (exists(strings.locPreset)) onAllNodesWithText(strings.locPreset).onFirst().performClick()
        if (exists(strings.locDaily)) onAllNodesWithText(strings.locDaily).onFirst().performClick()
        if (exists(strings.locOk)) onAllNodesWithText(strings.locOk).onFirst().performClick()
        if (dimensionLabel != null) {
            val initialDimension = strings.locDimensionNamePhysicalHealth
            onAllNodesWithText(initialDimension).onFirst().performScrollTo().performClick()
            awaitNodeWithText(dimensionLabel)
            onAllNodesWithText(dimensionLabel).onFirst().performClick()
            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
                onAllNodesWithText(initialDimension).fetchSemanticsNodes().isEmpty()
            }
            waitForIdle()
        }
        onAllNodesWithText(strings.locSaveTask).onFirst().performScrollTo().performClick()
        awaitNodeWithText(title)
    }

    /** Marks [daysAgo] completed through the checkmark canvas and its completion dialog. */
    private fun DesktopComposeUiTest.markCompleted(
        title: String,
        date: LocalDate,
        daysAgo: Int,
    ) {
        tapCheckmarkOn(title, daysAgo)
        awaitNodeWithText(strings.locMarkDone)
        val confirm = hasText(strings.locMarkDone) and hasClickAction()
        waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
            onAllNodes(confirm).fetchSemanticsNodes().isNotEmpty()
        }
        onAllNodes(confirm).onFirst().performClick()
        awaitNodeGone(strings.locMarkDone)
        awaitCheckmarkStatus(title, date, strings.locCompleted)
    }

    /** Marks yesterday missed: complete it via the dialog, then cycle completed→missed on the same cell. */
    private fun DesktopComposeUiTest.markYesterdayMissed(title: String) {
        val yesterday = LocalDate.now().minusDays(1)
        markCompleted(title, yesterday, daysAgo = 1)
        tapCheckmarkOn(title, daysAgo = 1)
        awaitCheckmarkStatus(title, yesterday, strings.locMissed)
    }

    /**
     * Taps the [daysAgo] cell on [title]'s checkmark canvas at its real pixel position.
     *
     * The canvas draws 28dp cells with 3dp spacing newest-on-the-right; the child semantics cells
     * omit that spacing, so their centres drift for the older days. The target panel is matched to
     * the habit's title row rather than list order, which is unspecified while both L1 scores tie.
     */
    private fun DesktopComposeUiTest.tapCheckmarkOn(title: String, daysAgo: Int) {
        waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
            onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        val titleY =
            onAllNodesWithText(title, useUnmergedTree = true)
                .onFirst()
                .fetchSemanticsNode()
                .boundsInRoot
                .center
                .y
        val panels = onAllNodesWithTag(CHECKMARK_PANEL_TAG, useUnmergedTree = true).fetchSemanticsNodes()
        val targetIndex =
            panels.indices.minByOrNull { index -> abs(panels[index].boundsInRoot.center.y - titleY) }
                ?: error("no checkmark panel found for '$title'")
        val panel = panels[targetIndex]
        check(abs(panel.boundsInRoot.center.y - titleY) < 24f) {
            "the nearest checkmark panel is not on the row of '$title' (titleY=$titleY, panelY=${panel.boundsInRoot.center.y})"
        }
        // Newest cell centre is 14dp (half a 28dp cell) from the canvas right edge; each earlier day
        // adds one 31dp stride. The harness runs the surface at density 1 (px == dp).
        val offsetFromRightPx = 14f + daysAgo * 31f
        onAllNodesWithTag(CHECKMARK_PANEL_TAG, useUnmergedTree = true)[targetIndex]
            .performTouchInput {
                down(Offset(width - offsetFromRightPx, height / 2f))
                up()
            }
    }

    /** Waits for [title]'s cell on [date] to announce [status] in the unmerged accessibility tree. */
    private fun DesktopComposeUiTest.awaitCheckmarkStatus(
        title: String,
        date: LocalDate,
        status: String,
    ) {
        val description = "$title, $date, $status"
        waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
            onAllNodesWithContentDescription(description, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    /** The vertical position of the first node carrying [label] - what "above" is measured from. */
    private fun DesktopComposeUiTest.topOf(label: String): Float =
        onAllNodesWithText(label, useUnmergedTree = true)
            .onFirst()
            .fetchSemanticsNode()
            .boundsInRoot
            .top

    /** Records a frame and fails outright if the PNG or its asserted copy did not land. */
    private fun DesktopComposeUiTest.frameOrFail(
        name: String,
        screen: String,
        copy: String,
    ) {
        waitForIdle()
        frame(name, screen, copy)
        val image = File(runDirectory, "$name.png")
        val imageNote = File(runDirectory, "$name.image.txt").readText()
        val report = File(runDirectory, "$name.txt").readText()
        check(imageNote.startsWith("captured ") && image.isFile && image.length() > 0L) {
            "$name was not captured: $imageNote"
        }
        check(report.contains("asserted copy found: true")) {
            "$name did not show its asserted copy '$copy': $report"
        }
    }

    private fun DesktopComposeUiTest.exists(label: String): Boolean =
        onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        const val HABIT_A = "Impact Alpha Stretch"
        const val HABIT_B = "Impact Beta Walk"
        const val IMPACT_TOGGLE_TAG = "habits.impact_toggle"
        const val DIMENSION_FILTER_TAG_PREFIX = "habits.dim_filter_"
        const val CHECKMARK_PANEL_TAG = "habit_checkmark_panel"
        const val UI_STATE_TIMEOUT_MS = 10_000L
    }
}
