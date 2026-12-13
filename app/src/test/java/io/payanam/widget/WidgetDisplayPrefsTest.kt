//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.widget

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WidgetDisplayPrefsTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `a written language reads back`() {
        WidgetDisplayPrefs.writeAppLanguage(context, "ta")

        assertEquals("ta", WidgetDisplayPrefs.appLanguage(context))
    }

    @Test
    fun `nothing written reads as absent so the caller falls back`() {
        assertNull(WidgetDisplayPrefs.appLanguage(context))
    }

    @Test
    fun `a second write replaces the first`() {
        WidgetDisplayPrefs.writeAppLanguage(context, "en")
        WidgetDisplayPrefs.writeAppLanguage(context, "ta")

        assertEquals("ta", WidgetDisplayPrefs.appLanguage(context))
    }
}
