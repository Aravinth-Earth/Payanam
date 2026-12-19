//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
@file:Suppress("MagicNumber", "SwallowedException")

package io.payanam.scoring

import io.payanam.database.entity.TaskEntity
import io.payanam.database.entity.TaskOccurrenceEntity
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Lift from completing a habit today, expressed at each roll-up level. */
data class HabitImpactDelta(
    val habitId: String,
    /** Prospective today L1 score (0.0 when today gets no row). */
    val l1Score: Double,
    /** Today L1 score minus today's baseline score. */
    val l1Delta: Double,
    /** Latest L1 runningAvg minus the baseline runningAvg. */
    val l1RunningAvgDelta: Double,
    /** Weighted mean of [dimensionDeltas]. */
    val l2Delta: Double,
    /** Weighted mean of per-dimension latest runningAvg lifts. */
    val l2RunningAvgDelta: Double,
    /** Today L3 score minus today's baseline score. */
    val l3Delta: Double,
    /** Latest L3 runningAvg minus the baseline runningAvg. */
    val l3RunningAvgDelta: Double,
    /** Per-dimension today L2 score delta. */
    val dimensionDeltas: Map<String, Double>,
)

/** Read-only forecast of completing each habit today; never writes to a repository.
 * FREQUENCY, skipped, not-due and already-completed-today habits get zero lift. */
object HabitImpactPreview {
    /** One [HabitImpactDelta] per recurring habit, keyed by habit id. */
    fun preview(
        habits: List<TaskEntity>,
        occurrencesByHabit: Map<String, List<TaskOccurrenceEntity>>,
        dimWeights: Map<String, Double> = emptyMap(),
        today: LocalDate = LocalDate.now(),
    ): Map<String, HabitImpactDelta> {
        val recurring = habits.filter { it.recurrenceEnabled == 1 }
        if (recurring.isEmpty()) return emptyMap()
        val todayKey = today.toString()
        val firstDuePerHabit =
            recurring.associate { task ->
                val first = occurrencesByHabit[task.id].orEmpty().mapNotNull { parseDay(it.dueDate) }.minOrNull()
                task.id to (first ?: parseDay(task.createdAt) ?: today)
            }
        val baselineL1 =
            recurring.associate { task ->
                task.id to
                    ScoreRollupCompute.buildHabitMetricsFrom(
                        task = task,
                        occurrences = occurrencesByHabit[task.id].orEmpty(),
                        fromDay = firstDuePerHabit.getValue(task.id),
                    ).first
            }
        val baselineDim =
            ScoreRollupCompute.buildDimensionMetrics(
                recurring = recurring,
                firstDuePerHabit = firstDuePerHabit,
                habitRows = baselineL1.values.flatten(),
                includeToday = true,
            )
        val baselineDay = ScoreRollupCompute.buildDayMetrics(baselineDim, dimWeights)
        val baselineL1Avg = baselineL1.mapValues { (_, rows) -> MetricBaseline.fromHabitRows(rows).prevAvg ?: 0.0 }
        val baselineDimAvg =
            baselineDim
                .groupBy { it.dimensionId }
                .mapValues { (_, rows) -> MetricBaseline.fromDimensionRows(rows).prevAvg ?: 0.0 }
        val baselineDimToday = baselineDim.filter { it.dayKey == todayKey }.associateBy { it.dimensionId }
        val baselineDayAvg = MetricBaseline.fromDayRows(baselineDay).prevAvg ?: 0.0
        val baselineDayToday = baselineDay.lastOrNull { it.dayKey == todayKey }?.dayScore ?: 0.0
        return recurring.associate { task ->
            val alreadyCompletedToday =
                occurrencesByHabit[task.id].orEmpty().any { it.status == "completed" && parseDay(it.dueDate) == today }
            val synthetic = occurrencesByHabit[task.id].orEmpty() + completedToday(task.id, today)
            val syntheticL1 =
                ScoreRollupCompute.buildHabitMetricsFrom(
                    task = task,
                    occurrences = synthetic,
                    fromDay = firstDuePerHabit.getValue(task.id),
                    includeToday = true,
                ).first
            val l1Score = syntheticL1.lastOrNull { it.dayKey == todayKey }?.score ?: 0.0
            val mergedL1 = baselineL1.filterKeys { it != task.id }.values.flatten() + syntheticL1
            val syntheticDim =
                ScoreRollupCompute.buildDimensionMetrics(
                    recurring = recurring,
                    firstDuePerHabit = firstDuePerHabit,
                    habitRows = mergedL1,
                    includeToday = true,
                )
            val dimDeltas =
                syntheticDim
                    .filter { it.dayKey == todayKey }
                    .associate { row -> row.dimensionId to (row.score - (baselineDimToday[row.dimensionId]?.score ?: 0.0)) }
            val syntheticDimAvg =
                syntheticDim
                    .groupBy { it.dimensionId }
                    .mapValues { (_, rows) -> MetricBaseline.fromDimensionRows(rows).prevAvg ?: 0.0 }
            val dimAvgDeltas =
                syntheticDimAvg.mapValues { (dim, avg) -> avg - (baselineDimAvg[dim] ?: 0.0) }
            val syntheticDay = ScoreRollupCompute.buildDayMetrics(syntheticDim, dimWeights)
            val l3Delta = (syntheticDay.lastOrNull { it.dayKey == todayKey }?.dayScore ?: baselineDayToday) - baselineDayToday
            val l3RunningAvgDelta = (MetricBaseline.fromDayRows(syntheticDay).prevAvg ?: 0.0) - baselineDayAvg
            task.id to
                HabitImpactDelta(
                    habitId = task.id,
                    l1Score = l1Score,
                    // Baseline L1 rows stop at yesterday; the L2/L3 baselines carry a today row forward.
                    l1Delta = if (alreadyCompletedToday) 0.0 else l1Score,
                    l1RunningAvgDelta =
                        if (alreadyCompletedToday) {
                            0.0
                        } else {
                            (MetricBaseline.fromHabitRows(syntheticL1).prevAvg ?: 0.0) - baselineL1Avg.getValue(task.id)
                        },
                    l2Delta = if (alreadyCompletedToday) 0.0 else weightedAverage(dimDeltas, dimWeights),
                    l2RunningAvgDelta = if (alreadyCompletedToday) 0.0 else weightedAverage(dimAvgDeltas, dimWeights),
                    l3Delta = if (alreadyCompletedToday) 0.0 else l3Delta,
                    l3RunningAvgDelta = if (alreadyCompletedToday) 0.0 else l3RunningAvgDelta,
                    dimensionDeltas = if (alreadyCompletedToday) dimDeltas.mapValues { 0.0 } else dimDeltas,
                )
        }
    }

    private fun completedToday(
        habitId: String,
        today: LocalDate,
    ): TaskOccurrenceEntity =
        TaskOccurrenceEntity(
            id = "impact-preview-$habitId",
            taskId = habitId,
            dueDate = today.toString(),
            status = "completed",
            createdAt = today.toString(),
        )

    private fun parseDay(value: String): LocalDate? =
        try {
            LocalDate.parse(value.take(10))
        } catch (e: DateTimeParseException) {
            null
        }

    private fun weightedAverage(
        values: Map<String, Double>,
        weights: Map<String, Double>,
    ): Double {
        if (values.isEmpty()) return 0.0
        var numerator = 0.0
        var denominator = 0.0
        for ((dim, value) in values) {
            val weight = weights[dim] ?: 1.0
            numerator += value * weight
            denominator += weight
        }
        return if (denominator <= 0.0) 0.0 else numerator / denominator
    }
}
