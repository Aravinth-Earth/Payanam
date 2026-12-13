//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

/** Qualifies the application-lifetime [CoroutineScope] the widget render coordinator launches on. */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class WidgetRefreshScope

/**
 * Provides the process-wide scope widget renders run on.
 */
// no-test: Hilt provider for the app-scoped coroutine scope; covered indirectly by WidgetRefreshCoordinatorTest
@Module
@InstallIn(SingletonComponent::class)
object WidgetRefreshModule {
    /** One app-lifetime scope, so a render keeps running past the broadcast that requested it. */
    @Provides
    @Singleton
    @WidgetRefreshScope
    fun provideWidgetRefreshScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}
