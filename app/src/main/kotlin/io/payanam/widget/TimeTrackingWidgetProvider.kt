//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.LocaleManagerCompat
import androidx.core.graphics.ColorUtils
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.EntryPointAccessors
import io.payanam.MainActivity
import io.payanam.R
import io.payanam.common.logging.UnifiedLogger
import io.payanam.core.ui.model.DimensionIconCatalog
import io.payanam.core.ui.model.DimensionIconOption
import io.payanam.core.ui.text.uiStringsFor
import io.payanam.database.session.DatabaseSessionManager
import io.payanam.di.WidgetRefreshScope
import io.payanam.domain.model.ConfiguredLifeDimension
import io.payanam.domain.model.DimensionTaxonomyCatalog
import io.payanam.domain.repository.AppSettingsRepository
import io.payanam.domain.repository.LifeDimensionCatalogRepository
import io.payanam.domain.repository.TaskRepository
import io.payanam.domain.repository.TimeEntryRepository
import io.payanam.presentation.dimensions.DimensionTextCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Time Tracking Widget Provider.
 *
 * Shows current active time entry or prompts to start tracking.
 * Default size: 2x1 (resizable horizontally).
 */
@AndroidEntryPoint
class TimeTrackingWidgetProvider : AppWidgetProvider() {

    @Inject
    lateinit var timeEntryRepository: TimeEntryRepository

    @Inject
    lateinit var taskRepository: TaskRepository

    @Inject
    lateinit var appSettingsRepository: AppSettingsRepository

    @Inject
    lateinit var lifeDimensionCatalogRepository: LifeDimensionCatalogRepository

    @Inject
    lateinit var sessionManager: DatabaseSessionManager

    @Inject
    lateinit var refreshCoordinator: WidgetRefreshCoordinator

    // App-lifetime scope: the provider instance is recreated per broadcast, so it must not own a scope.
    @Inject
    @WidgetRefreshScope
    lateinit var appScope: CoroutineScope

    private val logger = UnifiedLogger.getInstance()

    internal data class WidgetThemePalette(
        val backgroundDrawableRes: Int,
        val lockedBackgroundDrawableRes: Int,
        val primaryTextColor: Int,
        val secondaryTextColor: Int,
        val actionIconColor: Int,
        val buttonGlyphColor: Int,
        val surfaceColor: Int,
    )

    private data class DimensionVisual(
        val label: String,
        val color: Int,
        val icon: DimensionIconOption?,
    )

    companion object {
        const val ACTION_TOGGLE_TRACKING = "io.payanam.widget.TOGGLE_TRACKING"
        const val ACTION_REFRESH = "io.payanam.widget.REFRESH"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val THEME_DARK = "dark"
        private const val THEME_LIGHT = "light"
        private const val WIDGET_NAV_SOURCE = "widget"

        // LOCALE_CHANGED and BOOT_COMPLETED are unprotected broadcasts any app can send; the gate bounds them.
        private const val FORCED_REFRESH_WINDOW_MS = 2_000L

        // Lazy so the Handler binds to the main looper of the process that first needs it.
        private val forcedRefreshGate by lazy {
            WidgetRefreshGate(
                handler = Handler(Looper.getMainLooper()),
                windowMs = FORCED_REFRESH_WINDOW_MS,
            )
        }

        /**
         * Request update for all time tracking widgets.
         */
        fun requestUpdate(context: Context) {
            mintGeneration(context)
            val intent = Intent(context, TimeTrackingWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            }
            val widgetManager = AppWidgetManager.getInstance(context)
            val widgetIds = widgetManager.getAppWidgetIds(
                ComponentName(context, TimeTrackingWidgetProvider::class.java),
            )
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, widgetIds)
            context.sendBroadcast(intent)
        }

