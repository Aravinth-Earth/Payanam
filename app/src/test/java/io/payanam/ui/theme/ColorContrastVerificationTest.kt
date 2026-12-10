//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.ui.theme

import androidx.compose.ui.graphics.Color
import io.payanam.core.ui.theme.LifeDimensionColors
import io.payanam.core.ui.theme.PayanamDarkColorScheme
import io.payanam.core.ui.theme.PayanamDarkPrimary
import io.payanam.core.ui.theme.PayanamDarkSecondary
import io.payanam.core.ui.theme.PayanamDarkTertiary
import io.payanam.core.ui.theme.PayanamLightColorScheme
import io.payanam.core.ui.theme.PayanamLightPrimary
import io.payanam.core.ui.theme.PayanamLightSecondary
import io.payanam.core.ui.theme.PayanamLightTertiary
import io.payanam.core.ui.theme.StatusColors
import io.payanam.core.ui.theme.scoreColor
import io.payanam.core.ui.theme.scoreTextColor
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
class ColorContrastVerificationTest {

    @Test
    fun `life dimension colors have accessible text contrast`() {
        val colors = mapOf(
            "CareerWork" to LifeDimensionColors.CareerWork,
            "HealthWellness" to LifeDimensionColors.HealthWellness,
            "Relationships" to LifeDimensionColors.Relationships,
            "PersonalGrowth" to LifeDimensionColors.PersonalGrowth,
            "Financial" to LifeDimensionColors.Financial,
            "Spiritual" to LifeDimensionColors.Spiritual,
            "Recreation" to LifeDimensionColors.Recreation,
            "Learning" to LifeDimensionColors.Learning,
            "Contribution" to LifeDimensionColors.Contribution,
            "Fallback" to LifeDimensionColors.forDimension("Unknown"),
        )

        colors.forEach { (name, background) ->
            assertAccessibleTextContrast(name, background)
        }
    }

    @Test
    fun `status colors have accessible text contrast`() {
        val colors = mapOf(
            "Pending" to StatusColors.Pending,
            "Completed" to StatusColors.Completed,
            "Skipped" to StatusColors.Skipped,
            "Missed" to StatusColors.Missed,
            "Archived" to StatusColors.Archived,
        )

        colors.forEach { (name, background) ->
            assertAccessibleTextContrast(name, background)
        }
    }

    @Test
    fun `score colors have accessible text contrast`() {
        val backgrounds = listOf(0.0f, 0.2f, 0.4f, 0.6f, 0.8f, 1.0f)
            .map { score -> "score=$score" to scoreColor(score) }

        backgrounds.forEach { (name, background) ->
            assertAccessibleTextContrast(name, background)
        }
    }

    // Task cards paint on surfaceContainerLow, so that is the surface the score text must clear.
    @Test
    fun `score text colors keep text contrast in both themes`() {
        val bands = listOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f)
        val lightSurface = PayanamLightColorScheme.surfaceContainerLow
        val darkSurface = PayanamDarkColorScheme.surfaceContainerLow

        bands.forEach { score ->
            val lightRatio = contrastRatio(scoreTextColor(score, darkTheme = false), lightSurface)
            assertTrue(
                "score=$score light theme text contrast $lightRatio",
                lightRatio >= MIN_TEXT_CONTRAST_RATIO,
            )
            val darkRatio = contrastRatio(scoreTextColor(score, darkTheme = true), darkSurface)
            assertTrue(
                "score=$score dark theme text contrast $darkRatio",
                darkRatio >= MIN_TEXT_CONTRAST_RATIO,
            )
        }
    }

    private fun assertAccessibleTextContrast(name: String, background: Color) {
        val whiteRatio = contrastRatio(background, Color.White)
        val blackRatio = contrastRatio(background, Color.Black)
        val bestRatio = max(whiteRatio, blackRatio)
        assertTrue(
            "$name background has insufficient text contrast (best ratio=$bestRatio)",
            bestRatio >= MIN_TEXT_CONTRAST_RATIO,
        )
    }

    private fun contrastRatio(background: Color, foreground: Color): Double {
        val l1 = relativeLuminance(background)
        val l2 = relativeLuminance(foreground)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        val r = linearize(color.red.toDouble())
        val g = linearize(color.green.toDouble())
        val b = linearize(color.blue.toDouble())
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun linearize(channel: Double): Double = if (channel <= 0.03928) {
        channel / 12.92
    } else {
        ((channel + 0.055) / 1.055).pow(2.4)
    }

    companion object {
        private const val MIN_TEXT_CONTRAST_RATIO = 4.5
    }
}
