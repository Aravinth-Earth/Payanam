//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
@file:Suppress("ktlint:standard:function-naming")

package io.payanam.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QuestionMark
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.payanam.core.ui.model.DimensionIconCatalog
import io.payanam.core.ui.preferences.LocalAppPreferences
import io.payanam.core.ui.preferences.colorForDimensionId
import io.payanam.core.ui.preferences.labelForDimensionId
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.text.formatArgs
import io.payanam.core.ui.theme.scoreColor
import io.payanam.core.ui.theme.scoreTextColor
import io.payanam.domain.model.HabitL1Summary
import io.payanam.domain.model.Task
import io.payanam.presentation.tasks.CheckmarkStatus
import io.payanam.presentation.tasks.DayCheckmark
import io.payanam.presentation.tasks.ImpactDeltaLevel
import io.payanam.scoring.HabitImpactDelta
import io.payanam.shared.logging.AppLogger
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Get color for life dimension indicator.
 * Uses dimensionId-first resolution to keep customized colors stable.
 */
@Composable
fun getLifeDimensionColor(dimensionId: String): Color {
    val preferences = io.payanam.core.ui.preferences.LocalAppPreferences.current
    return preferences.colorForDimensionId(dimensionId)
        ?: MaterialTheme.colorScheme.primary
}

private val dayNumberFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d")

/**
 * Calculate how many checkmark buttons can fit based on screen width.
 * Similar to uHabits' buttonCount calculation.
 */
@Composable
fun calculateButtonCount(
    scoreRingWidth: Dp = 28.dp, // Reduced from 48dp
    labelWidth: Dp = 120.dp, // Keep more width reserved for habit title text
    buttonWidth: Dp = 30.dp,
    horizontalPadding: Dp = 16.dp, // Reduced from 32dp
    minButtons: Int = 3,
    maxButtons: Int = 10,
): Int {
    val screenWidthDp = currentScreenWidthDp()
    val availableWidth = screenWidthDp - scoreRingWidth - labelWidth - horizontalPadding - 16.dp
    val count = (availableWidth / buttonWidth).toInt()

    return count.coerceIn(minButtons, maxButtons)
}

/**
 * Score Ring - circular progress indicator showing the task's decay score.
 * Similar to uHabits' ScoreRing.
 */
@Composable
fun ScoreRing(
    score: Double,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp, // Slightly smaller to free title space
    strokeWidth: Dp = 3.dp, // Reduced from 4dp
    backgroundColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    // The arc is a fill and keeps the fill palette; only the number is text.
    val scoreColorValue = scoreColor(score.toFloat())
    val scoreTextOnDark = MaterialTheme.colorScheme.surfaceContainerLow.luminance() < 0.5f
    val scoreTextValue = scoreTextColor(score.toFloat(), darkTheme = scoreTextOnDark)
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val strokeWidthPx = strokeWidth.toPx()
            val radius = (size.toPx() - strokeWidthPx) / 2

            // Background circle
            drawCircle(
                color = backgroundColor,
                radius = radius,
                style = Stroke(width = strokeWidthPx),
            )

            // Progress arc
            drawArc(
                color = scoreColorValue,
                startAngle = -90f,
                sweepAngle = 360f * score.toFloat(),
                useCenter = false,
                style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round),
            )
        }

        // Score percentage text
        Text(
            text = "${(score.toFloat() * 100).toInt()}",
            style = MaterialTheme.typography.labelSmall, // Reduced from labelMedium
            fontWeight = FontWeight.Bold,
            color = scoreTextValue,
        )
    }
}

