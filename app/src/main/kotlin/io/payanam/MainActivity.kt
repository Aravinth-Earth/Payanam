//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
@file:Suppress("MagicNumber", "UndocumentedPublicProperty")

package io.payanam

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.os.Process
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.lifecycleScope
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import io.payanam.FeatureFlags
import io.payanam.common.logging.UnifiedLogger
import io.payanam.core.ui.components.exposeTestTagsAsResourceIds
import io.payanam.core.ui.flags.LocalFeatureFlags
import io.payanam.core.ui.navigation.PayanamExternalNavigationCommand
import io.payanam.core.ui.navigation.PayanamNavHost
import io.payanam.core.ui.preferences.AppLanguageOption
import io.payanam.core.ui.preferences.AppPreferencesState
import io.payanam.core.ui.preferences.LocalAppPreferences
import io.payanam.core.ui.text.rememberUiLanguage
import io.payanam.core.ui.theme.PayanamTheme
import io.payanam.database.DatabaseHealthChecker
import io.payanam.database.backfill.ScoreRollupBackfillService
import io.payanam.database.security.DatabaseArtifactJanitor
import io.payanam.database.security.DatabaseEncryptionManager
import io.payanam.database.session.DatabaseSessionManager
import io.payanam.domain.port.ProcessRestart
import io.payanam.domain.port.ProcessRestartOutcome
import io.payanam.domain.repository.AppSettingsRepository
import io.payanam.notification.NotificationActionCoordinator
import io.payanam.notification.NotificationActionOutcome
import io.payanam.notification.NotificationScheduler
import io.payanam.notification.PendingNotificationAction
import io.payanam.notification.PendingNotificationActionStore
import io.payanam.notification.pendingNotificationActionFrom
import io.payanam.platform.AndroidStartupRecovery
import io.payanam.presentation.flags.FeatureFlagsState
import io.payanam.receiver.NotificationActionReceiver
import io.payanam.receiver.TaskReminderReceiver
import io.payanam.scoring.RecurrenceManager
import io.payanam.service.AutoBackupWorker
import io.payanam.shared.database.DatabaseArtifacts
import io.payanam.shared.database.DatabaseHealthReport
import io.payanam.shared.database.PayanamDatabaseSchema
import io.payanam.shared.logging.CrashBreadcrumbs
import io.payanam.ui.AndroidPayanamNavHostScreens
import io.payanam.ui.logging.InteractionLog
import io.payanam.ui.viewmodel.AppPreferencesViewModel
import io.payanam.widget.TimeTrackingWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.Locale
import javax.inject.Inject

