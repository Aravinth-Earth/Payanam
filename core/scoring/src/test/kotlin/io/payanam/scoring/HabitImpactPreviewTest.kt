//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.scoring

import com.google.common.truth.Truth.assertThat
import io.payanam.database.entity.TaskEntity
import io.payanam.database.entity.TaskOccurrenceEntity
import java.time.LocalDate
import org.junit.Test

/** Forecast tests: no repository writes, only the synthetic completed-today row changes the result. */
class HabitImpactPreviewTest {
    private val today: LocalDate = LocalDate.now()

    private fun day(daysAgo: Int): LocalDate = today.minusDays(daysAgo.toLong())

    private fun habit(
        id: String,
        rule: String = "1/1",
        dimensionId: String? = "d1",
        createdAt: String = day(10).toString(),
        enabled: Boolean = true,
    ) = TaskEntity(
        id = id,
        title = id,
        createdAt = createdAt,
        updatedAt = createdAt,
        recurrenceEnabled = if (enabled) 1 else 0,
        recurrenceRule = rule,
        dimensionId = dimensionId,
    )

    private fun occurrence(
        habitId: String,
        daysAgo: Int,
        status: String = "completed",
    ) = TaskOccurrenceEntity(
        id = "$habitId-$daysAgo-$status",
        taskId = habitId,
        dueDate = day(daysAgo).toString(),
        status = status,
        createdAt = day(daysAgo).toString(),
    )

    @Test
    fun `daily binary completion lifts L1 score and running average`() {
        val task = habit("h1")
        val occurrences = listOf(occurrence("h1", 3, "missed"), occurrence("h1", 2, "missed"), occurrence("h1", 1, "missed"))

        val delta = HabitImpactPreview.preview(listOf(task), mapOf("h1" to occurrences), today = today).getValue("h1")

        assertThat(delta.l1Score).isEqualTo(1.0)
        assertThat(delta.l1Delta).isEqualTo(1.0)
        assertThat(delta.l1RunningAvgDelta).isEqualTo(0.25)
    }

    @Test
    fun `already completed today is neutral at every level`() {
        val task = habit("h1")
        val occurrences =
            listOf(occurrence("h1", 2, "missed"), occurrence("h1", 1, "missed"), occurrence("h1", 0, "completed"))

        val delta = HabitImpactPreview.preview(listOf(task), mapOf("h1" to occurrences), today = today).getValue("h1")

        assertThat(delta.l1Score).isEqualTo(1.0)
        assertThat(delta.l1Delta).isEqualTo(0.0)
        assertThat(delta.l1RunningAvgDelta).isEqualTo(0.0)
        assertThat(delta.l2Delta).isEqualTo(0.0)
        assertThat(delta.l2RunningAvgDelta).isEqualTo(0.0)
        assertThat(delta.l3Delta).isEqualTo(0.0)
        assertThat(delta.l3RunningAvgDelta).isEqualTo(0.0)
        assertThat(delta.dimensionDeltas.values).containsExactly(0.0)
    }

    @Test
    fun `frequency habit has zero delta because today has no L1 row`() {
        val task = habit("freq", rule = "3/7")
        val occurrences = listOf(occurrence("freq", 10), occurrence("freq", 9))

        val delta = HabitImpactPreview.preview(listOf(task), mapOf("freq" to occurrences), today = today).getValue("freq")

        assertThat(delta.l1Score).isEqualTo(0.0)
        assertThat(delta.l1Delta).isEqualTo(0.0)
        assertThat(delta.l1RunningAvgDelta).isEqualTo(0.0)
        assertThat(delta.l2Delta).isEqualTo(0.0)
        assertThat(delta.l3Delta).isEqualTo(0.0)
        assertThat(delta.dimensionDeltas.values).containsExactly(0.0)
    }

