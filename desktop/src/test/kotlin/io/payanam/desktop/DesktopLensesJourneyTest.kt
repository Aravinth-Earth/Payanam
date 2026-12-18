//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.payanam.core.ui.navigation.PayanamTab
import io.payanam.core.ui.time.EDIT_TIME_ENTRY_CONFIRM_BUTTON_TAG
import org.junit.Test

/**
 * The desktop's Lenses journey, walked in-process the way Android's `LensesChartsTest` walks it on a
 * device: seed one tracked time entry through the real UI, open Lenses, and see the Time module's overview
 * card reach the real encrypted database; the habit-score matrix trigger is checked when its module is on.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopLensesJourneyTest : DesktopAppJourneyHarness() {
    @Test
    fun `the Lenses screen renders its sections over a seeded time entry`() =
        runAtTheAppWindowSize {
            installProductionFixtureLayer()
            mountShell(configuredState(), isLandingReady = true, preferences = loadedPreferences())

            // ---- SEED: one manual time entry, so the Time module has a data point --------------
            onAllNodesWithText(PayanamTab.Time.title(strings)).onFirst().performClick()
            waitForIdle()
            awaitNodeWithContentDescription(strings.locStartTracking)
            frame("00-time-empty", "the Time screen before the entry is seeded", copy = strings.locStartTracking)

            onNodeWithContentDescription(strings.locStartTracking).performClick()
            awaitNodeWithText(strings.locLogEarlier)
            onAllNodesWithText(strings.locLogEarlier).onFirst().performClick()
            awaitNodeWithTag(EDIT_TIME_ENTRY_CONFIRM_BUTTON_TAG)
            onAllNodesWithTag(EDIT_TIME_ENTRY_CONFIRM_BUTTON_TAG).onFirst().performClick()

            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
                onAllNodesWithTag(EDIT_TIME_ENTRY_CONFIRM_BUTTON_TAG).fetchSemanticsNodes().isEmpty()
            }
            awaitContentDescriptionContaining(FIRST_DIMENSION)
            frame("01-time-entry-seeded", "the timeline carrying the seeded entry", copy = FIRST_DIMENSION)

            // ---- LENSES ------------------------------------------------------------------------
            onAllNodesWithText(PayanamTab.Lenses.title(strings)).onFirst().performClick()
            waitForIdle()

            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
                onAllNodesWithTag(LENSES_TIME_OVERVIEW_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            onAllNodesWithTag(LENSES_TIME_OVERVIEW_TAG).onFirst().performScrollTo()
            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
                onAllNodesWithText(strings.locLensTimeOverviewByDay).fetchSemanticsNodes().isNotEmpty()
            }
            awaitNodeWithText(strings.locLensTimeOverviewByDay)
            waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
                onAllNodesWithText(FIRST_DIMENSION).fetchSemanticsNodes().isNotEmpty()
            }
            frame(
                "02-lenses-time-overview",
                "the Time module's overview card with the seeded dimension row",
                copy = strings.locLensTimeOverviewByDay,
            )

            // ---- The habit-score matrix: present only when the Habits chart module is on ----------
            val metricTriggerPrefix = strings.locLensMetricLabel.substringBefore('%').trim()
            if (onAllNodesWithTag(LENSES_MATRIX_ROW_TAG).fetchSemanticsNodes().isNotEmpty()) {
                val expandButtons = onAllNodesWithText(strings.settingsActionExpand).fetchSemanticsNodes()
                if (expandButtons.isNotEmpty()) {
                    onAllNodesWithText(strings.settingsActionExpand).onFirst().performClick()
                    waitForIdle()
                }
                onAllNodesWithText(metricTriggerPrefix, substring = true).onFirst().performScrollTo()
                waitUntil(timeoutMillis = UI_STATE_TIMEOUT_MS) {
                    onAllNodesWithText(metricTriggerPrefix, substring = true).fetchSemanticsNodes().isNotEmpty()
                }
                frame("03-lenses-matrix-trigger", "the habit-score matrix's metric dropdown trigger", copy = metricTriggerPrefix)
            } else {
                frame(
                    "03-lenses-matrix-absent",
                    "the Lenses screen without the habit-score matrix (the Habits chart module is off by default)",
                    copy = "lenses_matrix_row absent - the Habits chart module is off by default",
                )
            }
        }

    private companion object {
        /** How long a UI state produced by a real database write may take to appear. */
        private const val UI_STATE_TIMEOUT_MS = 10_000L

        /** The first visible dimension, by the shared catalog's sort order: the add modal's default. */
        const val FIRST_DIMENSION = "Physical Health"

        /** The overview section root tag, mirrored from the section that renders it. */
        const val LENSES_TIME_OVERVIEW_TAG = "lenses_time_overview"

        /** The habit-score matrix row's testTag, mirrored from the section that renders it. */
        const val LENSES_MATRIX_ROW_TAG = "lenses_matrix_row"
    }
}