/** Single-activity entry point: owns the startup gates, navigation intents, and process restart. */
@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    private val logger = UnifiedLogger.getInstance()
    private val pendingExternalCommand = MutableStateFlow<PayanamExternalNavigationCommand?>(null)
    private var hasEnteredForegroundOnce = false
    private var lastStoppedAtElapsedMs: Long? = null

    /** Exact-alarm availability at the last resume, or null before this activity has looked. */
    private var exactAlarmsUnavailableAtLastLook: Boolean? = null

    @Inject
    lateinit var notificationScheduler: Lazy<NotificationScheduler>

    @Inject
    lateinit var startupRecovery: Lazy<AndroidStartupRecovery>

    @Inject
    lateinit var recurrenceManager: Lazy<RecurrenceManager>

    @Inject
    lateinit var scoreRollupBackfillService: Lazy<ScoreRollupBackfillService>

    @Inject
    lateinit var appSettingsRepository: Lazy<AppSettingsRepository>

    @Inject
    lateinit var sessionManager: DatabaseSessionManager

    @Inject
    lateinit var encryptionManager: DatabaseEncryptionManager

    @Inject
    lateinit var processRestart: ProcessRestart

    @Inject
    lateinit var notificationActionCoordinator: Lazy<NotificationActionCoordinator>

    @Inject
    lateinit var pendingNotificationActions: PendingNotificationActionStore

    /** Applies a tapped reminder action off the main thread; outlives a configuration change. */
    private val reminderActionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var showDatabaseInit by mutableStateOf(false)
    private var showFocusModeOnboarding by mutableStateOf(false)
    private var showPassphraseSetup by mutableStateOf(false)
    private var showPassphraseUnlock by mutableStateOf(false)
    private var showExternalDeletionWarning = mutableStateOf(false)
    private var resumeToRouteAfterUnlock by mutableStateOf<String?>(null)

    /** A More tap that arrived while the database was locked; applied once the session is open. */
    private var pendingTaskStatusDialogTaskId: String? = null

    /** Keeps the DB session alive: every user interaction resets the auto-lock idle timer. */
    override fun onUserInteraction() {
        super.onUserInteraction()
        sessionManager.touch()
    }

    /** Feeds the debug-only interaction trace; the event is forwarded untouched. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        InteractionLog.recordTouch(ev)
        return super.dispatchTouchEvent(ev)
    }

    /** Records key gestures (e.g. Back) into the debug-only interaction trace. */
    @SuppressLint("RestrictedApi") // @RestrictTo in androidx; overriding is the interception point
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP) {
            InteractionLog.recordKey(event.keyCode)
        }
        return super.dispatchKeyEvent(event)
    }

    /** Startup orchestrator: resolves DB state, picks the gate to show, then composes the UI. */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        logger.i("MainActivity.onCreate", "Activity creating")
        handleExternalNavigationIntent(intent)
        val preJanitorSnapshot = captureDbArtifactSnapshot()
        logger.i(
            "MainActivity.onCreate",
            "DB artifact snapshot before startup janitor",
            preJanitorSnapshot.toLogMap(),
        )
        DatabaseArtifactJanitor.cleanupStaleArtifacts(this, "MainActivity.onCreate")
        val postJanitorSnapshot = captureDbArtifactSnapshot()
        logger.i(
            "MainActivity.onCreate",
            "DB artifact snapshot after startup janitor",
            postJanitorSnapshot.toLogMap(),
        )
        logPendingRestartMarker(preJanitorSnapshot, postJanitorSnapshot)
        val hasDatabaseArtifacts = DatabaseHealthChecker.hasDatabaseArtifacts(this)
        val dbFile = getDatabasePath(PayanamDatabaseSchema.DATABASE_NAME)
        logger.i(
            "MainActivity.onCreate",
            "DB artifact presence at startup",
            mapOf(
                "db" to dbFile.exists(),
                "wal" to File(dbFile.parent, dbFile.name + DatabaseArtifacts.WAL_SUFFIX).exists(),
                "shm" to File(dbFile.parent, dbFile.name + DatabaseArtifacts.SHM_SUFFIX).exists(),
                "sizeKB" to if (dbFile.exists()) dbFile.length() / 1024 else 0L,
            ),
        )
        var hasPassphraseConfigured = encryptionManager.hasPassphraseConfigured()
        logger.i("MainActivity.onCreate", "Encryption state resolved", mapOf("hasPassphraseConfigured" to hasPassphraseConfigured))

        // Invalid boot state (credential present, no DB file): warn that data was lost, then reset
        // the credential so the setup gate can run.
        val startupNoticePrefs = getSharedPreferences(PREFS_STARTUP_NOTICE, Context.MODE_PRIVATE)
        if (!hasDatabaseArtifacts && hasPassphraseConfigured) {
            logger.e(
                "MainActivity.onCreate",
                "Invalid boot state: passphrase configured but no DB artifacts found",
            )
            // Persisted before the reset: the reset clears the only predicate that raises this notice, so a
            // process kill between the two would leave the user with no explanation at all.
            markExternalDeletionNoticePending(startupNoticePrefs)
            encryptionManager.resetEncryptionState()
            hasPassphraseConfigured = false
        }
        showExternalDeletionWarning.value = isExternalDeletionNoticePending(startupNoticePrefs)

        // Unlock screen is needed when passphrase is configured but the DB session is not yet open.
        // (Old design used a SharedPrefs timestamp; new design checks the live Room session state.)
        val shouldShowPassphraseUnlock =
            hasPassphraseConfigured && encryptionManager.isEncryptionEnabled() && !sessionManager.isOpen.value
        logger.i("MainActivity.onCreate", "Startup gate resolved", mapOf("showPassphraseUnlock" to shouldShowPassphraseUnlock, "sessionOpen" to sessionManager.isOpen.value))

        // Health check is only meaningful when the DB is open (session already active).
        // For encrypted DBs at cold boot, shouldShowPassphraseUnlock=true so this block is skipped.
        val passphraseForHealthCheck = if (!shouldShowPassphraseUnlock && encryptionManager.isEncryptionEnabled()) {
            runCatching { sessionManager.requireOpenPassphrase() }.getOrNull()
        } else {
            null
        }
        val healthResult = if (hasDatabaseArtifacts && !shouldShowPassphraseUnlock) {
            DatabaseHealthChecker.checkDatabaseHealth(this, passphraseForHealthCheck)
        } else {
            null
        }

        // AppSettingsRepository reads Room, so a session must be open: unencrypted DBs get a
        // bootstrap session here, encrypted ones are opened by the unlock path.
        if (hasDatabaseArtifacts && healthResult?.isHealthy == true && !shouldShowPassphraseUnlock &&
            !encryptionManager.isEncryptionEnabled() && !sessionManager.isDbOpen()
        ) {
            runBlocking { sessionManager.openDatabase("") }
        }
        val databaseInitCompleted = if (hasDatabaseArtifacts && healthResult?.isHealthy == true && !shouldShowPassphraseUnlock) {
            runBlocking { appSettingsRepository.get().getSetting("database_init_completed")?.toBoolean() ?: false }
        } else {
            false
        }
        val shouldShowDatabaseInit = resolveShouldShowDatabaseInit(
            hasDatabaseArtifacts = hasDatabaseArtifacts,
            shouldShowPassphraseUnlock = shouldShowPassphraseUnlock,
            isHealthy = healthResult?.isHealthy == true,
            databaseInitCompleted = databaseInitCompleted,
        )
        val shouldShowPassphraseSetup = !hasPassphraseConfigured && !shouldShowDatabaseInit && !shouldShowPassphraseUnlock

        showPassphraseSetup = shouldShowPassphraseSetup
        showPassphraseUnlock = shouldShowPassphraseUnlock
        showDatabaseInit = shouldShowDatabaseInit

        // Focus mode onboarding is disabled in minimal mode and when focus settings are feature-gated off.
        val focusModeOnboardingEligible = !FeatureFlags.minimalModeEnabled && FeatureFlags.focusModeSettingsEnabled
        val shouldShowFocusModeOnboarding = if (
            focusModeOnboardingEligible &&
            !shouldShowDatabaseInit &&
            !shouldShowPassphraseSetup &&
            !shouldShowPassphraseUnlock
        ) {
            runBlocking {
                appSettingsRepository.get().getSetting("focus_mode_onboarding_completed")?.toBoolean() ?: false
            }.not()
        } else {
            false
        }
        showFocusModeOnboarding = shouldShowFocusModeOnboarding
        val startupHealthLogSummary = resolveStartupHealthLogSummary(
            hasDatabaseArtifacts = hasDatabaseArtifacts,
            shouldShowPassphraseUnlock = shouldShowPassphraseUnlock,
            // The shared summary reads the SHARED report; Android's checker returns its own type, so
            // convert once here rather than at every call site.
            healthResult = healthResult?.let { result ->
                DatabaseHealthReport(
                    isHealthy = result.isHealthy,
                    errorMessage = result.errorMessage,
                    needsRepair = result.needsRepair,
                    needsMigration = result.needsMigration,
                    detectedVersion = result.currentVersion,
                )
            },
        )
        logger.i(
            "MainActivity.onCreate",
            "Database health check",
            mapOf(
                "healthStatus" to startupHealthLogSummary.status,
                "isHealthy" to (startupHealthLogSummary.isHealthy?.toString() ?: "N/A"),
                "needsRepair" to (startupHealthLogSummary.needsRepair?.toString() ?: "N/A"),
                "errorMessage" to (startupHealthLogSummary.errorMessage ?: "N/A"),
                "hasDatabaseArtifacts" to hasDatabaseArtifacts,
                "databaseInitCompleted" to databaseInitCompleted,
                "hasPassphraseConfigured" to hasPassphraseConfigured,
                "showPassphraseSetup" to shouldShowPassphraseSetup,
                "showPassphraseUnlock" to shouldShowPassphraseUnlock,
                "showInitScreen" to shouldShowDatabaseInit,
                "focusModeOnboardingEligible" to focusModeOnboardingEligible,
                "showFocusModeOnboarding" to shouldShowFocusModeOnboarding,
            ),
        )
        if (healthResult?.needsRepair == true) {
            logger.w(
                "MainActivity.onCreate",
                "Database needs repair - showing init screen",
                mapOf(
                    "reason" to healthResult.errorMessage,
                ),
            )
        }
        // Dispatched after the startup gates resolve, so the session state the action reads is final.
        handleReminderActionIntent(intent)
        handleOpenTaskStatusDialogIntent(intent)
        enableEdgeToEdge()
        logger.i("MainActivity.onCreate", "Composing UI surface")
        setContent {
            // A timeout in the foreground closes the session without a lifecycle callback, so the gate has to
            // follow the session itself, not only onResume — otherwise the next tap meets a dead session.
            LaunchedEffect(Unit) {
                var wasOpen = sessionManager.isOpen.value
                sessionManager.isOpen.collect { open ->
                    if (wasOpen && !open) showPassphraseUnlock = true
                    wasOpen = open
                }
            }
            val startupGateScreenActive = showDatabaseInit || showPassphraseSetup || showPassphraseUnlock

            // External DB deletion warning dialog — shown above any startup gate
            val showExtDeletionWarning by showExternalDeletionWarning
            if (showExtDeletionWarning) {
                AlertDialog(
                    onDismissRequest = { /* non-dismissable */ },
                    title = { Text(stringResource(R.string.db_external_deletion_title)) },
                    text = { Text(stringResource(R.string.db_external_deletion_message)) },
                    confirmButton = {
                        TextButton(onClick = {
                            showExternalDeletionWarning.value = false
                            clearExternalDeletionNotice(getSharedPreferences(PREFS_STARTUP_NOTICE, Context.MODE_PRIVATE))
                            logger.i("MainActivity.onCreate", "User acknowledged external DB deletion warning")
                        }) {
                            Text(stringResource(R.string.loc_continue))
                        }
                    },
                )
            }
            if (startupGateScreenActive) {
                val defaultPrefsState = AppPreferencesState()
                PayanamTheme(
                    themeMode = defaultPrefsState.themeMode,
                    fontFamily = defaultPrefsState.fontFamily,
                    language = rememberUiLanguage(),
                ) {
                    CompositionLocalProvider(
                        LocalAppPreferences provides defaultPrefsState,
                        LocalFeatureFlags provides
                            FeatureFlagsState(
                                minimalModeEnabled = FeatureFlags.minimalModeEnabled,
                                recurringTasksEnabled = FeatureFlags.recurringTasksEnabled,
                                scoringEnabled = FeatureFlags.scoringEnabled,
                                remindersEnabled = FeatureFlags.remindersEnabled,
                                plansCtaEnabled = FeatureFlags.plansCtaEnabled,
                            ),
                    ) {
                        Surface(
                            // Publishes every testTag in this tree as a view resource id, which is the
                            // only form a flow outside Compose can address.
                            modifier = Modifier.fillMaxSize().exposeTestTagsAsResourceIds(),
                            color = MaterialTheme.colorScheme.background,
                        ) {
                            val externalCommand by pendingExternalCommand.collectAsState()
                            PayanamNavHost(
                                screens = remember { AndroidPayanamNavHostScreens(onDatabaseResetObserved = { reresolveStartupGatesAfterReset() }) },
                                language = rememberUiLanguage(),
                                minimalModeEnabled = FeatureFlags.minimalModeEnabled,
                                tabVisibility = defaultPrefsState.tabVisibility,
                                landingRoute = "",
                                isLandingReady = false,
                                shouldShowPassphraseUnlock = showPassphraseUnlock,
                                shouldShowPassphraseSetup = showPassphraseSetup,
                                shouldShowDatabaseInit = showDatabaseInit,
                                shouldShowFocusModeOnboarding = showFocusModeOnboarding,
                                resumeToRouteAfterUnlock = resumeToRouteAfterUnlock,
                                onPassphraseUnlocked = { handlePostUnlockInitState() },
                                onDatabaseReady = {
                                    // Import re-opens the imported DB in-process, so the session check is
                                    // an observation only, never a restart trigger: the app continues on
                                    // the imported data with no relaunch.
                                    val sessionOpen = sessionManager.isDbOpen()
                                    logger.i(
                                        "MainActivity.onCreate",
                                        "Database init completed; dismissing init gate and carrying on (no restart)",
                                        mapOf("sessionOpen" to sessionOpen),
                                    )
                                    showDatabaseInit = false
                                },
                                onRestartAfterDelete = {
                                    logger.i("MainActivity.onCreate", "Delete all data confirmed; restarting process for clean Room/Hilt re-initialization")
                                    restartProcess()
                                },
                                externalCommand = externalCommand,
                                onExternalCommandConsumed = {
                                    pendingExternalCommand.value = null
                                },
                                onUnlockReturnRouteConsumed = {
                                    resumeToRouteAfterUnlock = null
                                    intent?.removeExtra(EXTRA_RETURN_ROUTE_AFTER_UNLOCK)
                                },
                                onFocusModePresetSelected = { preset ->
                                    // No preferences ViewModel exists on this path; the focus-mode preset can
                                    // only be chosen by the post-unlock flow, which does have one.
                                    logger.w(
                                        "MainActivity.onCreate",
                                        "Focus mode preset selected on the startup-gate path, which has no preferences ViewModel",
                                        mapOf("preset" to preset.presetId),
                                    )
                                },
                                onSilentUnlockRequested = { route -> requestSilentUnlock(route) },
                            )
                        }
                    }
                }
                logger.i("MainActivity.onCreate", "UI composition complete")
                return@setContent
            }
            val prefsViewModel: AppPreferencesViewModel = hiltViewModel()
            val prefsState by prefsViewModel.uiState.collectAsState()
            var localeGeneration by remember { mutableIntStateOf(0) }
            val currentConfiguration = LocalConfiguration.current
            LaunchedEffect(currentConfiguration) {
                prefsViewModel.updateSystemLanguageTag(resolveSystemLanguageTag())
            }
            LaunchedEffect(prefsState.isLoading, prefsState.appLanguage, prefsState.effectiveLanguageTag) {
                if (prefsState.isLoading) return@LaunchedEffect
                if (showPassphraseSetup || showPassphraseUnlock) {
                    return@LaunchedEffect
                }
                val localeChanged = applyLanguagePreference(
                    appLanguage = prefsState.appLanguage,
                    effectiveLanguageTag = prefsState.effectiveLanguageTag,
                )
                if (localeChanged) {
                    localeGeneration++
                    // Refresh after the locale is applied so the widget resolves its strings in the new language.
                    TimeTrackingWidgetProvider.requestUpdate(this@MainActivity)
                    logger.i(
                        "MainActivity.onCreate",
                        "Applied app language preference; forcing Compose recomposition via LocalConfiguration",
                        mapOf(
                            "appLanguage" to prefsState.appLanguage.key,
                            "effectiveLanguageTag" to prefsState.effectiveLanguageTag,
                            "api" to Build.VERSION.SDK_INT,
                            "localeGeneration" to localeGeneration,
                        ),
                    )
                }
            }

            // A new LocalConfiguration value makes every stringResource() re-read the patched Resources.
            val updatedConfig = remember(localeGeneration) {
                Configuration(resources.configuration)
            }
            CompositionLocalProvider(LocalConfiguration provides updatedConfig) {
                PayanamTheme(
                    themeMode = prefsState.themeMode,
                    fontFamily = prefsState.fontFamily,
                    language = rememberUiLanguage(),
                ) {
                    CompositionLocalProvider(
                        LocalAppPreferences provides prefsState,
                        LocalFeatureFlags provides
                            FeatureFlagsState(
                                minimalModeEnabled = FeatureFlags.minimalModeEnabled,
                                recurringTasksEnabled = FeatureFlags.recurringTasksEnabled,
                                scoringEnabled = FeatureFlags.scoringEnabled,
                                remindersEnabled = FeatureFlags.remindersEnabled,
                                plansCtaEnabled = FeatureFlags.plansCtaEnabled,
                            ),
                    ) {
                        Surface(
                            // Publishes every testTag in this tree as a view resource id, which is the
                            // only form a flow outside Compose can address.
                            modifier = Modifier.fillMaxSize().exposeTestTagsAsResourceIds(),
                            color = MaterialTheme.colorScheme.background,
                        ) {
                            val externalCommand by pendingExternalCommand.collectAsState()
                            PayanamNavHost(
                                screens = remember { AndroidPayanamNavHostScreens(onDatabaseResetObserved = { reresolveStartupGatesAfterReset() }) },
                                language = rememberUiLanguage(),
                                minimalModeEnabled = FeatureFlags.minimalModeEnabled,
                                tabVisibility = prefsState.tabVisibility,
                                landingRoute = prefsState.launchDestination.route,
                                isLandingReady = !prefsState.isLoading,
                                shouldShowPassphraseUnlock = showPassphraseUnlock,
                                shouldShowPassphraseSetup = showPassphraseSetup,
                                shouldShowDatabaseInit = showDatabaseInit,
                                shouldShowFocusModeOnboarding = showFocusModeOnboarding,
                                resumeToRouteAfterUnlock = resumeToRouteAfterUnlock,
                                onPassphraseUnlocked = { handlePostUnlockInitState() },
                                onDatabaseReady = {
                                    // Import re-opens the imported DB in-process, so the session check is
                                    // an observation only, never a restart trigger: the app continues on
                                    // the imported data with no relaunch.
                                    val sessionOpen = sessionManager.isDbOpen()
                                    logger.i(
                                        "MainActivity.onCreate",
                                        "Database init completed; dismissing init gate and carrying on (no restart)",
                                        mapOf("sessionOpen" to sessionOpen),
                                    )
                                    showDatabaseInit = false
                                },
                                onRestartAfterDelete = {
                                    logger.i("MainActivity.onCreate", "Delete all data confirmed; restarting process for clean Room/Hilt re-initialization")
                                    restartProcess()
                                },
                                externalCommand = externalCommand,
                                onExternalCommandConsumed = {
                                    pendingExternalCommand.value = null
                                },
                                onUnlockReturnRouteConsumed = {
                                    resumeToRouteAfterUnlock = null
                                    intent?.removeExtra(EXTRA_RETURN_ROUTE_AFTER_UNLOCK)
                                },
                                backupFailureMessage = prefsState.autoBackupLastErrorMessage,
                                backupFailureAt = prefsState.autoBackupLastErrorAt,
                                onDismissBackupFailure = { prefsViewModel.dismissAutoBackupFailureMessage() },
                                onFocusModePresetSelected = { preset ->
                                    prefsViewModel.setActivePreset(preset)
                                    prefsViewModel.markFocusModeOnboardingCompleted()
                                    // Lower the gate in the same breath as marking the row, or the nav host
                                    // is handed straight back to the chooser it just left: the gate is read
                                    // once per `onCreate` and is what the graph follows.
                                    showFocusModeOnboarding = false
                                },
                                onSilentUnlockRequested = { route -> requestSilentUnlock(route) },
                            )
                        }
                    }
                }
            } // CompositionLocalProvider(LocalConfiguration)
        }
    }

    /** Foreground entry: rotates the log session, refreshes the widget, runs startup maintenance. */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; broad catch intentional
    override fun onStart() {
        super.onStart()
        maybeStartNewLogSession()
        logger.d("MainActivity.onStart", "Activity started")
        lifecycleScope.launch {
            try {
                TimeTrackingWidgetProvider.requestUpdate(this@MainActivity)
                logger.d("MainActivity.onStart", "Requested widget refresh on app start")
            } catch (e: Exception) {
                logger.e("MainActivity.onStart", "Failed to request widget refresh", e)
            }
        }
        if (!showDatabaseInit && !showPassphraseSetup && !showPassphraseUnlock) {
            runStartupMaintenance()
        }
    }

    /** Rotates the log session if the app was stopped long enough to warrant a fresh file. */
    private fun maybeStartNewLogSession() {
        val stoppedAtElapsedMs = lastStoppedAtElapsedMs
        lastStoppedAtElapsedMs = null
        if (!hasEnteredForegroundOnce) {
            hasEnteredForegroundOnce = true
            return
        }
        val backgroundDurationMs = stoppedAtElapsedMs?.let { SystemClock.elapsedRealtime() - it } ?: 0L
        if (backgroundDurationMs < LOG_SESSION_ROLLOVER_MIN_BACKGROUND_MS) {
            return
        }

        logger.startNewSession("main_activity_foreground")
    }

    /** Runs lightweight startup housekeeping (log rotation, maintenance triggers). */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; broad catch intentional
    private fun runStartupMaintenance() {
        if (startupMaintenanceJob?.isActive == true) {
            logger.d("MainActivity.onStart", "Startup maintenance already running; skipping duplicate launch")
            return
        }
        val appContext = applicationContext
        startupMaintenanceJob = startupMaintenanceScope.launch {
            // One startup step list on both platforms: the steps are the shared StartupRecoveryStep
            // entries, and the AndroidStartupRecovery implementation owns the minimal-mode decision
            // (an empty list rather than a claimed step) exactly as the desktop's implementation does.
            try {
                val steps = startupRecovery.get().runStartupRecovery()
                logger.i(
                    "MainActivity.onStart",
                    "Startup recovery ran",
                    mapOf("steps" to steps.joinToString(separator = ",")),
                )
            } catch (e: CancellationException) {
                logger.d("MainActivity.onStart", "Startup recovery cancelled")
                throw e
            } catch (e: Exception) {
                logger.e("MainActivity.onStart", "Startup recovery failed", e)
            }
            if (FeatureFlags.remindersEnabled) {
                try {
                    notificationScheduler.get().scheduleAllPendingTasks()
                    logger.i("MainActivity.onStart", "Scheduled task reminders on start")
                } catch (e: CancellationException) {
                    logger.d("MainActivity.onStart", "Startup reminder scheduling cancelled")
                    throw e
                } catch (e: Exception) {
                    logger.e("MainActivity.onStart", "Failed to schedule task reminders", e)
                }
            } else {
                logger.i("MainActivity.onStart", "Skipped startup reminder scheduling; reminders disabled")
            }
            try {
                AutoBackupWorker.reconcileSchedule(appContext, appSettingsRepository.get())
                logger.i("MainActivity.onStart", "Reconciled auto-backup schedule from settings")
            } catch (e: CancellationException) {
                logger.d("MainActivity.onStart", "Startup auto-backup schedule reconcile cancelled")
                throw e
            } catch (e: Exception) {
                logger.e("MainActivity.onStart", "Failed to reconcile auto-backup schedule", e)
            }
        }
    }

    /** Resolves and applies the post-unlock init/DB state once the database is open. */
    private fun handlePostUnlockInitState() {
        showPassphraseUnlock = false
        // The More tap deferred while the gate was up opens its dialog now that the session is readable.
        flushPendingTaskStatusDialog()
        val initCompleted = runBlocking {
            appSettingsRepository.get()
                .getSetting("database_init_completed")
                ?.toBoolean() ?: false
        }
        if (!initCompleted) {
            logger.i(
                "MainActivity.onCreate",
                "Passphrase unlocked with incomplete DB-init state; routing to mandatory DatabaseInit",
            )
            showDatabaseInit = true
        } else {
            // The unlock gate skipped startup maintenance (onStart guard); recurrence advance and
            // the score roll-up backfill both need it, so run it now that the session is open.
            logger.i("MainActivity.handlePostUnlockInitState", "DB unlocked; running startup maintenance")
            runStartupMaintenance()
        }
    }

    /** Re-handled while alive (singleTop): captures external navigation commands. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleExternalNavigationIntent(intent)
        handleReminderActionIntent(intent)
        handleOpenTaskStatusDialogIntent(intent)
    }

    /** Safety-net relock: presents the in-place unlock gate if the session died while backgrounded. */
    override fun onResume() {
        super.onResume()
        logger.d("MainActivity.onResume", "Activity resumed")
        handleReminderActionIntent(intent)
        handleOpenTaskStatusDialogIntent(intent)
        flushPendingTaskStatusDialog()
        rearmRemindersWhenExactAlarmsBecomeAvailable()
        // Safety-net: if the process stayed alive but the DB session is gone (e.g., SessionManager
        // timer fired and closed the DB without killing the process, which shouldn't happen but is
        // defensive), restart the process for a clean cold-boot auth flow.
        val shouldRequireUnlock = encryptionManager.hasPassphraseConfigured() &&
            encryptionManager.isEncryptionEnabled() &&
            !sessionManager.isOpen.value
        if (!showPassphraseSetup && !showPassphraseUnlock && shouldRequireUnlock) {
            logger.i(
                "MainActivity.onResume",
                "DB session not open while app was backgrounded; presenting in-place unlock gate",
            )
            val existingRoute = intent?.getStringExtra(EXTRA_RETURN_ROUTE_AFTER_UNLOCK)
            if (!existingRoute.isNullOrBlank()) {
                resumeToRouteAfterUnlock = existingRoute
            }
            showPassphraseUnlock = true
            return
        }
    }

    /** Re-arms pending reminders once exact alarms become allowed; only the next resume observes it. */
    @Suppress("TooGenericExceptionCaught") // Intentional: the scheduler read can fail on a locked database
    private fun rearmRemindersWhenExactAlarmsBecomeAvailable() {
        if (!FeatureFlags.remindersEnabled) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (showDatabaseInit || showPassphraseSetup || showPassphraseUnlock) return
        val alarmManager = getSystemService(AlarmManager::class.java) ?: return
        val available = alarmManager.canScheduleExactAlarms()
        val wasUnavailable = exactAlarmsUnavailableAtLastLook
        exactAlarmsUnavailableAtLastLook = !available
        if (!available || wasUnavailable != true) return
        startupMaintenanceScope.launch {
            try {
                val taskCount = notificationScheduler.get().scheduleAllPendingTasks()
                logger.i(
                    "MainActivity.onResume",
                    "Exact alarms granted; re-armed pending task reminders",
                    mapOf("tasks" to taskCount),
                )
            } catch (e: CancellationException) {
                logger.d("MainActivity.onResume", "Reminder re-arm after exact-alarm grant cancelled")
                throw e
            } catch (e: Exception) {
                logger.e("MainActivity.onResume", "Failed to re-arm task reminders after exact-alarm grant", e)
            }
        }
    }

    /** Activity pause is logged; the background timestamp used for log rotation is set in [onStop]. */
    override fun onPause() {
        super.onPause()
        logger.d("MainActivity.onPause", "Activity paused")
    }

    /** Durability flush before backgrounding: WAL-checkpoints the encrypted DB and flushes the log. */
    override fun onStop() {
        super.onStop()
        logger.d("MainActivity.onStop", "Activity stopped")
        if (!isChangingConfigurations) {
            lastStoppedAtElapsedMs = SystemClock.elapsedRealtime()
        }
        // Flush WAL journal so data is durable if process dies while backgrounded
        sessionManager.checkpoint()
        // Flush the log buffer so a background kill loses at most the lines
        // written between here and process death (async; buffer is small).
        logger.flush()
    }

    /**
     * Final teardown logging for the activity.
     */
    override fun onDestroy() {
        super.onDestroy()
        logger.i("MainActivity.onDestroy", "Activity destroyed")
    }

    /** Re-resolves the startup gates after a forgot-passphrase reset, which invalidates every one. */
    private fun reresolveStartupGatesAfterReset() {
        val hasDatabaseArtifacts = DatabaseHealthChecker.hasDatabaseArtifacts(this)
        val hasPassphraseConfigured = encryptionManager.hasPassphraseConfigured()
        val shouldShowPassphraseUnlock =
            hasPassphraseConfigured && encryptionManager.isEncryptionEnabled() && !sessionManager.isOpen.value
        val shouldShowDatabaseInit =
            resolveShouldShowDatabaseInit(
                hasDatabaseArtifacts = hasDatabaseArtifacts,
                shouldShowPassphraseUnlock = shouldShowPassphraseUnlock,
                isHealthy = false,
                databaseInitCompleted = false,
            )
        showPassphraseUnlock = shouldShowPassphraseUnlock
        showDatabaseInit = shouldShowDatabaseInit
        showPassphraseSetup = !hasPassphraseConfigured && !shouldShowDatabaseInit && !shouldShowPassphraseUnlock
        // A wiped database has no focus-mode row either, and that row is read through the session the
        // reset closed, so focus onboarding is re-decided when the database is.
        showFocusModeOnboarding = false
        logger.w(
            "MainActivity.reresolveStartupGatesAfterReset",
            "Startup gates re-resolved after the forgot-passphrase reset",
            mapOf(
                "hasDatabaseArtifacts" to hasDatabaseArtifacts,
                "hasPassphraseConfigured" to hasPassphraseConfigured,
                "sessionOpen" to sessionManager.isOpen.value,
                "showPassphraseUnlock" to shouldShowPassphraseUnlock,
                "showDatabaseInit" to shouldShowDatabaseInit,
                "showPassphraseSetup" to showPassphraseSetup,
            ),
        )
    }

    /** Forces a process restart: `recreate()` would leave a stale Room singleton on the old descriptor. */
    private fun restartProcess() {
        logger.i("MainActivity.restartProcess", "Restarting process for clean Room/Hilt re-initialization")
        val snapshot = captureDbArtifactSnapshot()
        persistRestartMarker(snapshot)
        CrashBreadcrumbs.record(
            source = "MainActivity.restartProcess",
            stage = "kill_process_for_restart",
        )
        logger.flush()
        // The relaunch belongs to the shared port, which kills this pid and reports a refusal with a
        // reason; the snapshot marker above stays here as this screen's own diagnostic.
        val outcome = processRestart.restartProcess()
        if (outcome is ProcessRestartOutcome.Refused) {
            logger.w(
                "MainActivity.restartProcess",
                "Process restart refused: ${outcome.reason}",
                mapOf("reason" to outcome.reason.name, "detail" to (outcome.detail ?: "")),
            )
        }
    }

    /** Attempts a silent (no-UI) unlock and navigates to [returnRoute] on success. */
    fun requestSilentUnlock(returnRoute: String?) {
        if (returnRoute.isNullOrBlank()) {
            return
        }
        if (resumeToRouteAfterUnlock == returnRoute) {
            return
        }
        logger.i(
            "MainActivity.requestSilentUnlock",
            "Captured return route for silent unlock",
            mapOf("returnRoute" to returnRoute),
        )
        resumeToRouteAfterUnlock = returnRoute
        intent?.putExtra(EXTRA_RETURN_ROUTE_AFTER_UNLOCK, returnRoute)
    }

    /** Captures a snapshot of DB artifact state (db/wal/shm size + existence) for diagnostics. */
    private fun captureDbArtifactSnapshot(): DbArtifactSnapshot {
        val dbFile = getDatabasePath(PayanamDatabaseSchema.DATABASE_NAME)
        val dbDir = dbFile.parentFile
        val walFile = File(dbFile.parent, dbFile.name + DatabaseArtifacts.WAL_SUFFIX)
        val shmFile = File(dbFile.parent, dbFile.name + DatabaseArtifacts.SHM_SUFFIX)
        val dirListing = dbDir?.listFiles()
            ?.filter { it.isFile }
            ?.sortedBy { it.name }
            ?.take(25)
            ?.joinToString(";") { "${it.name}:${it.length()}" }
            ?: "none"
        return DbArtifactSnapshot(
            dbExists = dbFile.exists(),
            dbSize = if (dbFile.exists()) dbFile.length() else 0L,
            walExists = walFile.exists(),
            walSize = if (walFile.exists()) walFile.length() else 0L,
            shmExists = shmFile.exists(),
            shmSize = if (shmFile.exists()) shmFile.length() else 0L,
            dirListing = dirListing,
        )
    }

    /** Persists a restart marker so the next launch can log the pre-restart DB state. */
    private fun persistRestartMarker(snapshot: DbArtifactSnapshot) {
        runCatching {
            getSharedPreferences(PREFS_RESTART_MARKER, MODE_PRIVATE).edit()
                .putLong(KEY_RESTART_MARKER_TS, System.currentTimeMillis())
                .putBoolean(KEY_RESTART_MARKER_DB, snapshot.dbExists)
                .putLong(KEY_RESTART_MARKER_DB_SIZE, snapshot.dbSize)
                .putBoolean(KEY_RESTART_MARKER_WAL, snapshot.walExists)
                .putLong(KEY_RESTART_MARKER_WAL_SIZE, snapshot.walSize)
                .putBoolean(KEY_RESTART_MARKER_SHM, snapshot.shmExists)
                .putLong(KEY_RESTART_MARKER_SHM_SIZE, snapshot.shmSize)
                .putString(KEY_RESTART_MARKER_DIR_LISTING, snapshot.dirListing)
                .commit()
        }.onFailure { error ->
            logger.w(
                "MainActivity.persistRestartMarker",
                "Failed to persist restart marker",
                mapOf("error" to (error.message ?: "unknown")),
            )
        }
    }

    /** Logs the pending restart marker (pre/post janitor DB snapshots) for startup diagnostics. */
    private fun logPendingRestartMarker(preJanitor: DbArtifactSnapshot, postJanitor: DbArtifactSnapshot) {
        val prefs = getSharedPreferences(PREFS_RESTART_MARKER, MODE_PRIVATE)
        val ts = prefs.getLong(KEY_RESTART_MARKER_TS, 0L)
        if (ts <= 0L) return

        logger.i(
            "MainActivity.onCreate",
            "Found prior restart marker for artifact continuity check",
            mapOf(
                "markerTs" to ts,
                "markerDbExists" to prefs.getBoolean(KEY_RESTART_MARKER_DB, false),
                "markerDbSize" to prefs.getLong(KEY_RESTART_MARKER_DB_SIZE, 0L),
                "markerWalExists" to prefs.getBoolean(KEY_RESTART_MARKER_WAL, false),
                "markerWalSize" to prefs.getLong(KEY_RESTART_MARKER_WAL_SIZE, 0L),
                "markerShmExists" to prefs.getBoolean(KEY_RESTART_MARKER_SHM, false),
                "markerShmSize" to prefs.getLong(KEY_RESTART_MARKER_SHM_SIZE, 0L),
                "markerDirListing" to (prefs.getString(KEY_RESTART_MARKER_DIR_LISTING, "none") ?: "none"),
                "preJanitor" to preJanitor.toCompactString(),
                "postJanitor" to postJanitor.toCompactString(),
            ),
        )
        prefs.edit().clear().apply()
    }

    private data class DbArtifactSnapshot(
        val dbExists: Boolean,
        val dbSize: Long,
        val walExists: Boolean,
        val walSize: Long,
        val shmExists: Boolean,
        val shmSize: Long,
        val dirListing: String,
    ) {
        /** Serializes the snapshot to a logging map. */
        fun toLogMap(): Map<String, Any> = mapOf(
            "dbExists" to dbExists,
            "dbSize" to dbSize,
            "walExists" to walExists,
            "walSize" to walSize,
            "shmExists" to shmExists,
            "shmSize" to shmSize,
            "dirListing" to dirListing,
        )

        /** Compact single-line representation for quick log lines. */
        fun toCompactString(): String = "db=$dbExists:$dbSize,wal=$walExists:$walSize,shm=$shmExists:$shmSize"
    }

    /** Handles an external navigation intent (deep link / route after unlock). */
    private fun handleExternalNavigationIntent(intent: Intent?) {
        if (intent == null) return
        val navigateTo = intent.getStringExtra(EXTRA_NAVIGATE_TO)
        if (navigateTo != NAV_TARGET_TIME) {
            return
        }
        val source = intent.getStringExtra(EXTRA_NAV_SOURCE) ?: "unknown"
        val openQuickStart = intent.getBooleanExtra(EXTRA_OPEN_TIME_QUICK_START, false)
        val openStopTracking = intent.getBooleanExtra(EXTRA_OPEN_TIME_STOP_TRACKING, false)
        pendingExternalCommand.value = PayanamExternalNavigationCommand.OpenTimeScreen(
            openQuickStart = openQuickStart,
            openStopTracking = openStopTracking,
            source = source,
            requestId = System.currentTimeMillis(),
        )

        logger.i(
            "MainActivity.handleExternalNavigationIntent",
            "Queued external navigation command",
            mapOf(
                "target" to navigateTo,
                "source" to source,
                "openQuickStart" to openQuickStart,
                "openStopTracking" to openStopTracking,
            ),
        )
    }

    // Handles a reminder action tapped on a notification. Extras are removed so a relaunch cannot
    // replay it; only an intent carrying one of our own notification action strings is applied.
    private fun handleReminderActionIntent(intent: Intent?) {
        if (intent == null) return
        val action = pendingNotificationActionFrom(intent)
        if (action == null) {
            val actionTypePresent = intent.getStringExtra(TaskReminderReceiver.EXTRA_REMINDER_ACTION_TYPE) != null
            val taskIdPresent = intent.getStringExtra(TaskReminderReceiver.EXTRA_TASK_ID) != null
            if (actionTypePresent || taskIdPresent) {
                logger.w(
                    LOG_SOURCE,
                    "Missing action type or taskId for reminder action",
                    mapOf(
                        "actionTypePresent" to actionTypePresent,
                        "taskIdPresent" to taskIdPresent,
                        "notificationId" to intent.getIntExtra(TaskReminderReceiver.EXTRA_NOTIFICATION_ID_INT, -1),
                    ),
                )
            }
            return
        }
        consumeReminderActionExtras(intent)
        if (expectedActionTypeFor(intent.action) != action.actionType) {
            logger.w(
                LOG_SOURCE,
                "Ignoring reminder action intent that did not come from our notification",
                mapOf(
                    "action" to (intent.action ?: "none"),
                    "actionType" to action.actionType,
                    "callingPackage" to (callingPackage ?: "none"),
                ),
            )
            return
        }
        if (!FeatureFlags.remindersEnabled) {
            logger.i(
                LOG_SOURCE,
                "Ignoring reminder action because reminders are disabled",
                mapOf("actionType" to action.actionType, "taskId" to action.taskId),
            )
            return
        }
        val sessionOpen = sessionManager.isDbOpen()
        logger.i(
            LOG_SOURCE,
            "Reminder action received",
            mapOf(
                "actionType" to action.actionType,
                "taskId" to action.taskId,
                "notificationId" to action.notificationId,
                "sessionOpen" to sessionOpen,
            ),
        )
        if (sessionOpen) {
            applyReminderActionNow(action)
        } else {
            deferReminderActionUntilUnlock(action)
        }
    }

    /** Action type our own notification PendingIntent pairs with [intentAction], or null for anything else. */
    private fun expectedActionTypeFor(intentAction: String?): String? = when (intentAction) {
        NotificationActionReceiver.ACTION_COMPLETE_TASK -> NotificationActionCoordinator.ACTION_TYPE_COMPLETE
        NotificationActionReceiver.ACTION_SKIP_TASK -> NotificationActionCoordinator.ACTION_TYPE_SKIP
        NotificationActionReceiver.ACTION_MISS_TASK -> NotificationActionCoordinator.ACTION_TYPE_MISS
        NotificationActionReceiver.ACTION_SNOOZE_TASK -> NotificationActionCoordinator.ACTION_TYPE_SNOOZE
        else -> null
    }

    /** Removes the action extras in place; this activity's intent object is what a relaunch reads back. */
    private fun consumeReminderActionExtras(intent: Intent) {
        intent.removeExtra(TaskReminderReceiver.EXTRA_REMINDER_ACTION_TYPE)
        intent.removeExtra(TaskReminderReceiver.EXTRA_TASK_ID)
        intent.removeExtra(TaskReminderReceiver.EXTRA_NOTIFICATION_ID_INT)
        intent.removeExtra(TaskReminderReceiver.EXTRA_DUE_AT)
        setIntent(intent)
    }

    /** Applies the action on the coordinator path, then clears its pending record so no unlock replays it. */
    @Suppress("TooGenericExceptionCaught") // Intentional: a throw here must not take down the activity
    private fun applyReminderActionNow(action: PendingNotificationAction) {
        reminderActionScope.launch {
            val outcome = try {
                notificationActionCoordinator.get().execute(action)
            } catch (e: Exception) {
                logger.e(
                    LOG_SOURCE,
                    "Failed to execute reminder action",
                    e,
                    mapOf("actionType" to action.actionType, "taskId" to action.taskId),
                )
                NotificationActionOutcome.FAILED
            }
            if (outcome == NotificationActionOutcome.APPLIED) {
                pendingNotificationActions.clear(action.taskId)
            } else if (outcome == NotificationActionOutcome.FAILED) {
                // A tap that lost the session mid-operation is kept for the next unlock, which is the same
                // rule the drain applies to a FAILED record.
                deferReminderActionUntilUnlock(action)
            }
            logger.i(
                LOG_SOURCE,
                "Reminder action handled from activity",
                mapOf(
                    "actionType" to action.actionType,
                    "taskId" to action.taskId,
                    "notificationId" to action.notificationId,
                    "sessionOpen" to true,
                    "outcome" to outcome.name,
                ),
            )
        }
    }

    /** Records the action for the next unlock; the reminder stays on screen until it is actually applied. */
    @Suppress("TooGenericExceptionCaught") // Intentional: a throw here must not take down the activity
    private fun deferReminderActionUntilUnlock(action: PendingNotificationAction) {
        try {
            val outcome = pendingNotificationActions.record(action)
            logger.i(
                LOG_SOURCE,
                "Deferred reminder action until unlock",
                mapOf(
                    "actionType" to action.actionType,
                    "taskId" to action.taskId,
                    "notificationId" to action.notificationId,
                    "sessionOpen" to false,
                    "recordOutcome" to outcome.name,
                    "recordedDay" to action.recordedDay().toString(),
                ),
            )
        } catch (e: Exception) {
            logger.e(
                LOG_SOURCE,
                "Failed to defer reminder action",
                e,
                mapOf("actionType" to action.actionType, "taskId" to action.taskId),
            )
        }
    }

    /** Handles a More tap: opens that task's status dialog once the database is readable. Never writes. */
    private fun handleOpenTaskStatusDialogIntent(intent: Intent?) {
        if (intent == null) return
        val taskId = intent.getStringExtra(TaskReminderReceiver.EXTRA_OPEN_ACTION_TASK_ID)
        if (taskId.isNullOrBlank()) return
        consumeOpenTaskStatusDialogExtra(intent)
        val sessionOpen = sessionManager.isDbOpen()
        if (sessionOpen) {
            requestTaskStatusDialog(taskId, sessionOpen)
        } else {
            pendingTaskStatusDialogTaskId = taskId
            logger.i(
                LOG_SOURCE,
                "Deferred More tap until unlock",
                mapOf("taskId" to taskId, "sessionOpen" to false),
            )
        }
    }

    /** Removes the More extra in place; this activity's intent object is what a relaunch reads back. */
    private fun consumeOpenTaskStatusDialogExtra(intent: Intent) {
        intent.removeExtra(TaskReminderReceiver.EXTRA_OPEN_ACTION_TASK_ID)
        setIntent(intent)
    }

    /** Applies a More tap held back by the unlock gate; a closed session leaves it pending. */
    private fun flushPendingTaskStatusDialog() {
        val taskId = pendingTaskStatusDialogTaskId ?: return
        if (!sessionManager.isDbOpen()) return
        pendingTaskStatusDialogTaskId = null
        requestTaskStatusDialog(taskId, true)
    }

    /** Hands the graph the request; the task-detail screen opens the dialog and clears the request. */
    private fun requestTaskStatusDialog(
        taskId: String,
        sessionOpen: Boolean,
    ) {
        pendingExternalCommand.value = PayanamExternalNavigationCommand.OpenTaskStatusDialog(
            taskId = taskId,
            source = MORE_SOURCE,
            requestId = System.currentTimeMillis(),
        )
        logger.i(
            LOG_SOURCE,
            "Queued task status dialog request from More tap",
            mapOf("taskId" to taskId, "sessionOpen" to sessionOpen),
        )
    }

    /** Applies the chosen [appLanguage] / [effectiveLanguageTag] to the base context.
     *  @return true if the locale was actually changed. */
    private fun applyLanguagePreference(
        appLanguage: AppLanguageOption,
        effectiveLanguageTag: String,
    ): Boolean {
        // Shared formatters read the JVM default locale for dates, weekday names and "last updated"
        // timestamps, so it is set on every path, not only the pre-33 one.
        Locale.setDefault(Locale.forLanguageTag(effectiveLanguageTag))
        if (appLanguage == AppLanguageOption.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = getSystemService(LocaleManager::class.java)
            val hasAppOverride = !localeManager.applicationLocales.isEmpty
            val currentLanguage = resolveCurrentAppLanguage()
            if (!hasAppOverride && currentLanguage == effectiveLanguageTag) {
                return false
            }
            localeManager.applicationLocales = LocaleList.getEmptyLocaleList()
            logger.i(
                "MainActivity.applyLanguagePreference",
                "Cleared per-app locale override to follow system language",
                mapOf("effectiveLanguageTag" to effectiveLanguageTag),
            )
            return true
        }
        return applyLanguageTag(effectiveLanguageTag)
    }

    /** Sets the app locale to [targetLanguage] via AppCompat context wrapper. @return true if changed. */
    private fun applyLanguageTag(targetLanguage: String): Boolean {
        val currentLanguage = resolveCurrentAppLanguage()
        if (currentLanguage == targetLanguage) {
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android 13+: use per-app locale API (works with android:localeConfig in manifest)
            val localeManager = getSystemService(LocaleManager::class.java)
            localeManager.applicationLocales = LocaleList.forLanguageTags(targetLanguage)
            logger.i(
                "MainActivity.applyLanguageTag",
                "Applied per-app locale via LocaleManager",
                mapOf(
                    "targetLanguage" to targetLanguage,
                ),
            )
        } else {
            // Android < 13: use deprecated configuration update
            val targetLocale = Locale.forLanguageTag(targetLanguage)
            Locale.setDefault(targetLocale)
            val updatedConfig = android.content.res.Configuration(resources.configuration).apply {
                setLocale(targetLocale)
                setLayoutDirection(targetLocale)
            }
            @Suppress("DEPRECATION")
            resources.updateConfiguration(updatedConfig, resources.displayMetrics)
            @Suppress("DEPRECATION")
            applicationContext.resources.updateConfiguration(
                android.content.res.Configuration(applicationContext.resources.configuration).apply {
                    setLocale(targetLocale)
                    setLayoutDirection(targetLocale)
                },
                applicationContext.resources.displayMetrics,
            )
            logger.i(
                "MainActivity.applyLanguageTag",
                "Applied locale via updateConfiguration (pre-API-33)",
                mapOf(
                    "targetLanguage" to targetLanguage,
                ),
            )
        }
        return true
    }

    /** Returns the app's currently effective language tag. */
    private fun resolveCurrentAppLanguage(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = getSystemService(LocaleManager::class.java)
            val appLocales = localeManager.applicationLocales
            if (!appLocales.isEmpty) {
                return appLocales[0].language.lowercase(Locale.ROOT)
            }
        }
        return resources.configuration.locales[0]
            ?.language
            ?.lowercase(Locale.ROOT)
            ?: Locale.getDefault().language.lowercase(Locale.ROOT)
    }

    /** Returns the system (device) language tag. */
    private fun resolveSystemLanguageTag(): String {
        val systemLanguage = Resources.getSystem()
            .configuration
            .locales[0]
            .language
            .lowercase(Locale.ROOT)
        return if (systemLanguage == "ta") {
            "ta"
        } else {
            "en"
        }
    }

    companion object {
        @Volatile
        private var startupMaintenanceJob: Job? = null
        private val startupMaintenanceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private const val LOG_SESSION_ROLLOVER_MIN_BACKGROUND_MS = 5_000L

        /** Same source the broadcast entry point logs under, so both paths read alike. */
        private const val LOG_SOURCE = NotificationActionReceiver.LOG_SOURCE
        const val EXTRA_NAVIGATE_TO = "navigate_to"
        const val EXTRA_OPEN_TIME_QUICK_START = "open_time_quick_start"
        const val EXTRA_OPEN_TIME_STOP_TRACKING = "open_time_stop_tracking"
        const val EXTRA_NAV_SOURCE = "nav_source"
        const val EXTRA_RETURN_ROUTE_AFTER_UNLOCK = "return_route_after_unlock"
        const val NAV_TARGET_TIME = "time"

        /** Source tag carried by the navigation command a More tap produces. */
        private const val MORE_SOURCE = "notification_more"
        private const val PREFS_RESTART_MARKER = "payanam_restart_marker"
        private const val KEY_RESTART_MARKER_TS = "marker_ts"
        private const val KEY_RESTART_MARKER_DB = "marker_db_exists"
        private const val KEY_RESTART_MARKER_DB_SIZE = "marker_db_size"
        private const val KEY_RESTART_MARKER_WAL = "marker_wal_exists"
        private const val KEY_RESTART_MARKER_WAL_SIZE = "marker_wal_size"
        private const val KEY_RESTART_MARKER_SHM = "marker_shm_exists"
        private const val KEY_RESTART_MARKER_SHM_SIZE = "marker_shm_size"
        private const val KEY_RESTART_MARKER_DIR_LISTING = "marker_dir_listing"
    }
}