        // Advances the coordinator's generation so an in-flight render re-reads post-commit state.
        private fun mintGeneration(context: Context) {
            runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    WidgetRefreshCoordinatorEntryPoint::class.java,
                ).widgetRefreshCoordinator().mint()
            }
        }
    }

    /**
     * Redraws each widget: active state (dimension line, large chronometer,
     * stop action) or idle prompt with quick-start action.
     */
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        logger.d(
            "TimeTrackingWidget.onUpdate",
            "Updating widgets",
            mapOf(
                "count" to appWidgetIds.size,
            ),
        )
        // goAsync() has no pending result when this callback is invoked outside a broadcast dispatch.
        val pendingResult = goAsync()
        dispatchRefresh(pendingResult) {
            // Re-query inside the lock: a widget added or resized after the broadcast must not be skipped.
            val liveWidgetIds = appWidgetManager.getAppWidgetIds(
                ComponentName(context, TimeTrackingWidgetProvider::class.java),
            )
            var success = true
            for (appWidgetId in liveWidgetIds) {
                if (!updateWidget(context, appWidgetManager, appWidgetId)) success = false
            }
            success
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        logger.d(
            "TimeTrackingWidget.onAppWidgetOptionsChanged",
            "Widget resized; recomputing size-dependent layout",
            mapOf(
                "widgetId" to appWidgetId,
                "minWidthDp" to newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, Int.MAX_VALUE),
                "minHeightDp" to newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0),
            ),
        )
        // goAsync() has no pending result when this callback is invoked outside a broadcast dispatch.
        val pendingResult = goAsync()
        dispatchRefresh(pendingResult, targetWidgetIds = setOf(appWidgetId)) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    /** Enqueues [render], always finishing [pendingResult] even when the request throws synchronously. */
    private fun dispatchRefresh(
        pendingResult: BroadcastReceiver.PendingResult?,
        targetWidgetIds: Set<Int> = emptySet(),
        render: suspend () -> Boolean,
    ) {
        runCatching { refreshCoordinator.request(targetWidgetIds, render) }
            .onSuccess { job ->
                job.invokeOnCompletion { runCatching { pendingResult?.finish() } }
            }
            .onFailure { error ->
                logger.e("TimeTrackingWidget.dispatchRefresh", "Failed to enqueue widget render", error)
                runCatching { pendingResult?.finish() }
            }
    }

    /** Throttles the unprotected broadcast triggers; the gate's trailing edge still lands the last change. */
    private fun requestForcedRefresh(context: Context, reason: String) {
        val applicationContext = context.applicationContext
        if (!forcedRefreshGate.request { requestUpdate(applicationContext) }) {
            logger.d(
                "TimeTrackingWidget.onReceive",
                "Coalesced refresh inside debounce window",
                mapOf("reason" to reason),
            )
        }
    }

    /** Drops the removed widgets' published generations so the coordinator does not track dead ids. */
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        refreshCoordinator.forget(appWidgetIds.toList())
    }

    /**
     * Dispatches widget button actions: toggle tracking and manual refresh.
     */
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            Intent.ACTION_LOCALE_CHANGED -> {
                val changedPackage = intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)
                if (changedPackage == null || changedPackage == context.packageName) {
                    requestForcedRefresh(context, reason = "locale_changed")
                }
            }

            Intent.ACTION_BOOT_COMPLETED -> {
                logger.i("TimeTrackingWidget.onReceive", "Boot completed; repainting widget")
                requestForcedRefresh(context, reason = "boot_completed")
            }

            ACTION_TOGGLE_TRACKING -> {
                logger.i("TimeTrackingWidget.onReceive", "Toggle tracking requested")
                handleToggleTracking(context)
            }

            ACTION_REFRESH -> {
                logger.d("TimeTrackingWidget.onReceive", "Refresh requested")
                requestUpdate(context)
            }
        }
    }

    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; broad catch intentional
    private suspend fun updateWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
    ): Boolean = try {
        val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
        val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, Int.MAX_VALUE)
        val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val density = widgetDensityForSize(minWidthDp, minHeightDp)

        if (!sessionManager.isDbOpen()) {
            // Reads below go through requireDatabase and throw while the session is closed.
            // Render the locked surface from the plaintext language mirror and static resources instead of querying.
            val stringContext = lockedStringContext(context)
            val lockedViews = RemoteViews(context.packageName, R.layout.widget_time_tracking)
            val lockedPalette = fallbackThemePalette(context)
            applyThemePalette(lockedViews, lockedPalette)
            applyDensity(context, lockedViews, density, minWidthDp, minHeightDp)
            applyLockedState(stringContext, lockedViews, lockedPalette)
            applyClickIntents(context, lockedViews, appWidgetId, isTrackingActive = false, isLocked = true)
            appWidgetManager.updateAppWidget(appWidgetId, lockedViews)
            logger.d(
                "TimeTrackingWidget.updateWidget",
                "Rendered locked widget; database session is closed",
                mapOf(
                    "widgetId" to appWidgetId,
                ),
            )
            true
        } else {
            // Get active time entry
            val storedLanguageTag = pinnedLanguageTag(appSettingsRepository.getSetting(KEY_APP_LANGUAGE))
            val stringContext = localePinnedContext(context, storedLanguageTag)
            val activeEntry = timeEntryRepository.observeActiveTimeEntry().first()
            val views = RemoteViews(context.packageName, R.layout.widget_time_tracking)
            val themePalette = resolveThemePalette(context)
            applyThemePalette(views, themePalette)
            applyDensity(context, views, density, minWidthDp, minHeightDp)
            val configuredDimensions = lifeDimensionCatalogRepository.observeAllDimensions().first()
            if (activeEntry != null) {
                // Tracking is active
                views.setViewVisibility(R.id.widget_running_group, View.VISIBLE)
                views.setViewVisibility(R.id.widget_idle_group, View.GONE)
                views.setViewVisibility(R.id.widget_locked_group, View.GONE)
                val trackedTask = activeEntry.taskId?.let { taskId ->
                    runCatching { taskRepository.getTaskById(taskId) }.getOrNull()
                }
                val showTaskTitle = shouldShowTaskTitle(minWidthDp, minHeightDp, trackedTask != null)
                views.setViewVisibility(
                    R.id.widget_task_title,
                    if (showTaskTitle) View.VISIBLE else View.GONE,
                )
                val trackedTaskTitle = trackedTask?.title
                if (showTaskTitle && trackedTaskTitle != null) {
                    views.setTextViewText(
                        R.id.widget_task_title,
                        stringContext.getString(R.string.widget_tracking_title_secondary, trackedTaskTitle),
                    )
                }
                val dimensionVisual = resolveDimensionVisual(
                    context = stringContext,
                    dimensionId = activeEntry.dimensionId,
                    dimensionDisplayName = activeEntry.lifeIntentionCategory,
                    configuredDimensions = configuredDimensions,
                    preferredLanguageTag = storedLanguageTag,
                )
                val elapsedMillis = Duration.between(activeEntry.startedAt, LocalDateTime.now())
                    .toMillis()
                    .coerceAtLeast(0L)
                val chronometerBase = SystemClock.elapsedRealtime() - elapsedMillis

                views.setTextColor(R.id.widget_task_title, taskTitleTintColor(dimensionVisual.color, themePalette.primaryTextColor))
                applyRunningTimer(
                    context = stringContext,
                    views = views,
                    chronometerBase = chronometerBase,
                    dimensionLabel = dimensionVisual.label,
                    taskTitle = trackedTaskTitle,
                    titleVisible = showTaskTitle,
                )
                applyDimensionIcon(
                    context = context,
                    views = views,
                    color = dimensionVisual.color,
                    icon = dimensionVisual.icon,
                    iconTint = dimensionIconTintColor(dimensionVisual.color, themePalette.primaryTextColor),
                )
                applyActionButton(
                    context = stringContext,
                    views = views,
                    circleRes = R.drawable.widget_action_circle,
                    circleColor = dimensionVisual.color,
                    glyphRes = android.R.drawable.ic_menu_close_clear_cancel,
                    glyphColor = glyphColorForFill(dimensionVisual.color),
                    contentDescriptionRes = R.string.loc_stop_tracking,
                )
            } else {
                // No active tracking
                applyIdleState(stringContext, views, themePalette)
            }

            applyClickIntents(context, views, appWidgetId, isTrackingActive = activeEntry != null)

            appWidgetManager.updateAppWidget(appWidgetId, views)

            logger.d(
                "TimeTrackingWidget.updateWidget",
                "Widget updated",
                mapOf(
                    "widgetId" to appWidgetId,
                    "hasActiveEntry" to (activeEntry != null),
                ),
            )
            true
        }
    } catch (e: Exception) {
        logger.e(
            "TimeTrackingWidget.updateWidget",
            "Failed to update widget",
            e,
            mapOf(
                "widgetId" to appWidgetId,
            ),
        )
        false
    }

    /** Applies the running timer; the chronometer keeps its live text and a hidden task title is spoken from the label. */
    internal fun applyRunningTimer(
        context: Context,
        views: RemoteViews,
        chronometerBase: Long,
        dimensionLabel: String,
        taskTitle: String?,
        titleVisible: Boolean,
    ) {
        views.setTextViewText(R.id.widget_dimension, dimensionLabel)
        views.setChronometer(R.id.widget_duration_chronometer, chronometerBase, "%s", true)
        if (!titleVisible && !taskTitle.isNullOrBlank()) {
            views.setContentDescription(
                R.id.widget_dimension,
                context.getString(R.string.widget_dimension_description_with_title, dimensionLabel, taskTitle),
            )
        }
    }

    /** Applies the idle layout: no active entry, so nothing here depends on stored data. */
    internal fun applyIdleState(
        context: Context,
        views: RemoteViews,
        themePalette: WidgetThemePalette,
    ) {
        views.setViewVisibility(R.id.widget_running_group, View.GONE)
        views.setViewVisibility(R.id.widget_locked_group, View.GONE)
        views.setViewVisibility(R.id.widget_idle_group, View.VISIBLE)
        views.setTextViewText(
            R.id.widget_idle_text,
            context.getString(R.string.widget_tracking_no_active),
        )
        applyActionButton(
            context = context,
            views = views,
            circleRes = R.drawable.widget_action_circle,
            circleColor = themePalette.actionIconColor,
            glyphRes = android.R.drawable.ic_media_play,
            glyphColor = themePalette.buttonGlyphColor,
            contentDescriptionRes = R.string.loc_start_tracking,
        )
    }

    /** Applies the locked layout: database session closed, so only the unlock affordance is safe. */
    internal fun applyLockedState(
        context: Context,
        views: RemoteViews,
        themePalette: WidgetThemePalette,
    ) {
        views.setInt(
            R.id.widget_container,
            "setBackgroundResource",
            themePalette.lockedBackgroundDrawableRes,
        )
        views.setViewVisibility(R.id.widget_running_group, View.GONE)
        views.setViewVisibility(R.id.widget_idle_group, View.GONE)
        views.setViewVisibility(R.id.widget_locked_group, View.VISIBLE)
        views.setTextViewText(
            R.id.widget_locked_title,
            context.getString(R.string.widget_state_locked),
        )
        views.setTextViewText(
            R.id.widget_locked_body_text,
            context.getString(R.string.widget_locked_body),
        )
        views.setInt(R.id.widget_lock_icon, "setColorFilter", themePalette.secondaryTextColor)
        applyActionButton(
            context = context,
            views = views,
            circleRes = R.drawable.widget_action_circle_outline,
            circleColor = themePalette.actionIconColor,
            glyphRes = android.R.drawable.ic_lock_idle_lock,
            // Outline button: the glyph sits on the widget surface, not on the outline colour.
            glyphColor = glyphColorForFill(themePalette.surfaceColor),
            contentDescriptionRes = R.string.db_passphrase_unlock_action,
        )
    }

    /** Wires the container tap to the quick picker and the action button to stop or open. */
    private fun applyClickIntents(
        context: Context,
        views: RemoteViews,
        appWidgetId: Int,
        isTrackingActive: Boolean,
        isLocked: Boolean = false,
    ) {
        if (isLocked) {
            // Locked lands on the unlock gate: no time-specific extras, so the label matches the destination.
            views.setOnClickPendingIntent(
                R.id.widget_container,
                createOpenAppPendingIntent(context, requestCode = appWidgetId * 10 + 4),
            )
            views.setOnClickPendingIntent(
                R.id.widget_action_button,
                createOpenAppPendingIntent(context, requestCode = appWidgetId * 10 + 5),
            )
            return
        }
        views.setOnClickPendingIntent(
            R.id.widget_container,
            createOpenTimeQuickPickPendingIntent(
                context = context,
                requestCode = appWidgetId * 10 + 1,
            ),
        )
        if (isTrackingActive) {
            views.setOnClickPendingIntent(
                R.id.widget_action_button,
                createOpenTimeStopTrackingPendingIntent(
                    context = context,
                    requestCode = appWidgetId * 10 + 2,
                ),
            )
        } else {
            views.setOnClickPendingIntent(
                R.id.widget_action_button,
                createOpenTimeQuickPickPendingIntent(
                    context = context,
                    requestCode = appWidgetId * 10 + 3,
                ),
            )
        }
    }

    /** Configures the circular action button: fill/outline circle plus a centred glyph. */
    private fun applyActionButton(
        context: Context,
        views: RemoteViews,
        circleRes: Int,
        circleColor: Int,
        glyphRes: Int,
        glyphColor: Int,
        contentDescriptionRes: Int,
    ) {
        views.setImageViewResource(R.id.widget_action_circle, circleRes)
        views.setInt(R.id.widget_action_circle, "setColorFilter", circleColor)
        views.setImageViewResource(R.id.widget_action_icon, glyphRes)
        views.setInt(R.id.widget_action_icon, "setColorFilter", glyphColor)
        views.setContentDescription(
            R.id.widget_action_button,
            context.getString(contentDescriptionRes),
        )
    }

    /** Renders the dimension's rasterised icon, or the colour dot when the icon cannot be drawn. */
    internal fun applyDimensionIcon(
        context: Context,
        views: RemoteViews,
        color: Int,
        icon: DimensionIconOption?,
        iconTint: Int = color,
    ) {
        val sizePx = (DIMENSION_ICON_SIZE_DP * context.resources.displayMetrics.density).roundToInt()
        val bitmap = icon?.let {
            DimensionIconRasteriser.rasterise(context, it.key, it.imageVector, iconTint, sizePx)
        }
        if (bitmap != null) {
            views.setImageViewBitmap(R.id.widget_dimension_icon, bitmap)
            views.setViewVisibility(R.id.widget_dimension_icon, View.VISIBLE)
            views.setViewVisibility(R.id.widget_dimension_chip, View.GONE)
        } else {
            views.setViewVisibility(R.id.widget_dimension_icon, View.GONE)
            views.setViewVisibility(R.id.widget_dimension_chip, View.VISIBLE)
            views.setInt(R.id.widget_dimension_chip, "setColorFilter", color)
        }
    }

    private suspend fun resolveThemePalette(context: Context): WidgetThemePalette = when (appSettingsRepository.getSetting(KEY_THEME_MODE)) {
        THEME_DARK -> darkThemePalette()
        THEME_LIGHT -> lightThemePalette()
        else -> fallbackThemePalette(context)
    }

    /** Palette for paths that cannot read settings, which includes a closed database session. */
    private fun fallbackThemePalette(context: Context): WidgetThemePalette = if (isSystemDarkMode(context)) darkThemePalette() else lightThemePalette()

    private fun darkThemePalette(): WidgetThemePalette = WidgetThemePalette(
        backgroundDrawableRes = R.drawable.widget_background_dark,
        lockedBackgroundDrawableRes = R.drawable.widget_background_locked_dark,
        primaryTextColor = Color.parseColor("#F6F7FB"),
        secondaryTextColor = Color.parseColor("#B5B9C8"),
        actionIconColor = Color.parseColor("#EDEFF5"),
        buttonGlyphColor = Color.parseColor("#1B1F2A"),
        surfaceColor = Color.parseColor("#16181D"),
    )

    private fun lightThemePalette(): WidgetThemePalette = WidgetThemePalette(
        backgroundDrawableRes = R.drawable.widget_background_light,
        lockedBackgroundDrawableRes = R.drawable.widget_background_locked,
        primaryTextColor = Color.parseColor("#1B1F2A"),
        secondaryTextColor = Color.parseColor("#5E6578"),
        actionIconColor = Color.parseColor("#2F3A52"),
        buttonGlyphColor = Color.parseColor("#FFFFFFFF"),
        surfaceColor = Color.parseColor("#F2F4F8"),
    )

    private fun resolveDimensionVisual(
        context: Context,
        dimensionId: String?,
        dimensionDisplayName: String,
        configuredDimensions: List<ConfiguredLifeDimension>,
        preferredLanguageTag: String?,
    ): DimensionVisual {
        val canonicalId = DimensionTaxonomyCatalog.fromCanonicalId(dimensionId)?.id
        val configuredDimension = configuredDimensions.firstOrNull { candidate ->
            candidate.id == dimensionId ||
                (!canonicalId.isNullOrBlank() && DimensionTaxonomyCatalog.fromCanonicalId(candidate.id)?.id == canonicalId)
        }
        val icon = runCatching {
            DimensionIconCatalog.resolve(configuredDimension?.iconKey, dimensionId = dimensionId)
        }.getOrNull()
        if (configuredDimension == null) {
            logger.w(
                "TimeTrackingWidget.resolveDimensionVisual",
                "Missing canonical widget dimension; using default visual",
                mapOf(
                    "dimensionId" to (dimensionId ?: "none"),
                    "dimensionDisplayName" to dimensionDisplayName,
                ),
            )
            return DimensionVisual(
                label = dimensionDisplayName,
                color = defaultUnknownDimensionColor(),
                icon = icon,
            )
        }
        val effectiveLabel = resolveWidgetDimensionLabel(
            context = context,
            dimension = configuredDimension,
            canonicalId = canonicalId,
            languageTag = preferredLanguageTag,
        )
        val effectiveColor = parseColorOrNull(configuredDimension.colorHex)
            ?: defaultDimensionColor(canonicalId)
        return DimensionVisual(label = effectiveLabel, color = effectiveColor, icon = icon)
    }

    internal fun applyThemePalette(views: RemoteViews, palette: WidgetThemePalette) {
        views.setInt(R.id.widget_container, "setBackgroundResource", palette.backgroundDrawableRes)
        views.setTextColor(R.id.widget_task_title, palette.secondaryTextColor)
        views.setTextColor(R.id.widget_dimension, palette.primaryTextColor)
        views.setTextColor(R.id.widget_duration_chronometer, palette.primaryTextColor)
        views.setTextColor(R.id.widget_idle_text, palette.primaryTextColor)
        views.setTextColor(R.id.widget_locked_title, palette.primaryTextColor)
        views.setTextColor(R.id.widget_locked_body_text, palette.secondaryTextColor)
    }

    /** Applies the density-specific root padding and running-state text sizes for the granted size. */
    internal fun applyDensity(
        context: Context,
        views: RemoteViews,
        density: WidgetDensity,
        minWidthDp: Int,
        minHeightDp: Int,
    ) {
        val metrics = context.resources.displayMetrics
        val horizontalPaddingPx = (density.horizontalPaddingDp * metrics.density).roundToInt()
        val verticalPaddingPx = (density.verticalPaddingDp * metrics.density).roundToInt()
        views.setViewPadding(
            R.id.widget_container,
            horizontalPaddingPx,
            verticalPaddingPx,
            horizontalPaddingPx,
            verticalPaddingPx,
        )
        views.setTextViewTextSize(
            R.id.widget_dimension,
            TypedValue.COMPLEX_UNIT_SP,
            nameSizeSpForSize(minWidthDp, density),
        )
    }

    private fun parseColorOrNull(rawColor: String?): Int? {
        if (rawColor.isNullOrBlank()) {
            return null
        }
        return runCatching { Color.parseColor(rawColor) }.getOrNull()
    }

    private fun defaultUnknownDimensionColor(): Int = Color.parseColor("#8A90A2")

    private fun defaultDimensionColor(canonicalId: String?): Int {
        val defaultHex = DimensionTaxonomyCatalog.fromCanonicalId(canonicalId)?.defaultColorHex
            ?: return defaultUnknownDimensionColor()
        return Color.parseColor(defaultHex)
    }

    private fun isSystemDarkMode(context: Context): Boolean {
        val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }

    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; broad catch intentional
    private fun handleToggleTracking(context: Context) {
        appScope.launch {
            try {
                val activeEntry = timeEntryRepository.observeActiveTimeEntry().first()
                if (activeEntry != null) {
                    context.startActivity(createOpenTimeStopTrackingIntent(context))
                    logger.i("TimeTrackingWidget.handleToggleTracking", "Redirected active stop to in-app focus dialog")
                } else {
                    // Open app quick picker (can't start without task/dimension selection)
                    context.startActivity(createOpenTimeQuickPickIntent(context))
                }

                // Request widget update
                requestUpdate(context)
            } catch (e: Exception) {
                logger.e("TimeTrackingWidget.handleToggleTracking", "Failed to toggle tracking", e)
            }
        }
    }

    /**
     * First widget placed: refreshes immediately so it never shows stale data.
     */
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        logger.i("TimeTrackingWidget.onEnabled", "First widget added")
        requestUpdate(context)
        logger.d("TimeTrackingWidget.onEnabled", "Requested widget refresh after enable")
    }

    /**
     * Last widget removed; no widget-scoped resources to release.
     */
    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        logger.i("TimeTrackingWidget.onDisabled", "Last widget removed")
    }

    private fun createOpenAppPendingIntent(
        context: Context,
        requestCode: Int,
    ): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        createOpenAppIntent(context),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun createOpenTimeQuickPickPendingIntent(
        context: Context,
        requestCode: Int,
    ): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        createOpenTimeQuickPickIntent(context),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun createOpenTimeStopTrackingPendingIntent(
        context: Context,
        requestCode: Int,
    ): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        createOpenTimeStopTrackingIntent(context),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    internal fun createOpenTimeQuickPickIntent(context: Context): Intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(MainActivity.EXTRA_NAVIGATE_TO, MainActivity.NAV_TARGET_TIME)
        putExtra(MainActivity.EXTRA_OPEN_TIME_QUICK_START, true)
        putExtra(MainActivity.EXTRA_OPEN_TIME_STOP_TRACKING, false)
        putExtra(MainActivity.EXTRA_NAV_SOURCE, WIDGET_NAV_SOURCE)
    }

    internal fun createOpenTimeStopTrackingIntent(context: Context): Intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(MainActivity.EXTRA_NAVIGATE_TO, MainActivity.NAV_TARGET_TIME)
        putExtra(MainActivity.EXTRA_OPEN_TIME_QUICK_START, false)
        putExtra(MainActivity.EXTRA_OPEN_TIME_STOP_TRACKING, true)
        putExtra(MainActivity.EXTRA_NAV_SOURCE, WIDGET_NAV_SOURCE)
    }

    /** Opens the app with no time-specific extras, so a locked widget lands on the unlock gate. */
    internal fun createOpenAppIntent(context: Context): Intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
}

