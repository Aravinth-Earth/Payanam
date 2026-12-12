//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.tasks
import io.payanam.core.ui.text.formatArgs
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.shared.logging.AppLogger
import io.payanam.core.ui.flags.LocalFeatureFlags
import io.payanam.core.ui.platform.NotificationPermissionReason
import io.payanam.core.ui.platform.NotificationPermissionRationaleDialog
import io.payanam.core.ui.platform.rememberNotificationPermission
import io.payanam.shared.platform.SupportState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.payanam.core.ui.components.TimePickerDialog
import io.payanam.core.ui.components.TagEditorField
import io.payanam.core.ui.components.TestTags
import io.payanam.core.ui.components.exposeTestTagsAsResourceIds
import io.payanam.core.ui.components.parseTagsInput
import io.payanam.core.ui.preferences.LocalAppPreferences
import io.payanam.core.ui.preferences.visibleDimensionOptions
import io.payanam.core.ui.time.DurationMinutesPickerField
import io.payanam.domain.model.Frequency
import io.payanam.domain.model.RecurrenceConfig
import io.payanam.presentation.tasks.AddTaskViewModel
import kotlinx.coroutines.launch
import io.payanam.core.ui.components.EnhancedRecurrencePickerDialog
import io.payanam.core.ui.components.LifeDimensionDropdown
import io.payanam.core.ui.components.ScoringSegmentedRow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
private val logger = AppLogger.current

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTaskScreen(
    viewModel: AddTaskViewModel,
    onNavigateBack: () -> Unit = {},
    onTaskSaved: () -> Unit = {},
    startAsRecurring: Boolean = false,
) {
    val strings = LocalUiStrings.current
    val tagSuggestions by viewModel.tagSuggestions.collectAsState()
    val prefs = LocalAppPreferences.current
    val dimensionOptions = prefs.visibleDimensionOptions()
    // Hoisted here on purpose: the feature flag is a composition read, so it has to happen in a
    // composable scope and not inside the save callback.
    val remindersEnabled = LocalFeatureFlags.current.remindersEnabled
    val minimalModeEnabled = LocalFeatureFlags.current.minimalModeEnabled
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // The notification permission, and the offer that may follow a save that armed a reminder. The
    // offer is raised AFTER the save has committed, never before it: the task exists and its reminder
    // is armed either way, and the user is only losing the notification that would have told them.
    val notificationPermission = rememberNotificationPermission()
    // Saveable, so a rotation while the offer is up does not drop the offer and strand the screen on
    // a task that was already created.
    var showNotificationRationale by rememberSaveable { mutableStateOf(false) }
    val unknownErrorMessage = strings.locUnknownErrorOccurred
    val actionFailedPlaceholder = "__ACTION_FAILED_REASON__"
    val actionFailedTemplate = strings.locActionFailedWithReason.formatArgs(actionFailedPlaceholder,
    )
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedDimensionId by remember { mutableStateOf(dimensionOptions.firstOrNull()?.id.orEmpty()) }
    var selectedDimensionLabel by remember { mutableStateOf(dimensionOptions.firstOrNull()?.label.orEmpty()) }
    androidx.compose.runtime.LaunchedEffect(dimensionOptions, selectedDimensionId) {
        if (selectedDimensionId.isBlank()) {
            val first = dimensionOptions.firstOrNull() ?: return@LaunchedEffect
            selectedDimensionId = first.id
            selectedDimensionLabel = first.label
            return@LaunchedEffect
        }
        if (dimensionOptions.none { it.id == selectedDimensionId }) {
            val first = dimensionOptions.firstOrNull() ?: return@LaunchedEffect
            selectedDimensionId = first.id
            selectedDimensionLabel = first.label
            return@LaunchedEffect
        }
        selectedDimensionLabel = dimensionOptions.firstOrNull { it.id == selectedDimensionId }?.label
            ?: selectedDimensionLabel
    }
    var selectedDate by remember { mutableStateOf<LocalDate?>(if (startAsRecurring) null else LocalDate.now()) }
    var selectedTime by remember {
        mutableStateOf<LocalTime?>(
            if (startAsRecurring) LocalTime.of(9, 0) else LocalTime.now().withSecond(0).withNano(0),
        )
    }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var notificationMode by remember { mutableStateOf("auto") } // auto | custom | off
    var customNotificationMinutes by remember { mutableStateOf("15") }
    var recurrenceEnabled by remember { mutableStateOf(startAsRecurring) }
    var showRecurrenceDialog by remember { mutableStateOf(false) }
    var recurrenceRule by remember { mutableStateOf(Frequency.DAILY.serialize()) }
    val recurrenceDisplayName by remember {
        androidx.compose.runtime.derivedStateOf {
            io.payanam.domain.model.RecurrenceConfig.parse(recurrenceRule).displayName
        }
    }
    var durationMinutes by remember { mutableStateOf(10) }
    var impactIndex by remember { mutableIntStateOf(1) } // Moderate Impact
    var alignmentIndex by remember { mutableIntStateOf(1) } // Moderate Alignment
    var energyIndex by remember { mutableIntStateOf(1) } // Moderate Energy
    var controlIndex by remember { mutableIntStateOf(2) } // Office/Colleagues Dependent
    var explicitUrgency by remember { mutableStateOf("") }
    var focusRequired by remember { mutableStateOf("") }
    var blockedReason by remember { mutableStateOf("") }
    var externalDependency by remember { mutableStateOf("") }
    var tagsInput by remember { mutableStateOf("") }
    val impactValues = listOf("Minimal Impact", "Moderate Impact", "Major Impact")
    val alignmentValues = listOf("Low Alignment", "Moderate Alignment", "High Alignment")
    val energyValues = listOf("Low", "Moderate", "High")
    val controlValues = listOf("Full Control", "Mostly Controllable", "Office/Colleagues Dependent", "External Dependent")
    val impactOptions = listOf(
        strings.locMinimalImpact,
        strings.locModerateImpact,
        strings.locMajorImpact,
    )
    val alignmentOptions = listOf(
        strings.locLowAlignment,
        strings.locModerateAlignment,
        strings.locHighAlignment,
    )
    val energyOptions = listOf(
        strings.locLow,
        strings.locModerate,
        strings.locHigh,
    )
    val controlOptions = listOf(
        strings.locFullControl,
        strings.locMostlyControllable,
        strings.locOfficeColleaguesDependent,
        strings.locExternalDependent,
    )
    val taskTypeOptions = listOf(
        false to strings.locOneTime,
        true to strings.locRecurring,
    )
    val notificationOptions = listOf(
        "auto" to strings.locAuto,
        "custom" to strings.locCustom,
        "off" to strings.locOff,
    )
    val dateFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")
    val timePattern = if (prefs.timeFormat.use24Hour) "HH:mm" else "h:mm a"
    val timeFormatter = DateTimeFormatter.ofPattern(timePattern)
    // The recurring first occurrence feeds both the preview and the saved due date; it is computed once
    // here so the two can never disagree.
    val recurringFirstOccurrence =
        if (recurrenceEnabled) {
            selectedTime?.let { time ->
                RecurrenceConfig.parse(recurrenceRule)
                    .getScheduledDatesInRange(LocalDate.now(), LocalDate.now().plusMonths(1))
                    .firstOrNull()
                    ?.atTime(time)
            }
        } else {
            null
        }
    Scaffold(
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    actionColor = MaterialTheme.colorScheme.inversePrimary,
                )
            }
        },
        topBar = {
            TopAppBar(
                windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                title = { Text(strings.locAddTask) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = strings.locBack,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(strings.locTaskTitle) },
                placeholder = { Text(strings.locWhatNeedsToBeDone) },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.TaskAdd.TITLE_FIELD),
                singleLine = true,
            )
            if (LocalFeatureFlags.current.recurringTasksEnabled) {
                Text(
                    text = strings.locTaskType,
                    style = MaterialTheme.typography.labelLarge,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    taskTypeOptions.forEachIndexed { index, option ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = 2,
                            ),
                            onClick = {
                                recurrenceEnabled = option.first
                                if (recurrenceEnabled) {
                                    selectedDate = null
                                    if (selectedTime == null) {
                                        selectedTime = LocalTime.of(9, 0) // Default 9 AM for new recurring
                                    }
                                    showRecurrenceDialog = true
                                }
                            },
                            selected = recurrenceEnabled == option.first,
                            modifier = Modifier.testTag(taskTypeTag(option.first)),
                        ) {
                            Text(
                                text = option.second,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
                if (recurrenceEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.locRecurrencePattern,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = recurrenceDisplayName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        TextButton(
                            onClick = { showRecurrenceDialog = true },
                            modifier = Modifier.testTag(TestTags.TaskAdd.RECURRENCE_CHANGE_BUTTON),
                        ) {
                            Text(strings.locChange)
                        }
                    }
                }
            }
            Text(
                text = if (recurrenceEnabled) {
                    strings.locTimeOfDay
                } else {
                    strings.locDueDateTime
                },
                style = MaterialTheme.typography.labelLarge,
            )
            if (recurrenceEnabled) {
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    modifier = Modifier.fillMaxWidth().testTag(TestTags.TaskAdd.DUE_TIME_BUTTON),
                ) {
                    Text(
                        text = selectedTime?.format(timeFormatter)
                            ?: strings.locSelectTime,
                    )
                }
                if (recurringFirstOccurrence != null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = strings.locFirstOccurrence,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = recurringFirstOccurrence.format(
                                    DateTimeFormatter.ofPattern("EEE, MMM d, yyyy • h:mm a"),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.weight(1f).testTag(TestTags.TaskAdd.DUE_DATE_BUTTON),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(
                            text = selectedDate?.format(dateFormatter)
                                ?: strings.locSelectDate,
                        )
                    }
                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        modifier = Modifier.weight(1f).testTag(TestTags.TaskAdd.DUE_TIME_BUTTON),
                        enabled = selectedDate != null,
                    ) {
                        Text(
                            text = selectedTime?.format(timeFormatter)
                                ?: strings.locSelectTime,
                        )
                    }
                }
            }
            if (LocalFeatureFlags.current.remindersEnabled) {
                Text(
                    text = strings.locReminderNotifications,
                    style = MaterialTheme.typography.labelLarge,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    notificationOptions.forEachIndexed { index, option ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = 3,
                            ),
                            onClick = { notificationMode = option.first },
                            selected = notificationMode == option.first,
                            modifier = Modifier.testTag(reminderModeTag(option.first)),
                        ) {
                            Text(text = option.second, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (notificationMode == "custom") {
                    OutlinedTextField(
                        value = customNotificationMinutes,
                        onValueChange = { value ->
                            customNotificationMinutes = value.filter { it.isDigit() }.take(3)
                        },
                        label = { Text(strings.locCustomLeadMinutes) },
                        placeholder = { Text(strings.loc15) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag(TestTags.TaskAdd.REMINDER_CUSTOM_MINUTES_FIELD),
                        singleLine = true,
                    )
                }
            }
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text(strings.locDescriptionOptional) },
                placeholder = { Text(strings.locAddDetails) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
            )
            Text(
                text = strings.locLifeDimension,
                style = MaterialTheme.typography.labelLarge,
            )
            LifeDimensionDropdown(
                selectedDimensionId = selectedDimensionId,
                options = dimensionOptions,
                onSelect = {
                    selectedDimensionId = it.id
                    selectedDimensionLabel = it.label
                },
            )
            Text(
                text = strings.locEstimatedDuration,
                style = MaterialTheme.typography.labelLarge,
            )
            DurationMinutesPickerField(
                label = strings.locDuration,
                minutes = durationMinutes,
                enabled = true,
                onMinutesChange = { durationMinutes = it ?: 1 },
            )
            if (LocalFeatureFlags.current.scoringEnabled) {
                Text(
                    text = strings.locTaskProperties,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                ScoringSegmentedRow(
                    label = strings.locImpact,
                    options = impactOptions,
                    selectedIndex = impactIndex,
                    onSelect = { impactIndex = it },
                )
                ScoringSegmentedRow(
                    label = strings.locGoalAlignment,
                    options = alignmentOptions,
                    selectedIndex = alignmentIndex,
                    onSelect = { alignmentIndex = it },
                )
                ScoringSegmentedRow(
                    label = strings.locEnergyRequired,
                    options = energyOptions,
                    selectedIndex = energyIndex,
                    onSelect = { energyIndex = it },
                )
                ScoringSegmentedRow(
                    label = strings.locControlLevel,
                    options = controlOptions.map { it.split(" ").first() }, // Shortened labels
                    selectedIndex = controlIndex,
                    onSelect = { controlIndex = it },
                )
                Text(
                    text = strings.locAdditionalProperties,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    text = strings.locOptionalFieldsNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = explicitUrgency,
                    onValueChange = { value ->
                        explicitUrgency = value.filter { it.isDigit() || it == '.' }.take(4)
                    },
                    label = { Text(strings.locExplicitUrgency01) },
                    placeholder = { Text(strings.locEG08) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    supportingText = { Text(strings.locIndependentOfDueDateLeaveEmptyToSkip) },
                )
                OutlinedTextField(
                    value = focusRequired,
                    onValueChange = { value ->
                        focusRequired = value.filter { it.isDigit() || it == '.' }.take(4)
                    },
                    label = { Text(strings.locFocusRequired01) },
                    placeholder = { Text(strings.locEG07) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    supportingText = { Text(strings.locConcentrationLevelNeeded) },
                )
                OutlinedTextField(
                    value = blockedReason,
                    onValueChange = { blockedReason = it },
                    label = { Text(strings.locBlockedReason) },
                    placeholder = { Text(strings.locWhyIsThisTaskBlocked) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    supportingText = { Text(strings.locLeaveEmptyIfNotBlocked) },
                )
                OutlinedTextField(
                    value = externalDependency,
                    onValueChange = { externalDependency = it },
                    label = { Text(strings.locExternalDependency) },
                    placeholder = { Text(strings.locWaitingOn) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    supportingText = { Text(strings.locExternalFactorsOrPeopleThisDependsOn) },
                )
            }
            if (LocalFeatureFlags.current.tagsEnabled) {
                TagEditorField(
                    rawValue = tagsInput,
                    onValueChange = { tagsInput = it },
                    suggestions = tagSuggestions,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = {
                    val dueDateTime = if (selectedDate != null) {
                        LocalDateTime.of(selectedDate, selectedTime ?: LocalTime.MIDNIGHT)
                    } else if (recurrenceEnabled) {
                        recurringFirstOccurrence
                    } else {
                        null
                    }
                    val customMinutes = customNotificationMinutes.toIntOrNull()
                    val normalizedCustomMinutes = if (notificationMode == "custom") {
                        customMinutes?.takeIf { it > 0 }
                    } else {
                        null
                    }
                    logger.i(
                        "AddTaskScreen.onSave",
                        "Saving task",
                        mapOf(
                            "recurrenceEnabled" to recurrenceEnabled,
                            "selectedDate" to (selectedDate?.toString() ?: "none"),
                            "selectedTime" to (selectedTime?.toString() ?: "none"),
                            "dueDateTime" to (dueDateTime?.toString() ?: "none"),
                            "recurrenceRule" to (if (recurrenceEnabled) recurrenceRule else "none"),
                        ),
                    )
                    // Whether THIS save arms a reminder - the scheduler's own decision, not a guess
                    // from three form fields, because a reminder with no alarm behind it must not
                    // raise the warning that says it will not arrive.
                    val reminderArmed =
                        reminderWillBeArmed(
                            taskId = "",
                            taskTitle = title,
                            dueAt = dueDateTime,
                            recurrenceEnabled = recurrenceEnabled,
                            status = "pending",
                            notificationMode = notificationMode,
                            customNotificationMinutes = normalizedCustomMinutes,
                            remindersEnabled = remindersEnabled,
                            minimalModeEnabled = minimalModeEnabled,
                        )
                    viewModel.createTask(
                        title = title,
                        description = description.ifBlank { null },
                        dimensionId = selectedDimensionId,
                        dimensionLabel = selectedDimensionLabel,
                        dueDate = dueDateTime,
                        impactLevel = impactValues[impactIndex],
                        goalAlignment = alignmentValues[alignmentIndex],
                        energyLevel = energyValues[energyIndex],
                        controlLevel = controlValues[controlIndex],
                        durationMinutes = durationMinutes,
                        recurrenceEnabled = recurrenceEnabled,
                        recurrenceRule = if (recurrenceEnabled) recurrenceRule else null,
                        notificationMode = notificationMode,
                        customNotificationMinutes = normalizedCustomMinutes,
                        explicitUrgency = explicitUrgency.toDoubleOrNull()?.coerceIn(0.0, 1.0),
                        focusRequired = focusRequired.toDoubleOrNull()?.coerceIn(0.0, 1.0),
                        blockedReason = blockedReason.ifBlank { null },
                        externalDependency = externalDependency.ifBlank { null },
                        tags = parseTagsInput(tagsInput),
                        onResult = { result ->
                            result.onSuccess {
                                // The save has COMMITTED: the task exists and its reminder is armed. The offer only
                                // reports that the notification that would have told the user cannot arrive, so the
                                // way back is held until it has been seen - the task is already saved either way.
                                if (reminderArmed && notificationPermission.state == SupportState.DECLINES) {
                                    showNotificationRationale = true
                                } else {
                                    onTaskSaved()
                                }
                            }.onFailure { error ->
                                val message = error.message ?: unknownErrorMessage
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        actionFailedTemplate.replace(actionFailedPlaceholder, message),
                                    )
                                }
                            }
                        },
                    )
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.TaskAdd.SAVE_BUTTON),
                enabled = title.isNotBlank() && selectedDimensionId.isNotBlank(),
            ) {
                Text(strings.locSaveTask)
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
        if (showRecurrenceDialog) {
            EnhancedRecurrencePickerDialog(
                currentRRule = recurrenceRule,
                onRRuleSelected = { recurrenceRule = it },
                onDismiss = { showRecurrenceDialog = false },
            )
        }
        if (showDatePicker) {
            val datePickerState = rememberDatePickerState(
                initialSelectedDateMillis = selectedDate?.atStartOfDay(ZoneId.systemDefault())
                    ?.toInstant()?.toEpochMilli()
                    ?: System.currentTimeMillis(),
            )
            DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                // The dialog draws in its own window, so the app root's test-tag publication is not an
                // ancestor of the confirm button and the tag below it stays invisible without this.
                modifier = Modifier.exposeTestTagsAsResourceIds(),
                confirmButton = {
                    TextButton(
                        onClick = {
                            datePickerState.selectedDateMillis?.let { millis ->
                                selectedDate = Instant.ofEpochMilli(millis)
                                    .atZone(ZoneId.systemDefault())
                                    .toLocalDate()
                            }
                            showDatePicker = false
                        },
                        modifier = Modifier.testTag(TestTags.TaskAdd.DUE_DATE_CONFIRM_BUTTON),
                    ) {
                        Text(strings.locOk)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDatePicker = false }) {
                        Text(strings.settingsActionCancel)
                    }
                },
            ) {
                DatePicker(state = datePickerState)
            }
        }
        if (showTimePicker) {
            TimePickerDialog(
                onDismiss = { showTimePicker = false },
                onConfirm = { hour, minute ->
                    selectedTime = LocalTime.of(hour, minute)
                    showTimePicker = false
                },
                confirmButtonModifier = Modifier.testTag(TestTags.TaskAdd.DUE_TIME_CONFIRM_BUTTON),
            )
        }
    }
    // The offer, raised after the task was saved. Dismissing it - by any route - only goes back; it
    // never un-saves the task and never cancels the reminder that was armed.
    if (showNotificationRationale) {
        NotificationPermissionRationaleDialog(
            permission = notificationPermission,
            reason = NotificationPermissionReason.TASK_REMINDER,
            onDismiss = {
                showNotificationRationale = false
                onTaskSaved()
            },
        )
    }
}

/** The tag of the segmented control for [mode]; an unrecognised mode keeps its own name rather than a guess. */
private fun reminderModeTag(mode: String): String =
    when (mode) {
        "auto" -> TestTags.TaskAdd.REMINDER_MODE_AUTO
        "custom" -> TestTags.TaskAdd.REMINDER_MODE_CUSTOM
        "off" -> TestTags.TaskAdd.REMINDER_MODE_OFF
        else -> mode
    }

/** The tag of the task-type control for [recurring]: recurring is what turns the saved task into a habit. */
private fun taskTypeTag(recurring: Boolean): String =
    if (recurring) TestTags.TaskAdd.TASK_TYPE_RECURRING else TestTags.TaskAdd.TASK_TYPE_ONE_TIME