/** Missing artifacts always win, even with a passphrase configured, or SQLCipher would create a blank DB. */
internal fun resolveShouldShowDatabaseInit(
    hasDatabaseArtifacts: Boolean,
    shouldShowPassphraseUnlock: Boolean,
    isHealthy: Boolean,
    databaseInitCompleted: Boolean,
): Boolean = when {
    !hasDatabaseArtifacts -> true
    shouldShowPassphraseUnlock -> false
    !isHealthy -> true
    else -> !databaseInitCompleted
}

private const val PREFS_STARTUP_NOTICE = "payanam_startup_notice"
private const val KEY_EXTERNAL_DELETION_PENDING = "external_deletion_pending"

/**
 * The deletion notice cannot be derived on a later start: the reset that follows it clears the
 * passphrase-verifier predicate that raises it, so a stored flag is the only surviving evidence.
 */
internal fun isExternalDeletionNoticePending(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_EXTERNAL_DELETION_PENDING, false)

internal fun markExternalDeletionNoticePending(prefs: SharedPreferences) {
    // commit(), not apply(): the reset that follows must not outrun the note that explains it.
    prefs.edit().putBoolean(KEY_EXTERNAL_DELETION_PENDING, true).commit()
}

internal fun clearExternalDeletionNotice(prefs: SharedPreferences) {
    prefs.edit().putBoolean(KEY_EXTERNAL_DELETION_PENDING, false).apply()
}

