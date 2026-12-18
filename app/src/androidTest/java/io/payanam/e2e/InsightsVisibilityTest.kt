//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.e2e

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.payanam.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The kept "Insights Charts Visibility" switches: every toggle flips, the Time module gates its
 * nested overview row, and the Time module switch changes what the Lenses screen shows.
 */
@RunWith(AndroidJUnit4::class)
class InsightsVisibilityTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val h = E2eHarness(rule, tag = "E2E-INSIGHTS")

    private val l: E2eLabels.Labels get() = h.labels

    @Before
    fun keepScreenAwake() {
        keepScreenOn(rule.activity)
    }

    @Test
    fun everyInsightsToggleBehaves() {
        FreshSetup(h).runIfNeeded()

        openChartsSection()

        BASE_SWITCHES.forEach { label ->
            val initial = h.isChecked(label)
            check(initial != null) {
                "'$label' is not a switch — the row is not exposed as one\n${h.diagnose(label)}"
            }
            h.setChecked(label, !initial!!)
            h.setChecked(label, initial)
            h.log("switch-ok=$label")
        }

        check(h.find(l.settingsInsightsTimeOverallSnapshotTitle)) {
            "the overview snapshot row is missing while the Time module is on"
        }
        h.setChecked(l.locTime, false)
        check(!h.find(l.settingsInsightsTimeOverallSnapshotTitle)) {
            "the overview snapshot row survived its module being switched off"
        }
        h.setChecked(l.locTime, true)
        check(h.find(l.settingsInsightsTimeOverallSnapshotTitle)) {
            "the overview snapshot row did not return when its module was switched back on"
        }
        h.log("time-module-nesting=ok")

        h.clickNav(l.lenses)
        rule.waitUntil(TEXT_WAIT_MS) { h.existsTag(LENSES_TIME_OVERVIEW_TAG) }
        check(h.existsTag(LENSES_TIME_OVERVIEW_TAG)) {
            "the Time module overview card is missing while its switch is on"
        }
        h.log("lenses-visible=1")

        openChartsSection()
        h.setChecked(l.locTime, false)
        h.clickNav(l.lenses)
        rule.waitUntil(TEXT_WAIT_MS) { h.dumpTexts().size > 5 }
        check(!h.existsTag(LENSES_TIME_OVERVIEW_TAG)) {
            "the Time module overview card survived its switch being turned off"
        }
        h.log("lenses-visible=0")

        openChartsSection()
        h.setChecked(l.locTime, true)
        h.clickNav(l.lenses)
        rule.waitUntil(TEXT_WAIT_MS) { h.existsTag(LENSES_TIME_OVERVIEW_TAG) }
        check(h.existsTag(LENSES_TIME_OVERVIEW_TAG)) {
            "the Time module overview card did not return when its switch was turned back on"
        }
        h.log("lenses-visible=1-again")

        h.log("insights=done")
    }

    /** Navigates to the switches, opening their card only if it is closed. */
    private fun openChartsSection() {
        h.clickNav(l.settings)
        h.assertVisible(l.settings)
        h.scrollTo(l.insightsChartsVisibility)
        if (!h.find(l.locJournalNotes)) {
            h.click(l.insightsChartsVisibility)
        }
        check(h.find(l.locJournalNotes)) { "the charts-visibility card did not open" }
    }

    private companion object {
        const val TEXT_WAIT_MS = 30_000L
        const val LENSES_TIME_OVERVIEW_TAG = "lenses_time_overview"
    }

    private val BASE_SWITCHES: List<String>
        get() =
            listOf(
                l.settingsInsightsTimeOverallSnapshotTitle,
                l.locTime,
                l.settingsDatabaseTasks,
                l.locHabits,
                l.locJournalNotes,
                l.settingsDatabaseNotes,
            )
}
