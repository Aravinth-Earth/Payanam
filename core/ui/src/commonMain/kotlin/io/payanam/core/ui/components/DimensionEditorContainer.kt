//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable

/**
 * Where one dimension is edited.
 *
 * The editor is the same content on every platform; the container is the platform's own idea of "a small
 * task on top of the screen". A phone pulls a sheet up from the edge it already reaches for; the desktop has
 * no edge to pull from, so the same content arrives as a dialog. Written as a slot composition rather than a
 * full-screen route because the nine slots must stay visible behind it - the person is changing one of them,
 * not leaving the set.
 */
// no-test: a container slot; its content belongs to the screen that composes it, and the gate preview renders that.
@Composable
expect fun DimensionEditorContainer(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
)
