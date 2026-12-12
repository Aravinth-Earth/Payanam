//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.time

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The list the unified start sheet opens on, tested on the JVM: due habits win, tasks otherwise.
 */
class TimeStartSheetModeTest {
    @Test
    /** Lands on habits when at least one habit is due today. */
    fun initialStartSheetMode_returns_HABIT_when_a_habit_is_due_today() {
        assertEquals(StartSheetMode.HABIT, initialStartSheetMode(1))
    }

    @Test
    /** Lands on tasks when nothing is due today. */
    fun initialStartSheetMode_returns_TASK_when_no_habit_is_due_today() {
        assertEquals(StartSheetMode.TASK, initialStartSheetMode(0))
    }

    @Test
    /** Lands on habits for any count above zero, not just the single-habit case. */
    fun initialStartSheetMode_returns_HABIT_for_more_than_one_due_habit() {
        assertEquals(StartSheetMode.HABIT, initialStartSheetMode(2))
    }
}
