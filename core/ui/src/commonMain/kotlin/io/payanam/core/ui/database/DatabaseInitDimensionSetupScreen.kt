//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.database

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.border
import io.payanam.core.ui.components.DimensionEditorContainer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.payanam.core.ui.components.DimensionBadgeLabelRow
import io.payanam.core.ui.components.DimensionColorHexOptions
import io.payanam.core.ui.components.DimensionColorPicker
import io.payanam.core.ui.components.DimensionIconPicker
import io.payanam.core.ui.components.PayanamAlertDialog
import io.payanam.core.ui.components.TestTags
import io.payanam.core.ui.components.colorFromHex
import io.payanam.core.ui.model.DimensionIconCatalog
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.text.formatArgs
import io.payanam.core.ui.text.UiStrings
import io.payanam.presentation.database.NewDatabaseDimensionInput
import io.payanam.shared.logging.AppLogger
import io.payanam.shared.logging.UnifiedLogger
import java.util.Locale

/**
 * The first-run dimension setup: nine slots, one decision.
 *
 * The screen has two states and one shape. Reading it shows the nine that will be created; tapping Edit turns
 * the same nine into targets. A slot never moves between the two, because the set is the thing being looked
 * at and a person should not have to re-find what they just saw.
 */
@Composable
fun MandatoryDimensionSetupSection(
    isSaving: Boolean,
    onSave: (List<NewDatabaseDimensionInput>) -> Unit,
    /**
     * The debug-log exporter, supplied by the platform.
     *
     * A slot rather than a call, because the exporter writes a log file to the platform's own storage and
     * reads its copy from Android's R class. A shared screen that called it would be unbuildable on the
     * desktop for no user-visible reason - the desktop passes a no-op slot instead of a parallel exporter.
     */
    debugLogExport: (@Composable () -> Unit)? = null,
    /**
     * The set a previous attempt confirmed and lost, when the platform still has it.
     *
     * The defaults are the right answer to "nothing has happened yet"; this is the answer to "something did
     * happen and it was not kept", which is the only case where asking the user to redo nine edits is worse
     * than a longer first frame.
     */
    initialDimensions: List<NewDatabaseDimensionInput>? = null,
) {
    val logger = AppLogger.current
    val strings = LocalUiStrings.current
    var validationError by remember { mutableStateOf<DimensionSetupError?>(null) }
    // A restored set opens in the edit view: the screen's job is now "check these", not "here are ours".
    val restoredItems = remember(initialDimensions) { initialDimensions?.map { it.toUiItem() } }
    var editingSlots by rememberSaveable { mutableStateOf(restoredItems != null) }
    var editTargetDimensionId by rememberSaveable { mutableStateOf<String?>(null) }
    var editTargetIsAddMode by rememberSaveable { mutableStateOf(false) }
    var editLabel by rememberSaveable { mutableStateOf("") }
    var editColorHex by rememberSaveable { mutableStateOf(DimensionColorHexOptions.first()) }
    var editIconKey by rememberSaveable { mutableStateOf(DimensionIconCatalog.defaultIconKeyForDimensionId(null)) }
    var editIsActive by rememberSaveable { mutableStateOf(true) }
    // The sheet has three steps rather than a dialog inside a dialog: on a phone a second sheet over
    // the first would cover the thing being edited twice.
    var editorStage by rememberSaveable { mutableStateOf(DimensionEditorStage.NAME) }
    var editError by remember { mutableStateOf<String?>(null) }
    var deleteTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    var duplicateNameIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var duplicateColorIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var duplicateIconIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val defaults = remember { defaultNewDatabaseDimensionInputs(strings) }
    val defaultItems = remember(defaults) { defaults.map { it.toUiItem() } }
    // Saved across process death: the nine are the user's edits by then, and losing them to a rotation would
    // send them back to a screen that no longer matches what they had arranged.
    val editableDimensions =
        rememberSaveable(saver = DimensionSetupListSaver) {
            mutableStateListOf(*(restoredItems ?: defaultItems).toTypedArray())
        }

    val editingItem = editableDimensions.firstOrNull { it.id == editTargetDimensionId }
    val editorOpen = editTargetIsAddMode || editingItem != null
    val activeCount = editableDimensions.count { it.isEnabled }

    fun closeEditor() {
        editTargetDimensionId = null
        editTargetIsAddMode = false
        editError = null
        editorStage = DimensionEditorStage.NAME
    }

    fun openEditor(item: DimensionSetupUiItem?) {
        editTargetDimensionId = item?.id
        editTargetIsAddMode = item == null
        editLabel = item?.label.orEmpty()
        editColorHex = item?.colorHex ?: DimensionColorHexOptions.first()
        editIconKey = item?.iconKey ?: DimensionIconCatalog.defaultIconKeyForDimensionId(null)
        editIsActive = item?.isEnabled ?: true
        editorStage = DimensionEditorStage.NAME
        editError = null
        validationError = null
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = strings.dbInitDimensionSetupTitle,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    editingSlots = !editingSlots
                    if (!editingSlots) closeEditor()
                },
                enabled = !isSaving,
            ) {
                Text(if (editingSlots) strings.locDone else strings.locEdit)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text =
                    if (editingSlots) {
                        if (activeCount == editableDimensions.size) {
                            strings.dbInitDimensionSetupCount.formatArgs(editableDimensions.size)
                        } else {
                            strings.dbInitDimensionSetupCountActive.formatArgs(activeCount, editableDimensions.size)
                        }
                    } else {
                        strings.dbInitDimensionSetupDefaultSummary.formatArgs(editableDimensions.size)
                    },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (editingSlots) {
                // Undoing the session, not starting one: after a few removals the nine are not easy to
                // re-create one by one, and they are the only thing this action can mean.
                TextButton(
                    onClick = {
                        editableDimensions.clear()
                        editableDimensions.addAll(defaultItems)
                        validationError = null
                        duplicateNameIds = emptySet()
                        duplicateColorIds = emptySet()
                        duplicateIconIds = emptySet()
                    },
                    enabled = !isSaving && editableDimensions.toList() != defaultItems,
                ) {
                    Text(strings.startupResetAction)
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            items(editableDimensions, key = { it.id }) { item ->
                DimensionSlot(
                    item = item,
                    editing = editingSlots,
                    modified = item != defaultItems.firstOrNull { it.id == item.id },
                    hasProblem =
                        item.id in duplicateNameIds ||
                            item.id in duplicateColorIds ||
                            item.id in duplicateIconIds,
                    onClick = { if (editingSlots) openEditor(item) },
                )
            }
            if (editingSlots) {
                item {
                    AddDimensionSlot(
                        enabled = !isSaving && editableDimensions.size < MAX_USER_DIMENSIONS,
                        onClick = { openEditor(null) },
                    )
                }
            }
        }
        if (editingSlots && editableDimensions.size >= MAX_USER_DIMENSIONS) {
            Text(
                text = strings.dbInitDimensionSetupErrorNoSlotsLeft,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        // Nothing active means nothing would be created, so the action waits rather than failing after a tap.
        val noActiveDimension = editableDimensions.none { it.isEnabled }
        if (noActiveDimension) {
            Text(
                text = strings.dbInitDimensionSetupErrorAtLeastOne,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        validationError?.let { error ->
            Text(
                text = error.copy(strings),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        Button(
            onClick = {
                val dimensionInputs =
                    editableDimensions.map {
                        NewDatabaseDimensionInput(
                            id = it.id,
                            label = it.label.trim(),
                            colorHex = it.colorHex,
                            isEnabled = it.isEnabled,
                            iconKey = it.iconKey,
                        )
                    }
                val validationResult = validateDimensionInputs(dimensionInputs)
                duplicateNameIds = validationResult.duplicateNameIds
                duplicateColorIds = validationResult.duplicateColorIds
                duplicateIconIds = validationResult.duplicateIconIds
                if (validationResult.error != null) {
                    validationError = validationResult.error
                    return@Button
                }
                validationError = null
                logger.i("DatabaseInitDimensionSetupScreen", "Submitting dimension setup")
                onSave(dimensionInputs)
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag(TestTags.DatabaseInit.DIMENSION_SETUP_CONTINUE_BUTTON),
            enabled = !isSaving && !noActiveDimension,
            shape = MaterialTheme.shapes.large,
        ) {
            if (isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp,
                )
            } else {
                Text(
                    text = strings.dbInitDimensionSetupContinueAction,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                )
            }
        }
        Text(
            text = strings.dbInitDimensionSetupChangeLaterNote,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        debugLogExport?.invoke()
    }

    if (editorOpen) {
        DimensionEditorContainer(onDismiss = { closeEditor() }) {
            DimensionEditor(
                strings = strings,
                isAddMode = editTargetIsAddMode,
                label = editLabel,
                colorHex = editColorHex,
                iconKey = editIconKey,
                isActive = editIsActive,
                error = editError,
                allDimensions = editableDimensions,
                editingId = editTargetDimensionId,
                onLabelChange = {
                    editLabel = it
                    editError = null
                },
                onColorChange = { editColorHex = it },
                onIconChange = { editIconKey = it },
                onActiveChange = { editIsActive = it },
                stage = editorStage,
                onStageChange = { editorStage = it },
                onCancel = { closeEditor() },
                onDelete = {
                    deleteTargetId = editTargetDimensionId
                    closeEditor()
                },
                onSave = {
                    val trimmed = editLabel.trim()
                    if (trimmed.isBlank()) {
                        editError = strings.dbInitDimensionSetupErrorNameRequired
                    } else if (editTargetIsAddMode) {
                        editableDimensions.add(
                            DimensionSetupUiItem(
                                id = generateDimensionId(trimmed, editableDimensions),
                                label = trimmed,
                                colorHex = editColorHex,
                                isEnabled = editIsActive,
                                iconKey = editIconKey,
                            ),
                        )
                        closeEditor()
                    } else {
                        val index = editableDimensions.indexOfFirst { it.id == editTargetDimensionId }
                        if (index >= 0) {
                            editableDimensions[index] =
                                editableDimensions[index].copy(
                                    label = trimmed,
                                    colorHex = editColorHex,
                                    isEnabled = editIsActive,
                                    iconKey = editIconKey,
                                )
                        }
                        closeEditor()
                    }
                    validationError = null
                    duplicateNameIds = emptySet()
                    duplicateColorIds = emptySet()
                    duplicateIconIds = emptySet()
                },
            )
        }
    }

    val deleteTarget = editableDimensions.firstOrNull { it.id == deleteTargetId }
    if (deleteTarget != null) {
        PayanamAlertDialog(
            onDismissRequest = { deleteTargetId = null },
            title = { Text(strings.dbInitDimensionSetupDeleteConfirmTitle) },
            text = { Text(strings.dbInitDimensionSetupDeleteConfirmBody) },
            confirmButton = {
                Button(
                    onClick = {
                        editableDimensions.removeAll { it.id == deleteTarget.id }
                        deleteTargetId = null
                        validationError = null
                        duplicateNameIds = emptySet()
                        duplicateColorIds = emptySet()
                        duplicateIconIds = emptySet()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(strings.locDelete)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargetId = null }) { Text(strings.settingsActionCancel) }
            },
        )
    }
}

/** One slot. The icon is the target and the name is the label, in the same place in both states. */
@Composable
private fun DimensionSlot(
    item: DimensionSetupUiItem,
    editing: Boolean,
    modified: Boolean,
    hasProblem: Boolean,
    onClick: () -> Unit,
) {
    val strings = LocalUiStrings.current
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                // A slot says its own state, because the picture cannot: greyed reads as "off" to a sighted
                // user and as nothing at all to a screen reader. The description goes on FIRST, so the tap
                // action from clickable lands on the same node - a merged description added afterwards left
                // the slot announced as text with no action, and TalkBack could not open it.
                .semantics(mergeDescendants = true) {
                    // The action is declared here, not only wired to the pointer: a merged node that carries a
                    // description but no click action is announced as text, and TalkBack cannot open the slot.
                    role = Role.Button
                    onClick(label = strings.locEdit) {
                        onClick()
                        true
                    }
                    contentDescription =
                        item.label +
                            if (!item.isEnabled) {
                                ", " + strings.settingsDisabled
                            } else {
                                ""
                            }
                }
                .then(if (editing) Modifier.clickable(onClick = onClick, onClickLabel = strings.locEdit) else Modifier)
                .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            Box(
                modifier =
                    Modifier
                        .size(56.dp)
                        .then(
                            if (hasProblem) {
                                Modifier.border(2.dp, MaterialTheme.colorScheme.error, CircleShape)
                            } else {
                                Modifier
                            },
                        )
                        .background(
                            if (item.isEnabled) {
                                colorFromHex(item.colorHex).copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            CircleShape,
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = DimensionIconCatalog.resolve(item.iconKey, item.id).imageVector,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint =
                        if (item.isEnabled) {
                            colorFromHex(item.colorHex)
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                )
            }
            // "Changed from the default" - a state, not a button, so it stays out of the tap target.
            if (editing && modified) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 4.dp, end = 4.dp)
                            .size(8.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
            }
        }
        Text(
            text = item.label.ifBlank { strings.dbInitDimensionSetupNamePlaceholder },
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color =
                if (item.isEnabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.outline
                },
        )
    }
}

@Composable
private fun AddDimensionSlot(enabled: Boolean, onClick: () -> Unit) {
    val strings = LocalUiStrings.current
    val tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier.size(56.dp).border(1.dp, tint, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(26.dp), tint = tint)
        }
        Text(
            text = strings.dbInitDimensionSetupAddNewAction,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The editor's content, in the platform's container.
 *
 * Three fields, three interactions: the name is typed here, while a colour and an icon are chosen - each in
 * the picker that holds its whole set. Nothing about a colour is guessed from a row of five swatches.
 */
@Composable
private fun DimensionEditor(
    strings: UiStrings,
    isAddMode: Boolean,
    label: String,
    colorHex: String,
    iconKey: String,
    isActive: Boolean,
    error: String?,
    allDimensions: List<DimensionSetupUiItem>,
    editingId: String?,
    stage: DimensionEditorStage,
    onLabelChange: (String) -> Unit,
    onColorChange: (String) -> Unit,
    onIconChange: (String) -> Unit,
    onActiveChange: (Boolean) -> Unit,
    onStageChange: (DimensionEditorStage) -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSave: () -> Unit,
) {
    val usedColors =
        allDimensions
            .filter { it.isEnabled }
            .filterNot { it.id == editingId }
            .map { it.colorHex.trim().uppercase(Locale.ROOT) }
            .toSet()
    val usedIcons = allDimensions.filterNot { it.id == editingId }.map { it.iconKey }.toSet()

    Column(
        modifier =
            Modifier
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .testTag(TestTags.DatabaseInit.DIMENSION_EDITOR),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (stage) {
            DimensionEditorStage.NAME -> {
                Text(
                    text =
                        if (isAddMode) {
                            strings.dbInitDimensionSetupAddDialogTitle
                        } else {
                            strings.dbInitDimensionSetupEditDialogTitle
                        },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier.size(40.dp).background(colorFromHex(colorHex).copy(alpha = 0.18f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = DimensionIconCatalog.resolve(iconKey, editingId ?: "dim_new").imageVector,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = colorFromHex(colorHex),
                        )
                    }
                    OutlinedTextField(
                        value = label,
                        onValueChange = onLabelChange,
                        modifier = Modifier.weight(1f).testTag(TestTags.DatabaseInit.DIMENSION_NAME_FIELD),
                        singleLine = true,
                        label = { Text(strings.dbInitDimensionSetupNameLabel) },
                        isError = error != null,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    )
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                // A colour and an icon are chosen, not typed: each row is one step into its whole set.
                EditorValueRow(
                    label = strings.dbInitDimensionSetupColorLabel,
                    swatch = colorFromHex(colorHex),
                    icon = null,
                    onClick = { onStageChange(DimensionEditorStage.COLOUR) },
                )
                EditorValueRow(
                    label = strings.dbInitDimensionSetupIconLabel,
                    swatch = null,
                    icon = DimensionIconCatalog.resolve(iconKey, editingId ?: "dim_new").imageVector,
                    onClick = { onStageChange(DimensionEditorStage.ICON) },
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = strings.widgetTrackingStatusActive,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = isActive, onCheckedChange = onActiveChange)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isAddMode) {
                        TextButton(onClick = onDelete) {
                            Text(strings.locDelete, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = onCancel) { Text(strings.settingsActionCancel) }
                    Button(onClick = onSave, enabled = label.isNotBlank()) { Text(strings.locSave) }
                }
            }

            DimensionEditorStage.COLOUR -> {
                StepHeader(
                    title = strings.dbInitDimensionSetupColorLabel,
                    back = strings.locBack,
                    onBack = { onStageChange(DimensionEditorStage.NAME) },
                )
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 36.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(DimensionColorHexOptions, key = { it }) { hex ->
                        val used = hex.trim().uppercase(Locale.ROOT) in usedColors
                        // A grid column has an exact width, so a fixed-size swatch placed directly in it is
                        // stretched into a pill. The cell is filled, and the swatch is centred inside it.
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(30.dp)
                                        .background(
                                            if (used) MaterialTheme.colorScheme.surfaceVariant else colorFromHex(hex),
                                            CircleShape,
                                        )
                                        .then(
                                            if (hex == colorHex) {
                                                Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable(enabled = !used) { onColorChange(hex) }
                                        .semantics { contentDescription = hex },
                            )
                        }
                    }
                }
                Text(
                    text = strings.dbInitDimensionSetupColorHelp,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(modifier = Modifier.weight(1f))
                    Button(onClick = { onStageChange(DimensionEditorStage.NAME) }) { Text(strings.locDone) }
                }
            }

            DimensionEditorStage.ICON -> {
                StepHeader(
                    title = strings.dbInitDimensionSetupIconLabel,
                    back = strings.locBack,
                    onBack = { onStageChange(DimensionEditorStage.NAME) },
                )
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 40.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(DimensionIconCatalog.options) { option ->
                        val used = option.key in usedIcons
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Box(
                            modifier =
                                Modifier
                                    .size(36.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (used) 0.4f else 1f), RoundedCornerShape(10.dp))
                                    .then(
                                        if (option.key == iconKey) {
                                            Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp))
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable(enabled = !used) { onIconChange(option.key) }
                                    .semantics { contentDescription = option.key },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                option.imageVector,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint =
                                    if (used) {
                                        MaterialTheme.colorScheme.outline
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                            )
                        }
                        }
                    }
                }
                Text(
                    text = strings.dbInitDimensionSetupIconHelp,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(modifier = Modifier.weight(1f))
                    Button(onClick = { onStageChange(DimensionEditorStage.NAME) }) { Text(strings.locDone) }
                }
            }
        }
    }
}

@Composable
private fun StepHeader(title: String, back: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack) { Text(back) }
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/** One field of the editor that is chosen rather than typed. */
@Composable
private fun EditorValueRow(
    label: String,
    swatch: Color?,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = Color.Transparent,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            swatch?.let { Box(modifier = Modifier.size(20.dp).background(it, CircleShape)) }
            icon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(20.dp)) }
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
        }
    }
}