private const val SMALL_WIDGET_MIN_WIDTH_DP = 250
private const val DIMENSION_ICON_SIZE_DP = 20f
private const val ROOMY_MIN_WIDTH_DP = 250
private const val ROOMY_MIN_HEIGHT_DP = 100
private const val NARROW_NAME_MAX_WIDTH_DP = 200
private const val NARROW_NAME_SP = 13f
private const val FOREGROUND_BLEND_AMOUNT = 0.55f

// WCAG 4.5:1 crossover between white and black glyphs: white above 0.183 luminance, black below 0.175.
private const val GLYPH_LUMINANCE_THRESHOLD = 0.179f
private val DARK_GLYPH_COLOR = Color.BLACK

internal enum class WidgetDensity(
    val nameSizeSp: Float,
    val horizontalPaddingDp: Int,
    val verticalPaddingDp: Int,
) {
    // M3 roles: COMPACT = Title Small, ROOMY = Title Medium.
    COMPACT(nameSizeSp = 14f, horizontalPaddingDp = 12, verticalPaddingDp = 8),
    ROOMY(nameSizeSp = 16f, horizontalPaddingDp = 12, verticalPaddingDp = 12),
}

internal fun widgetDensityForSize(minWidthDp: Int, minHeightDp: Int): WidgetDensity = if (minWidthDp >= ROOMY_MIN_WIDTH_DP && minHeightDp >= ROOMY_MIN_HEIGHT_DP) {
    WidgetDensity.ROOMY
} else {
    WidgetDensity.COMPACT
}

