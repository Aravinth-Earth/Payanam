//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.time

import androidx.compose.runtime.Composable
import io.payanam.core.ui.preferences.DimensionPreference
import io.payanam.domain.repository.DayPlanTemplateRecord
import java.time.LocalDate

@Composable
fun TimeScreenPlanningDialogs(
    showDatePicker: Boolean,
    showDayPlanDialog: Boolean,
    selectedDate: LocalDate,
    visibleDimensions: List<DimensionPreference>,
    templates: List<DayPlanTemplateRecord>,
    dayAllocations: Map<String, Int>,
    dayMode: String,
    selectedDayTemplateId: String?,
    isStarredDay: Boolean,
    dayTypeTemplateByType: Map<String, String?>,
    resolvedTemplateName: String?,
    onDateSelected: (LocalDate) -> Unit,
    onSaveDayPlan: (
        mode: String,
        allocations: Map<String, Int>,
        templateId: String?,
        isStarredDay: Boolean,
        dayTypeTemplateByType: Map<String, String?>,
    ) -> Unit,
    onClearDayPlan: () -> Unit,
    onManageTemplates: () -> Unit,
    onDismissDatePicker: () -> Unit,
    onDismissDayPlan: () -> Unit,
) {
    if (showDatePicker) {
        TimeScreenDatePickerDialog(
            selectedDate = selectedDate,
            onDateSelected = onDateSelected,
            onDismiss = onDismissDatePicker,
        )
    }
    if (showDayPlanDialog) {
        DayPlanDialog(
            dayKey = selectedDate.toString(),
            dimensionOptions = visibleDimensions,
            currentAllocations = dayAllocations,
            templates = templates,
            isPastDay = selectedDate < LocalDate.now(),
            currentMode = dayMode,
            currentTemplateId = selectedDayTemplateId,
            isStarredDay = isStarredDay,
            dayTypeTemplateByType = dayTypeTemplateByType,
            resolvedTemplateName = resolvedTemplateName,
            onSave = onSaveDayPlan,
            onClearPlan = onClearDayPlan,
            onManageTemplates = onManageTemplates,
            onDismiss = onDismissDayPlan,
        )
    }
}
