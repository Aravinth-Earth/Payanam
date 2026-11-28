//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.platform

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/** Android answers back with its own gesture and button, so a gate must not draw a second one. */
// no-test: a constant per platform, exercised by the screens that branch on it.
actual fun hasSystemBackNavigation(): Boolean = true

/** Android's system back, wired to the gate's own cancel. */
@Composable
actual fun GateBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}
