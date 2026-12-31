package io.github.ahanafy41.waraqa.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.ahanafy41.waraqa.bridge.OrtSessionFactory
import io.github.ahanafy41.waraqa.domain.BookStatus
import io.github.ahanafy41.waraqa.domain.ExportFormat
import io.github.ahanafy41.waraqa.domain.JobProgress
import io.github.ahanafy41.waraqa.storage.RunMetricsStore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class OcrForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancelRequested = AtomicBoolean(false)
    private val timedOut = AtomicBoolean(false)
    private val taskRemoved = AtomicBoolean(false)
    private lateinit var notificationFactory: OcrNotificationFactory
    private lateinit var wakeLockLease: WakeLockLease
    private var activeJob: Job? = null
    private var lastNotificationMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val cues = (application as? OcrServiceDependencies)?.audioCuePlayer
        notificationFactory = OcrNotificationFactory(this, cues).also { it.ensureChannel() }
        wakeLockLease = WakeLockLease(this, WAKE_LOCK_TAG)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_OCR -> requestCancellation()
            ACTION_START_BOOK -> handleStartBook(intent)
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        taskRemoved.set(true)
        requestCancellation()
        if (activeJob?.isActive != true && !jobRunning.get()) {
            (application as? OcrServiceDependencies)?.releaseResourcesOnTaskRemoved()
            wakeLockLease.release()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    @SuppressLint("NewApi")
    override fun onTimeout(startId: Int, fgsType: Int) {
        timedOut.set(true)
        requestCancellation()
        wakeLockLease.release()
        val paused = mutableProgressFlow.value.copy(status = BookStatus.PAUSED, messageAr = MSG_TIMEOUT_AR)
        mutableProgressFlow.value = paused
        val notice = notificationFactory.buildPausedNotification(
            paused.bookTitle,
            paused.currentPage,
            paused.totalPages,
        )
        notificationFactory.notifySafely(OcrNotificationFactory.RESULT_NOTIFICATION_ID, notice)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        (application as? OcrServiceDependencies)?.memoryGuard?.onTrimMemory(level)
    }

    override fun onDestroy() {
        requestCancellation()
        jobRunning.set(false)
        serviceScope.cancel()
        wakeLockLease.release()
        super.onDestroy()
    }

    private fun requestCancellation() {
        cancelRequested.set(true)
        activeJob?.cancel()
    }

    private fun handleStartBook(intent: Intent) {
        val deps = application as? OcrServiceDependencies ?: return stopSelf()
        val bookId = intent.getStringExtra(EXTRA_BOOK_ID)?.takeIf { it.isNotBlank() } ?: return stopSelf()
        val formats = intent.getStringArrayListExtra(EXTRA_EXPORT_FORMATS)
            .orEmpty()
            .mapNotNull { key -> ExportFormat.entries.find { it.wireKey == key } }
        startForegroundCompat(notificationFactory.buildProgressNotification("", 0, 0))
        notificationFactory.cancelResultNotification()
        timedOut.set(false)
        taskRemoved.set(false)
        cancelRequested.set(true)
        val previousJob = activeJob
        activeJob = serviceScope.launch {
            previousJob?.cancelAndJoin()
            cancelRequested.set(false)
            executeBookJob(deps, bookId, formats)
        }
    }

    private suspend fun executeBookJob(
        deps: OcrServiceDependencies,
        bookId: String,
        formats: List<ExportFormat>,
    ) {
        val config = deps.settingsStore.load()
        deps.ortBridge.activePolicy = config.memoryPolicy
        deps.ortBridge.applyEngineConfig(config.intraOpThreads, config.executionProvider)
        val startMs = System.currentTimeMillis()
        lastNotificationMs = 0L
        jobRunning.set(true)
        renewWakeLockIfAllowed()
        try {
            val runner = createJobRunner(deps, bookId)
            val engineJson = deps.settingsStore.toEngineConfigJson(config, deps.modelsDir, deps.arabicFontPath)
            val request = BookRunRequest(bookId, config, engineJson, formats)
            val outcome = runner.runBook(request, { cancelRequested.get() }) { progress ->
                handleProgressUpdate(progress)
            }
            val threads = OrtSessionFactory.computeIntraOpThreads(configuredThreads = config.intraOpThreads)
            RunMetricsStore(filesDir).recordBookRun(outcome, config, System.currentTimeMillis() - startMs, threads)
            if (!timedOut.get() && !taskRemoved.get()) {
                notificationFactory.notifyOutcome(outcome, config)
            }
        } finally {
            finishBookJob(deps, bookId)
        }
    }

    private fun handleProgressUpdate(progress: JobProgress) {
        mutableProgressFlow.value = progress
        if (progress.status != BookStatus.RUNNING) {
            return
        }
        renewWakeLockIfAllowed()
        val now = System.currentTimeMillis()
        val isFinalPage = progress.totalPages > 0 && progress.currentPage >= progress.totalPages
        if (!isFinalPage && (now - lastNotificationMs) < PROGRESS_THROTTLE_MS) {
            return
        }
        lastNotificationMs = now
        val notice = notificationFactory.buildProgressNotification(
            progress.bookTitle,
            progress.currentPage,
            progress.totalPages,
            progress.messageAr,
        )
        notificationFactory.notifySafely(OcrNotificationFactory.NOTIFICATION_ID, notice)
    }

    private suspend fun finishBookJob(deps: OcrServiceDependencies, bookId: String) {
        jobRunning.set(false)
        priorityTarget.updateAndGet { current -> if (current?.first == bookId) null else current }
        runCatching { deps.pdfRenderBridge.closeCachedRenderer() }
        wakeLockLease.release()
        if (taskRemoved.get()) {
            deps.releaseResourcesOnTaskRemoved()
        }
        if (activeJob === currentCoroutineContext()[Job]) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun renewWakeLockIfAllowed() {
        wakeLockLease.acquireOrRenewIf { !cancelRequested.get() && !timedOut.get() && !taskRemoved.get() }
    }

    private fun createJobRunner(deps: OcrServiceDependencies, bookId: String): BookJobRunner {
        val coordinator = BookExportCoordinator(
            deps.bookStore,
            deps.pythonEngineClient,
            deps.pdfRenderBridge,
            deps.imageInputSource,
            cacheDir,
            deps.modelsDir,
            deps.arabicFontPath,
        )
        val analyzer = PageAnalyzer { path, page, cfg ->
            deps.ortBridge.stageTimer.beginPage()
            deps.pythonEngineClient.analyzePage(path, page, cfg)
        }
        val priorityProvider = { priorityTarget.get()?.takeIf { it.first == bookId }?.second }
        val timingLogger = OcrTimingLogger(filesDir)
        return BookJobRunner(
            StoreBookRepository(deps.bookStore),
            coordinator,
            analyzer,
            coordinator,
            priorityPageProvider = priorityProvider,
            onPageTiming = { p, r, a, t ->
                timingLogger.record(p, r, a, t, deps.ortBridge.stageTimer.snapshotAndReset(a))
            },
        )
    }

    private fun startForegroundCompat(notification: Notification) = ServiceCompat.startForeground(
        this,
        OcrNotificationFactory.NOTIFICATION_ID,
        notification,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
    )

    companion object {
        const val ACTION_START_BOOK = "io.github.ahanafy41.waraqa.action.START_BOOK"
        const val ACTION_STOP_OCR = "io.github.ahanafy41.waraqa.action.STOP_OCR"
        const val EXTRA_BOOK_ID = "extra_book_id"
        const val EXTRA_EXPORT_FORMATS = "extra_export_formats"
        private const val WAKE_LOCK_TAG = "waraqa:ocr_job"
        private const val PROGRESS_THROTTLE_MS = 500L
        private const val MSG_TIMEOUT_AR = "توقف مؤقت — اضغط استئناف"
        private val jobRunning = AtomicBoolean(false)
        private val mutableProgressFlow = MutableStateFlow(JobProgress())
        private val priorityTarget = AtomicReference<Pair<String, Int>?>(null)
        val progressFlow: StateFlow<JobProgress> = mutableProgressFlow.asStateFlow()

        fun isJobActive(): Boolean = jobRunning.get()

        fun requestPagePriority(bookId: String, pageNumber: Int) {
            if (bookId.isNotBlank() && pageNumber >= 1) {
                priorityTarget.set(bookId to pageNumber)
            }
        }

        fun startBookJob(context: Context, bookId: String, autoExportFormats: List<ExportFormat> = emptyList()) {
            val intent = Intent(context, OcrForegroundService::class.java).apply {
                action = ACTION_START_BOOK
                putExtra(EXTRA_BOOK_ID, bookId)
                putStringArrayListExtra(EXTRA_EXPORT_FORMATS, ArrayList(autoExportFormats.map { it.wireKey }))
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopCurrentJob(context: Context) {
            runCatching {
                context.startService(Intent(context, OcrForegroundService::class.java).setAction(ACTION_STOP_OCR))
            }
        }
    }
}
