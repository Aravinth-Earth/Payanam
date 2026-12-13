//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.core.graphics.PathParser
import io.payanam.common.logging.UnifiedLogger
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

/**
 * Rasterises a Compose [ImageVector] into a tinted [Bitmap] for RemoteViews.
 *
 * RemoteViews cannot draw a Compose vector, so every path is serialised to SVG path data and
 * rebuilt as an android.graphics.Path before being painted onto a Canvas. Results are cached
 * under context.cacheDir/widget-icons-&lt;versionCode&gt; and reused across widget updates.
 */
object DimensionIconRasteriser {
    private const val CACHE_DIR = "widget-icons"

    // Lossless PNG ignores quality, so the value only needs to be in the valid 0-100 range.
    private const val PNG_QUALITY = 100

    // Widget icons are at most tens of dp; beyond this a rasterise is a runaway allocation, not a glyph.
    private const val MAX_RASTERISE_SIZE_PX = 512

    private val logger = UnifiedLogger.getInstance()

    // First use per process is enough: an app update cannot change mid-process.
    private val prunedVersionCode = AtomicLong(Long.MIN_VALUE)

    /** Rasterises [icon] at [sizePx] filled with [tint], or null when it cannot be drawn. */
    @Suppress("TooGenericExceptionCaught") // PathParser throws plain RuntimeException; no narrower type to catch
    fun rasterise(
        context: Context,
        iconKey: String,
        icon: ImageVector,
        tint: Int,
        sizePx: Int,
    ): Bitmap? = try {
        if (sizePx <= 0 || sizePx > MAX_RASTERISE_SIZE_PX) return null
        val cacheFile = cacheFile(context, iconKey, tint, sizePx)
        cacheFile.takeIf { it.exists() }?.let { file ->
            BitmapFactory.decodeFile(file.absolutePath)?.let { return it }
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
            style = Paint.Style.FILL
        }
        val viewportWidth = max(icon.viewportWidth, 1f)
        val viewportHeight = max(icon.viewportHeight, 1f)
        canvas.scale(sizePx / viewportWidth, sizePx / viewportHeight)
        if (!drawGroup(canvas, icon.root, paint)) return null
        // The cache is an optimisation: an unwritable cacheDir (IOException) must never lose the bitmap.
        runCatching { writeCache(cacheFile, bitmap) }
        bitmap
    } catch (error: RuntimeException) {
        logger.w(
            "DimensionIconRasteriser.rasterise",
            "Icon rasterisation failed",
            mapOf("iconKey" to iconKey, "reason" to (error.message ?: "unknown")),
        )
        null
    }

    /** Returns true when at least one path was painted, so an empty icon yields a null bitmap. */
    private fun drawGroup(canvas: Canvas, group: VectorGroup, paint: Paint): Boolean {
        var drewAny = false
        canvas.save()
        canvas.translate(group.translationX + group.pivotX, group.translationY + group.pivotY)
        canvas.rotate(group.rotation)
        canvas.scale(group.scaleX, group.scaleY)
        canvas.translate(-group.pivotX, -group.pivotY)
        for (child in group) {
            when (child) {
                is VectorPath -> drewAny = drawPath(canvas, child, paint) || drewAny
                is VectorGroup -> drewAny = drawGroup(canvas, child, paint) || drewAny
            }
        }
        canvas.restore()
        return drewAny
    }

    private fun drawPath(canvas: Canvas, path: VectorPath, paint: Paint): Boolean {
        // Stroke-only paths have no fill to paint; the widget icon is a fill glyph, so skip them.
        if (path.fill == null && path.stroke != null) return false
        if (path.fillAlpha == 0f) return false
        val androidPath = PathParser.createPathFromPathData(path.pathData.toSvgPathData())
        if (androidPath.isEmpty) return false
        androidPath.fillType =
            if (path.pathFillType == PathFillType.EvenOdd) Path.FillType.EVEN_ODD else Path.FillType.WINDING
        canvas.drawPath(androidPath, paint)
        return true
    }

    private fun cacheFile(context: Context, iconKey: String, tint: Int, sizePx: Int): File {
        val tintHex = String.format(Locale.US, "%08X", tint)
        return File(cacheDirectory(context), "$iconKey-$tintHex-$sizePx.png")
    }

    /** Cache directory namespaced by version code, so an app update re-rasterises changed artwork. */
    internal fun cacheDirectory(context: Context): File {
        val versionCode = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        }.getOrDefault(0L)
        pruneStaleCacheDirectoriesOnce(context.cacheDir, versionCode)
        return File(context.cacheDir, "$CACHE_DIR-$versionCode")
    }

    /** Runs the prune once per process, so every cache lookup does not rescan the cache directory. */
    private fun pruneStaleCacheDirectoriesOnce(cacheDir: File, currentVersionCode: Long) {
        val previous = prunedVersionCode.get()
        if (previous == currentVersionCode) return
        if (prunedVersionCode.compareAndSet(previous, currentVersionCode)) {
            pruneStaleCacheDirectories(cacheDir, currentVersionCode)
        }
    }

    /** Deletes sibling widget-icon caches from other versions; the current version's directory is kept. */
    internal fun pruneStaleCacheDirectories(cacheDir: File, currentVersionCode: Long) {
        val currentName = "$CACHE_DIR-$currentVersionCode"
        cacheDir.listFiles().orEmpty().forEach { sibling ->
            if (sibling.isDirectory && sibling.name.startsWith("$CACHE_DIR-") && sibling.name != currentName) {
                sibling.deleteRecursively()
            }
        }
    }

    internal fun writeCache(cacheFile: File, bitmap: Bitmap) {
        val dir = cacheFile.parentFile ?: return
        if (!dir.exists()) dir.mkdirs()
        val temp = File(dir, "${cacheFile.name}.${UUID.randomUUID()}.tmp")
        try {
            temp.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)
                out.flush()
            }
            if (!temp.renameTo(cacheFile)) temp.delete()
        } finally {
            temp.delete()
        }
    }
}

