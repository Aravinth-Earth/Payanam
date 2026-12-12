//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.lenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.payanam.core.ui.components.DimensionBadgeLabelRow
import io.payanam.core.ui.preferences.LocalAppPreferences
import io.payanam.core.ui.preferences.colorForDimension
import io.payanam.core.ui.preferences.colorForDimensionId
import io.payanam.core.ui.preferences.isVisibleDimensionId
import io.payanam.core.ui.preferences.labelForDimension
import io.payanam.core.ui.preferences.labelForDimensionId
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.text.UiStrings
import io.payanam.core.ui.theme.dimensionTextColor
import io.payanam.domain.model.DimensionTaxonomyCatalog
import io.payanam.presentation.lenses.LensUiState
import io.payanam.shared.logging.AppLogger
import java.util.Locale
import kotlin.math.absoluteValue

private val logger = AppLogger.current

@Composable
fun OverallDimensionSnapshotCard(uiState: LensUiState) {
    val strings = LocalUiStrings.current
    if (uiState.selectedRangeSummary == null) {
        logger.d("LensesScreenDimensionSections", "Overall dimension snapshot awaiting summary")
    }
    val appPrefs = LocalAppPreferences.current
    val plannedMap = uiState.selectedRangeSummary?.plannedByDimension ?: emptyMap()
    val actualMap = uiState.selectedRangeSummary?.actualByDimension ?: emptyMap()
    val ids = collectDimensionIds(uiState).filter(appPrefs::isVisibleDimensionId)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(strings.locLensGroupByDimension, fontWeight = FontWeight.SemiBold)
            if (ids.isEmpty()) {
                Text(strings.locLensNoDimensionDistribution)
            } else {
                ids.forEach { id ->
                    val label =
                        appPrefs.labelForDimensionId(id)
                            ?: appPrefs.labelForDimension(id, DimensionTaxonomyCatalog.fromCanonicalId(id)?.fallbackLabel)
                            ?: strings.locDimensionFallbackUnassigned
                    val color =
                        appPrefs.colorForDimensionId(id)
                            ?: appPrefs.colorForDimension(id, DimensionTaxonomyCatalog.fromCanonicalId(id)?.fallbackLabel)
                            ?: MaterialTheme.colorScheme.primary
                    val planned = plannedMap[id] ?: 0
                    val actual = actualMap[id] ?: 0
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DimensionBadgeLabelRow(
                            prefs = appPrefs,
                            dimensionId = id,
                            fallbackLabel = label,
                            fallbackColor = color,
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text =
                                strings.locPlanRealityTotalsLine.format(
                                    formatMinutes(planned),
                                    formatMinutes(actual),
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DimensionModuleDrilldownCard(uiState: LensUiState) {
    val strings = LocalUiStrings.current
    if (uiState.selectedRangeSummary == null) {
        logger.d("LensesScreenDimensionSections", "Dimension module drilldown awaiting summary")
    }
    val appPrefs = LocalAppPreferences.current
    val summary = uiState.selectedRangeSummary
    val ids = collectDimensionIds(uiState).filter(appPrefs::isVisibleDimensionId)
    if (ids.isEmpty()) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(strings.locLensNoDimensionDistribution)
            }
        }
        return
    }

    ids.forEach { id ->
        val label =
            appPrefs.labelForDimensionId(id)
                ?: appPrefs.labelForDimension(id, DimensionTaxonomyCatalog.fromCanonicalId(id)?.fallbackLabel)
                ?: strings.locDimensionFallbackUnassigned
        val color =
            appPrefs.colorForDimensionId(id)
                ?: appPrefs.colorForDimension(id, DimensionTaxonomyCatalog.fromCanonicalId(id)?.fallbackLabel)
                ?: MaterialTheme.colorScheme.primary
        val plannedTime = summary?.plannedByDimension?.get(id) ?: 0
        val actualTime = summary?.actualByDimension?.get(id) ?: 0
        val plannedTasks = summary?.plannedTasksByDimension?.get(id) ?: 0
        val completedTasks = summary?.completedTasksByDimension?.get(id) ?: 0
        val missedTasks = summary?.missedTasksByDimension?.get(id) ?: 0
        val plannedHabits = summary?.plannedHabitsByDimension?.get(id) ?: 0
        val completedHabits = summary?.completedHabitsByDimension?.get(id) ?: 0
        val missedHabits = summary?.missedHabitsByDimension?.get(id) ?: 0
        val reflectionsByDimension = uiState.reflections.filter { (it.dimensionId ?: LENS_UNASSIGNED_DIMENSION_KEY) == id }
        val addressedReflections = reflectionsByDimension.count { it.isAddressed }
        val taggedReflections = uiState.reflections.count { (it.dimensionId ?: LENS_UNASSIGNED_DIMENSION_KEY) == id }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DimensionBadgeLabelRow(
                    prefs = appPrefs,
                    dimensionId = id,
                    fallbackLabel = label,
                    fallbackColor = color,
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    strings.locTaggedTitle.format(
                        strings.locTime,
                        strings.locPlanRealityTotalsLine.format(formatMinutes(plannedTime), formatMinutes(actualTime)),
                    ),
                )
                Text(
                    strings.locTaggedTitle.format(
                        strings.settingsDatabaseTasks,
                        strings.locCompletedTasksRatio.format(completedTasks, plannedTasks),
                    ),
                )
                Text(strings.locLensMissedTasksLine.format(missedTasks))
                Text(
                    strings.locTaggedTitle.format(
                        strings.locHabits,
                        strings.locCompletedHabitsRatio.format(completedHabits, plannedHabits),
                    ),
                )
                Text(strings.locLensMissedHabitsLine.format(missedHabits))
                Text(
                    strings.locTaggedTitle.format(
                        strings.locJournalNotes,
                        strings.locLensAddressedReflectionsLine.format(addressedReflections, reflectionsByDimension.size),
                    ),
                )
                Text(
                    strings.locTaggedTitle.format(
                        strings.settingsDatabaseNotes,
                        strings.locLensDimensionTaggedReflectionsLine.format(taggedReflections),
                    ),
                )
            }
        }
    }
}

