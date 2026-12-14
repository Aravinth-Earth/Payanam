//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.time

import io.payanam.core.ui.preferences.DimensionOption
import io.payanam.domain.model.DimensionTaxonomyCatalog
import io.payanam.domain.model.Task

/**
 * Whether a task belongs to the dimension the user has selected, for the task picker's filter.
 *
 * Deliberately permissive, because the three id fields in play disagree by design: a task may carry a
 * concrete id, a legacy alias, or only a category name. So a match is any one of: the task's id equals
 * the selection's id outright; the two resolve to the same canonical dimension, which is what makes a
 * task stored under a legacy alias still appear under its current dimension; or the task's stored
 * category name equals the selection's label, which is the only signal left for a task with no id at
 * all. A task with no id and no category name matches nothing.
 *
 * Canonical comparison is skipped rather than treated as a match when the selection does not resolve,
 * so an unrecognised selection falls back to the exact-id and name checks instead of silently
 * matching every task.
 */
fun taskMatchesDimension(
    task: Task,
    selectedDimension: DimensionOption,
): Boolean {
    val selectedCanonicalId =
        DimensionTaxonomyCatalog.fromCanonicalId(selectedDimension.id)?.id
            ?: selectedDimension.canonicalId
    val taskCanonicalId = DimensionTaxonomyCatalog.fromCanonicalId(task.dimensionId)?.id
    return task.dimensionId == selectedDimension.id ||
        (!selectedCanonicalId.isNullOrBlank() && taskCanonicalId == selectedCanonicalId) ||
        task.lifeIntentionCategory == selectedDimension.label
}