internal fun nameSizeSpForSize(minWidthDp: Int, density: WidgetDensity): Float = if (minWidthDp < NARROW_NAME_MAX_WIDTH_DP) NARROW_NAME_SP else density.nameSizeSp

internal fun taskTitleTintColor(dimensionColor: Int, foregroundTextColor: Int): Int = ColorUtils.blendARGB(dimensionColor, foregroundTextColor, FOREGROUND_BLEND_AMOUNT)

/** Blends a dimension icon tint toward the widget foreground so light hues stay visible on light surfaces. */
internal fun dimensionIconTintColor(dimensionColor: Int, foregroundTextColor: Int): Int = ColorUtils.blendARGB(dimensionColor, foregroundTextColor, FOREGROUND_BLEND_AMOUNT)

/** Picks the glyph colour that clears 4.5:1 against [fill]: dark above the luminance crossover, else white. */
internal fun glyphColorForFill(fill: Int): Int = if (ColorUtils.calculateLuminance(fill) > GLYPH_LUMINANCE_THRESHOLD) DARK_GLYPH_COLOR else Color.WHITE

internal fun shouldHideTaskTitle(minWidthDp: Int): Boolean = minWidthDp < SMALL_WIDGET_MIN_WIDTH_DP

internal fun shouldShowTaskTitle(
    minWidthDp: Int,
    minHeightDp: Int,
    hasLinkedTask: Boolean,
): Boolean {
    if (!hasLinkedTask || shouldHideTaskTitle(minWidthDp)) {
        return false
    }
    return widgetDensityForSize(minWidthDp, minHeightDp) == WidgetDensity.ROOMY
}

