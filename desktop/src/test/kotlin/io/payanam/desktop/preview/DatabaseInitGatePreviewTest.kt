//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.desktop.preview

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.performClick
import io.payanam.core.ui.database.defaultNewDatabaseDimensionInputs
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.payanam.core.ui.components.LogExportAction
import io.payanam.core.ui.components.LogExportSheet
import io.payanam.core.ui.database.DatabaseInitScreen
import io.payanam.core.ui.text.UiLanguage
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import io.payanam.core.ui.database.MandatoryDimensionSetupSection
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import io.payanam.core.ui.text.LocalUiStrings
import io.payanam.core.ui.text.UiStrings
import io.payanam.core.ui.theme.PayanamTheme
import io.payanam.presentation.database.DatabaseInitViewModel
import io.payanam.shared.database.DatabaseHealthCheck
import io.payanam.shared.database.DatabaseHealthReport
import java.io.File
import java.lang.reflect.Proxy
import org.junit.Test
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.jetbrains.skia.Image

/**
 * The first-run gates, rendered from code - no APK, no device.
 *
 * These screens are the one case where a fixture database is the wrong tool: they are what the app shows
 * when there is NO database, so the state that matters is absence. What they need instead is the rest of
 * `DatabaseInitViewModel`'s collaborators, and only three of those are ever touched before a user acts -
 * the path resolver, the health check and the session flag. The others are answered by
 * [previewStub], a proxy that returns a harmless default for anything not overridden, so the harness
 * does not carry a fake for every member of every interface in the app.
 *
 * Everything reachable here is rendered as a person would see it: the tour is skipped by the same flag the
 * platform sets, and the create form is opened by the screen's own parameter.
 */
class DatabaseInitGatePreviewTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun renderTheFirstRunGatesInBothThemesAndLanguages() {
        val out = File(System.getenv("PAYANAM_RENDER_OUT") ?: "/tmp/payanam-gates").apply { mkdirs() }
        // The third gate takes no ViewModel at all: it is the shared dimension section, so the same
        // preview renders it with the same slot the screen passes it.
        val states =
            listOf(
                "choose",
                "passphrase",
                "passphrase-short",
                "passphrase-mismatch",
                "dimensions",
                                "dimensions-edit",
                "dimensions-invalid",
                "dimensions-icon",
                "dimensions-colour",
                "dimensions-add",
                "export-sheet",
            )
        // Which row the chooser's primary button sits on, per theme, in English. Tamil must land on the
        // same one: a gate whose controls move when the language changes is a different screen per user.
        val createButtonTops = mutableMapOf<Boolean, Float>()
        // The passphrase submit must sit on the same row while the person types: the rule row, the
        // status line and the error outline all change around it, and none of them may move it.
        val passphraseButtonTops = mutableMapOf<String, Float>()
        for (dark in listOf(false, true)) {
            for (language in listOf(UiLanguage.ENGLISH, UiLanguage.TAMIL)) {
                for (state in states) {
                    runDesktopComposeUiTest(width = 412, height = 915) {
                        setContent {
                            val screenStrings = UiStrings.of(language)
                            CompositionLocalProvider(LocalUiStrings provides screenStrings) {
                            PayanamTheme(darkTheme = dark, dynamicColor = false, language = language) {
                                if (state == "export-sheet") {
                                    PreviewExportSheet()
                                } else if (state.startsWith("dimensions")) {
                                    PreviewDimensionGate(screenStrings)
                                } else {
                                    DatabaseInitScreen(
                                        onDatabaseReady = {},
                                        viewModel = previewViewModel(screenStrings),
                                        onImportFileSelected = {},
                                        language = language,
                                        onboardingIntroAlreadyCompleted = true,
                                        beginAtDatabaseCreation = state.startsWith("passphrase"),
                                        debugLogExport = { PreviewLogExportSlot(screenStrings) },
                                    )
                                }
                            }
                            }
                        }
                        waitForIdle()
                        // The custom modes are reached the way a person reaches them - a tap - so the frames
                        // show the screen's own state, not a parameter invented for the preview.
                        if (state.startsWith("passphrase")) {
                            val top =
                                onNodeWithTag(
                                    io.payanam.core.ui.components.TestTags.DatabaseInit
                                        .PASSPHRASE_SUBMIT_BUTTON,
                                ).fetchSemanticsNode().boundsInRoot.top
                            val key = "" + dark + "-" + language.name
                            val first = passphraseButtonTops.getOrPut(key) { top }
                            check(kotlin.math.abs(first - top) < 1f) {
                                "the passphrase submit moved in " + state + ": " + first + " vs " + top
                            }
                        }
                        if (state == "passphrase-short") {
                            onNodeWithTag(
                                io.payanam.core.ui.components.TestTags.DatabaseInit.PASSPHRASE_FIELD,
                            ).performTextInput("abc")
                            waitForIdle()
                        }
                        if (state == "passphrase-mismatch") {
                            onNodeWithTag(
                                io.payanam.core.ui.components.TestTags.DatabaseInit.PASSPHRASE_FIELD,
                            ).performTextInput("E2ETestPass!2026")
                            onNodeWithTag(
                                io.payanam.core.ui.components.TestTags.DatabaseInit.PASSPHRASE_CONFIRM_FIELD,
                            ).performTextInput("E2ETestPass!2025")
                            waitForIdle()
                        }
                        if (state == "dimensions-edit" || state == "dimensions-add" || state == "dimensions-invalid" ||
                                state == "dimensions-colour" || state == "dimensions-icon") {
                            onNodeWithText(UiStrings.of(language).locEdit)
                                .performClick()
                            waitForIdle()
                        }
                        if (state == "dimensions-colour" || state == "dimensions-icon") {
                            onNodeWithText(UiStrings.of(language).dbInitDimensionSetupAddNewAction)
                                .performClick()
                            waitForIdle()
                            val row =
                                if (state == "dimensions-colour") {
                                    UiStrings.of(language).dbInitDimensionSetupColorLabel
                                } else {
                                    UiStrings.of(language).dbInitDimensionSetupIconLabel
                                }
                            onNodeWithText(row).performClick()
                            waitForIdle()
                        }
                        if (state == "dimensions-edit") {
                            // The slot is opened by a finger and announced by a screen reader; both need the
                            // same node to carry an action, not just a description.
                            onNodeWithContentDescription(
                                defaultNewDatabaseDimensionInputs(UiStrings.of(language))[0].label,
                            ).assertHasClickAction()
                        }
                        if (state == "dimensions-invalid") {
                            // Reached the way a person reaches it: two dimensions given the same name, then
                            // Continue. The screen must say which two, not just that something is wrong.
                            val defaults = defaultNewDatabaseDimensionInputs(UiStrings.of(language))
                            onNodeWithText(defaults[1].label).performClick()
                            waitForIdle()
                            onNodeWithTag(
                                io.payanam.core.ui.components.TestTags.DatabaseInit.DIMENSION_NAME_FIELD,
                            ).performTextClearance()
                            onNodeWithTag(
                                io.payanam.core.ui.components.TestTags.DatabaseInit.DIMENSION_NAME_FIELD,
                            ).performTextInput(defaults[0].label)
                            onNodeWithText(UiStrings.of(language).locSave).performClick()
                            waitForIdle()
                            onNodeWithTag(
                                io.payanam.core.ui.components.TestTags.DatabaseInit
                                    .DIMENSION_SETUP_CONTINUE_BUTTON,
                            ).performClick()
                            waitForIdle()
                        }
                        if (state == "dimensions-add") {
                            onNodeWithText(UiStrings.of(language).dbInitDimensionSetupAddNewAction)
                                .performClick()
                            waitForIdle()
                        }
                        if (state == "choose") {
                            val top =
                                onNodeWithTag(
                                    io.payanam.core.ui.components.TestTags.DatabaseInit
                                        .CREATE_DATABASE_BUTTON,
                                ).fetchSemanticsNode().boundsInRoot.top
                            if (language == UiLanguage.ENGLISH) {
                                createButtonTops[dark] = top
                            } else {
                                val english = createButtonTops.getValue(dark)
                                check(kotlin.math.abs(english - top) < 1f) {
                                    "the create button moved between languages: english=$english tamil=$top"
                                }
                            }
                        }
                        val name = "gate-$state-${if (dark) "dark" else "light"}-${language.name.lowercase()}.png"
                        if (state == "dimensions-add" || state == "dimensions-colour" || state == "dimensions-icon") {
                            // The editor is its own window, so the frame is captured from the tagged surface
                            // that window renders: title, fields and both actions, which is what the person
                            // in front of it sees.
                            val bitmap =
                                onNodeWithTag(io.payanam.core.ui.components.TestTags.DatabaseInit.DIMENSION_EDITOR)
                                    .captureToImage()
                            val bytes =
                                Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData()
                                    ?.bytes ?: error("encodeToData returned null")
                            File(out, name).writeBytes(bytes)
                        } else {
                            // The choices render INSIDE a dialog, which the desktop opens as its own window:
                            // capture the tagged container rather than the root, so the frame is the thing a
                            // person sees after tapping the trigger.
                            val bitmap =
                                if (state == "export-sheet") {
                                    onNodeWithTag(io.payanam.core.ui.components.TestTags.LogExport.SHEET)
                                        .captureToImage()
                                } else {
                                    onRoot().captureToImage()
                                }
                            val bytes =
                                Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData()
                                    ?.bytes ?: error("encodeToData returned null")
                            File(out, name).writeBytes(bytes)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Android's log-export slot, laid out the way Android lays it out.
 *
 * The shared screen takes the exporter as a slot because it writes to the platform's storage; a preview
 * that passed nothing would show a gate with two fewer controls than the one on a phone, which is exactly
 * the kind of difference a review is meant to see. This mirrors `DatabaseInitLogExportActions`.
 */
@Composable
private fun PreviewLogExportSlot(strings: UiStrings) {
    LogExportAction(onExportLatest = {}, onExportAll = {})
}

/** The desktop container, opened: the dialog the trigger shows. */
@Composable
private fun PreviewExportSheet() {
    LogExportSheet(onDismiss = {}, onExportLatest = {}, onExportAll = {})
}

/**
 * The dimension gate, at the same padding the database gate gives it.
 *
 * `MandatoryDimensionSetupSection` needs no ViewModel - it loads the nine default dimensions itself - so
 * this is the real section, not a re-creation, and the logging slot is the same one the other gates use.
 */
@Composable
private fun PreviewDimensionGate(strings: UiStrings) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        MandatoryDimensionSetupSection(
            isSaving = false,
            onSave = {},
            debugLogExport = { PreviewLogExportSlot(strings) },
        )
    }
}

/**
 * A ViewModel over stubs: no database is present, so this is the state the gate exists for.
 *
 * The path resolver answers from a directory that does not exist, which is what makes the health check
 * report "not healthy, nothing to repair" - the fresh-install branch.
 */
internal fun previewViewModel(strings: UiStrings): DatabaseInitViewModel {
    val previewRoot = File(System.getProperty("java.io.tmpdir"), "payanam-preview").apply { mkdirs() }
    val databaseFile = File(previewRoot, "preview.db")
    val sessionOpen = MutableStateFlow(false)

    return DatabaseInitViewModel(
        appSettingsRepository = previewStub("appSettingsRepository"),
        databaseSessionManager = previewStub("databaseSessionManager", mapOf("isSessionOpen" to false, "sessionOpenState" to sessionOpen)),
        lifeDimensionCatalogRepository = previewStub("lifeDimensionCatalogRepository"),
        strings = strings,
        healthCheck =
            previewStub<DatabaseHealthCheck>(
                "healthCheck",
                mapOf(
                    "check" to
                        DatabaseHealthReport(
                            isHealthy = false,
                            errorMessage = null,
                            needsRepair = false,
                            needsMigration = false,
                            detectedVersion = null,
                        ),
                ),
            ),
        databasePathResolver =
            previewStub(
                "databasePathResolver",
                mapOf(
                    "databaseDirectory" to previewRoot.absolutePath,
                    "databaseFilePath" to databaseFile.absolutePath,
                ),
            ),
        encryptionProbe = previewStub("encryptionProbe"),
        documentSource = previewStub("documentSource"),
        databaseInitFlagWriter = previewStub("databaseInitFlagWriter"),
        databaseInitFlagReader = previewStub("databaseInitFlagReader"),
        databaseInitWalConsolidator = previewStub("databaseInitWalConsolidator"),
        dimensionSetupPersister = previewStub("dimensionSetupPersister"),
        encryptionStateCheckpoint = previewStub("encryptionStateCheckpoint"),
        passphraseVault = previewStub("passphraseVault"),
    )
}

/**
 * A proxy over an interface: [overrides] answers by method name, everything else gets a default.
 *
 * Defaults are the quietest value of each shape a collaborator returns here - false, null, an empty flow -
 * so a preview renders instead of throwing when a screen asks a question the fixture has no answer for. A
 * method that is called and then misbehaves should be added to [overrides] rather than guessed at.
 */
@Suppress("UNCHECKED_CAST")
internal inline fun <reified T> previewStub(name: String, overrides: Map<String, Any?> = emptyMap()): T =
    Proxy.newProxyInstance(
        T::class.java.classLoader,
        arrayOf(T::class.java),
    ) { _, method, _ ->
        if (method.declaringClass == Any::class.java) {
            return@newProxyInstance when (method.name) {
                "toString" -> "previewStub($name)"
                "hashCode" -> name.hashCode()
                "equals" -> false
                else -> null
            }
        }
        if (overrides.containsKey(method.name)) return@newProxyInstance overrides[method.name]
        when {
            method.returnType == Boolean::class.javaPrimitiveType -> false
            method.returnType == Int::class.javaPrimitiveType -> 0
            method.returnType == Long::class.javaPrimitiveType -> 0L
            method.returnType == Double::class.javaPrimitiveType -> 0.0
            Flow::class.java.isAssignableFrom(method.returnType) -> flowOf(emptyList<Any>())
            else -> null
        }
    } as T
