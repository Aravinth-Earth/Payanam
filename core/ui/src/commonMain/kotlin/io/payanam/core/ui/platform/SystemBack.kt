//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.core.ui.platform

import androidx.compose.runtime.Composable

/**
 * True where the operating system offers back navigation by itself.
 *
 * A gate's "back" is the same intent on both platforms but not the same control: Android has a system
 * gesture and a system button, the desktop has neither, so the same screen would either duplicate the
 * control or lose it. The screen asks this question rather than each platform building its own gate.
 */
// no-test: a constant per platform, exercised by the screens that branch on it.
expect fun hasSystemBackNavigation(): Boolean

/**
 * Wires the OS's own back gesture to [onBack] where the platform has one.
 *
 * A no-op on the desktop, which has no system back: the gate draws its own control there instead. Kept as
 * an expect because the Android answer is a library call from `androidx.activity`, and a shared screen that
 * called it directly would make that artifact a requirement of every target.
 */
@Composable
expect fun GateBackHandler(enabled: Boolean, onBack: () -> Unit)