/** Which body the editor sheet is showing. */
private enum class DimensionEditorStage { NAME, COLOUR, ICON }

/** How many fields one saved dimension carries: id, label, colour, enabled, icon. */
private const val FIELDS_PER_SAVED_DIMENSION = 5

/** Rows of a dimension list, saved one field per entry so a rotation keeps an edited set. */
private val DimensionSetupListSaver =
    listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<DimensionSetupUiItem>, Any>(
        save = { rows -> rows.flatMap { listOf(it.id, it.label, it.colorHex, it.isEnabled, it.iconKey) } },
        restore = { flat ->
            mutableStateListOf(
                *flat.chunked(FIELDS_PER_SAVED_DIMENSION)
                    .map {
                        DimensionSetupUiItem(
                            id = it[0] as String,
                            label = it[1] as String,
                            colorHex = it[2] as String,
                            isEnabled = it[3] as Boolean,
                            iconKey = it[4] as String,
                        )
                    }.toTypedArray(),
            )
        },
    )

private fun NewDatabaseDimensionInput.toUiItem() =
    DimensionSetupUiItem(
        id = id,
        label = label,
        colorHex = colorHex,
        isEnabled = isEnabled,
        iconKey = iconKey,
    )

/** Which copy the validation failed with, named rather than an Android resource id. */
private enum class DimensionSetupError {
    NO_SLOTS_LEFT,
    AT_LEAST_ONE_REQUIRED,
    NAME_REQUIRED,
    UNIQUE_NAMES,
    UNIQUE_COLORS,
    UNIQUE_ICONS,
}

