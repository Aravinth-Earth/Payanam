//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.platform

import androidx.compose.runtime.Composable

/** The desktop has no system back, so the gate draws its own. */
// no-test: a constant per platform, exercised by the screens that branch on it.
actual fun hasSystemBackNavigation(): Boolean = false

/** Nothing to wire: the desktop gate draws its own back control instead of borrowing one. */
@Composable
actual fun GateBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // Intentionally empty.
}
