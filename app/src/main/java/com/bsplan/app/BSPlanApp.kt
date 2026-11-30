package com.bsplan.app

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.bsplan.app.data.PageDataManager
import com.bsplan.app.data.datastore.AppSettings
import com.bsplan.app.data.db.AppDatabase
import com.bsplan.app.data.db.CalendarEventRepository
import com.bsplan.app.data.db.KvProxy
import com.bsplan.app.editor.drawing.MarkdownHelper
import com.bsplan.app.notifications.NotificationChannelManager
import com.bsplan.app.notifications.NotificationPermissionHelper
import com.bsplan.app.notifications.TaskNotificationScheduler
import com.bsplan.app.sync.CalendarMigrationHelper
import com.bsplan.app.sync.GoogleAuthManager
import com.bsplan.app.sync.SyncScheduler
import com.bsplan.app.ocr.DigitalInkModelManager
import com.bsplan.app.ocr.HandwritingNormalizerFactory
import com.bsplan.app.ocr.TaskTextExtractor
import com.bsplan.app.ocr.TaskTextIndexer
import com.bsplan.app.ocr.TextAnnotationIndexer
import com.bsplan.app.ocr.semantic.SemanticGeniusService
import com.bsplan.app.compat.OnyxCompat
import com.bsplan.app.startup.StartupDiagnostics
import com.bsplan.app.startup.StartupStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Remaps WorkManager jobs persisted under the pre-v1.0.80 `com.boox.day.*` namespace
 * so in-place upgrades never hit ClassNotFoundException on periodic or pending workers.
 */
private class LegacyNamespaceWorkerFactory : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters
    ): ListenableWorker? {
        if (!workerClassName.startsWith("com.boox.day.")) return null
        val mappedName = "com.bsplan.app." + workerClassName.removePrefix("com.boox.day.")
        Log.i("BSPlanApp", "Remapping legacy WorkManager worker $workerClassName -> $mappedName")
        return androidx.work.DefaultWorkerFactory.createWorkerWithDefaultFallback(
            appContext,
            mappedName,
            workerParameters
        )
    }
}

class BSPlanApp : Application(), Configuration.Provider {

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(LegacyNamespaceWorkerFactory())
            .build()

