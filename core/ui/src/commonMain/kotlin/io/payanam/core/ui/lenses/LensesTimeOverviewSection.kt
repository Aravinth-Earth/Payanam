//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
// no-test: UI section driven by DesktopLensesJourneyTest and LensesAllOnHeavyPreviewTest; its maths reuses tested lens helpers.
@file:Suppress("MagicNumber")

package io.payanam.core.ui.lenses

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.payanam.core.ui.preferences.AppPreferencesState
import io.payanam.core.ui.preferences.DimensionPreference
import io.payanam.core.ui.preferences.LocalAppPreferences
import io.payanam.core.ui.preferences.colorForDimension
import io.payanam.core.ui.preferences.colorForDimensionId
import io.payanam.core.ui.preferences.visibleDimensions
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.text.formatArgs
import io.payanam.domain.repository.DimensionTrendBlock
import io.payanam.domain.repository.HeatmapDayData
import io.payanam.presentation.lenses.DimensionTrendWindow
import io.payanam.presentation.lenses.LensUiState
import io.payanam.presentation.lenses.TimeModuleDayMetric
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.round

private const val LENSES_TIME_OVERVIEW_TAG = "lenses_time_overview"
private const val LENSES_TIME_OVERVIEW_ROW_TAG = "lenses_time_overview_row"
private const val UNTRACKED_ROW_KEY = "__untracked__"
private const val UNASSIGNED_ROW_KEY = "__unassigned__"
private const val OVERVIEW_TOP_DIMENSION_LIMIT = 5
private const val LENS_CARD_SCORE_SCALE = 100000.0
private const val OVERVIEW_ROW_LIMIT = 5
private const val OVERVIEW_HEATMAP_DAY_LIMIT = 14
private const val HOURS_PER_DAY = 24
private const val MINUTES_PER_HOUR = 60
private const val OVERVIEW_CHART_HEIGHT = 120
private val UNASSIGNED_ROW_COLOR = Color(0xFF9E9E9E)
private val UNTRACKED_ROW_COLOR = Color(0xFF9E9E9E).copy(alpha = 0.35f)
private val overviewDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM", Locale.ROOT)

@Composable
internal fun LensesTimeOverviewSection(
    uiState: LensUiState,
    onWindowSelect: (DimensionTrendWindow) -> Unit,
) {
    val strings = LocalUiStrings.current
    val appPrefs = LocalAppPreferences.current
    var mode by rememberSaveable { mutableStateOf(0) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    var expandedKey by rememberSaveable { mutableStateOf<String?>(null) }

    val blocks = uiState.dimensionTrend.blocks
    val perDimensionTotals = sumByDimension(blocks)
    val trackedTotal = perDimensionTotals.values.sum()
    val untrackedTotal =
        (blocks.sumOf { it.totalPossibleMinutes } - trackedTotal).coerceAtLeast(0)
    val visibleDimensions = appPrefs.visibleDimensions()
    val visibleById = visibleDimensions.associateBy { it.id }
    val primaryColor = MaterialTheme.colorScheme.primary
    val topDimensionIds =
        visibleDimensions
            .map { it.id to (perDimensionTotals[it.id] ?: 0) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(OVERVIEW_TOP_DIMENSION_LIMIT)
            .map { it.first }
    val topDimensionColors = topDimensionIds.associateWith { id -> visibleById[id]?.color ?: primaryColor }
    val topDimensionLabels = topDimensionIds.associateWith { id -> visibleById[id]?.label ?: id }
    val rankedRows =
        buildRankedRows(
            visibleDimensions = visibleDimensions,
            perDimensionTotals = perDimensionTotals,
            untrackedTotal = untrackedTotal,
            unassignedLabel = strings.locDimensionFallbackUnassigned,
            untrackedLabel = strings.locUntracked,
        )
    val window = uiState.dimensionTrend.window
    val scoreText =
        uiState.timeModuleHistorySummary
            ?.currentDayScore
            ?.let { formatOverviewScore(it) }
            ?: "—"

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(LENSES_TIME_OVERVIEW_TAG),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DimensionTrendWindow.entries.forEach { entry ->
                FilterChip(
                    selected = window == entry,
                    onClick = { onWindowSelect(entry) },
                    label = { Text(dimensionTrendWindowLabel(entry)) },
                )
            }
        }
        Text(
            text =
                "${strings.locTrackedTime} ${formatMinutes(trackedTotal)} · " +
                    "${strings.locUntracked} ${formatMinutes(untrackedTotal)} · " +
                    "${strings.locScore} $scoreText",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == 0,
                onClick = { mode = 0 },
                label = { Text(strings.locLensTimeOverviewByDay) },
            )
            FilterChip(
                selected = mode == 1,
                onClick = { mode = 1 },
                label = { Text(strings.locLensTimeOverviewByTimeOfDay) },
            )
        }
        if (mode == 0) {
            TimeOverviewByDayChart(
                blocks = blocks,
                topDimensionIds = topDimensionIds,
                topDimensionColors = topDimensionColors,
                topDimensionLabels = topDimensionLabels,
                otherColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                window = window,
            )
        } else {
            TimeOverviewHeatmap(
                days = uiState.heatmap.days,
                appPrefs = appPrefs,
            )
        }
        TimeOverviewRankedList(
            rows = rankedRows,
            shareDenominator = trackedTotal + untrackedTotal,
            maxRowMinutes = rankedRows.maxOfOrNull { it.minutes } ?: 0,
            showAll = showAll,
            onToggleShowAll = { showAll = !showAll },
            expandedKey = expandedKey,
            onRowClick = { key -> expandedKey = if (expandedKey == key) null else key },
            uiState = uiState,
        )
    }
}

