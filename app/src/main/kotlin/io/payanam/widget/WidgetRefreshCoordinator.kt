//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.widget

import android.content.Context
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.payanam.common.logging.UnifiedLogger
import io.payanam.di.WidgetRefreshScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Serialises widget renders process-wide and drops stale frames: one lock, a generation minted per
 * request, and the last published generation, so a slow render never overwrites a newer frame.
 */
@Singleton
class WidgetRefreshCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    @WidgetRefreshScope private val scope: CoroutineScope,
) {
    private val mutex = Mutex()
    private val generation = AtomicLong(0L)
    private val publishedAll = AtomicLong(0L)
    private val publishedByWidget = ConcurrentHashMap<Int, Long>()
    private val logger = UnifiedLogger.getInstance()

    /** Mints a generation and renders [render] on the app scope; the returned [Job] reports completion. */
    fun request(targetWidgetIds: Set<Int> = emptySet(), render: suspend () -> Boolean): Job {
        val gen = generation.incrementAndGet()
        logger.d(
            "WidgetRefreshCoordinator.request",
            "Widget render requested",
            mapOf("generation" to gen, "package" to context.packageName, "widgetIds" to targetWidgetIds.joinToString()),
        )
        return scope.launch {
            mutex.withLock {
                if (isAlreadyPublished(gen, targetWidgetIds)) return@withLock
                while (true) {
                    val snapshot = generation.get()
                    val ok = render()
                    if (!ok) break
                    if (generation.get() != snapshot) continue
                    if (targetWidgetIds.isEmpty()) {
                        publishedAll.set(snapshot)
                    } else {
                        targetWidgetIds.forEach { publishedByWidget[it] = snapshot }
                    }
                    break
                }
            }
        }
    }

    /** True when a published render at least as new as [gen] already covered every target. */
    private fun isAlreadyPublished(gen: Long, targetWidgetIds: Set<Int>): Boolean = if (targetWidgetIds.isEmpty()) {
        publishedAll.get() >= gen
    } else {
        targetWidgetIds.all { (publishedByWidget[it] ?: 0L) >= gen }
    }

    /** Advances the generation without rendering, invalidating any in-flight render. */
    fun mint() {
        generation.incrementAndGet()
    }

    /** The generation of the last successfully published full render, exposed for tests. */
    internal fun publishedGeneration(): Long = publishedAll.get()

    /** Drops published generations for widgets the system no longer hosts. */
    fun forget(widgetIds: Collection<Int>) {
        widgetIds.forEach { publishedByWidget.remove(it) }
    }

    /** Published per-widget generations, exposed so tests can assert deleted widgets are forgotten. */
    internal fun publishedWidgetIds(): Set<Int> = publishedByWidget.keys.toSet()
}

/** Hilt entry point so [TimeTrackingWidgetProvider.requestUpdate] can mint from a static context. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetRefreshCoordinatorEntryPoint {
    /** Resolves the process-wide render coordinator. */
    fun widgetRefreshCoordinator(): WidgetRefreshCoordinator
}
