//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.ui.screens

import io.payanam.core.ui.text.UiLanguage
import io.payanam.core.ui.text.UiStrings
import io.payanam.core.ui.time.buildTimeBlockCompactLabel
import io.payanam.core.ui.time.formatCompactFocusValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
class TimeScreenTimelineLabelFormattingTest {
    private val english: UiStrings = UiStrings.of(UiLanguage.ENGLISH)
    private val tamil: UiStrings = UiStrings.of(UiLanguage.TAMIL)

    /** Label copy is the `loc_focus_value_compact` resource; the number is the one-decimal value. */
    @Test
    fun formatCompactFocusValue_formats_numeric_value_with_prefix() {
        val labelEn = english.locFocusValueCompact
        val labelTa = tamil.locFocusValueCompact
        assertEquals(labelEn.format("0.7"), formatCompactFocusValue(0.7, labelEn))
        assertEquals(labelEn.format("1.0"), formatCompactFocusValue(1.2, labelEn))
        assertEquals(labelEn.format("0.0"), formatCompactFocusValue(-0.2, labelEn))
        assertEquals(labelTa.format("0.7"), formatCompactFocusValue(0.7, labelTa))
    }

    /**
     * Format compact focus value returns null for missing or invalid values.
     */
    @Test
    fun formatCompactFocusValue_returnsNull_for_missing_or_invalid_values() {
        val label = english.locFocusValueCompact
        assertNull(formatCompactFocusValue(null, label))
        assertNull(formatCompactFocusValue(Double.NaN, label))
        assertNull(formatCompactFocusValue(Double.POSITIVE_INFINITY, label))
    }

    @Test
    fun buildTimeBlockCompactLabel_preserves_expected_order() {
        val focus = english.locFocusValueCompact.format("0.7")
        val label = buildTimeBlockCompactLabel(
            dimensionLabel = "Health",
            taskLabel = "Morning Run",
            startLabel = "09:00",
            endLabel = "10:20",
            durationLabel = "1h 20m",
            focusValueLabel = focus,
        )
        assertEquals("Health · Morning Run · 09:00 - 10:20 · 1h 20m · $focus", label)
    }
}