/** Serialises the path nodes to SVG path data that androidx.core PathParser can rebuild. */
internal fun List<PathNode>.toSvgPathData(): String = buildString {
    for (node in this@toSvgPathData) {
        when (node) {
            is PathNode.MoveTo -> append('M').append(' ').append(node.x.svg()).append(' ').append(node.y.svg())

            is PathNode.RelativeMoveTo -> append('m').append(' ').append(node.dx.svg()).append(' ').append(node.dy.svg())

            is PathNode.LineTo -> append('L').append(' ').append(node.x.svg()).append(' ').append(node.y.svg())

            is PathNode.RelativeLineTo -> append('l').append(' ').append(node.dx.svg()).append(' ').append(node.dy.svg())

            is PathNode.HorizontalTo -> append('H').append(' ').append(node.x.svg())

            is PathNode.RelativeHorizontalTo -> append('h').append(' ').append(node.dx.svg())

            is PathNode.VerticalTo -> append('V').append(' ').append(node.y.svg())

            is PathNode.RelativeVerticalTo -> append('v').append(' ').append(node.dy.svg())

            is PathNode.CurveTo ->
                append('C').append(' ').append(node.x1.svg()).append(' ').append(node.y1.svg())
                    .append(' ').append(node.x2.svg()).append(' ').append(node.y2.svg())
                    .append(' ').append(node.x3.svg()).append(' ').append(node.y3.svg())

            is PathNode.RelativeCurveTo ->
                append('c').append(' ').append(node.dx1.svg()).append(' ').append(node.dy1.svg())
                    .append(' ').append(node.dx2.svg()).append(' ').append(node.dy2.svg())
                    .append(' ').append(node.dx3.svg()).append(' ').append(node.dy3.svg())

            is PathNode.ReflectiveCurveTo ->
                append('S').append(' ').append(node.x1.svg()).append(' ').append(node.y1.svg())
                    .append(' ').append(node.x2.svg()).append(' ').append(node.y2.svg())

            is PathNode.RelativeReflectiveCurveTo ->
                append('s').append(' ').append(node.dx1.svg()).append(' ').append(node.dy1.svg())
                    .append(' ').append(node.dx2.svg()).append(' ').append(node.dy2.svg())

            is PathNode.QuadTo ->
                append('Q').append(' ').append(node.x1.svg()).append(' ').append(node.y1.svg())
                    .append(' ').append(node.x2.svg()).append(' ').append(node.y2.svg())

            is PathNode.RelativeQuadTo ->
                append('q').append(' ').append(node.dx1.svg()).append(' ').append(node.dy1.svg())
                    .append(' ').append(node.dx2.svg()).append(' ').append(node.dy2.svg())

            is PathNode.ReflectiveQuadTo ->
                append('T').append(' ').append(node.x.svg()).append(' ').append(node.y.svg())

            is PathNode.RelativeReflectiveQuadTo ->
                append('t').append(' ').append(node.dx.svg()).append(' ').append(node.dy.svg())

            is PathNode.ArcTo ->
                append('A').append(' ').append(node.horizontalEllipseRadius.svg())
                    .append(' ').append(node.verticalEllipseRadius.svg())
                    .append(' ').append(node.theta.svg())
                    .append(' ').append(if (node.isMoreThanHalf) '1' else '0')
                    .append(' ').append(if (node.isPositiveArc) '1' else '0')
                    .append(' ').append(node.arcStartX.svg())
                    .append(' ').append(node.arcStartY.svg())

            is PathNode.RelativeArcTo ->
                append('a').append(' ').append(node.horizontalEllipseRadius.svg())
                    .append(' ').append(node.verticalEllipseRadius.svg())
                    .append(' ').append(node.theta.svg())
                    .append(' ').append(if (node.isMoreThanHalf) '1' else '0')
                    .append(' ').append(if (node.isPositiveArc) '1' else '0')
                    .append(' ').append(node.arcStartDx.svg())
                    .append(' ').append(node.arcStartDy.svg())

            is PathNode.Close -> append('Z')
        }
    }
}

private fun Float.svg(): String {
    if (!isFinite()) return "0"
    var text = String.format(Locale.US, "%.4f", this)
    if (text.contains('.')) {
        text = text.trimEnd('0').trimEnd('.')
    }
    return text.ifEmpty { "0" }
}
