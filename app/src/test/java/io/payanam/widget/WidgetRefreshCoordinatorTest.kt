//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.widget

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.payanam.common.logging.UnifiedLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WidgetRefreshCoordinatorTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        UnifiedLogger.initialize(context, "test", 0)
    }

    @Test
    fun `overlapping refreshes publish in non-decreasing order and the last frame is the latest state`() = runTest {
        val coordinator = WidgetRefreshCoordinator(context, this)
        var latest = "A"
        val rendered = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()

        coordinator.request {
            rendered += latest
            if (latest == "A") gate.await()
            true
        }
        runCurrent()

        latest = "B"
        coordinator.request {
            rendered += latest
            true
        }
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("A", "B"), rendered)
        assertEquals("B", rendered.last())
        assertEquals(2L, coordinator.publishedGeneration())
    }

    @Test
    fun `a request during a render causes a re-read rather than a stale publish`() = runTest {
        val coordinator = WidgetRefreshCoordinator(context, this)
        var latest = "A"
        val rendered = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()

        coordinator.request {
            rendered += latest
            if (latest == "A") gate.await()
            true
        }
        runCurrent()

        latest = "B"
        coordinator.mint()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("A", "B"), rendered)
        assertEquals("B", rendered.last())
        assertEquals(2L, coordinator.publishedGeneration())
    }

    @Test
    fun `a throwing render releases the lock and does not advance published`() = runTest {
        val swallow = CoroutineExceptionHandler { _, _ -> }
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler) + swallow)
        val coordinator = WidgetRefreshCoordinator(context, scope)

        coordinator.request { error("boom") }
        advanceUntilIdle()
        assertEquals(0L, coordinator.publishedGeneration())

        coordinator.request { true }
        advanceUntilIdle()
        assertEquals(2L, coordinator.publishedGeneration())
    }

    @Test
    fun `a fresh request renders even after a previous publish`() = runTest {
        val coordinator = WidgetRefreshCoordinator(context, this)
        var renderCount = 0

        coordinator.request {
            renderCount++
            true
        }
        advanceUntilIdle()
        assertEquals(1, renderCount)

        coordinator.request {
            renderCount++
            true
        }
        advanceUntilIdle()
        assertEquals(2, renderCount)
    }

    @Test
    fun `forget drops deleted widget ids`() = runTest {
        val coordinator = WidgetRefreshCoordinator(context, this)
        coordinator.request(setOf(1, 2)) { true }
        advanceUntilIdle()
        assertEquals(setOf(1, 2), coordinator.publishedWidgetIds())

        coordinator.forget(listOf(1))

        assertEquals(setOf(2), coordinator.publishedWidgetIds())
    }

    @Test
    fun `a render for one widget does not skip a queued render for another`() = runTest {
        val coordinator = WidgetRefreshCoordinator(context, this)
        val rendered = mutableListOf<Int>()
        val gate = CompletableDeferred<Unit>()

        // Widget 1 renders (and blocks), then widget 2 is queued, then widget 1 again with a newer generation.
        coordinator.request(setOf(1)) {
            rendered += 1
            gate.await()
            true
        }
        runCurrent()
        coordinator.request(setOf(2)) {
            rendered += 2
            true
        }
        coordinator.request(setOf(1)) {
            rendered += 1
            true
        }
        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue("widget 2's queued render must not be skipped by a widget 1 render", rendered.contains(2))
    }
}