    // Application-scoped coroutine scope for background tasks
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * The app's density for code that reads it through the application context (e.g. the Tasks
     * row reader in TaskTextExtractor), whatever the BOOX per-app DPI setting says (see AppDensity).
     */
    override fun getResources(): android.content.res.Resources {
        val res = super.getResources()
        AppDensity.apply(res)
        return res
    }

    override fun onCreate() {
        super.onCreate()
        // First, so a crash anywhere after this leaves a report for the next start
        com.bsplan.app.diagnostics.CrashReporter.install(this)
        com.bsplan.app.ui.calendar.PlannerNavigationState.init(this)
        com.bsplan.app.share.TasksFeedNotifier.start(this, applicationScope)
        PageDataManager.registerComponentCallbacks(this)
        if (!runFatalStartupStep(
                stage = StartupStage.HIDDEN_API,
                summary = "Failed to enable Onyx hidden API access."
            ) { enableHiddenApiBypass() }) {
            return
        }

        if (!runFatalStartupStep(
                stage = StartupStage.RX_MANAGER,
                summary = "Failed to initialize the Onyx SDK app context."
            ) { OnyxCompat.initRxManager(this) }) {
            return
        }
        // Oct 2026: the Onyx pen library's app context; without it the first Brush or Pencil stroke
        // closed the app (1.0.33 to 1.0.38). Not fatal: drawing falls back to BSPlan's own strokes.
        runSafeStartupStep("Onyx pen library setup") { OnyxCompat.initResManager(this) }

        runSafeStartupStep("Network status") { com.bsplan.app.api.NetworkStatus.init(this) }
        runSafeStartupStep("Removed features cleanup") { com.bsplan.app.startup.RemovedFeaturesCleanup.run(this) }
        runSafeStartupStep("Tasks pages") { initTaskPagination() }
        runSafeStartupStep("Markdown helper") { MarkdownHelper.init(this) }
        runSafeStartupStep("Notification channels") { initNotificationChannels() }
        runSafeStartupStep("Boox notification mode") { initBooxWorkManagerMode() }
        runSafeStartupStep("Notification scheduling") { initNotificationScheduling() }
        runSafeStartupStep("Calendar migration startup") { runCalendarMigration() }
        runSafeStartupStep("Removed calendar accounts cleanup") { deleteRemovedCalendarAccounts() }
        runSafeStartupStep("Digital Ink startup") { initDigitalInk() }
        runSafeStartupStep("Semantic indexing startup") { initSemanticIndexing() }
        runSafeStartupStep("Pending calendar push") { requestPendingCalendarPush() }
        // Automatic Drive backup check (only scheduled while Drive backup is enabled) + stale backup cleanup
        runSafeStartupStep("Drive auto-backup schedule") {
            applicationScope.launch(Dispatchers.IO) {
                com.bsplan.app.data.cleanupStaleLocalBackups(this@BSPlanApp)
                val enabled = runCatching { GoogleAuthManager(this@BSPlanApp).isDriveBackupEnabled() }.getOrDefault(false)
                com.bsplan.app.sync.DriveAutoBackupWorker.syncSchedule(this@BSPlanApp, enabled)
            }
        }
        // Calendars in the background on "Sync frequency" while an account is connected (Oct 2026)
        runSafeStartupStep("Background sync schedule") { scheduleBackgroundSync() }
        // Task sync's change watcher, only when the user turned task sync on (tasksync/TaskSync)
        runSafeStartupStep("Task sync") { com.bsplan.app.tasksync.TaskSync.startIfOn(this, applicationScope) }
        // Event reminders share one queued job; retire any legacy per-event jobs from older versions
        runSafeStartupStep("Event reminders") { com.bsplan.app.notifications.EventReminderChain.onAppStart(this, applicationScope) }
    }

    /**
     * Full screen Tasks (Oct 2026): a day left on full screen pages (app killed in full screen) goes
     * back to pages of 10 before any screen opens; this waits only in that case. Then, in the
     * background, any other day with long pages (e.g. from a backup) too.
     */
    private fun initTaskPagination() {
        com.bsplan.app.tasks.TaskPagination.init(this)
        com.bsplan.app.tasks.TaskPagination.restoreAtStartup()
        applicationScope.launch(Dispatchers.IO) {
            try {
                com.bsplan.app.tasks.TaskPagination.normalizeStrayDays()
            } catch (e: Exception) {
                Log.w("BSPlanApp", "Tasks pages check failed: ${e.message}")
            }
        }
    }

    /**
     * Oct 2026: "Remove account" used to only mark a calendar account inactive, which kept its email,
     * name and calendar choices on the tablet. It deletes them now; this clears rows left that way.
     */
    private fun deleteRemovedCalendarAccounts() {
        applicationScope.launch(Dispatchers.IO) {
            try {
                AppDatabase.getDatabase(this@BSPlanApp).connectedAccountDao().deleteInactive()
            } catch (e: Exception) {
                Log.w("BSPlanApp", "Removed calendar accounts cleanup failed: ${e.message}")
            }
        }
    }

    private fun scheduleBackgroundSync() {
        applicationScope.launch(Dispatchers.IO) {
            try {
                com.bsplan.app.sync.BackgroundSyncWorker.schedule(this@BSPlanApp)
            } catch (e: Exception) {
                Log.w("BSPlanApp", "Background sync schedule failed: ${e.message}")
            }
        }
    }

    /**
     * Calendar changes saved while offline are marked PENDING_* and promised to sync "when online",
     * but no push was ever scheduled (plan Phase 2, Oct 2026). Queue one network-constrained push
     * at startup when any are waiting; SyncWorker itself skips standalone mode / no accounts.
     */
    private fun requestPendingCalendarPush() {
        applicationScope.launch(Dispatchers.IO) {
            try {
                val pending = AppDatabase.getDatabase(this@BSPlanApp).localEventDao().getPendingSyncCount()
                if (pending > 0) {
                    Log.i("BSPlanApp", "Pending calendar changes: $pending - requesting push")
                    SyncScheduler(this@BSPlanApp).requestPendingPush()
                }
            } catch (e: Exception) {
                Log.w("BSPlanApp", "Pending calendar push check failed: ${e.message}")
            }
        }
    }

    /**
     * Initialize notification channels for task due dates and event reminders.
     * Safe to call on every launch - Android ignores duplicate channel creation.
     */
    private fun initNotificationChannels() {
        NotificationChannelManager.createChannels(this)
    }

    /**
     * NOTIFICATION FIX: Set WorkManager-only mode on Boox devices.
     * This is a hard failsafe - even if runtime detection fails, this flag persists.
     *
     * Boox devices have firmware-level AlarmManager restrictions that silently
     * drop alarms even when all permissions are granted.
     */
    private fun initBooxWorkManagerMode() {
        if (isBooxDevice()) {
            val prefs = getSharedPreferences("notification_prefs", Context.MODE_PRIVATE)
            if (!prefs.contains("force_workmanager_notifications")) {
                prefs.edit().putBoolean("force_workmanager_notifications", true).apply()
                Log.i("BSPlanApp", "Boox device detected at startup - enabled WorkManager-only notifications")
            }
        }
    }

    /**
     * Check if running on a Boox/Onyx device.
     * These devices have firmware-level AlarmManager restrictions.
     */
    private fun isBooxDevice(): Boolean = com.bsplan.app.notifications.NotificationPermissionHelper.isBooxDevice()

    /**
     * NOTIFICATION FIX: Initialize notification scheduling on app startup.
     *
     * Ensures daily scan worker is running if notifications are enabled.
     * This provides a recovery mechanism for Boox devices where WorkManager jobs
     * can be killed by aggressive battery management.
     *
     * Re-scheduling on every app start ensures notifications work even after:
     * - WorkManager jobs were killed by the system
     * - Device reboot (if BootReceiver didn't fire)
     * - App force-stop
     *
     * Safe to call multiple times - PeriodicWorkRequest with KEEP policy.
     */
    private fun initNotificationScheduling() {
        applicationScope.launch(Dispatchers.IO) {
            try {
                val settings = KvProxy(this@BSPlanApp)
                    .get(APP_SETTINGS_KEY, AppSettings.serializer())
                    ?: return@launch  // No settings = notifications not configured yet

                // Log diagnostic info for debugging notification issues
                Log.i("BSPlanApp", "Notification diagnostics: " +
                    "taskEnabled=${settings.taskNotificationsEnabled}, " +
                    "eventEnabled=${settings.eventNotificationsEnabled}, " +
                    "notifPermission=${NotificationPermissionHelper.hasNotificationPermission(this@BSPlanApp)}, " +
                    "exactAlarmPermission=${NotificationPermissionHelper.canScheduleExactAlarms(this@BSPlanApp)}, " +
                    "batteryExempt=${NotificationPermissionHelper.isBatteryOptimizationExempt(this@BSPlanApp)}, " +
                    "isBoox=${isBooxDevice()}")

                // Schedule daily scan if task notifications are enabled
                if (settings.taskNotificationsEnabled) {
                    TaskNotificationScheduler(this@BSPlanApp).scheduleDailyScan()
                    Log.d("BSPlanApp", "Daily scan worker scheduled on startup")
                }
            } catch (e: Exception) {
                Log.e("BSPlanApp", "Failed to init notification scheduling: ${e.message}")
            }
        }
    }

    /**
     * Run post-v17→v18 migration to tag existing Google Calendar events
     * with account information.
     *
     * This runs asynchronously after the database is ready and does not
     * block app startup. It's idempotent - safe to run multiple times.
     */
    private fun runCalendarMigration() {
        applicationScope.launch(Dispatchers.IO) {
            try {
                // Skip if already migrated
                if (CalendarMigrationHelper.isMigrationComplete(this@BSPlanApp)) {
                    return@launch
                }

                val db = AppDatabase.getDatabase(this@BSPlanApp)
                val googleAuthManager = GoogleAuthManager(this@BSPlanApp)

                CalendarMigrationHelper.migrateExistingGoogleEvents(
                    context = this@BSPlanApp,
                    googleAuthManager = googleAuthManager,
                    accountDao = db.connectedAccountDao(),
                    eventDao = db.calendarEventDao()
                )

                // Invalidate events cache so UI picks up the updated accountId/providerId
                // Without this, cached events lack account info and provider icons don't show
                CalendarEventRepository(this@BSPlanApp).invalidateEventsCache()
                Log.d("BSPlanApp", "Events cache invalidated after migration")
            } catch (e: Exception) {
                Log.e("BSPlanApp", "Calendar migration error: ${e.message}")
                // Don't crash - migration will retry on next launch
            }
        }
    }

    /**
     * Enable hidden API access for Onyx SDK compatibility.
     *
     * The Onyx SDK (TouchHelper, EpdController, RawInputCallback) uses Android's
     * non-SDK interfaces for low-level e-ink display control. Without this bypass,
     * Android 10+ would block these calls, causing crashes or broken functionality.
     *
     * Wrapped in try-catch as a defensive measure - if bypass fails, app continues
     * but e-ink optimization features may not work properly.
     */
    private fun enableHiddenApiBypass() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            HiddenApiBypass.addHiddenApiExemptions("")
            Log.d("BSPlanApp", "Hidden API bypass enabled for Onyx SDK")
        }
    }

    private inline fun runFatalStartupStep(
        stage: StartupStage,
        summary: String,
        block: () -> Unit
    ): Boolean {
        return try {
            block()
            true
        } catch (t: Throwable) {
            StartupDiagnostics.reportFatal(stage, t, summary)
            false
        }
    }

    private inline fun runSafeStartupStep(
        name: String,
        block: () -> Unit
    ) {
        try {
            block()
        } catch (t: Throwable) {
            Log.e("BSPlanApp", "$name failed during startup", t)
        }
    }

    /**
     * Initialize Digital Ink Recognition for Task pages.
     *
     * Two components initialized in background (non-blocking):
     * 1. DigitalInkModelManager: Pre-downloads en-US recognition model (~20MB)
     * 2. HandwritingNormalizer: Loads the word and name lists used for capitals (~300KB)
     *
     * Both are fire-and-forget - if they fail, Task extraction gracefully degrades.
     */
    private fun initDigitalInk() {
        // Pre-download Digital Ink model (background, non-blocking)
        DigitalInkModelManager.preDownloadAsync(applicationScope)

        // Initialize TaskTextExtractor singleton (for PageDataManager hooks)
        TaskTextExtractor.getInstance(this, applicationScope)

        // Initialize TextAnnotationIndexer singleton (for semantic search of text annotations)
        TextAnnotationIndexer.getInstance(this, applicationScope)

        // Initialize TaskTextIndexer on the app scope (plan Phase 2, Oct 2026): MainScreen used to
        // create it first with its composition scope, so typed-task indexing died with that screen.
        TaskTextIndexer.getInstance(this, applicationScope)

        // Initialize HandwritingNormalizerFactory and pre-load English normalizer
        applicationScope.launch(Dispatchers.IO) {
            try {
                // Pre-load English normalizer on startup (optimization)
                val englishNormalizer = HandwritingNormalizerFactory.getInstance(this@BSPlanApp, "en-US")
                if (englishNormalizer != null) {
                    Log.d("BSPlanApp", "English HandwritingNormalizer initialized: " +
                            "${englishNormalizer.getWordDictSize()} words, " +
                            "${englishNormalizer.getNamesDictSize()} names")
                }

                // Log all supported languages
                val supported = HandwritingNormalizerFactory.getSupportedLanguages(this@BSPlanApp)
                Log.i("BSPlanApp", "Handwriting normalization supported for: $supported")
            } catch (e: Exception) {
                Log.e("BSPlanApp", "HandwritingNormalizerFactory init failed: ${e.message}")
                // Non-fatal - extraction will work with reduced normalization
            }
        }
    }

    /**
     * Initialize semantic indexing - check for version changes and reindex if needed.
     * Also indexes any events that were never indexed (e.g., from data import/seeding).
     */
    private fun initSemanticIndexing() {
        applicationScope.launch(Dispatchers.IO) {
            try {
                val service = SemanticGeniusService(this@BSPlanApp)
                service.checkAndReindexIfVersionChanged()
                // Also index any unindexed events (handles seeding/import scenarios)
                service.indexUnindexedEvents()
            } catch (e: Exception) {
                Log.e("BSPlanApp", "Semantic indexing init failed: ${e.message}", e)
            }
        }
    }
}