/**
 * Individual checkmark button for a single day.
 *
 * Click: Quick toggle (if enabled) or open dialog
 * Long-press: Open edit dialog
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CheckmarkButton(
    checkmark: DayCheckmark,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    shortToggleEnabled: Boolean = true,
) {
    val strings = LocalUiStrings.current
    val logger = AppLogger.current
    val haptic = LocalHapticFeedback.current
    val backgroundColor =
        when (checkmark.status) {
            CheckmarkStatus.COMPLETED -> Color(0xFF4CAF50).copy(alpha = 0.9f)
            CheckmarkStatus.SKIPPED -> Color(0xFF9E9E9E).copy(alpha = 0.6f)
            CheckmarkStatus.MISSED -> Color(0xFFF44336).copy(alpha = 0.8f)
            CheckmarkStatus.PENDING -> Color.Transparent
            CheckmarkStatus.UNKNOWN -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        }
    val borderColor =
        when (checkmark.status) {
            CheckmarkStatus.PENDING -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            else -> Color.Transparent
        }
    val iconColor =
        when (checkmark.status) {
            CheckmarkStatus.COMPLETED -> Color.White
            CheckmarkStatus.SKIPPED -> Color.White
            CheckmarkStatus.MISSED -> Color.White
            CheckmarkStatus.PENDING -> MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
            CheckmarkStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
        }
    Box(
        modifier =
            modifier
                .size(size)
                .clip(RoundedCornerShape(6.dp))
                .background(backgroundColor)
                .border(
                    width = if (checkmark.status == CheckmarkStatus.PENDING) 1.2.dp else 0.dp,
                    color = borderColor,
                    shape = RoundedCornerShape(6.dp),
                ).combinedClickable(
                    onClick = {
                        logger.i(
                            "CheckmarkButton",
                            "Checkmark clicked",
                            mapOf(
                                "date" to checkmark.date.toString(),
                                "status" to checkmark.status.name,
                                "shortToggle" to shortToggleEnabled.toString(),
                            ),
                        )
                        if (shortToggleEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        onClick()
                    },
                    onLongClick = {
                        logger.i(
                            "CheckmarkButton",
                            "Checkmark long clicked",
                            mapOf(
                                "date" to checkmark.date.toString(),
                                "status" to checkmark.status.name,
                            ),
                        )
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    },
                ),
        contentAlignment = Alignment.Center,
    ) {
        when (checkmark.status) {
            CheckmarkStatus.COMPLETED -> {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = strings.locCompleted,
                    tint = iconColor,
                    modifier = Modifier.size(size * 0.6f),
                )
            }

            CheckmarkStatus.SKIPPED -> {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = strings.locSkipped,
                    tint = iconColor,
                    modifier = Modifier.size(size * 0.5f),
                )
            }

            CheckmarkStatus.MISSED -> {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = strings.locMissed,
                    tint = iconColor,
                    modifier = Modifier.size(size * 0.5f),
                )
            }

            CheckmarkStatus.PENDING, CheckmarkStatus.UNKNOWN -> {
                // Question mark for pending/not filled
                Icon(
                    imageVector = Icons.Default.QuestionMark,
                    contentDescription = strings.locNotFilled,
                    tint = iconColor,
                    modifier = Modifier.size(size * 0.5f),
                )
            }
        }

        // Notes indicator dot
        if (checkmark.hasNote) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(6.dp)
                        .background(
                            color = MaterialTheme.colorScheme.tertiary,
                            shape = CircleShape,
                        ),
            )
        }
    }
}

/**
 * Panel of checkmark buttons showing past N days.
 * Responsive: button count adjusts to screen width.
 */
@Composable
fun CheckmarkPanel(
    checkmarks: List<DayCheckmark>,
    onCheckmarkClick: (DayCheckmark) -> Unit,
    onCheckmarkLongClick: (DayCheckmark) -> Unit,
    modifier: Modifier = Modifier,
    shortToggleEnabled: Boolean = true,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (index in checkmarks.indices.reversed()) {
            val checkmark = checkmarks[index]
            CheckmarkButton(
                checkmark = checkmark,
                onClick = { onCheckmarkClick(checkmark) },
                onLongClick = { onCheckmarkLongClick(checkmark) },
                shortToggleEnabled = shortToggleEnabled,
            )
        }
    }
}

/**
 * HabitCard - main composable for displaying a recurring task as a habit.
 *
 * Layout: [ScoreRing] [Title] [CheckmarkPanel for past N days]
 *
 * Similar to uHabits' HabitCardView:
 * - Score ring shows current decay score
 * - Checkmark grid shows past N days of completions
 * - Click on card to view details
 * - Click on checkmark to toggle (short mode) or edit
 */
