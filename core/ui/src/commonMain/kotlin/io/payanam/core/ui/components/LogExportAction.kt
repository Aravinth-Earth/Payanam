//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.payanam.core.ui.text.LocalUiStrings

/**
 * The one way a person exports logs, wherever the app offers it.
 *
 * Exporting is a support action, not a screen decision, so it is a single quiet trigger that opens a
 * platform sheet with the two real choices - this session's log, or all of them. It used to be two
 * full-width outlined buttons on the database gate, again in the passphrase gates, and again in Settings:
 * four copies of the same pair, each drawing the same weight as the screens' own actions.
 *
 * The container is the platform's: a bottom sheet is the phone's shape for a short list of choices, and a
 * dialog is the desktop's. Both render [LogExportChoices], so the copy and the order cannot drift.
 */
@Composable
// no-test: rendered by DatabaseInitGatePreviewTest; the container is the platform's idiom.
fun LogExportAction(
    onExportLatest: () -> Unit,
    onExportAll: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val strings = LocalUiStrings.current
    var open by rememberSaveable { mutableStateOf(false) }

    TextButton(
        onClick = { open = true },
        enabled = enabled,
        modifier = modifier.testTag(TestTags.LogExport.TRIGGER),
    ) {
        Text(
            text = strings.settingsActionExportLogs,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (open) {
        LogExportSheet(
            onDismiss = { open = false },
            onExportLatest = {
                open = false
                onExportLatest()
            },
            onExportAll = {
                open = false
                onExportAll()
            },
        )
    }
}

/** The two choices, shared by the sheet and the dialog so their wording and order are one decision. */
@Composable
fun LogExportChoices(
    onExportLatest: () -> Unit,
    onExportAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalUiStrings.current
    Column(
        modifier = modifier.fillMaxWidth().testTag(TestTags.LogExport.SHEET),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        OutlinedButton(
            onClick = onExportLatest,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag(TestTags.LogExport.EXPORT_LATEST_BUTTON),
        ) {
            Text(strings.settingsActionExportLatestLog)
        }
        TextButton(
            onClick = onExportAll,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag(TestTags.LogExport.EXPORT_ALL_BUTTON),
        ) {
            Text(strings.settingsActionExportAllLogs)
        }
    }
}

/**
 * The platform's container for [LogExportChoices].
 *
 * Android answers with a bottom sheet, the desktop with a dialog. Kept as an expect because the difference
 * is the OS's idiom, not a design preference - and because a shared `ModalBottomSheet` would not render on
 * the desktop at all.
 */
@Composable
expect fun LogExportSheet(
    onDismiss: () -> Unit,
    onExportLatest: () -> Unit,
    onExportAll: () -> Unit,
)