internal fun resolveWidgetDimensionLabel(
    context: Context,
    dimension: ConfiguredLifeDimension,
    canonicalId: String?,
    languageTag: String?,
): String {
    val trimmedLabel = dimension.label.trim()
    val localizedLabel = localizedWidgetCatalogLabel(context, canonicalId, languageTag)
    if (canonicalId.isNullOrBlank()) {
        return trimmedLabel.ifBlank { localizedLabel ?: dimension.id }
    }
    val knownAppOwnedLabels = buildSet {
        DimensionTaxonomyCatalog.fromCanonicalId(canonicalId)?.fallbackLabel?.let(::add)
        listOf("en", "ta")
            .mapNotNull { localeTag -> localizedWidgetCatalogLabel(context, canonicalId, localeTag) }
            .forEach(::add)
    }
    return when {
        trimmedLabel.isBlank() -> localizedLabel ?: dimension.id
        trimmedLabel in knownAppOwnedLabels -> localizedLabel ?: trimmedLabel
        else -> trimmedLabel
    }
}

private fun localizedWidgetCatalogLabel(
    context: Context,
    canonicalId: String?,
    languageTag: String?,
): String? {
    // No exception path: the copy comes from a generated table, not from a resource lookup that can throw
    // Resource.NotFoundException. An unknown id still answers null, which is the caller's fallback signal.
    val strings = if (languageTag.isNullOrBlank()) uiStringsFor(context) else uiStringsFor(languageTag)
    return DimensionTextCatalog.localizedLabel(canonicalId, strings)
}