@Composable
fun HabitCard(
    task: Task,
    checkmarks: List<DayCheckmark>,
    onCardClick: () -> Unit,
    onCheckmarkClick: (DayCheckmark) -> Unit,
    onCheckmarkLongClick: (DayCheckmark) -> Unit,
    modifier: Modifier = Modifier,
    buttonCount: Int = calculateButtonCount(),
    shortToggleEnabled: Boolean = true,
    latestL1RunningAvg: Double? = null,
) {
    val logger = AppLogger.current
    val displayCheckmarks =
        remember(checkmarks, buttonCount) {
            checkmarks.take(buttonCount)
        }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        logger.i("HabitCard", "Card clicked", mapOf("taskId" to task.id, "taskTitle" to task.title))
                        onCardClick()
                    }.padding(horizontal = 3.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Life dimension color bar indicator (Phase 4: use dimensionId)
            task.dimensionId?.let { dimensionId ->
                Box(
                    modifier =
                        Modifier
                            .width(2.dp) // Reduced from 4dp
                            .height(22.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(getLifeDimensionColor(dimensionId)),
                )
                Spacer(modifier = Modifier.width(4.dp)) // Reduced from 8dp
            }

            // Score Ring — Inc 4: shows the habit's latest L1 runningAvg as a
            // percentage (ScoreRing renders 0..1; text shows score*100).
            ScoreRing(
                score = latestL1RunningAvg ?: 0.0,
                modifier = Modifier.padding(end = 4.dp),
            )

            // Title (takes remaining space after checkmarks)
            // The row's click also spans the checkmark panel, so the row tag sits on a node covering only
            // the title area: its centre always reaches the row's click instead of a checkmark cell.
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .testTag(TestTags.Habits.row(task.id)),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Checkmark Panel (Canvas-based)
            CheckmarkPanelCanvas(
                checkmarks = displayCheckmarks,
                onCheckmarkClick = onCheckmarkClick,
                onCheckmarkLongClick = onCheckmarkLongClick,
                shortToggleEnabled = shortToggleEnabled,
                habitName = task.title,
            )
        }
    }
}

/**
 * Day header showing day labels (e.g., "SUN\n26") above checkmarks.
 * Like uHabits HeaderView with weekday + day number.
 */