    @Test
    fun `dimension and day deltas follow the configured weights`() {
        val h1 = habit("h1", dimensionId = "d1")
        val h2 = habit("h2", dimensionId = "d2")
        val weights = mapOf("d1" to 2.0, "d2" to 1.0)
        val history =
            mapOf(
                "h1" to listOf(occurrence("h1", 1, "missed")),
                "h2" to listOf(occurrence("h2", 1, "missed")),
            )

        val delta = HabitImpactPreview.preview(listOf(h1, h2), history, dimWeights = weights, today = today).getValue("h1")

        assertThat(delta.dimensionDeltas).containsExactly("d1", 1.0, "d2", 0.0)
        assertThat(delta.l2Delta).isWithin(1e-9).of(2.0 / 3.0)
        assertThat(delta.l3Delta).isWithin(1e-9).of(delta.l2Delta)
        assertThat(delta.l2RunningAvgDelta).isWithin(1e-9).of(1.0 / 3.0)
        assertThat(delta.l3RunningAvgDelta).isWithin(1e-9).of(1.0 / 3.0)
    }

    @Test
    fun `zero weight on the only changed dimension yields no weighted lift`() {
        val task = habit("h1")
        val history = mapOf("h1" to listOf(occurrence("h1", 1, "missed")))

        val delta =
            HabitImpactPreview
                .preview(listOf(task), history, dimWeights = mapOf("d1" to 0.0), today = today)
                .getValue("h1")

        assertThat(delta.dimensionDeltas).containsExactly("d1", 1.0)
        assertThat(delta.l2Delta).isEqualTo(0.0)
        assertThat(delta.l3Delta).isEqualTo(0.0)
    }

    @Test
    fun `skipped today produces no lift`() {
        val task = habit("h1")
        val occurrences = listOf(occurrence("h1", 1, "missed"), occurrence("h1", 0, "skipped"))

        val delta = HabitImpactPreview.preview(listOf(task), mapOf("h1" to occurrences), today = today).getValue("h1")

        assertThat(delta.l1Score).isEqualTo(0.0)
        assertThat(delta.l1Delta).isEqualTo(0.0)
        assertThat(delta.l2Delta).isEqualTo(0.0)
        assertThat(delta.l3Delta).isEqualTo(0.0)
    }

    @Test
    fun `not due on an interval day produces no lift`() {
        val task = habit("interval", rule = "1/7")
        val occurrences = listOf(occurrence("interval", 5))

        val delta = HabitImpactPreview.preview(listOf(task), mapOf("interval" to occurrences), today = today).getValue("interval")

        assertThat(delta.l1Score).isEqualTo(0.0)
        assertThat(delta.l1RunningAvgDelta).isEqualTo(0.0)
        assertThat(delta.dimensionDeltas.values).containsExactly(0.0)
    }

    @Test
    fun `no history and a skipped today yields empty deltas rather than an error`() {
        val task = habit("fresh", createdAt = today.toString())
        val occurrences = listOf(occurrence("fresh", 0, "skipped"))

        val delta = HabitImpactPreview.preview(listOf(task), mapOf("fresh" to occurrences), today = today).getValue("fresh")

        assertThat(delta.l1Score).isEqualTo(0.0)
        assertThat(delta.dimensionDeltas).isEmpty()
        assertThat(delta.l2Delta).isEqualTo(0.0)
        assertThat(delta.l3Delta).isEqualTo(0.0)
    }

    @Test
    fun `a habit with no baseline rows produces a full first day lift`() {
        val task = habit("new", createdAt = today.toString())

        val delta = HabitImpactPreview.preview(listOf(task), emptyMap(), today = today).getValue("new")

        assertThat(delta.l1Score).isEqualTo(1.0)
        assertThat(delta.dimensionDeltas).containsExactly("d1", 1.0)
        assertThat(delta.l2Delta).isEqualTo(1.0)
        assertThat(delta.l2RunningAvgDelta).isEqualTo(1.0)
        assertThat(delta.l1RunningAvgDelta).isEqualTo(1.0)
    }

    @Test
    fun `non recurring habits and unparseable dates are ignored safely`() {
        val ordinary = habit("plain", enabled = false)
        val malformed = habit("bad", createdAt = "not-a-date")

        assertThat(HabitImpactPreview.preview(listOf(ordinary), emptyMap(), today = today)).isEmpty()

        val delta = HabitImpactPreview.preview(listOf(malformed), emptyMap(), today = today).getValue("bad")
        assertThat(delta.l1Score).isEqualTo(1.0)
    }
}