/** Context for the locked surface: the plaintext mirror stands in for the unreadable database setting. */
internal fun lockedStringContext(context: Context): Context = localePinnedContext(context, WidgetDisplayPrefs.appLanguage(context))

/** Pins strings to the app locale: per-app above API 33, else [storedLanguageTag] (DB or locked mirror), else the configuration locale. */
internal fun localePinnedContext(context: Context, storedLanguageTag: String? = null): Context {
    val appLocales = LocaleManagerCompat.getApplicationLocales(context)
    val targetTag = when {
        !appLocales.isEmpty -> appLocales.toLanguageTags()
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> return context
        else -> pinnedLanguageTag(storedLanguageTag) ?: currentLocaleTag(context)
    }
    if (targetTag.isBlank() || targetTag.equals(currentLocaleTag(context), ignoreCase = true)) return context
    val config = Configuration(context.resources.configuration).apply {
        setLocales(LocaleList.forLanguageTags(targetTag))
    }
    return context.createConfigurationContext(config)
}

/** Normalises the stored `app_language` setting to a pinned tag; `system` and anything unknown mean unset. */
internal fun pinnedLanguageTag(rawSetting: String?): String? = when (rawSetting) {
    "en" -> "en"
    "ta" -> "ta"
    else -> null
}

private fun currentLocaleTag(context: Context): String = context.resources.configuration.locales[0]?.toLanguageTag()
    ?: Locale.getDefault().toLanguageTag()
