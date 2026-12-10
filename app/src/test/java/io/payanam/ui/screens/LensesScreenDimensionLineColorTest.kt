//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.ui.screens

import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import io.payanam.common.logging.UnifiedLogger
import io.payanam.core.ui.lenses.taggedDimensionLine
import io.payanam.core.ui.theme.PayanamDarkColorScheme
import io.payanam.core.ui.theme.PayanamLightColorScheme
import io.payanam.core.ui.theme.dimensionTextColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

@RunWith(RobolectricTestRunner::class)
class LensesScreenDimensionLineColorTest {

    @Before
    fun setUp() {
        if (!UnifiedLogger.isInitialized()) {
            UnifiedLogger.initialize(ApplicationProvider.getApplicationContext(), "test", 0)
        }
    }

    @Test
    fun taggedDimensionLine_appliesContrastSafeColorToDimensionNameSpanInLightTheme() {
        assertContrastSafeSpan(darkTheme = false, surface = PayanamLightColorScheme.surfaceContainerHighest)
    }

    @Test
    fun taggedDimensionLine_appliesContrastSafeColorToDimensionNameSpanInDarkTheme() {
        assertContrastSafeSpan(darkTheme = true, surface = PayanamDarkColorScheme.surfaceContainerHighest)
    }

    @Test
    fun taggedDimensionLine_returnsUnstyledTextWhenLabelMissing() {
        val line = "Unassigned: 30m"
        val result = taggedDimensionLine(
            line = line,
            dimensionLabel = "Career & Work",
            dimensionColor = Color.Red,
            darkTheme = false,
        )
        assertEquals(line, result.text)
        assertTrue(result.spanStyles.isEmpty())
    }

    // The raw color fails 4.5:1 on both card surfaces, so a passing span must be a lighter or
    // darker variant of it, never the input unchanged.
    private fun assertContrastSafeSpan(darkTheme: Boolean, surface: Color) {
        val label = "Health & Wellness"
        val line = "$label: 1h 0m (planned) vs 45m (actual)"
        val dimensionColor = Color(0xFF3A7BD5)
        val result = taggedDimensionLine(
            line = line,
            dimensionLabel = label,
            dimensionColor = dimensionColor,
            darkTheme = darkTheme,
        )
        assertEquals(line, result.text)
        assertEquals(1, result.spanStyles.size)
        val span = result.spanStyles.single()
        assertEquals(0, span.start)
        assertEquals(label.length, span.end)
        assertNotEquals(dimensionColor, span.item.color)
        assertEquals(dimensionTextColor(dimensionColor, darkTheme), span.item.color)
        val ratio = contrastRatio(span.item.color, surface)
        assertTrue("darkTheme=$darkTheme span contrast $ratio", ratio >= MIN_TEXT_CONTRAST_RATIO)
    }

    private fun contrastRatio(background: Color, foreground: Color): Double {
        val first = relativeLuminance(background)
        val second = relativeLuminance(foreground)
        return (max(first, second) + 0.05) / (min(first, second) + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        val r = linearize(color.red.toDouble())
        val g = linearize(color.green.toDouble())
        val b = linearize(color.blue.toDouble())
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun linearize(channel: Double): Double =
        if (channel <= 0.03928) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)

    companion object {
        private const val MIN_TEXT_CONTRAST_RATIO = 4.5
    }
}