@Composable
fun DayHeaderRow(
    buttonCount: Int,
    modifier: Modifier = Modifier,
    scoreRingWidth: Dp = 28.dp + 6.dp, // ring + padding (reduced)
    scoreRingPadding: Dp = 0.dp,
) {
    val today = LocalDate.now()
    val weekdayFormatter =
        remember(Locale.getDefault()) {
            DateTimeFormatter.ofPattern("EEE").withLocale(Locale.getDefault())
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
        // Match HabitCard horizontal padding
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Account for life dimension bar (3dp + 6dp spacing)
        Spacer(modifier = Modifier.width(9.dp))

        // Spacer for score ring
        Spacer(modifier = Modifier.width(scoreRingWidth + scoreRingPadding))

        // Spacer for title area
        Spacer(modifier = Modifier.weight(1f))

        // Day labels (most recent on right) - like uHabits
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            (buttonCount - 1 downTo 0).forEach { daysAgo ->
                val date = today.minusDays(daysAgo.toLong())
                val weekday = date.format(weekdayFormatter).uppercase().take(3)
                val dayNum = date.format(dayNumberFormatter)
                val isToday = daysAgo == 0
                Column(
                    modifier = Modifier.size(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = weekday,
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.85f,
                            ),
                        color =
                            if (isToday) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    )
                    Text(
                        text = dayNum,
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.9f,
                            ),
                        color =
                            if (isToday) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/** Five decimals through the shared `%f` renderer; UiStringsFormat's fixedDecimals is file-private. */
private fun impactDecimal(value: Double): String = "%.5f".formatArgs(value)

/** Signed five-decimal delta; zero stays unsigned so a neutral delta reads as no change. */
private fun impactDeltaText(value: Double): String = if (value > 0.0) "+${impactDecimal(value)}" else impactDecimal(value)

/**
 * Compact Impact row: dimension icon, title with the running-average readout and
 * state pill, a dimension and cadence meta line, and boost chips only when pending.
 */
@Composable
fun ImpactHabitCard(
    task: Task,
    l1: HabitL1Summary?,
    impact: HabitImpactDelta?,
    deltaLevel: ImpactDeltaLevel,
    impactEnabled: Boolean,
    todayStatus: CheckmarkStatus,
    onCardClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pending = todayStatus == CheckmarkStatus.PENDING
    val mutedStatus =
        todayStatus == CheckmarkStatus.SKIPPED ||
            todayStatus == CheckmarkStatus.MISSED ||
            todayStatus == CheckmarkStatus.UNKNOWN

    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                .clickable(onClick = onCardClick)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .alpha(if (mutedStatus) 0.75f else 1f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            task.dimensionId?.let { dimensionId ->
                val tint = getLifeDimensionColor(dimensionId)
                val icon = DimensionIconCatalog.resolve(key = null, dimensionId = dimensionId)
                Box(
                    modifier =
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(tint.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon.imageVector,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
            }

            // The title yields first; the avg readout and the pill stay intrinsic.
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .weight(1f)
                        .testTag(TestTags.Habits.row(task.id)),
            )
            RunningAvgBlock(runningAvg = l1?.runningAvg)
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(status = todayStatus)
        }
        Row(
            modifier = Modifier.padding(top = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            task.dimensionId?.let { dimensionId ->
                DimensionPill(
                    label = LocalAppPreferences.current.labelForDimensionId(dimensionId) ?: dimensionId,
                    tint = getLifeDimensionColor(dimensionId),
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Text(
                text = "${task.frequency.displayName()} · ${task.durationMinutes} min",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (pending) {
            Spacer(modifier = Modifier.height(4.dp))
            ImpactMetrics(
                impact = impact,
                impactEnabled = impactEnabled,
                deltaLevel = deltaLevel,
                pending = pending,
            )
        }
    }
}

/** Compact running-average readout: tiny muted label beside a mono value, dash when unknown. */
@Composable
private fun RunningAvgBlock(runningAvg: Double?) {
    val strings = LocalUiStrings.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = strings.locMetricRunningAvg,
            style =
                MaterialTheme.typography.labelSmall.copy(
                    fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.72f,
                ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = runningAvg?.let { impactDecimal(it) } ?: "—",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** One row of Habit, Dimension and Day boost chips for a pending day. */
@Composable
private fun ImpactMetrics(
    impact: HabitImpactDelta?,
    impactEnabled: Boolean,
    deltaLevel: ImpactDeltaLevel,
    pending: Boolean,
) {
    val strings = LocalUiStrings.current
    val boosts = if (impactEnabled && pending) impact else null
    val selected =
        when (deltaLevel) {
            ImpactDeltaLevel.L1 -> 1
            ImpactDeltaLevel.L2 -> 2
            ImpactDeltaLevel.L3 -> 3
        }

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ImpactChip(
            label = strings.locHabit,
            value = boostText(boosts?.l1RunningAvgDelta),
            positive = isLiveBoost(boosts?.l1RunningAvgDelta),
            selected = selected == 1,
            modifier = Modifier.weight(1f),
        )
        ImpactChip(
            label = strings.locDimension,
            value = boostText(boosts?.l2RunningAvgDelta),
            positive = isLiveBoost(boosts?.l2RunningAvgDelta),
            selected = selected == 2,
            modifier = Modifier.weight(1f),
        )
        ImpactChip(
            label = strings.locDay,
            value = boostText(boosts?.l3RunningAvgDelta),
            positive = isLiveBoost(boosts?.l3RunningAvgDelta),
            selected = selected == 3,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Label over a monospace value in a tinted chip; a border marks the selected level. */
@Composable
private fun ImpactChip(
    label: String,
    value: String,
    positive: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    val background =
        if (positive) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        }
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(background)
                .then(
                    if (selected) {
                        Modifier.border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), shape)
                    } else {
                        Modifier
                    },
                ).padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label.uppercase(),
            style =
                MaterialTheme.typography.labelSmall.copy(
                    fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.72f,
                ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color =
                if (positive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Outlined dimension pill tinted with the dimension colour. */
@Composable
private fun DimensionPill(
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = tint,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier =
            modifier
                .clip(shape)
                .border(1.dp, tint.copy(alpha = 0.5f), shape)
                .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** Today's state as a compact pill; only a completed day is filled with the primary container. */
@Composable
private fun StatusPill(status: CheckmarkStatus) {
    val strings = LocalUiStrings.current
    val text =
        when (status) {
            CheckmarkStatus.COMPLETED -> strings.locCompleted
            CheckmarkStatus.SKIPPED -> strings.locSkipped
            CheckmarkStatus.MISSED -> strings.locMissed
            CheckmarkStatus.PENDING, CheckmarkStatus.UNKNOWN -> strings.locPending
        }
    val background =
        when (status) {
            CheckmarkStatus.COMPLETED -> MaterialTheme.colorScheme.primaryContainer
            CheckmarkStatus.MISSED -> MaterialTheme.colorScheme.errorContainer
            else -> MaterialTheme.colorScheme.surfaceVariant
        }
    val foreground =
        when (status) {
            CheckmarkStatus.COMPLETED -> MaterialTheme.colorScheme.onPrimaryContainer
            CheckmarkStatus.MISSED -> MaterialTheme.colorScheme.onErrorContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    Row(
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(background)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (status == CheckmarkStatus.COMPLETED) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = foreground,
                modifier = Modifier.size(11.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = foreground,
            maxLines = 1,
        )
    }
}

/** Chips only carry a value on a pending day; everywhere else the dash stays muted. */
private fun boostText(value: Double?): String = value?.let { impactDeltaText(it) } ?: "—"

/** A boost is live only when it is present and positive. */
private fun isLiveBoost(value: Double?): Boolean = value != null && value > 0.0
