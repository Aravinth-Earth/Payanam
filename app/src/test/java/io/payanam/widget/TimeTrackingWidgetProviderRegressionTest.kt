//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.app.AppLocalesStorageHelper
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import io.payanam.MainActivity
import io.payanam.R
import io.payanam.common.logging.UnifiedLogger
import io.payanam.database.session.DatabaseSessionManager
import io.payanam.domain.model.ConfiguredLifeDimension
import io.payanam.domain.model.DimensionTaxonomyCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.timeout
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.Locale
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
class TimeTrackingWidgetProviderRegressionTest {
    private val logger: UnifiedLogger by lazy {
        val context = ApplicationProvider.getApplicationContext<Application>()
        UnifiedLogger.initialize(context, "test", 0)
    }

    @Test
    fun `requestUpdate emits widget refresh broadcast`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        TimeTrackingWidgetProvider.requestUpdate(context)
        val broadcastActions = shadowOf(context).broadcastIntents.map { it.action.orEmpty() }
        logger.i(
            "TimeTrackingWidgetProviderRegressionTest",
            "Captured broadcast actions",
            mapOf(
                "count" to broadcastActions.size,
            ),
        )
        assertTrue(
            "Expected widget update broadcast after provider enabled",
            broadcastActions.contains(AppWidgetManager.ACTION_APPWIDGET_UPDATE),
        )
    }

    @Test
    fun `resolveWidgetDimensionLabel falls back to app-owned built-in label`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dimension = ConfiguredLifeDimension(
            id = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.id,
            key = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.slug,
            label = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.fallbackLabel,
            description = null,
            colorHex = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.defaultColorHex,
            iconKey = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.defaultIconKey,
            sortOrder = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.sortOrder,
            isActive = true,
        )
        val label = resolveWidgetDimensionLabel(
            context = context,
            dimension = dimension,
            canonicalId = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.id,
            languageTag = "en",
        )
        assertEquals("Work & Livelihood", label)
    }

    @Test
    fun `resolveWidgetDimensionLabel preserves custom label`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dimension = ConfiguredLifeDimension(
            id = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.id,
            key = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.slug,
            label = "Deep Work",
            description = null,
            colorHex = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.defaultColorHex,
            iconKey = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.defaultIconKey,
            sortOrder = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.sortOrder,
            isActive = true,
        )
        val label = resolveWidgetDimensionLabel(
            context = context,
            dimension = dimension,
            canonicalId = DimensionTaxonomyCatalog.WORK_LIVELIHOOD.id,
            languageTag = "ta",
        )
        assertEquals("Deep Work", label)
    }

    @Test
    fun `closed session renders locked state and never the idle text`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        TimeTrackingWidgetProvider().applyLockedState(context, views, testPalette())

        val root = views.apply(context, FrameLayout(context))

        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_locked_group).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_idle_group).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_running_group).visibility)

        val lockedTitle = root.findViewById<TextView>(R.id.widget_locked_title)
        assertEquals(context.getString(R.string.widget_state_locked), lockedTitle.text.toString())
        val lockedBody = root.findViewById<TextView>(R.id.widget_locked_body_text)
        assertEquals(context.getString(R.string.widget_locked_body), lockedBody.text.toString())
        assertTrue(
            "Locked surface must not show the idle text",
            lockedTitle.text.toString() != context.getString(R.string.widget_tracking_no_active),
        )
    }

    @Test
    fun `locked and idle groups fill the granted cell height`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        val root = views.apply(context, FrameLayout(context))

        assertEquals(
            ViewGroup.LayoutParams.MATCH_PARENT,
            root.findViewById<View>(R.id.widget_locked_group).layoutParams.height,
        )
        assertEquals(
            ViewGroup.LayoutParams.MATCH_PARENT,
            root.findViewById<View>(R.id.widget_idle_group).layoutParams.height,
        )
    }

    @Test
    fun `locked body wraps to two lines instead of ellipsising`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        val root = views.apply(context, FrameLayout(context))

        val lockedBody = root.findViewById<TextView>(R.id.widget_locked_body_text)
        assertTrue("locked body must allow wrapping", lockedBody.maxLines >= 2)
        assertTrue("locked body must not ellipsise", lockedBody.ellipsize != TextUtils.TruncateAt.END)
    }

    @Test
    fun `no explanatory line in locked or idle ellipsises on a single line`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        val root = views.apply(context, FrameLayout(context))

        val explanatoryLines = listOf(
            root.findViewById<TextView>(R.id.widget_locked_body_text),
            root.findViewById<TextView>(R.id.widget_idle_text),
        )
        explanatoryLines.forEach { line ->
            assertFalse(
                "explanatory line must not ellipsise on a single line",
                line.ellipsize == TextUtils.TruncateAt.END && line.maxLines == 1,
            )
        }
    }

    @Test
    fun `circular action button is present in the layout`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)

        val root = views.apply(context, FrameLayout(context))

        assertNotNull(root.findViewById<View>(R.id.widget_action_button))
        assertNotNull(root.findViewById<ImageView>(R.id.widget_action_circle))
        assertNotNull(root.findViewById<ImageView>(R.id.widget_action_icon))
    }

    @Test
    fun `width rule hides the task title below 250dp`() {
        assertTrue(shouldHideTaskTitle(146))
        assertTrue(shouldHideTaskTitle(249))
        assertFalse(shouldHideTaskTitle(250))
        assertFalse(shouldHideTaskTitle(530))
    }

    @Test
    fun `density bucket is chosen from both axes`() {
        assertEquals(WidgetDensity.COMPACT, widgetDensityForSize(minWidthDp = 181, minHeightDp = 129))
        assertEquals(WidgetDensity.ROOMY, widgetDensityForSize(minWidthDp = 260, minHeightDp = 129))
        assertEquals(WidgetDensity.COMPACT, widgetDensityForSize(minWidthDp = 260, minHeightDp = 72))
        assertEquals(WidgetDensity.ROOMY, widgetDensityForSize(minWidthDp = 250, minHeightDp = 100))
    }

    @Test
    fun `idle copy stays short relative to the locked title`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        assertIdleCopyWithinRatio(context, "en")
        assertIdleCopyWithinRatio(context, "ta")
    }

    @Config(sdk = [32])
    @Test
    fun `locale helper resolves strings in the stored app language below api 33`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        AppLocalesStorageHelper.persistLocales(context, "ta")

        val pinned = localePinnedContext(context)

        assertEquals("கண்காணிப்பு இல்லை", pinned.getString(R.string.widget_tracking_no_active))
    }

    @Config(sdk = [32])
    @Test
    fun `locale helper falls back to the given context when no app locale is stored`() {
        val context = ApplicationProvider.getApplicationContext<Application>()

        assertSame(context, localePinnedContext(context))
    }

    @Test
    fun `density buckets carry the expected name sizes and padding`() {
        assertEquals(14f, WidgetDensity.COMPACT.nameSizeSp, 0f)
        assertEquals(12, WidgetDensity.COMPACT.horizontalPaddingDp)
        // 8dp vertical keeps compact content inside a literal 72dp cell.
        assertEquals(8, WidgetDensity.COMPACT.verticalPaddingDp)

        assertEquals(16f, WidgetDensity.ROOMY.nameSizeSp, 0f)
        assertEquals(12, WidgetDensity.ROOMY.horizontalPaddingDp)
        assertEquals(12, WidgetDensity.ROOMY.verticalPaddingDp)
    }

    @Test
    fun `name drops to 13sp below 200dp and keeps density size otherwise`() {
        assertEquals(13f, nameSizeSpForSize(minWidthDp = 181, density = WidgetDensity.COMPACT), 0f)
        assertEquals(13f, nameSizeSpForSize(minWidthDp = 199, density = WidgetDensity.COMPACT), 0f)
        assertEquals(14f, nameSizeSpForSize(minWidthDp = 200, density = WidgetDensity.COMPACT), 0f)
        assertEquals(14f, nameSizeSpForSize(minWidthDp = 249, density = WidgetDensity.COMPACT), 0f)
        assertEquals(16f, nameSizeSpForSize(minWidthDp = 250, density = WidgetDensity.ROOMY), 0f)
    }

    @Test
    fun `chronometer autosizes within 16-36sp and never wraps`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        val root = views.apply(context, FrameLayout(context))
        val chronometer = root.findViewById<Chronometer>(R.id.widget_duration_chronometer)
        val scaledDensity = context.resources.displayMetrics.scaledDensity

        assertEquals(1, chronometer.maxLines)
        assertEquals(TextView.AUTO_SIZE_TEXT_TYPE_UNIFORM, chronometer.autoSizeTextType)
        assertEquals(16f, chronometer.autoSizeMinTextSize / scaledDensity, 0.5f)
        assertEquals(36f, chronometer.autoSizeMaxTextSize / scaledDensity, 0.5f)
        assertEquals(2f, chronometer.autoSizeStepGranularity / scaledDensity, 0.5f)
    }

    @Test
    fun `compact density at narrow width renders a 13sp name`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        TimeTrackingWidgetProvider().applyDensity(context, views, WidgetDensity.COMPACT, minWidthDp = 146, minHeightDp = 72)
        val root = views.apply(context, FrameLayout(context))
        val scaledDensity = context.resources.displayMetrics.scaledDensity
        assertEquals(13f, root.findViewById<TextView>(R.id.widget_dimension).textSize / scaledDensity, 0.01f)
    }

    @Test
    fun `roomy density renders 16sp name and 12sp task title`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        TimeTrackingWidgetProvider().applyDensity(context, views, WidgetDensity.ROOMY, minWidthDp = 250, minHeightDp = 100)
        val root = views.apply(context, FrameLayout(context))
        val scaledDensity = context.resources.displayMetrics.scaledDensity
        assertEquals(16f, root.findViewById<TextView>(R.id.widget_dimension).textSize / scaledDensity, 0.01f)
        assertEquals(12f, root.findViewById<TextView>(R.id.widget_task_title).textSize / scaledDensity, 0.01f)
    }

    @Test
    fun `narrow 181x129 cell renders a 13sp name`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        TimeTrackingWidgetProvider().applyDensity(context, views, WidgetDensity.COMPACT, minWidthDp = 181, minHeightDp = 129)
        val root = views.apply(context, FrameLayout(context))
        val scaledDensity = context.resources.displayMetrics.scaledDensity
        assertEquals(13f, root.findViewById<TextView>(R.id.widget_dimension).textSize / scaledDensity, 0.01f)
    }

    @Test
    fun `task line is hidden in compact even when a task is linked`() {
        assertFalse(shouldShowTaskTitle(minWidthDp = 250, minHeightDp = 72, hasLinkedTask = true))
        assertFalse(shouldShowTaskTitle(minWidthDp = 250, minHeightDp = 99, hasLinkedTask = true))
        assertTrue(shouldShowTaskTitle(minWidthDp = 250, minHeightDp = 100, hasLinkedTask = true))
        assertTrue(shouldShowTaskTitle(minWidthDp = 250, minHeightDp = 129, hasLinkedTask = true))
    }

    @Test
    fun `task line still respects the width rule and linked task`() {
        assertFalse(shouldShowTaskTitle(minWidthDp = 146, minHeightDp = 129, hasLinkedTask = true))
        assertFalse(shouldShowTaskTitle(minWidthDp = 250, minHeightDp = 129, hasLinkedTask = false))
    }

    @Test
    fun `action button exposes a 48dp touch target with a 40dp circle`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        val root = views.apply(context, FrameLayout(context))
        val button = root.findViewById<FrameLayout>(R.id.widget_action_button)
        val circle = root.findViewById<ImageView>(R.id.widget_action_circle)
        val density = context.resources.displayMetrics.density
        assertEquals((48 * density).roundToInt(), button.layoutParams.width)
        assertEquals((48 * density).roundToInt(), button.layoutParams.height)
        assertEquals((40 * density).roundToInt(), circle.layoutParams.width)
        assertEquals((40 * density).roundToInt(), circle.layoutParams.height)
    }

    @Test
    fun `running idle and locked groups are centred vertically`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        val root = views.apply(context, FrameLayout(context))

        val groups = listOf(
            root.findViewById<LinearLayout>(R.id.widget_running_group),
            root.findViewById<LinearLayout>(R.id.widget_idle_group),
            root.findViewById<LinearLayout>(R.id.widget_locked_group),
        )
        groups.forEach { group ->
            assertEquals(Gravity.CENTER_VERTICAL, group.gravity and Gravity.CENTER_VERTICAL)
        }
    }

    @Test
    fun `running group combines icon and name on one row and keeps no weighted spacer`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        views.setViewVisibility(R.id.widget_running_group, View.VISIBLE)
        views.setViewVisibility(R.id.widget_idle_group, View.GONE)
        views.setViewVisibility(R.id.widget_locked_group, View.GONE)
        val root = views.apply(context, FrameLayout(context))

        val runningGroup = root.findViewById<LinearLayout>(R.id.widget_running_group)
        for (i in 0 until runningGroup.childCount) {
            val lp = runningGroup.getChildAt(i).layoutParams as? LinearLayout.LayoutParams
            assertTrue("running group must carry no weighted spacer", lp == null || lp.weight == 0f)
        }

        val timerRow = runningGroup.getChildAt(runningGroup.childCount - 1)
        assertEquals(R.id.widget_timer_row, timerRow.id)

        val dimensionRow = root.findViewById<View>(R.id.widget_dimension_row)
        val icon = root.findViewById<View>(R.id.widget_dimension_icon)
        assertTrue("dimension icon must sit on the name row", icon.parent === dimensionRow)

        val chronometer = root.findViewById<Chronometer>(R.id.widget_duration_chronometer)
        assertTrue("timer must sit on its own row", chronometer.parent === timerRow)
    }

    @Test
    fun `running action remains the stop tracking intent`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val provider = TimeTrackingWidgetProvider()
        val intent = provider.createOpenTimeStopTrackingIntent(context)
        assertTrue(intent.getBooleanExtra(MainActivity.EXTRA_OPEN_TIME_STOP_TRACKING, false))
        assertFalse(intent.getBooleanExtra(MainActivity.EXTRA_OPEN_TIME_QUICK_START, true))
    }

    @Test
    fun `idle action remains the quick pick intent`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val provider = TimeTrackingWidgetProvider()
        val intent = provider.createOpenTimeQuickPickIntent(context)
        assertTrue(intent.getBooleanExtra(MainActivity.EXTRA_OPEN_TIME_QUICK_START, false))
        assertFalse(intent.getBooleanExtra(MainActivity.EXTRA_OPEN_TIME_STOP_TRACKING, true))
    }

    @Test
    fun `icon fallback shows the colour dot when no icon is available`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        TimeTrackingWidgetProvider().applyDimensionIcon(context, views, Color.parseColor("#3F6BF0"), null)
        val root = views.apply(context, FrameLayout(context))
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_dimension_icon).visibility)
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_dimension_chip).visibility)
    }

    @Test
    fun `name and timer use the primary text colour and never the dimension colour`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val palette = colourPalette()
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        TimeTrackingWidgetProvider().applyThemePalette(views, palette)
        val root = views.apply(context, FrameLayout(context))

        val name = root.findViewById<TextView>(R.id.widget_dimension)
        val timer = root.findViewById<Chronometer>(R.id.widget_duration_chronometer)
        assertEquals(palette.primaryTextColor, name.currentTextColor)
        assertEquals(palette.primaryTextColor, timer.currentTextColor)
        assertNotEquals("name must not carry the dimension colour", palette.actionIconColor, name.currentTextColor)
        assertNotEquals("timer must not carry the dimension colour", palette.actionIconColor, timer.currentTextColor)
    }

    @Test
    fun `task title tint blends toward the palette foreground`() {
        val dimensionColor = Color.parseColor("#3F6BF0")
        val foreground = Color.parseColor("#1B1F2A")
        val tint = taskTitleTintColor(dimensionColor, foreground)
        assertEquals(ColorUtils.blendARGB(dimensionColor, foreground, 0.55f), tint)
    }

    @Test
    fun `glyph colour clears 4_5 to 1 against every default dimension colour`() {
        val dimensionColors = listOf(
            Color.parseColor("#FFC107"),
            Color.parseColor("#FF9800"),
            Color.parseColor("#00BCD4"),
            Color.parseColor("#4CAF50"),
            Color.parseColor("#3F51B5"),
        )
        dimensionColors.forEach { fill ->
            val glyph = glyphColorForFill(fill)
            val ratio = contrastRatio(glyph, fill)
            assertTrue(
                "glyph #${Integer.toHexString(glyph)} on fill #${Integer.toHexString(fill)} must clear 4.5:1, got $ratio",
                ratio >= 4.5,
            )
        }
    }

    @Test
    fun `glyph colour flips with fill luminance`() {
        assertEquals(Color.WHITE, glyphColorForFill(Color.BLACK))
        assertEquals(Color.WHITE, glyphColorForFill(Color.parseColor("#3F51B5")))
        val onWhite = glyphColorForFill(Color.WHITE)
        assertNotEquals(Color.WHITE, onWhite)
        assertTrue(contrastRatio(onWhite, Color.WHITE) >= 4.5)
    }

    @Test
    fun `locked glyph clears 4_5 to 1 against the widget surface in both palettes`() {
        listOf("#F2F4F8", "#16181D").forEach { surfaceHex ->
            val surface = Color.parseColor(surfaceHex)
            val glyph = glyphColorForFill(surface)
            assertTrue(
                "locked glyph must clear 4.5:1 against surface $surfaceHex, got ${contrastRatio(glyph, surface)}",
                contrastRatio(glyph, surface) >= 4.5,
            )
        }
    }

    @Test
    fun `dimension icon tint blends toward the palette foreground and clears 4_5 to 1 against white`() {
        val foreground = Color.parseColor("#1B1F2A")
        val amber = Color.parseColor("#FFC107")
        val cyan = Color.parseColor("#00BCD4")
        assertEquals(ColorUtils.blendARGB(amber, foreground, 0.55f), dimensionIconTintColor(amber, foreground))
        listOf(amber, cyan).forEach { dimensionColor ->
            val tint = dimensionIconTintColor(dimensionColor, foreground)
            assertTrue(
                "icon tint #${Integer.toHexString(tint)} must clear 4.5:1 against white, got ${contrastRatio(tint, Color.WHITE)}",
                contrastRatio(tint, Color.WHITE) >= 4.5,
            )
        }
    }

    @Test
    fun `provider does not replace the chronometer's own description`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val chronometerBase = SystemClock.elapsedRealtime() - 65_000L
        val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
        TimeTrackingWidgetProvider().applyRunningTimer(
            context = context,
            views = views,
            chronometerBase = chronometerBase,
            dimensionLabel = "Work",
            taskTitle = "Write report",
            titleVisible = false,
        )
        val root = views.apply(context, FrameLayout(context))

        val chronometer = root.findViewById<Chronometer>(R.id.widget_duration_chronometer)
        val frameworkDuration = Chronometer(context).apply {
            format = "%s"
            base = chronometerBase
            start()
        }
        assertEquals(
            "the chronometer must keep the framework's own duration description",
            frameworkDuration.contentDescription,
            chronometer.contentDescription,
        )
        val description = chronometer.contentDescription.toString()
        assertFalse("dimension wording must not leak into the duration", description.contains("Work"))
        assertFalse("task wording must not leak into the duration", description.contains("Write report"))
        val dimension = root.findViewById<TextView>(R.id.widget_dimension)
        assertTrue(
            "hidden task title must stay spoken from the non-ticking label",
            dimension.contentDescription.toString().contains("Write report"),
        )

        val recordedViews = mock<RemoteViews>()
        TimeTrackingWidgetProvider().applyRunningTimer(
            context = context,
            views = recordedViews,
            chronometerBase = chronometerBase,
            dimensionLabel = "Work",
            taskTitle = "Write report",
            titleVisible = false,
        )
        verify(recordedViews, never()).setContentDescription(eq(R.id.widget_duration_chronometer), anyOrNull())
        verify(recordedViews).setContentDescription(eq(R.id.widget_dimension), any())
    }

    @Test
    fun `locked action opens the app without time-specific extras`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val intent = TimeTrackingWidgetProvider().createOpenAppIntent(context)
        assertNull(intent.getStringExtra(MainActivity.EXTRA_NAVIGATE_TO))
        assertFalse(intent.getBooleanExtra(MainActivity.EXTRA_OPEN_TIME_QUICK_START, false))
        assertFalse(intent.getBooleanExtra(MainActivity.EXTRA_OPEN_TIME_STOP_TRACKING, false))
    }

    @Test
    fun `refresh gate debounces and keeps the last change on the trailing edge`() {
        var refreshCount = 0
        val gate = WidgetRefreshGate(
            handler = Handler(Looper.getMainLooper()),
            windowMs = 2_000L,
        )

        assertTrue(gate.request { refreshCount++ })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertFalse(gate.request { refreshCount++ })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertFalse(gate.request { refreshCount++ })

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_000))

        assertEquals("both rejected changes must coalesce into one trailing refresh", 2, refreshCount)
    }

    @Test
    fun `refresh gate accepts the next change once the window has passed`() {
        var refreshCount = 0
        val gate = WidgetRefreshGate(
            handler = Handler(Looper.getMainLooper()),
            windowMs = 2_000L,
        )

        assertTrue(gate.request { refreshCount++ })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_000))
        assertTrue(gate.request { refreshCount++ })

        assertEquals(2, refreshCount)
    }

    @Test
    fun `a second locale change inside the window still refreshes on the trailing edge`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val provider = TimeTrackingWidgetProvider()

        provider.onReceive(context, Intent(Intent.ACTION_LOCALE_CHANGED))
        provider.onReceive(context, Intent(Intent.ACTION_LOCALE_CHANGED))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))

        val actions = shadowOf(context).broadcastIntents.map { it.action.orEmpty() }
        assertTrue(
            "the last locale change must still land after the window",
            actions.contains(AppWidgetManager.ACTION_APPWIDGET_UPDATE),
        )
    }

    @Test
    fun `stored app language maps to a pinned tag and system maps to none`() {
        assertEquals("ta", pinnedLanguageTag("ta"))
        assertEquals("en", pinnedLanguageTag("en"))
        assertNull(pinnedLanguageTag("system"))
        assertNull(pinnedLanguageTag(null))
    }

    @Config(sdk = [32])
    @Test
    fun `locale helper pins the stored app language when the compat store is empty`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val pinned = localePinnedContext(context, "ta")
        assertEquals("கண்காணிப்பு இல்லை", pinned.getString(R.string.widget_tracking_no_active))
    }

    @Config(sdk = [32])
    @Test
    fun `locked render reads the plaintext language mirror`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        WidgetDisplayPrefs.writeAppLanguage(context, "ta")

        val pinned = lockedStringContext(context)
        assertEquals("கண்காணிப்பு இல்லை", pinned.getString(R.string.widget_tracking_no_active))
    }

    @Test
    fun `task title tint clears 4_5 to 1 against white for every default colour`() {
        val foreground = Color.parseColor("#1B1F2A")
        val dimensionColors = listOf(
            Color.parseColor("#FF9800"),
            Color.parseColor("#FFC107"),
            Color.parseColor("#00BCD4"),
            Color.parseColor("#3F51B5"),
        )
        dimensionColors.forEach { dimensionColor ->
            val tint = taskTitleTintColor(dimensionColor, foreground)
            val ratio = contrastRatio(tint, Color.WHITE)
            assertTrue(
                "tint #${Integer.toHexString(tint)} must clear 4.5:1 against white, got $ratio",
                ratio >= 4.5,
            )
        }
    }

    @Test
    fun `onDeleted drops removed widget ids from the coordinator`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val coordinator = WidgetRefreshCoordinator(context, this)
        coordinator.request(setOf(3, 4)) { true }
        advanceUntilIdle()
        val provider = TimeTrackingWidgetProvider()
        provider.refreshCoordinator = coordinator

        provider.onDeleted(context, intArrayOf(3))

        assertEquals(setOf(4), coordinator.publishedWidgetIds())
    }

    @Test
    fun `resize recomputes the widget through the per-widget update path`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val provider = TimeTrackingWidgetProvider()
        provider.sessionManager = mock<DatabaseSessionManager>().also {
            whenever(it.isDbOpen()).thenReturn(false)
        }
        provider.refreshCoordinator = WidgetRefreshCoordinator(
            context,
            CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
        val appWidgetManager = mock<AppWidgetManager>()
        val widgetId = 42
        whenever(appWidgetManager.getAppWidgetOptions(widgetId)).thenReturn(Bundle())
        val newOptions = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 181)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 129)
        }

        provider.onAppWidgetOptionsChanged(context, appWidgetManager, widgetId, newOptions)

        verify(appWidgetManager, timeout(5_000)).updateAppWidget(eq(widgetId), any())
    }

    @Test
    fun `onUpdate re-queries live widget ids instead of trusting the broadcast array`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val provider = TimeTrackingWidgetProvider()
        provider.sessionManager = mock<DatabaseSessionManager>().also {
            whenever(it.isDbOpen()).thenReturn(false)
        }
        provider.refreshCoordinator = WidgetRefreshCoordinator(
            context,
            CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
        val appWidgetManager = mock<AppWidgetManager>()
        val broadcastId = 7
        val addedId = 8
        whenever(appWidgetManager.getAppWidgetIds(any())).thenReturn(intArrayOf(broadcastId, addedId))
        whenever(appWidgetManager.getAppWidgetOptions(broadcastId)).thenReturn(Bundle())
        whenever(appWidgetManager.getAppWidgetOptions(addedId)).thenReturn(Bundle())

        provider.onUpdate(context, appWidgetManager, intArrayOf(broadcastId))

        verify(appWidgetManager, timeout(5_000)).updateAppWidget(eq(broadcastId), any())
        verify(appWidgetManager, timeout(5_000)).updateAppWidget(eq(addedId), any())
    }

    @Test
    fun `timer text fits the row at the minimum supported widget width`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val metrics = context.resources.displayMetrics
        val paint = Paint().apply {
            typeface = Typeface.MONOSPACE
            textSize = 16f * metrics.scaledDensity
            isAntiAlias = true
        }
        val textWidthPx = paint.measureText("11:11:11")
        // Name + icon + timer + 48dp action must all fit inside 181dp with no overshoot allowance.
        val availablePx = (181f - 2f * 12f - 48f) * metrics.density
        assertTrue(
            "timer text ($textWidthPx px) must fit the $availablePx px row at minimum width",
            textWidthPx <= availablePx,
        )
    }

    private fun assertIdleCopyWithinRatio(context: Context, languageTag: String) {
        val config = Configuration(context.resources.configuration)
        config.setLocales(LocaleList.forLanguageTags(languageTag))
        val localized = context.createConfigurationContext(config)
        val idle = localized.getString(R.string.widget_tracking_no_active)
        val locked = localized.getString(R.string.widget_state_locked)
        assertTrue(
            "idle copy ($languageTag) must not exceed twice the locked title length",
            idle.length <= locked.length * 2,
        )
    }

    private fun testPalette(): TimeTrackingWidgetProvider.WidgetThemePalette = TimeTrackingWidgetProvider.WidgetThemePalette(
        backgroundDrawableRes = R.drawable.widget_background_dark,
        lockedBackgroundDrawableRes = R.drawable.widget_background_locked_dark,
        primaryTextColor = 0,
        secondaryTextColor = 0,
        actionIconColor = 0,
        buttonGlyphColor = 0,
        surfaceColor = Color.parseColor("#16181D"),
    )

    private fun colourPalette(): TimeTrackingWidgetProvider.WidgetThemePalette = TimeTrackingWidgetProvider.WidgetThemePalette(
        backgroundDrawableRes = R.drawable.widget_background_dark,
        lockedBackgroundDrawableRes = R.drawable.widget_background_locked_dark,
        primaryTextColor = Color.parseColor("#112233"),
        secondaryTextColor = Color.parseColor("#445566"),
        actionIconColor = Color.parseColor("#FF0000"),
        buttonGlyphColor = Color.parseColor("#00FF00"),
        surfaceColor = Color.parseColor("#F2F4F8"),
    )

    /** WCAG contrast ratio between two opaque colours. */
    private fun contrastRatio(foreground: Int, background: Int): Double {
        val lighter = maxOf(relativeLuminance(foreground), relativeLuminance(background))
        val darker = minOf(relativeLuminance(foreground), relativeLuminance(background))
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Int): Double {
        fun channel(channelValue: Int): Double {
            val v = channelValue / 255.0
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(Color.red(color)) +
            0.7152 * channel(Color.green(color)) +
            0.0722 * channel(Color.blue(color))
    }
}
