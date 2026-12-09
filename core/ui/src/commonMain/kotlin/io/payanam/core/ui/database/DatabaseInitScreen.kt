//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.database

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.payanam.core.ui.components.IMPORT_PICKER_MIME
import io.payanam.core.ui.components.ImportDatabaseFileButton
import io.payanam.core.ui.components.PayanamAlertDialog
import io.payanam.core.ui.components.TestTags
import io.payanam.core.ui.onboarding.OnboardingIntroScreen
import io.payanam.core.ui.platform.GateBackHandler
import io.payanam.core.ui.platform.hasSystemBackNavigation
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.text.UiLanguage
import io.payanam.core.ui.text.formatArgs
import io.payanam.presentation.database.DatabaseInitViewModel
import io.payanam.presentation.database.NewDatabaseDimensionInput
import io.payanam.presentation.database.RestoreResult
import io.payanam.shared.database.DatabaseBootIssueType
import io.payanam.shared.logging.AppLogger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The database initialisation / import gate, rendered identically by every platform. Copy comes from
 * [LocalUiStrings], the ViewModel arrives as a parameter, and the platform-specific pieces are slots:
 * [onImportFileSelected] for the picker and [debugLogExport] for the exporter. */
@Composable
fun DatabaseInitScreen(
    onDatabaseReady: () -> Unit,
    viewModel: DatabaseInitViewModel,
    onImportFileSelected: (Array<String>) -> Unit,
    language: UiLanguage,
    debugLogExport: (@Composable () -> Unit)? = null,
    /** True when the host already showed the shared intro in this run, so the graph must not repeat it. */
    onboardingIntroAlreadyCompleted: Boolean = false,
    /** Records that the tour is done, so a LATER visit does not repeat it. The fact belongs to the
     * platform and must not live in the encrypted database: a reset deletes that, which is exactly what
     * brings the user back here. */
    onOnboardingCompleted: () -> Unit = {},
    /** Opens this gate at its CREATE form instead of the tour and the create/import chooser, for a reset:
     * the user knows the app, and only the passphrase for the replacing database is genuinely open. */
    beginAtDatabaseCreation: Boolean = false,
) {
    val strings = LocalUiStrings.current
    val logger = AppLogger.current
    val passphraseMismatchError = strings.dbPassphraseErrorMismatch
    val uiState by viewModel.uiState.collectAsState()

    var importPassphraseInput by rememberSaveable { mutableStateOf("") }
    // Seeded from the host for the same reason `hasFinishedOnboarding` is: the reset leg of the flow opens
    // this gate straight at the create form, and the user must never see the tour or the chooser it skips.
    var showCreatePassphraseForm by rememberSaveable { mutableStateOf(beginAtDatabaseCreation) }
    var createPassphrase by rememberSaveable { mutableStateOf("") }
    var createPassphraseConfirm by rememberSaveable { mutableStateOf("") }
    var createPassphraseError by rememberSaveable { mutableStateOf<String?>(null) }
    var showCreatePassphrase by rememberSaveable { mutableStateOf(false) }
    var showCreatePassphraseConfirm by rememberSaveable { mutableStateOf(false) }
    var showImportPassphrase by rememberSaveable { mutableStateOf(false) }
    // Seeded from the host, not hardcoded false: the desktop renders this same intro from its own startup
    // surface first and passes true, and that seed is what stops the second copy here. Android only has
    // this one, so it keeps the false default.
    var hasFinishedOnboarding by rememberSaveable { mutableStateOf(onboardingIntroAlreadyCompleted) }
    if (uiState.showCreateNewWipeConfirm) {
        PayanamAlertDialog(
            onDismissRequest = { viewModel.cancelCreateNewWipe() },
            title = { Text(strings.dbInitWipeConfirmTitle) },
            text = { Text(strings.dbInitWipeConfirmCreateNewBody) },
            confirmButton = {
                Button(
                    onClick = {
                        logger.i("DatabaseInitScreen", "User confirmed create new with wipe")
                        viewModel.confirmCreateNew(passphrase = createPassphrase)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(strings.locContinue) }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelCreateNewWipe() }) {
                    Text(strings.settingsActionCancel)
                }
            },
        )
    }
    if (uiState.showImportWipeConfirm) {
        PayanamAlertDialog(
            onDismissRequest = { viewModel.cancelImportWipe() },
            title = { Text(strings.dbInitWipeConfirmTitle) },
            text = { Text(strings.dbInitWipeConfirmImportBody) },
            confirmButton = {
                Button(
                    onClick = {
                        logger.i("DatabaseInitScreen", "User confirmed import with wipe")
                        viewModel.confirmImportAfterWipe(onSuccess = onDatabaseReady)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(strings.locContinue) }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelImportWipe() }) {
                    Text(strings.settingsActionCancel)
                }
            },
        )
    }
    when (uiState.restoreResult) {
        is RestoreResult.RestoredOk -> PayanamAlertDialog(
            onDismissRequest = { viewModel.dismissRestoreResult() },
            title = { Text(strings.dbInitWipeRestoreOkTitle) },
            text = { Text(strings.dbInitWipeRestoreOkBody) },
            confirmButton = {
                Button(onClick = { viewModel.dismissRestoreResult() }) {
                    Text(strings.locOk)
                }
            },
        )

        is RestoreResult.RestoreFailed -> PayanamAlertDialog(
            onDismissRequest = { viewModel.dismissRestoreResult() },
            title = { Text(strings.dbInitWipeRestoreFailedTitle) },
            text = { Text(strings.dbInitWipeRestoreFailedBody) },
            confirmButton = {
                Button(onClick = { viewModel.dismissRestoreResult() }) {
                    Text(strings.locOk)
                }
            },
        )

        null -> { /* nothing */ }
    }
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag(TestTags.DatabaseInit.SCREEN),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // No decorative mark above the gate. The screen already says what it is, and on the tour this
            // icon sat above the slide's own icon - two marks competing on a screen whose whole content is
            // one idea.
            // Folds the passphrase pause in too: the import is staged there, so a tap must not start a
            // second one over the only pre-import restore copy.
            val importInFlight = uiState.isImporting || uiState.awaitingImportPassphrase
            // Leaving the create form is one action with two ways in: the system's back where it exists,
            // and the gate's own control where it does not. Both reset the same five pieces of state, so
            // the reset lives here once instead of in a button and in a handler.
            val cancelPassphraseForm: () -> Unit = {
                logger.i("DatabaseInitScreen", "Create DB passphrase form cancelled")
                showCreatePassphraseForm = false
                createPassphrase = ""
                createPassphraseConfirm = ""
                createPassphraseError = null
                showCreatePassphrase = false
                showCreatePassphraseConfirm = false
            }

            when {
                uiState.awaitingDimensionSetup -> {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Shown here, not only in the status card: the flag is set on the NEXT launch
                            // and the user is sent straight back here, where a status-card message would
                            // already be scrolled away.
                            if (uiState.firstRunDimensionsNotSaved) {
                                LostFirstRunDimensionsNotice(
                                    message = strings.dbInitDimensionSetupNotSaved,
                                )
                            }
                            MandatoryDimensionSetupSection(
                                initialDimensions =
                                    decodeFirstRunDimensions(uiState.pendingFirstRunDimensionsEncoded),
                                isSaving = uiState.isCreating,
                                onSave = { dimensionInputs ->
                                    viewModel.completeNewDatabaseDimensionSetup(
                                        dimensionInputs = dimensionInputs,
                                        onSuccess = onDatabaseReady,
                                    )
                                },
                                // The section is shared, so the debug-log exporter comes in as a slot: it
                                // writes to Android's own storage and reads Android's Rclass, and the desktop
                                // passes nothing rather than a parallel exporter.
                                debugLogExport = debugLogExport,
                            )
                        }
                    }
                }

                uiState.awaitingImportPassphrase -> {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = strings.dbImportPassphrasePromptTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = strings.dbImportPassphrasePromptDesc,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedTextField(
                        value = importPassphraseInput,
                        onValueChange = { importPassphraseInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(strings.dbPassphraseInputLabel) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (importPassphraseInput.isNotBlank() && !uiState.isImporting) {
                                logger.i("DatabaseInitScreen", "Import passphrase submitted from IME action")
                                viewModel.resumeImportWithPassphrase(importPassphraseInput, onSuccess = {
                                    importPassphraseInput = ""
                                    showImportPassphrase = false
                                    onDatabaseReady()
                                })
                            }
                        }),
                        visualTransformation = if (showImportPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showImportPassphrase = !showImportPassphrase }) {
                                Icon(
                                    imageVector = if (showImportPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showImportPassphrase) strings.dbPassphraseHideToggle else strings.dbPassphraseShowToggle,
                                )
                            }
                        },
                        singleLine = true,
                        enabled = !uiState.isImporting,
                    )

                    uiState.importPassphraseError?.let { err ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = {
                            logger.i("DatabaseInitScreen", "Import passphrase submitted")
                            viewModel.resumeImportWithPassphrase(importPassphraseInput, onSuccess = {
                                importPassphraseInput = ""
                                showImportPassphrase = false
                                onDatabaseReady()
                            })
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        enabled = importPassphraseInput.isNotBlank() && !uiState.isImporting,
                    ) {
                        if (uiState.isImporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text(strings.dbImportPassphrasePromptAction)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            logger.i("DatabaseInitScreen", "Import passphrase cancelled")
                            importPassphraseInput = ""
                            showImportPassphrase = false
                            viewModel.cancelImportPassphrase()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        enabled = !uiState.isImporting,
                    ) {
                        Text(strings.settingsActionCancel)
                    }
                }

                showCreatePassphraseForm -> {
                    if (hasSystemBackNavigation()) {
                        // No in-screen control on Android: the system already has one, and a gate that drew
                        // its own duplicated it. What the removed button DID still has to happen, so the
                        // system's back is wired to the same cancel.
                        GateBackHandler(enabled = !uiState.isCreating, onBack = cancelPassphraseForm)
                    } else {
                        // The desktop has no system back, so the gate carries it - above the title, at the
                        // edge where a window's back belongs, and quiet because leaving is not the action
                        // this screen is asking for.
                        Row(modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = cancelPassphraseForm, enabled = !uiState.isCreating) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(strings.locBack)
                            }
                        }
                    }
                    Text(
                        text = strings.dbPassphraseSetupTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = strings.dbPassphraseNoRecoveryWarning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedTextField(
                        value = createPassphrase,
                        onValueChange = {
                            createPassphrase = it
                            createPassphraseError = null
                        },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag(TestTags.DatabaseInit.PASSPHRASE_FIELD),
                        label = { Text(strings.dbPassphraseInputLabel) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = if (showCreatePassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showCreatePassphrase = !showCreatePassphrase }) {
                                Icon(
                                    imageVector = if (showCreatePassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showCreatePassphrase) strings.dbPassphraseHideToggle else strings.dbPassphraseShowToggle,
                                )
                            }
                        },
                        singleLine = true,
                        enabled = !uiState.isCreating,
                    )
                    // The rules of THIS field, under THIS field, each one turning done as it is met. One
                    // combined sentence could only ever say the first thing still wrong; five items say
                    // what the password is made of, and a tick says which parts are already there.
                    PassphraseRuleRow(passphrase = createPassphrase)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = createPassphraseConfirm,
                        onValueChange = {
                            createPassphraseConfirm = it
                            createPassphraseError = null
                        },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag(TestTags.DatabaseInit.PASSPHRASE_CONFIRM_FIELD),
                        label = { Text(strings.dbPassphraseConfirmLabel) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = if (showCreatePassphraseConfirm) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showCreatePassphraseConfirm = !showCreatePassphraseConfirm }) {
                                Icon(
                                    imageVector = if (showCreatePassphraseConfirm) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showCreatePassphraseConfirm) strings.dbPassphraseHideToggle else strings.dbPassphraseShowToggle,
                                )
                            }
                        },
                        singleLine = true,
                        enabled = !uiState.isCreating,
                        isError = createPassphraseConfirm.isNotEmpty() && createPassphraseConfirm != createPassphrase,
                        // This field has one job - confirm the first one - so it gets one line, and only
                        // once there is something to confirm. The line is reserved so the button below does
                        // not move when the answer appears.
                        supportingText = {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(
                                            min =
                                                with(LocalDensity.current) {
                                                    MaterialTheme.typography.bodySmall.lineHeight.toDp()
                                                },
                                        ),
                            ) {
                                val confirmStatus =
                                    when {
                                        createPassphraseConfirm.isEmpty() -> ""
                                        createPassphraseConfirm != createPassphrase -> passphraseMismatchError
                                        else -> strings.dbPassphraseMatched
                                    }
                                if (confirmStatus.isNotEmpty()) {
                                    Text(
                                        text = confirmStatus,
                                        style = MaterialTheme.typography.bodySmall,
                                        color =
                                            if (createPassphraseConfirm != createPassphrase) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                    )
                                }
                            }
                        },
                    )

                    createPassphraseError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = {
                            val validation = validatePassphrase(createPassphrase)
                            if (!validation.isValid) {
                                createPassphraseError = passphraseValidationMessage(strings, validation.reasonCode)
                            } else if (createPassphrase != createPassphraseConfirm) {
                                createPassphraseError = passphraseMismatchError
                            } else {
                                logger.i("DatabaseInitScreen", "Create DB passphrase submitted")
                                viewModel.createNewDatabase(passphrase = createPassphrase)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag(TestTags.DatabaseInit.PASSPHRASE_SUBMIT_BUTTON),
                        // Offered only when it would succeed. "Both fields are not empty" let a user submit
                        // one character and learn the rule from an error after the fact.
                        enabled =
                            validatePassphrase(createPassphrase).isValid &&
                                createPassphrase == createPassphraseConfirm &&
                                !uiState.isCreating,
                    ) {
                        if (uiState.isCreating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text(strings.dbPassphraseSetupAction)
                        }
                    }
                }

                uiState.isChecking -> {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(strings.locCheckingDatabaseStatus)
                }

                uiState.bootIssue != null -> {
                    val bootIssue = uiState.bootIssue!!
                    val emphasizeUpdate = bootIssue.type == DatabaseBootIssueType.DB_TOO_NEW
                    val titleColor = if (emphasizeUpdate) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                    val containerColor = if (emphasizeUpdate) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    }
                    val onContainerColor = if (emphasizeUpdate) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    }
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = strings.locWarning,
                        modifier = Modifier.size(64.dp),
                        tint = titleColor,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = bootIssueTitleRes(bootIssue.type, strings),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = containerColor,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = bootIssueHeadlineRes(bootIssue.type, strings),
                                fontWeight = FontWeight.Bold,
                                color = onContainerColor,
                            )
                            Text(
                                text = bootIssueBodyText(bootIssue, uiState.corruptionMessage, strings),
                                color = onContainerColor,
                            )
                            Text(
                                text = if (emphasizeUpdate) {
                                    strings.dbInitIssueUpdateAppOrChooseOtherPath
                                } else {
                                    strings.locImportOrCreateNewDatabase
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = onContainerColor,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                    OutlinedButton(
                        onClick = {
                            logger.i(
                                "DatabaseInitScreen",
                                "Recheck database status clicked",
                                mapOf("issueType" to bootIssue.type.name),
                            )
                            viewModel.retryDatabaseStatusCheck()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        enabled = !uiState.isChecking && !uiState.isCreating && !uiState.isImporting,
                    ) {
                        Text(strings.dbInitActionRecheckDatabase)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    ImportDatabaseFileButton(
                        icon = Icons.Default.CloudUpload,
                        label = strings.locImportDatabaseFile,
                        logContext = "boot issue path",
                        enabled = !uiState.isCreating && !importInFlight,
                        showProgress = importInFlight,
                        onClick = { onImportFileSelected(IMPORT_PICKER_MIME) },
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedButton(
                        onClick = {
                            logger.i("DatabaseInitScreen", "Create new database clicked (boot issue path)", mapOf())
                            showCreatePassphraseForm = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag(TestTags.DatabaseInit.CREATE_DATABASE_BUTTON),
                        enabled = !uiState.isCreating && !uiState.isImporting,
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.locCreateNewEmptyDatabase)
                    }
                }

                uiState.databaseExists -> {
                    Text(
                        text = strings.locExistingDatabaseFound,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(strings.locSize, fontWeight = FontWeight.Medium)
                                Text(
                                    strings.settingsDatabaseSizeValue.formatArgs(uiState.databaseSizeKB),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(strings.locLastModified, fontWeight = FontWeight.Medium)
                                Text(
                                    uiState.lastModified?.takeIf { it > 0 }?.let {
                                        SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
                                            .format(Date(it))
                                    } ?: strings.locNotAvailable,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(strings.locTasks, fontWeight = FontWeight.Medium)
                                Text(uiState.taskCount.toString())
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(strings.locTimeEntries, fontWeight = FontWeight.Medium)
                                Text(uiState.timeEntryCount.toString())
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(strings.locJournalEntries, fontWeight = FontWeight.Medium)
                                Text(uiState.journeyEntryCount.toString())
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(strings.locNotes, fontWeight = FontWeight.Medium)
                                Text(uiState.noteCount.toString())
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(strings.locSchemaVersion, fontWeight = FontWeight.Medium)
                                Text(uiState.databaseSchemaVersion.toString())
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(
                        onClick = {
                            logger.i("DatabaseInitScreen", "Continue with existing database", mapOf("taskCount" to uiState.taskCount.toString()))
                            viewModel.continueWithExistingDatabase(onDatabaseReady)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        // Guards the worst outcome of this branch: a tap mid-import runs
                        // continueWithExistingDatabase() -> onDatabaseReady -> MainActivity.restartProcess(),
                        // killing the process before the import's own failure/restore path can run.
                        enabled = !uiState.isCreating && !uiState.isImporting,
                    ) {
                        Icon(Icons.Default.Storage, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.locContinueWithExistingDatabase)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    ImportDatabaseFileButton(
                        icon = Icons.Default.CloudUpload,
                        label = strings.locImportDatabaseFile,
                        logContext = "existing",
                        enabled = !uiState.isCreating && !importInFlight,
                        showProgress = importInFlight,
                        onClick = { onImportFileSelected(IMPORT_PICKER_MIME) },
                    )
                }

                else -> {
                    if (!hasFinishedOnboarding) {
                        OnboardingIntroScreen(
                            language = language,
                            onFinished = {
                                hasFinishedOnboarding = true
                                // The platform keeps the fact, so the wipe that sent the user here cannot
                                // resurrect the tour on the next visit.
                                onOnboardingCompleted()
                            },
                        )
                    } else {
                        // The subtitle that used to sit here repeated the screen: "no database found" is
                        // what a chooser between creating and importing already means, and the two buttons
                        // are the whole answer to it.
                        //
                        // The title keeps a two-line slot in every language. Tamil wraps it, English does
                        // not, and without the slot the extra line pushed both buttons down - the same
                        // screen in a different language is not a different layout. The slot is measured
                        // from the style's own line height, so a larger font setting grows it with the text
                        // instead of clipping it, and the text is centred inside it so neither language
                        // floats at the top of a box the other one fills.
                        val titleLineHeight =
                            with(LocalDensity.current) {
                                MaterialTheme.typography.headlineMedium.lineHeight.toDp()
                            }
                        Box(
                            modifier = Modifier.heightIn(min = titleLineHeight * 2),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings.locWelcomeToPayanam,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Spacer(modifier = Modifier.height(32.dp))
                        Button(
                            onClick = {
                                logger.i("DatabaseInitScreen", "Create new database (no existing) clicked", mapOf())
                                showCreatePassphraseForm = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag(TestTags.DatabaseInit.CREATE_DATABASE_BUTTON),
                            enabled = !uiState.isCreating && !uiState.isImporting,
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.locCreateNewEmptyDatabase)
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        ImportDatabaseFileButton(
                            icon = Icons.Default.CloudUpload,
                            label = strings.locImportDatabaseFile,
                            logContext = "no existing",
                            enabled = !uiState.isCreating && !importInFlight,
                            showProgress = importInFlight,
                            onClick = { onImportFileSelected(IMPORT_PICKER_MIME) },
                        )
                    }
                }
            }
            if (!uiState.awaitingDimensionSetup && (hasFinishedOnboarding || uiState.databaseExists || uiState.bootIssue != null || showCreatePassphraseForm || uiState.awaitingImportPassphrase || uiState.isChecking)) {
                Spacer(modifier = Modifier.height(16.dp))
                debugLogExport?.invoke()
            }

            uiState.errorMessage?.let { error ->
                Spacer(modifier = Modifier.height(16.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }
    }
}

/** The shortest passphrase [validatePassphrase] will accept, in characters. */
private const val PASSPHRASE_MIN_LENGTH = 12

/** The banner that says a previously confirmed life-dimension setup did not survive. Its own composable so
 * the notice has one stable semantics identity for a test to assert on, and its tone is neutral: nothing was
 * corrupted, the unsaved choice is simply not here any more. */
@Composable
internal fun LostFirstRunDimensionsNotice(message: String) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics { contentDescription = LOST_FIRST_RUN_DIMENSIONS_NOTICE_ID },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

/** The semantics identity [LostFirstRunDimensionsNotice] publishes. Internal so a test names the same
 * constant instead of retyping the literal, which would pass against a renamed id. */
internal const val LOST_FIRST_RUN_DIMENSIONS_NOTICE_ID = "First-run life dimensions were not saved"

/**
 * The four rules and the length, as items that complete one by one.
 *
 * A rule that is only read as prose is a rule someone checks after being rejected. A rule that turns into a
 * tick is a rule being followed. The labels are short because each one is a property of a password, not a
 * sentence: 12+, A-Z, a-z, 0-9, and a symbol.
 */
@Composable
private fun PassphraseRuleRow(passphrase: String) {
    val strings = LocalUiStrings.current
    val rules =
        listOf(
            PassphraseRule("12+", strings.dbPassphraseErrorMinLength, passphrase.length >= PASSPHRASE_MIN_LENGTH),
            PassphraseRule("A-Z", strings.dbPassphraseErrorUppercase, passphrase.any { it.isUpperCase() }),
            PassphraseRule("a-z", strings.dbPassphraseErrorLowercase, passphrase.any { it.isLowerCase() }),
            PassphraseRule("0-9", strings.dbPassphraseErrorDigit, passphrase.any { it.isDigit() }),
            PassphraseRule("!@#", strings.dbPassphraseErrorSymbol, passphrase.any { !it.isLetterOrDigit() }),
        )
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        rules.forEach { rule ->
            Surface(
                shape = MaterialTheme.shapes.small,
                color =
                    if (rule.isMet) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
            ) {
                Row(
                    modifier =
                        Modifier
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .semantics(mergeDescendants = true) { contentDescription = rule.description },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (rule.isMet) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = rule.label,
                        // A rule chip names a character class - 12+, A-Z, 0-9 - so its label is ASCII, not
                        // prose. The theme swaps in the Tamil family for Tamil screens, and that family's
                        // Latin glyphs are smaller at the same size; keeping these four characters on the
                        // platform's own sans is what makes the row the same weight in both languages.
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif,
                            ),
                        color =
                            if (rule.isMet) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                    )
                }
            }
        }
    }
}

/** One requirement of a passphrase, and whether the current one meets it. */
private data class PassphraseRule(
    val label: String,
    val description: String,
    val isMet: Boolean,
)

/** Validates a candidate passphrase: at least [PASSPHRASE_MIN_LENGTH] characters plus one uppercase,
 * lowercase, digit and symbol, returning the first failing rule as [PassphraseValidation.reasonCode]. Inlined
 * because `:core:database` is an Android library and this module is KMP; the rules are pure Kotlin. */
private fun validatePassphrase(passphrase: String): PassphraseValidation {
    if (passphrase.length < PASSPHRASE_MIN_LENGTH) {
        return PassphraseValidation(
            isValid = false,
            reasonCode = "min_length",
        )
    }
    if (!passphrase.any { it.isUpperCase() }) {
        return PassphraseValidation(
            isValid = false,
            reasonCode = "missing_uppercase",
        )
    }
    if (!passphrase.any { it.isLowerCase() }) {
        return PassphraseValidation(
            isValid = false,
            reasonCode = "missing_lowercase",
        )
    }
    if (!passphrase.any { it.isDigit() }) {
        return PassphraseValidation(
            isValid = false,
            reasonCode = "missing_digit",
        )
    }
    if (!passphrase.any { !it.isLetterOrDigit() }) {
        return PassphraseValidation(
            isValid = false,
            reasonCode = "missing_symbol",
        )
    }
    return PassphraseValidation(isValid = true, reasonCode = null)
}

/** Result of [validatePassphrase]: whether the candidate is acceptable, and when rejected the [reasonCode]
 * naming the first failed rule (e.g. `min_length`, `missing_symbol`). */
private data class PassphraseValidation(
    val isValid: Boolean,
    val reasonCode: String?,
)

/** Fields one encoded dimension carries: id, label, colour, enabled, icon. */
private const val DIMENSION_ROW_FIELD_COUNT = 5

/**
 * Reads the encoded set a failed save left behind, or null when there was none.
 *
 * The encoding belongs to the writer (`DatabaseInitViewModel`); this is its only reader, and a row that does
 * not decode is treated as absent rather than half-restored.
 */
private fun decodeFirstRunDimensions(encoded: String?): List<NewDatabaseDimensionInput>? {
    if (encoded.isNullOrBlank()) return null
    return runCatching {
        encoded
            .split('\u001E')
            .filter { it.isNotBlank() }
            .map { row ->
                val parts = row.split('\u001F')
                require(parts.size == DIMENSION_ROW_FIELD_COUNT) { "expected five fields" }
                NewDatabaseDimensionInput(
                    id = parts[0],
                    label = parts[1],
                    colorHex = parts[2],
                    isEnabled = parts[3] == "1",
                    iconKey = parts[4],
                )
            }
    }.getOrNull()
}
