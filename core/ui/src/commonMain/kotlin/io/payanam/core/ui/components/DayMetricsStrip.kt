//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.theme.scoreTextColor
import io.payanam.presentation.habits.DayMetricChipData
import io.payanam.presentation.scoring.ScoreMetricColumn

/** Habits day-metrics strip: chips in cascade order - score, runningAvg, progress, streakPos,
 *  streakNet, posContinue, then Due - a single 7-column grid of value, rank and label. */
@Composable
fun DayMetricsStrip(
    chips: List<DayMetricChipData>,
    modifier: Modifier = Modifier,
    onChipClick: (() -> Unit)? = null,
) {
    if (chips.isEmpty()) return
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        chips.forEach { chip ->
            DayMetricChip(chip = chip, modifier = Modifier.weight(1f), onClick = onChipClick)
        }
    }
}

@Composable
private fun DayMetricChip(
    chip: DayMetricChipData,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    // The rank colour is scaled by THIS chip's rank on THIS chip's own scale, and stays neutral when
    // there is no rank to scale - no history yet ("-"), or a placeholder rank (Due).
    val rankColor =
        dayMetricRankColor(
            chip = chip,
            neutralColor = MaterialTheme.colorScheme.onSurfaceVariant,
            darkTheme = MaterialTheme.colorScheme.surfaceContainerLow.luminance() < 0.5f,
        )
    // Full localized caption when the column is known; the abbreviated label is the fallback.
    val strings = LocalUiStrings.current
    val label =
        chip.column?.let { column ->
            when (column) {
                ScoreMetricColumn.SCORE -> strings.locScore
                ScoreMetricColumn.RUNNING_AVG -> strings.locImpactMetricRunningAvgFull
                ScoreMetricColumn.PROGRESS -> strings.locLensTimeProgressLabel
                ScoreMetricColumn.STREAK_POS -> strings.locImpactMetricStreakPosFull
                ScoreMetricColumn.STREAK_NET -> strings.locImpactMetricStreakNegFull
                ScoreMetricColumn.POS_CONTINUE -> strings.locImpactMetricCountFull
            }
        } ?: chip.label
    Column(
        modifier =
            modifier
                .let { base ->
                    if (onClick != null) base.clickable(onClick = onClick) else base
                }.testTag("day_metric_chip")
                .background(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                ).padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = chip.value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            text = chip.rank,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = rankColor,
            textAlign = TextAlign.Center,
        )
        Text(
            text = label,
            // 9sp + normal tracking keeps each longest word ("Continue", "Progress") inside a
            // ~50dp chip at 411dp, so wrapping happens at spaces, never mid-word.
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            softWrap = true,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Colour of a chip's rank text: that chip's rank on its own scale, mapped through [scoreTextColor].
 * The "X/Y" text beside it carries the rank, so the colour is redundant encoding, never the only cue.
 *
 * @param darkTheme true when the surface behind the text is dark; selects the text-safe variant.
 */
internal fun dayMetricRankColor(
    chip: DayMetricChipData,
    neutralColor: Color,
    darkTheme: Boolean,
): Color {
    // A placeholder rank (Due) has no ordinal position at all, so there is nothing to scale.
    if (chip.isPlaceholderRank) return neutralColor

    // No history: the rank reads "-" and both numbers are null. Neutral, never green - an absent
    // number is not a good number.
    val rankNumber = chip.rankNumber
    val rankTotal = chip.rankTotal
    if (rankNumber == null || rankTotal == null) return neutralColor

    // Rank 1 of 1 is the best there is, and the scale below would divide by (total - 1) == 0.
    val goodness =
        if (rankTotal <= 1) {
            1f
        } else {
            1f - (rankNumber - 1).toFloat() / (rankTotal - 1).toFloat()
        }

    // Clamped, because a rank outside 1..total must not leave the palette's range.
    return scoreTextColor(goodness.coerceIn(0f, 1f), darkTheme = darkTheme)
}