@Composable
private fun TimeOverviewByDayChart(
    blocks: List<DimensionTrendBlock>,
    topDimensionIds: List<String>,
    topDimensionColors: Map<String, Color>,
    topDimensionLabels: Map<String, String>,
    otherColor: Color,
    window: DimensionTrendWindow,
) {
    val strings = LocalUiStrings.current
    if (blocks.isEmpty()) {
        Text(
            text = strings.locLensDimSplitNoData,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val chronological = blocks.reversed()
    val maxTracked =
        chronological
            .maxOf { block -> block.byDimension.values.sum() }
            .coerceAtLeast(1)
    val hasOther =
        blocks.any { block ->
            val blockTotal = block.byDimension.values.sum()
            val topMinutes = topDimensionIds.sumOf { block.byDimension[it] ?: 0 }
            blockTotal - topMinutes > 0
        }
    val scrollState = rememberScrollState()
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val count = chronological.size
        val contentWidth = maxOf(maxWidth, (count * 30).dp)
        val slotWidth = contentWidth / count.toFloat()
        val barWidth = minOf(28.dp, (slotWidth - 6.dp).coerceAtLeast(4.dp))
        Box(modifier = Modifier.horizontalScroll(scrollState)) {
            Column {
                Canvas(
                    modifier =
                        Modifier
                            .width(contentWidth)
                            .height(OVERVIEW_CHART_HEIGHT.dp),
                ) {
                    val slotPx = slotWidth.toPx()
                    val barPx = barWidth.toPx()
                    val chartHeight = size.height
                    chronological.forEachIndexed { index, block ->
                        val blockTotal = block.byDimension.values.sum()
                        val x = index * slotPx + (slotPx - barPx) / 2f
                        var stackBottom = chartHeight
                        topDimensionIds.forEach { dimensionId ->
                            val minutes = block.byDimension[dimensionId] ?: 0
                            if (minutes <= 0) return@forEach
                            val segmentHeight = (minutes.toFloat() / maxTracked) * chartHeight
                            stackBottom -= segmentHeight
                            drawRect(
                                color = topDimensionColors[dimensionId] ?: Color.Transparent,
                                topLeft = Offset(x, stackBottom),
                                size = Size(barPx, segmentHeight),
                            )
                        }
                        val topMinutes = topDimensionIds.sumOf { block.byDimension[it] ?: 0 }
                        val otherMinutes = (blockTotal - topMinutes).coerceAtLeast(0)
                        if (otherMinutes > 0) {
                            val segmentHeight = (otherMinutes.toFloat() / maxTracked) * chartHeight
                            stackBottom -= segmentHeight
                            drawRect(
                                color = otherColor,
                                topLeft = Offset(x, stackBottom),
                                size = Size(barPx, segmentHeight),
                            )
                        }
                    }
                }
                Row(modifier = Modifier.width(contentWidth)) {
                    chronological.forEach { block ->
                        Text(
                            text = overviewBarDateLabel(block, window),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.width(slotWidth),
                        )
                    }
                }
            }
        }
    }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        topDimensionIds.forEach { dimensionId ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(topDimensionColors[dimensionId] ?: MaterialTheme.colorScheme.primary),
                )
                Text(
                    text = topDimensionLabels[dimensionId] ?: dimensionId,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (hasOther) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(otherColor),
                )
                Text(
                    text = strings.locLensTimeOverviewOther,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TimeOverviewHeatmap(
    days: List<HeatmapDayData>,
    appPrefs: AppPreferencesState,
) {
    val strings = LocalUiStrings.current
    val visibleDays = days.take(OVERVIEW_HEATMAP_DAY_LIMIT)
    if (visibleDays.isEmpty()) {
        Text(
            text = strings.locLensHeatmapNoData,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val emptyColor = MaterialTheme.colorScheme.surfaceVariant
    val cellColors = visibleDays.map { day -> hourDominantColors(day, appPrefs) }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(
            modifier =
                Modifier
                    .width(24.dp)
                    .height(OVERVIEW_CHART_HEIGHT.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf(0, 6, 12, 18).forEach { hour ->
                Text(
                    text = "${hour}h",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 8.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Canvas(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(OVERVIEW_CHART_HEIGHT.dp),
            ) {
                val cellWidth = size.width / visibleDays.size
                val cellHeight = size.height / HOURS_PER_DAY
                visibleDays.forEachIndexed { column, _ ->
                    for (hour in 0 until HOURS_PER_DAY) {
                        val color = cellColors.getOrNull(column)?.getOrNull(hour) ?: emptyColor
                        drawRect(
                            color = color,
                            topLeft = Offset(column * cellWidth, hour * cellHeight),
                            size = Size(cellWidth, cellHeight),
                        )
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                visibleDays.forEach { day ->
                    Text(
                        text = overviewHeatmapDayLabel(day.dayKey),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 7.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeOverviewRankedList(
    rows: List<TimeOverviewRow>,
    shareDenominator: Int,
    maxRowMinutes: Int,
    showAll: Boolean,
    onToggleShowAll: () -> Unit,
    expandedKey: String?,
    onRowClick: (String) -> Unit,
    uiState: LensUiState,
) {
    val strings = LocalUiStrings.current
    if (rows.isEmpty()) return
    val visibleRows = if (showAll) rows else rows.take(OVERVIEW_ROW_LIMIT)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        visibleRows.forEach { row ->
            val expanded = expandedKey == row.key
            TimeOverviewRowItem(
                row = row,
                sharePct = rowSharePercent(row.minutes, shareDenominator),
                shareFraction = if (maxRowMinutes > 0) row.minutes.toFloat() / maxRowMinutes else 0f,
                expanded = expanded,
                onClick = { onRowClick(row.key) },
            )
            if (expanded) {
                TimeOverviewDetail(row = row, uiState = uiState)
            }
        }
        if (rows.size > OVERVIEW_ROW_LIMIT) {
            TextButton(onClick = onToggleShowAll) {
                Text(
                    if (showAll) {
                        strings.locLensTimeOverviewShowLess
                    } else {
                        strings.locLensTimeOverviewShowAll.formatArgs(rows.size)
                    },
                )
            }
        }
    }
}

@Composable
private fun TimeOverviewRowItem(
    row: TimeOverviewRow,
    sharePct: Int,
    shareFraction: Float,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val strings = LocalUiStrings.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clickable(onClick = onClick)
                .testTag(LENSES_TIME_OVERVIEW_ROW_TAG)
                .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(row.color),
        )
        Text(
            text = row.label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier =
                Modifier
                    .width(64.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth(shareFraction.coerceIn(0f, 1f))
                        .height(6.dp)
                        .background(row.color, RoundedCornerShape(3.dp)),
            )
        }
        Text(text = formatMinutes(row.minutes), style = MaterialTheme.typography.bodySmall)
        Text(
            text = strings.locPercentValue.formatArgs(sharePct),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(
            imageVector = Icons.Filled.ExpandMore,
            contentDescription = if (expanded) strings.settingsActionCollapse else strings.settingsActionExpand,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier =
                Modifier
                    .size(18.dp)
                    .rotate(if (expanded) 180f else 0f),
        )
    }
}

@Composable
private fun TimeOverviewDetail(
    row: TimeOverviewRow,
    uiState: LensUiState,
) {
    val strings = LocalUiStrings.current
    val dimensionId = row.dimensionId
    val planned = if (dimensionId != null) uiState.selectedRangeSummary?.plannedByDimension?.get(dimensionId) else null
    val history = uiState.timeModuleHistorySummary
    val orderedMetrics = history?.metrics?.sortedByDescending { it.dayKey } ?: emptyList()
    val currentMetric = orderedMetrics.firstOrNull()
    val cells = mutableListOf<Pair<String, String>>()
    if (planned != null) {
        cells += strings.locPlanned to formatMinutes(planned)
    }
    cells += strings.locTrackedTime to formatMinutes(row.minutes)
    if (planned != null) {
        cells += strings.locDeviation to formatSignedMinutes((row.minutes - planned).toLong())
    }
    if (dimensionId != null && history != null && currentMetric != null) {
        val dimensionIds = listOf(dimensionId)
        val ascendingMetrics = orderedMetrics.asReversed()
        val progressByDay = buildPerDimensionProgressByDay(ascendingMetrics, dimensionIds)
        val streakByDay = buildPerDimensionStreakByDay(ascendingMetrics, dimensionIds, progressByDay)
        val scoreSeries = orderedMetrics.map { it.perDimensionScores[dimensionId] ?: 0.0 }
        val currentScore = currentMetric.perDimensionScores[dimensionId] ?: 0.0
        val progressSeries =
            orderedMetrics.map { metric -> progressByDay[metric.dayKey]?.get(dimensionId) ?: 0.0 }
        val currentProgress = progressByDay[currentMetric.dayKey]?.get(dimensionId) ?: 0.0
        val streakSeries =
            orderedMetrics.map { metric -> (streakByDay[metric.dayKey]?.get(dimensionId) ?: 0).toDouble() }
        val currentStreak = streakByDay[currentMetric.dayKey]?.get(dimensionId) ?: 0
        val scoreRank =
            rankLabel(
                rank = denseRankDescending(currentScore, scoreSeries),
                total = scoreSeries.toSet().size,
            )
        val progressRank =
            rankLabel(
                rank = denseRankDescending(currentProgress, progressSeries),
                total = progressSeries.toSet().size,
            )
        val streakRank =
            rankLabel(
                rank = denseRankDescending(currentStreak.toDouble(), streakSeries),
                total = streakSeries.toSet().size,
            )
        cells += strings.locScore to formatLensScore(currentScore)
        cells += strings.locLensTimeProgressLabel to formatSignedLensScore(currentProgress)
        cells += strings.locLensTimeStreakLabel to currentStreak.toString()
        cells += strings.locLensTimeScoreRankLabel to scoreRank
        cells += strings.locLensTimeProgressRankLabel to progressRank
        cells += strings.locLensTimeStreakRankLabel to streakRank
    }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 2.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        cells.chunked(3).forEach { chunk ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chunk.forEach { (label, value) ->
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                repeat(3 - chunk.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

private data class TimeOverviewRow(
    val key: String,
    val dimensionId: String?,
    val label: String,
    val color: Color,
    val minutes: Int,
)

private fun sumByDimension(blocks: List<DimensionTrendBlock>): Map<String?, Int> {
    val totals = mutableMapOf<String?, Int>()
    blocks.forEach { block ->
        block.byDimension.forEach { (dimensionId, minutes) ->
            totals[dimensionId] = (totals[dimensionId] ?: 0) + minutes
        }
    }
    return totals
}

private fun buildRankedRows(
    visibleDimensions: List<DimensionPreference>,
    perDimensionTotals: Map<String?, Int>,
    untrackedTotal: Int,
    unassignedLabel: String,
    untrackedLabel: String,
): List<TimeOverviewRow> {
    val rows = mutableListOf<TimeOverviewRow>()
    visibleDimensions.forEach { dimension ->
        val minutes = perDimensionTotals[dimension.id] ?: 0
        if (minutes > 0) {
            rows +=
                TimeOverviewRow(
                    key = dimension.id,
                    dimensionId = dimension.id,
                    label = dimension.label,
                    color = dimension.color,
                    minutes = minutes,
                )
        }
    }
    val unassignedMinutes = perDimensionTotals[null] ?: 0
    if (unassignedMinutes > 0) {
        rows +=
            TimeOverviewRow(
                key = UNASSIGNED_ROW_KEY,
                dimensionId = null,
                label = unassignedLabel,
                color = UNASSIGNED_ROW_COLOR,
                minutes = unassignedMinutes,
            )
    }
    if (untrackedTotal > 0) {
        rows +=
            TimeOverviewRow(
                key = UNTRACKED_ROW_KEY,
                dimensionId = null,
                label = untrackedLabel,
                color = UNTRACKED_ROW_COLOR,
                minutes = untrackedTotal,
            )
    }
    return rows.sortedByDescending { it.minutes }
}

private fun hourDominantColors(
    day: HeatmapDayData,
    appPrefs: AppPreferencesState,
): List<Color?> {
    val buckets = List(HOURS_PER_DAY) { mutableMapOf<String?, Int>() }
    day.segments.forEach { segment ->
        val start = segment.startMinute.coerceIn(0, LENS_DAY_MINUTES)
        val end = (segment.startMinute + segment.durationMinutes).coerceIn(0, LENS_DAY_MINUTES)
        if (end <= start) return@forEach
        val firstHour = start / MINUTES_PER_HOUR
        val lastHour = (end - 1) / MINUTES_PER_HOUR
        for (hour in firstHour..lastHour) {
            val hourStart = hour * MINUTES_PER_HOUR
            val hourEnd = hourStart + MINUTES_PER_HOUR
            val overlap = minOf(end, hourEnd) - maxOf(start, hourStart)
            if (overlap > 0) {
                val bucket = buckets[hour]
                bucket[segment.dimensionId] = (bucket[segment.dimensionId] ?: 0) + overlap
            }
        }
    }
    return buckets.map { bucket ->
        val dominant = bucket.maxByOrNull { it.value } ?: return@map null
        heatmapColorForDimensionId(dominant.key, appPrefs)
    }
}

private fun overviewBarDateLabel(
    block: DimensionTrendBlock,
    window: DimensionTrendWindow,
): String {
    val date = if (window == DimensionTrendWindow.W1) block.endDate else block.startDate
    return date.format(overviewDateFormatter)
}

private fun overviewHeatmapDayLabel(dayKey: String): String =
    runCatching { LocalDate.parse(dayKey.take(10)).format(overviewDateFormatter) }
        .getOrElse { dayKey.takeLast(5) }

private fun rowSharePercent(
    minutes: Int,
    denominator: Int,
): Int {
    if (denominator <= 0) return 0
    return ((minutes.toFloat() / denominator.toFloat()) * 100f).toInt().coerceIn(0, 100)
}

private fun formatOverviewScore(value: Double): String = String.format(Locale.US, "%.2f", value.coerceIn(0.0, 1.0))

@Composable
private fun dimensionTrendWindowLabel(window: DimensionTrendWindow): String {
    val strings = LocalUiStrings.current
    return when (window) {
        DimensionTrendWindow.W1 -> strings.locLensDimSplitChipW1
        DimensionTrendWindow.W7 -> strings.loc7Days
        DimensionTrendWindow.W30 -> strings.loc30Days
        DimensionTrendWindow.W90 -> strings.loc90Days
        DimensionTrendWindow.W180 -> strings.locLensDimSplitChipW180
        DimensionTrendWindow.W365 -> strings.locLensDimSplitChipW365
    }
}

private fun heatmapColorForDimensionId(
    dimensionId: String?,
    appPrefs: AppPreferencesState,
): Color =
    appPrefs.colorForDimensionId(dimensionId)
        ?: appPrefs.colorForDimension(dimensionId, null)
        ?: Color(0xFF9E9E9E)

@Composable
private fun rankLabel(
    rank: Int,
    total: Int,
): String {
    val strings = LocalUiStrings.current
    return strings.locLensRankShortLine.formatArgs(rank.coerceAtLeast(0), total.coerceAtLeast(0))
}

private fun denseRankDescending(
    current: Double,
    values: List<Double>,
): Int {
    if (values.isEmpty()) {
        return 0
    }
    return 1 + values.toSet().count { it > current }
}

private fun roundLensScorePrecision(value: Double): Double = round(value * LENS_CARD_SCORE_SCALE) / LENS_CARD_SCORE_SCALE

private fun buildPerDimensionProgressByDay(
    ascendingMetrics: List<TimeModuleDayMetric>,
    dimensionIds: List<String>,
): Map<String, Map<String, Double>> {
    if (ascendingMetrics.isEmpty() || dimensionIds.isEmpty()) {
        return emptyMap()
    }
    val previousScoreByDimension = mutableMapOf<String, Double>()
    val progressByDay = mutableMapOf<String, Map<String, Double>>()
    ascendingMetrics.forEachIndexed { index, metric ->
        val dayMap = mutableMapOf<String, Double>()
        dimensionIds.forEach { dimensionId ->
            val score = metric.perDimensionScores[dimensionId] ?: 0.0
            val previousScore = previousScoreByDimension[dimensionId] ?: 0.0
            val delta = if (index == 0) 0.0 else roundLensScorePrecision(score - previousScore)
            dayMap[dimensionId] = delta
            previousScoreByDimension[dimensionId] = score
        }
        progressByDay[metric.dayKey] = dayMap
    }
    return progressByDay
}

private fun buildPerDimensionStreakByDay(
    ascendingMetrics: List<TimeModuleDayMetric>,
    dimensionIds: List<String>,
    progressByDay: Map<String, Map<String, Double>>,
): Map<String, Map<String, Int>> {
    if (ascendingMetrics.isEmpty() || dimensionIds.isEmpty()) {
        return emptyMap()
    }
    val previousDeltaByDimension = mutableMapOf<String, Double>()
    val previousStreakByDimension = mutableMapOf<String, Int>()
    val streakByDay = mutableMapOf<String, Map<String, Int>>()
    ascendingMetrics.forEachIndexed { index, metric ->
        val dayMap = mutableMapOf<String, Int>()
        dimensionIds.forEach { dimensionId ->
            val delta = progressByDay[metric.dayKey]?.get(dimensionId) ?: 0.0
            val previousDelta = previousDeltaByDimension[dimensionId] ?: 0.0
            val previousStreak = previousStreakByDimension[dimensionId] ?: 0
            val streak =
                if (index == 0) {
                    0
                } else if (delta > previousDelta) {
                    previousStreak + 1
                } else {
                    0
                }
            dayMap[dimensionId] = streak
            previousDeltaByDimension[dimensionId] = delta
            previousStreakByDimension[dimensionId] = streak
        }
        streakByDay[metric.dayKey] = dayMap
    }
    return streakByDay
}
