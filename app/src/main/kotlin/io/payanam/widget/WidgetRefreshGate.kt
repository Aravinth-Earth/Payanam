//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.widget

import android.os.Handler
import android.os.SystemClock

/** Bounds unprotected-broadcast renders to one per window, with a trailing refresh keeping the last change. */
internal class WidgetRefreshGate(
    private val handler: Handler,
    private val windowMs: Long,
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
) {
    private var windowOwnerMs = -windowMs
    private var pendingTrailing: Runnable? = null

    /** Runs [refresh] now when the window is free; otherwise schedules the trailing refresh and returns false. */
    fun request(refresh: () -> Unit): Boolean {
        val now = clockMs()
        if (now - windowOwnerMs >= windowMs) {
            windowOwnerMs = now
            refresh()
            return true
        }
        if (pendingTrailing == null) {
            val trailing = Runnable {
                pendingTrailing = null
                windowOwnerMs = clockMs()
                refresh()
            }
            pendingTrailing = trailing
            handler.postDelayed(trailing, (windowOwnerMs + windowMs - now).coerceAtLeast(0L))
        }
        return false
    }
}
