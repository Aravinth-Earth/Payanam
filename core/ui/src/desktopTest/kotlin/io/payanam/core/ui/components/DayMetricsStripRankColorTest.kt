//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.components

import androidx.compose.ui.graphics.Color
import io.payanam.core.ui.theme.scoreTextColor
import io.payanam.presentation.habits.DayMetricChipData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * A chip's rank colour: its rank on its own scale, mapped through [scoreTextColor].
 */
class DayMetricsStripRankColorTest {
    @Test
    fun theBestRankOnAChipsOwnScaleIsTheGreenBand() {
        // Rank 1 of 3: the best value this metric has ever had.
        assertEquals(Color(0xFF1B5E20), rankColor(rankNumber = 1, rankTotal = 3))
        assertEquals(scoreTextColor(1f, darkTheme = false), rankColor(rankNumber = 1, rankTotal = 3))
    }

    @Test
    fun theMiddleRankIsTheAmberBand() {
        // Rank 2 of 3: goodness 0.5, the middle band.
        assertEquals(Color(0xFF7A5B00), rankColor(rankNumber = 2, rankTotal = 3))
        assertEquals(scoreTextColor(0.5f, darkTheme = false), rankColor(rankNumber = 2, rankTotal = 3))
    }

    @Test
    fun theWorstRankIsTheRedBand() {
        // Rank 3 of 3: the worst value this metric has ever had.
        assertEquals(Color(0xFFB71C1C), rankColor(rankNumber = 3, rankTotal = 3))
        assertEquals(scoreTextColor(0f, darkTheme = false), rankColor(rankNumber = 3, rankTotal = 3))
    }

    @Test
    fun aDarkSurfaceTakesTheDarkTextVariantOfTheSameBand() {
        // The same rank on a dark surface: the band is identical, the shade is the text-safe one.
        assertEquals(Color(0xFF81C784), rankColor(rankNumber = 1, rankTotal = 3, darkTheme = true))
        assertEquals(scoreTextColor(1f, darkTheme = true), rankColor(rankNumber = 1, rankTotal = 3, darkTheme = true))
    }

    @Test
    fun eachChipIsScaledByItsOwnScale() {
        // Rank 2 of 5 is goodness 0.75, not the amber of rank 2 of 3.
        assertEquals(scoreTextColor(0.75f, darkTheme = false), rankColor(rankNumber = 2, rankTotal = 5))
        assertNotEquals(rankColor(rankNumber = 2, rankTotal = 3), rankColor(rankNumber = 2, rankTotal = 5))
    }

    @Test
    fun aChipWithNoHistoryIsNeutralAndNeverGreen() {
        // The rank reads "-" and is not a placeholder, so it must be neutral, never "best possible".
        val colour = rankColor(rankNumber = null, rankTotal = null)
        assertEquals(neutralColour, colour)
        assertNotEquals(scoreTextColor(1f, darkTheme = false), colour)
        assertNotEquals(Color(0xFF1B5E20), colour)
    }

    @Test
    fun aPlaceholderRankIsNeutral() {
        // The placeholder flag must win even when a rank somehow rides along with it.
        val colour = rankColor(rankNumber = 2, rankTotal = 3, isPlaceholderRank = true)
        assertEquals(neutralColour, colour)
        assertNotEquals(scoreTextColor(1f, darkTheme = false), colour)
    }

    @Test
    fun aSingleDistinctValueIsTheBestEndAndDoesNotDivideByZero() {
        // Rank 1 of 1: the scale (total - 1) would divide by zero, so the best end is the answer.
        assertEquals(scoreTextColor(1f, darkTheme = false), rankColor(rankNumber = 1, rankTotal = 1))
        assertNotEquals(scoreTextColor(0f, darkTheme = false), rankColor(rankNumber = 1, rankTotal = 1))
    }

    @Test
    fun aRankOutsideTheScaleIsClampedToThePaletteRange() {
        assertEquals(scoreTextColor(0f, darkTheme = false), rankColor(rankNumber = 9, rankTotal = 3))
        assertEquals(scoreTextColor(1f, darkTheme = false), rankColor(rankNumber = 0, rankTotal = 3))
    }

    /** The colour the strip would draw for a chip with the given rank. */
    private fun rankColor(
        rankNumber: Int?,
        rankTotal: Int?,
        isPlaceholderRank: Boolean = false,
        darkTheme: Boolean = false,
    ): Color {
        val chip =
            DayMetricChipData(
                value = "72",
                rank = if (rankNumber != null && rankTotal != null) "$rankNumber/$rankTotal" else "—",
                label = "Day Score",
                isPlaceholderRank = isPlaceholderRank,
                rankNumber = rankNumber,
                rankTotal = rankTotal,
            )
        return dayMetricRankColor(chip = chip, neutralColor = neutralColour, darkTheme = darkTheme)
    }

    /** Stand-in for the theme's dimmed secondary text colour. */
    private companion object {
        val neutralColour = Color(0xFF9E9E9E)
    }
}
