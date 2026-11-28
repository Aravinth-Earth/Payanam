//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.payanam.core.ui.text.LocalUiStrings

/** The desktop's idiom for the same list: a dialog, because a sheet has no edge to come from. */
@Composable
// no-test: rendered by DatabaseInitGatePreviewTest; the container is the platform's idiom.
actual fun LogExportSheet(
    onDismiss: () -> Unit,
    onExportLatest: () -> Unit,
    onExportAll: () -> Unit,
) {
    val strings = LocalUiStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.settingsActionExportLogs) },
        text = { LogExportChoices(onExportLatest = onExportLatest, onExportAll = onExportAll) },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.settingsActionCancel) }
        },
    )
}