/** Resolves the copy for [error] in the active language. */
private fun DimensionSetupError.copy(strings: UiStrings): String =
    when (this) {
        DimensionSetupError.NO_SLOTS_LEFT -> strings.dbInitDimensionSetupErrorNoSlotsLeft
        DimensionSetupError.AT_LEAST_ONE_REQUIRED -> strings.dbInitDimensionSetupErrorAtLeastOne
        DimensionSetupError.NAME_REQUIRED -> strings.dbInitDimensionSetupErrorNameRequired
        DimensionSetupError.UNIQUE_NAMES -> strings.dbInitDimensionSetupErrorUniqueNames
        DimensionSetupError.UNIQUE_COLORS -> strings.dbInitDimensionSetupErrorUniqueColors
        DimensionSetupError.UNIQUE_ICONS -> strings.dbInitDimensionSetupErrorUniqueIcons
    }

private data class DimensionSetupValidationResult(
    val error: DimensionSetupError?,
    val duplicateNameIds: Set<String> = emptySet(),
    val duplicateColorIds: Set<String> = emptySet(),
    val duplicateIconIds: Set<String> = emptySet(),
)

private fun validateDimensionInputs(dimensionInputs: List<NewDatabaseDimensionInput>): DimensionSetupValidationResult {
    val activeDimensions = dimensionInputs.filter { it.isEnabled }
    if (dimensionInputs.size > MAX_USER_DIMENSIONS) {
        return DimensionSetupValidationResult(error = DimensionSetupError.NO_SLOTS_LEFT)
    }
    if (activeDimensions.isEmpty()) {
        return DimensionSetupValidationResult(error = DimensionSetupError.AT_LEAST_ONE_REQUIRED)
    }
    if (activeDimensions.any { it.label.trim().isEmpty() }) {
        return DimensionSetupValidationResult(error = DimensionSetupError.NAME_REQUIRED)
    }
    val duplicateNameIds =
        findDuplicateIds(
            rows = activeDimensions,
            keySelector = { it.label.trim().lowercase(Locale.ROOT) },
        )
    if (duplicateNameIds.isNotEmpty()) {
        return DimensionSetupValidationResult(
            error = DimensionSetupError.UNIQUE_NAMES,
            duplicateNameIds = duplicateNameIds,
        )
    }
    val duplicateColorIds =
        findDuplicateIds(
            rows = activeDimensions,
            keySelector = { it.colorHex.trim().uppercase(Locale.ROOT) },
        )
    if (duplicateColorIds.isNotEmpty()) {
        return DimensionSetupValidationResult(
            error = DimensionSetupError.UNIQUE_COLORS,
            duplicateColorIds = duplicateColorIds,
        )
    }
    val duplicateIconIds =
        findDuplicateIds(
            rows = dimensionInputs,
            keySelector = { it.iconKey.trim().ifEmpty { DimensionIconCatalog.defaultIconKeyForDimensionId(it.id) } },
        )
    if (duplicateIconIds.isNotEmpty()) {
        return DimensionSetupValidationResult(
            error = DimensionSetupError.UNIQUE_ICONS,
            duplicateIconIds = duplicateIconIds,
        )
    }
    return DimensionSetupValidationResult(error = null)
}

private fun findDuplicateIds(
    rows: List<NewDatabaseDimensionInput>,
    keySelector: (NewDatabaseDimensionInput) -> String,
): Set<String> {
    val idsByKey = linkedMapOf<String, MutableList<String>>()
    rows.forEach { row ->
        val key = keySelector(row)
        idsByKey.getOrPut(key) { mutableListOf() }.add(row.id)
    }
    return idsByKey.values
        .filter { it.size > 1 }
        .flatten()
        .toSet()
}

private data class DimensionSetupUiItem(
    val id: String,
    val label: String,
    val colorHex: String,
    val isEnabled: Boolean,
    val iconKey: String,
)

private fun generateDimensionId(
    label: String,
    existing: List<DimensionSetupUiItem>,
): String {
    val slug =
        label
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "custom" }
    val base = "dim_$slug"
    if (existing.none { it.id == base }) {
        return base
    }
    var suffix = 2
    while (existing.any { it.id == "${base}_$suffix" }) {
        suffix++
    }
    return "${base}_$suffix"
}
