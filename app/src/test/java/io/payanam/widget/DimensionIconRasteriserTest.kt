//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.widget

import android.app.Application
import android.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.payanam.common.logging.UnifiedLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DimensionIconRasteriserTest {
    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        UnifiedLogger.initialize(context, "test", 0)
    }

    @Test
    fun `rasterises a simple vector to a tinted bitmap`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val icon = ImageVector.Builder(
            name = "test_square",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(0f, 0f),
                PathNode.LineTo(24f, 0f),
                PathNode.LineTo(24f, 24f),
                PathNode.Close,
            ),
        ).build()
        val bitmap = DimensionIconRasteriser.rasterise(context, "test_square", icon, Color.BLACK, 48)
        assertNotNull(bitmap)
        assertEquals(48, bitmap!!.width)
        assertEquals(48, bitmap.height)
    }

    @Test
    fun `path nodes serialise to svg path data`() {
        val data = listOf(
            PathNode.MoveTo(1f, 2f),
            PathNode.LineTo(3f, 4f),
            PathNode.CurveTo(5f, 6f, 7f, 8f, 9f, 10f),
            PathNode.Close,
        ).toSvgPathData()
        assertEquals("M 1 2L 3 4C 5 6 7 8 9 10Z", data)
    }

    @Test
    fun `cache returns an equal-size bitmap on the second call`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val icon = ImageVector.Builder(
            name = "test_cache",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(0f, 0f),
                PathNode.LineTo(24f, 0f),
                PathNode.LineTo(24f, 24f),
                PathNode.Close,
            ),
        ).build()
        val first = DimensionIconRasteriser.rasterise(context, "test_cache", icon, Color.RED, 64)
        val second = DimensionIconRasteriser.rasterise(context, "test_cache", icon, Color.RED, 64)
        assertNotNull(first)
        assertNotNull(second)
        assertEquals(64, first!!.width)
        assertEquals(64, first.height)
        assertEquals(first.width, second!!.width)
        assertEquals(first.height, second.height)
    }
}