internal data class StartupHealthLogSummary(
    val status: String,
    val isHealthy: Boolean?,
    val needsRepair: Boolean?,
    val errorMessage: String?,
)

/** Pure resolver: builds a startup health log summary from DB artifacts + passphrase + health check. */
internal fun resolveStartupHealthLogSummary(
    hasDatabaseArtifacts: Boolean,
    shouldShowPassphraseUnlock: Boolean,
    healthResult: DatabaseHealthReport?,
): StartupHealthLogSummary = when {
    !hasDatabaseArtifacts -> StartupHealthLogSummary(
        status = "no_database_artifacts",
        isHealthy = null,
        needsRepair = null,
        errorMessage = null,
    )

    shouldShowPassphraseUnlock -> StartupHealthLogSummary(
        status = "deferred_until_unlock",
        isHealthy = null,
        needsRepair = null,
        errorMessage = "Deferred until unlock",
    )

    healthResult == null -> StartupHealthLogSummary(
        status = "not_checked",
        isHealthy = null,
        needsRepair = null,
        errorMessage = "Health check not run",
    )

    healthResult.isHealthy -> StartupHealthLogSummary(
        status = "checked_healthy",
        isHealthy = true,
        needsRepair = healthResult.needsRepair,
        errorMessage = healthResult.errorMessage,
    )

    else -> StartupHealthLogSummary(
        status = "checked_unhealthy",
        isHealthy = false,
        needsRepair = healthResult.needsRepair,
        errorMessage = healthResult.errorMessage,
    )
}