/**
 * Tints the FIRST [dimensionLabel] occurrence in [line] with the contrast-safe [dimensionTextColor];
 * no badge sits beside this line, so the tint is the dimension identity. A blank label, or one the
 * line does not contain, returns it unstyled rather than throwing.
 */
fun taggedDimensionLine(
    line: String,
    dimensionLabel: String,
    dimensionColor: Color,
    darkTheme: Boolean,
): AnnotatedString {
    if (dimensionLabel.isBlank()) {
        return AnnotatedString(line)
    }
    val start = line.indexOf(dimensionLabel)
    if (start < 0) {
        return AnnotatedString(line)
    }
    return buildAnnotatedString {
        append(line)
        addStyle(
            style = SpanStyle(color = dimensionTextColor(dimensionColor, darkTheme)),
            start = start,
            end = start + dimensionLabel.length,
        )
    }
}

/**
 * Formats a signed minute delta on top of [formatMinutes] (`-90` → `-1h 30m`). Zero is unsigned and
 * the magnitude is formatted, so a negative count never reaches [formatMinutes].
 */
fun formatSignedMinutes(minutes: Long): String {
    val base = formatMinutes(minutes.absoluteValue.toInt())
    return when {
        minutes > 0 -> "+$base"
        minutes < 0 -> "-$base"
        else -> base
    }
}

/**
 * Clamps a 0..1 lens score and prints 5 decimals via [Locale.US], so the point stays `.` in every
 * locale. NaN survives `coerceIn` and prints as `NaN`; callers must sanitize before formatting.
 */
fun formatLensScore(score: Double): String = String.format(Locale.US, "%.5f", score.coerceIn(0.0, 1.0))

/**
 * Formats a signed lens metric with an explicit sign in the [formatLensScore] shape. Zero is
 * unsigned. The magnitude is clamped, so nothing prints below -1.00000, while the sign comes from
 * the input, so -0.5 stays visibly negative.
 */
fun formatSignedLensScore(score: Double): String {
    val value = formatLensScore(score)
    return when {
        score > 0.0 -> "+$value"
        score < 0.0 -> "-${formatLensScore(score.absoluteValue)}"
        else -> value
    }
}

/**
 * Scores tracked against planned minutes on 0.0..1.0 (exact match 1.0, total miss 0.0). Both inputs
 * clamp into 0..[LENS_DAY_MINUTES] (1440), so one dimension cannot book more than a day. Under-shoot
 * is charged against the plan, over-shoot against the day's remaining headroom (1440 - planned);
 * a plan filling all 1440 leaves no headroom, so that case returns 0.0 instead of dividing by zero.
 * planned == 0 is handled the same way, though the clamp makes it unreachable. Results clamp to 0.0..1.0.
 */
fun calculateBoundedTimeModuleScore(
    plannedMinutes: Int,
    actualMinutes: Int,
): Double {
    val planned = plannedMinutes.coerceIn(0, LENS_DAY_MINUTES)
    val actual = actualMinutes.coerceIn(0, LENS_DAY_MINUTES)
    if (planned == actual) {
        return 1.0
    }
    if (actual < planned) {
        if (planned == 0) {
            return 0.0
        }
        val lowerSpan = planned.toDouble()
        val deviation = (planned - actual).toDouble()
        return (1.0 - (deviation / lowerSpan)).coerceIn(0.0, 1.0)
    }
    if (planned == LENS_DAY_MINUTES) {
        return 0.0
    }
    val upperSpan = (LENS_DAY_MINUTES - planned).toDouble()
    val deviation = (actual - planned).toDouble()
    return (1.0 - (deviation / upperSpan)).coerceIn(0.0, 1.0)
}

/**
 * Rolls per-dimension row scores into one 0.0..1.0 lens score, weighting each row by
 * [DimensionTaxonomyCatalog.defaultWeightForDimensionId] (0.5 for an id outside the taxonomy).
 * The result is a weighted MEAN, not a sum, so extra dimensions cannot inflate it; it clamps anyway.
 * An empty list, or a zero total weight, returns 0.0 — the same value an all-failing row set gives,
 * so "no data" is indistinguishable from "scored zero".
 */
fun calculateWeightedTimeModuleScore(rows: List<TimeDimensionScoreRow>): Double {
    if (rows.isEmpty()) {
        return 0.0
    }
    var weightedScore = 0.0
    var totalWeight = 0.0
    rows.forEach { row ->
        val weight = DimensionTaxonomyCatalog.defaultWeightForDimensionId(row.dimensionId)
        weightedScore += row.score * weight
        totalWeight += weight
    }
    return if (totalWeight > 0.0) (weightedScore / totalWeight).coerceIn(0.0, 1.0) else 0.0
}

/**
 * One dimension's row in the time module cards: planned/tracked minutes, the 0.0..1.0 [score]
 * derived from them, and the signed gap. Minute fields are whole minutes. [deviationMinutes] is a
 * raw subtraction, so clamp the two inputs into 0..[LENS_DAY_MINUTES] first or the gap can exceed a
 * day. [score] must come from [calculateBoundedTimeModuleScore] on these same values.
 */
data class TimeDimensionScoreRow(
    val dimensionId: String,
    val plannedMinutes: Int,
    val actualMinutes: Int,
    val score: Double,
    val deviationMinutes: Int,
)
