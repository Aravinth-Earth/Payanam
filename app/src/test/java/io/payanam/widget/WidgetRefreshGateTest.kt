//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.widget

import android.os.Handler
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class WidgetRefreshGateTest {
    private var now = 0L
    private var refreshes = 0

    // Moves the injected clock and the looper together, so the gate's delays line up with the scheduler.
    private fun advance(millis: Long) {
        now += millis
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
    }

    private fun gate() = WidgetRefreshGate(Handler(Looper.getMainLooper()), WINDOW_MS) { now }

    @Test
    fun `the first claim inside the window runs immediately`() {
        assertTrue(gate().request { refreshes++ })

        assertEquals(1, refreshes)
    }

    @Test
    fun `rejected claims coalesce into one trailing refresh at the window end`() {
        val gate = gate()
        assertTrue(gate.request { refreshes++ })
        advance(500)
        assertFalse(gate.request { refreshes++ })
        advance(500)
        assertFalse(gate.request { refreshes++ })

        advance(WINDOW_MS - 1_001)

        assertEquals("the trailing refresh must not run before the window ends", 1, refreshes)

        advance(1)

        assertEquals("both rejected claims must coalesce into one trailing refresh", 2, refreshes)

        advance(WINDOW_MS)

        assertEquals("the trailing refresh must fire exactly once", 2, refreshes)
    }

    @Test
    fun `a claim after the window elapses is accepted`() {
        val gate = gate()
        assertTrue(gate.request { refreshes++ })
        advance(WINDOW_MS)

        assertTrue(gate.request { refreshes++ })

        assertEquals(2, refreshes)
    }

    private companion object {
        private const val WINDOW_MS = 2_000L
    }
}
