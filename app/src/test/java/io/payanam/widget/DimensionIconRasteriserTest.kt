//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.widget

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.payanam.common.logging.UnifiedLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DimensionIconRasteriserTest {
    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        UnifiedLogger.initialize(context, "test", 0)
    }

    @Test
    fun `rasterises a simple vector to a tinted bitmap`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val tint = Color.RED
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
                PathNode.LineTo(0f, 24f),
                PathNode.Close,
            ),
        ).build()
        val bitmap = DimensionIconRasteriser.rasterise(context, "test_square", icon, tint, 48)
        assertNotNull(bitmap)
        assertEquals(48, bitmap!!.width)
        assertEquals(48, bitmap.height)
        // Interior pixel must carry the requested tint, not a transparent or untinted box.
        assertEquals(tint, bitmap.getPixel(24, 24))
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
    fun `cache writes a file on the first call and returns an equal-size bitmap on the second`() {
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
        val cacheFile = File(DimensionIconRasteriser.cacheDirectory(context), "test_cache-FFFF0000-64.png")
        assertTrue("cache file must exist after the first rasterise", cacheFile.exists())
    }

    @Test
    fun `an unwritable cache still yields a bitmap`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cacheDir = DimensionIconRasteriser.cacheDirectory(context)
        cacheDir.deleteRecursively()
        cacheDir.parentFile?.mkdirs()
        assertTrue("cache path must be a plain file to force an IOException", cacheDir.createNewFile())
        try {
            val icon = ImageVector.Builder(
                name = "test_unwritable_cache",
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

            val bitmap = DimensionIconRasteriser.rasterise(context, "test_unwritable_cache", icon, Color.RED, 32)

            assertNotNull("a cache write failure must not lose the rendered bitmap", bitmap)
            assertEquals(32, bitmap!!.width)
        } finally {
            cacheDir.delete()
        }
    }

    @Test
    fun `stale version-keyed cache directories are pruned and the current one is kept`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val root = File(context.cacheDir, "prune-test").apply { mkdirs() }
        val stale = File(root, "widget-icons-1").apply { mkdirs() }
        File(stale, "old.png").writeText("old")
        val current = File(root, "widget-icons-2").apply { mkdirs() }
        val currentFile = File(current, "keep.png").apply { writeText("keep") }
        val unrelated = File(root, "other-cache").apply { mkdirs() }

        DimensionIconRasteriser.pruneStaleCacheDirectories(root, currentVersionCode = 2)

        assertFalse("a cache from another version must be deleted", stale.exists())
        assertTrue("the current version's cache must be kept", currentFile.exists())
        assertTrue("unrelated directories must be left alone", unrelated.exists())
    }

    @Test
    fun `returns null for a stroke-only path`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val strokeOnly = ImageVector.Builder(
            name = "test_stroke_only",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = listOf(
                PathNode.MoveTo(2f, 2f),
                PathNode.LineTo(22f, 22f),
            ),
            fill = null,
            stroke = SolidColor(androidx.compose.ui.graphics.Color.Black),
        ).build()

        assertNull(DimensionIconRasteriser.rasterise(context, "test_stroke_only", strokeOnly, Color.RED, 48))
    }

    @Test
    fun `returns null for a vector with no paths`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val emptyIcon = ImageVector.Builder(
            name = "test_empty",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).build()
        assertNull(DimensionIconRasteriser.rasterise(context, "test_empty", emptyIcon, Color.RED, 48))
    }

    @Test
    fun `returns null for a vector whose only path has no data`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val emptyPathIcon = ImageVector.Builder(
            name = "test_empty_path",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(pathData = emptyList()).build()
        assertNull(DimensionIconRasteriser.rasterise(context, "test_empty_path", emptyPathIcon, Color.RED, 48))
    }

    @Test
    fun `temp file is gone after a failed write`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dir = File(context.cacheDir, "widget-icons-failed-write").apply { mkdirs() }
        val cacheFile = File(dir, "target.png")
        val recycled = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { recycle() }

        assertThrows(RuntimeException::class.java) {
            DimensionIconRasteriser.writeCache(cacheFile, recycled)
        }

        val leftovers = dir.listFiles { file -> file.name.endsWith(".tmp") }
        assertTrue("temp file must be gone after a failed write", leftovers.isNullOrEmpty())
    }
}
