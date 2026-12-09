//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class)

package io.payanam.core.ui.tasks

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import io.payanam.core.ui.components.PayanamAlertDialog
import io.payanam.core.ui.components.RescheduleDialog
import io.payanam.core.ui.components.StatusAction
import io.payanam.core.ui.components.StatusNoteDialog
import io.payanam.core.ui.components.TestTags
import io.payanam.core.ui.navigation.LocalTaskStatusDialogRequest
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.text.formatArgs
import io.payanam.presentation.tasks.TaskDetailViewModel
import io.payanam.shared.logging.AppLogger

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(
    taskId: String,
    viewModel: TaskDetailViewModel,
    onNavigateBack: () -> Unit = {},
    onNavigateToEdit: () -> Unit = {},
    onTaskUnavailable: () -> Unit = {},
) {
    val strings = LocalUiStrings.current
    val uiState by viewModel.uiState.collectAsState()
    val logger = remember { AppLogger.current }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var currentStatusAction by remember { mutableStateOf<StatusAction?>(null) }
    var showRescheduleDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val actionFailedMessage = strings.locActionFailed
    LaunchedEffect(taskId) {
        logger.d("TaskDetailScreen.LaunchedEffect", "Loading task", mapOf("taskId" to taskId))
        viewModel.loadTask(taskId)
    }
    LaunchedEffect(uiState.error) {
        val error = uiState.error ?: return@LaunchedEffect
        // The raw exception is logged by the ViewModel; the screen says what a person can act on.
        snackbarHostState.showSnackbar(
            message = actionFailedMessage,
            withDismissAction = true,
            duration = SnackbarDuration.Indefinite,
        )
        viewModel.clearError()
    }

    // An external request (the reminder's More action): open the status dialog once, then clear the
    // request before opening it, so neither a recomposition nor a config change can open it again.
    val statusDialogRequest = LocalTaskStatusDialogRequest.current
    LaunchedEffect(statusDialogRequest?.requestId, taskId, uiState.isLoading, uiState.task?.id) {
        val request = statusDialogRequest ?: return@LaunchedEffect
        if (request.taskId != taskId || uiState.isLoading) return@LaunchedEffect
        val task = uiState.task
        request.onHandled(request.requestId)
        if (task == null) {
            logger.w(
                "TaskDetailScreen",
                "More target task no longer exists",
                mapOf("taskId" to taskId, "loadError" to (uiState.error ?: "none")),
            )
            onTaskUnavailable()
            return@LaunchedEffect
        }
        logger.i(
            "TaskDetailScreen",
            "More opened the task status dialog",
            mapOf(
                "taskId" to taskId,
                "dialog" to "StatusNoteDialog",
                "action" to StatusAction.COMPLETE.name,
                "isRecurring" to task.recurrenceEnabled,
            ),
        )
        currentStatusAction = StatusAction.COMPLETE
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
                title = { Text(strings.locTaskDetails) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = strings.locBack,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onNavigateToEdit,
                        modifier = Modifier.testTag(TestTags.TaskDetail.EDIT_BUTTON),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = strings.locEdit,
                        )
                    }
                    IconButton(
                        onClick = { showDeleteDialog = true },
                        modifier = Modifier.testTag(TestTags.TaskDetail.DELETE_BUTTON),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = strings.locDelete,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                },
            )
        },
    ) { padding ->
        when {
            uiState.isLoading -> {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            uiState.task == null -> {
                // A read that failed is not a task that is gone: offer the retry instead of the final
                // sentence, and keep "Task not found" for the loaded-and-absent case.
                val loadError = uiState.error
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    if (loadError == null) {
                        Text(strings.locTaskNotFound)
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(strings.locTaskLoadFailed)
                            TextButton(onClick = { viewModel.loadTask(taskId) }) {
                                Text(strings.locActionRetry)
                            }
                        }
                    }
                }
            }

            else -> {
                TaskDetailContent(
                    task = uiState.task!!,
                    recurrenceRule = uiState.task!!.recurrenceRule,
                    occurrenceHistory = uiState.occurrenceHistory,
                    isLoadingOccurrences = uiState.isLoadingOccurrences,
                    rescheduleHistory = uiState.rescheduleHistory,
                    isLoadingReschedules = uiState.isLoadingReschedules,
                    completionStats = uiState.completionStats,
                    latestL1 = uiState.latestL1,
                    windowSizeDays = uiState.windowSizeDays,
                    windowEnd = uiState.windowEnd,
                    windowRows = uiState.windowRows,
                    windowOccurrences = uiState.windowOccurrences,
                    isLoadingWindow = uiState.isLoadingWindow,
                    showChartView = uiState.showChartView,
                    onWindowSizeChange = viewModel::setWindowSizeDays,
                    onWindowBack = viewModel::shiftWindowBack,
                    onWindowForward = viewModel::shiftWindowForward,
                    onWindowToday = viewModel::jumpWindowToToday,
                    onChartViewChange = viewModel::setChartView,
                    onComplete = { currentStatusAction = StatusAction.COMPLETE },
                    onSkip = { currentStatusAction = StatusAction.SKIP },
                    onMiss = { currentStatusAction = StatusAction.MISS },
                    onReschedule = { showRescheduleDialog = true },
                    onArchive = {
                        // The screen leaves only when the archive actually landed; a failure keeps the user
                        // here and the ViewModel's error surfaces in the snackbar above.
                        viewModel.archiveTask { result -> result.onSuccess { onNavigateBack() } }
                    },
                    modifier = Modifier.padding(padding),
                )
            }
        }

        // Status note dialog
        currentStatusAction?.let { action ->
            StatusNoteDialog(
                isVisible = true,
                action = action,
                taskTitle = uiState.task?.title ?: "",
                isRecurring = uiState.task?.recurrenceEnabled == true,
                onConfirm = { result ->
                    // The same rule the archive row follows: the screen leaves only when the action
                    // actually landed. A failure closes the dialog, keeps the person here and the error
                    // effect says so.
                    val settled: (Result<Unit>) -> Unit = { outcome ->
                        currentStatusAction = null
                        if (outcome.isSuccess) onNavigateBack()
                    }
                    when (result.action) {
                        StatusAction.COMPLETE -> {
                            viewModel.completeTask(
                                note = result.note.ifBlank { null },
                                reason = null,
                                nextDueStrategy = result.nextDueStrategy,
                                onResult = settled,
                            )
                        }

                        StatusAction.SKIP -> {
                            viewModel.skipTask(
                                note = result.note.ifBlank { null },
                                reason = result.reason?.name,
                                nextDueStrategy = result.nextDueStrategy,
                                onResult = settled,
                            )
                        }

                        StatusAction.MISS -> {
                            viewModel.missTask(
                                note = result.note.ifBlank { null },
                                reason = result.reason?.name,
                                onResult = settled,
                            )
                        }
                    }
                },
                onDismiss = { currentStatusAction = null },
            )
        }

        // Delete confirmation dialog
        if (showDeleteDialog) {
            PayanamAlertDialog(
                onDismissRequest = { showDeleteDialog = false },
                title = { Text(strings.locDeleteTask) },
                text = { Text(strings.locThisActionCannotBeUndone) },
                confirmButton = {
                    TextButton(
                        modifier = Modifier.testTag(TestTags.TaskDetail.DELETE_CONFIRM),
                        onClick = {
                            showDeleteDialog = false
                            // Navigating before the delete lands hid a failed delete behind a screen the user
                            // had already left; the error effect reports the failure in place.
                            viewModel.deleteTask { result -> result.onSuccess { onNavigateBack() } }
                        },
                    ) {
                        Text(strings.locDelete, color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteDialog = false }) {
                        Text(strings.settingsActionCancel)
                    }
                },
            )
        }
        if (showRescheduleDialog) {
            val task = uiState.task
            val dueDate = task?.dueDate
            if (dueDate != null) {
                RescheduleDialog(
                    currentDueDate = dueDate,
                    onConfirm = { newDue ->
                        showRescheduleDialog = false
                        viewModel.rescheduleTask(newDue)
                    },
                    onDismiss = { showRescheduleDialog = false },
                )
            } else {
                showRescheduleDialog = false
            }
        }
    }
}
