//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.payanam.core.ui.text.LocalUiStrings

/** Android's idiom for a short list of choices: a sheet from the bottom edge. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
// no-test: rendered by DatabaseInitGatePreviewTest; the container is the platform's idiom.
actual fun LogExportSheet(
    onDismiss: () -> Unit,
    onExportLatest: () -> Unit,
    onExportAll: () -> Unit,
) {
    val strings = LocalUiStrings.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                text = strings.settingsActionExportLogs,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
            )
            LogExportChoices(onExportLatest = onExportLatest, onExportAll = onExportAll)
        }
    }
}
