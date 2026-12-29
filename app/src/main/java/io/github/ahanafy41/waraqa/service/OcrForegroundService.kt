package io.github.ahanafy41.waraqa.service

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.ahanafy41.waraqa.bridge.OrtSessionFactory
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.storage.RunMetricsStore
import java.util.concurrent.atomic.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class OcrForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancelRequested = AtomicBoolean(false)
    private val timedOut = AtomicBoolean(false)
    private lateinit var notificationFactory: OcrNotificationFactory
    private var activeJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        val cues = (application as? OcrServiceDependencies)?.audioCuePlayer
        notificationFactory = OcrNotificationFactory(this, cues).also { it.ensureChannel() }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_OCR -> requestCancellation()
            ACTION_START_BOOK -> handleStartBook(intent)
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }
    @SuppressLint("NewApi")
    override fun onTimeout(startId: Int, fgsType: Int) {
        timedOut.set(true)
        requestCancellation()
        releaseWakeLock()
        val paused = mutableProgressFlow.value.copy(status = BookStatus.PAUSED, messageAr = MSG_TIMEOUT_AR)
        mutableProgressFlow.value = paused
        val notice = notificationFactory.buildPausedNotification(paused.bookTitle, paused.currentPage, paused.totalPages)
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
        serviceScope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }
    private fun requestCancellation() { cancelRequested.set(true); activeJob?.cancel() }
    private fun handleStartBook(intent: Intent) {
        val deps = application as? OcrServiceDependencies ?: return stopSelf()
        val bookId = intent.getStringExtra(EXTRA_BOOK_ID)?.takeIf { it.isNotBlank() } ?: return stopSelf()
        val formats = intent.getStringArrayListExtra(EXTRA_EXPORT_FORMATS).orEmpty().mapNotNull { key -> ExportFormat.entries.find { it.wireKey == key } }
        startForegroundCompat(notificationFactory.buildProgressNotification("", 0, 0))
        notificationFactory.cancelResultNotification()
        timedOut.set(false)
        cancelRequested.set(true)
        val previousJob = activeJob
        activeJob = serviceScope.launch { previousJob?.cancelAndJoin(); cancelRequested.set(false); executeBookJob(deps, bookId, formats) }
    }
    private suspend fun executeBookJob(deps: OcrServiceDependencies, bookId: String, formats: List<ExportFormat>) {
        val config = deps.settingsStore.load()
        deps.ortBridge.activePolicy = config.memoryPolicy
        deps.ortBridge.applyEngineConfig(config.intraOpThreads, config.executionProvider)
        val startMs = System.currentTimeMillis()
        acquireWakeLock()
        try {
            val runner = createJobRunner(deps, bookId)
            val engineJson = deps.settingsStore.toEngineConfigJson(config, deps.modelsDir, deps.arabicFontPath)
            val outcome = runner.runBook(bookId, config, engineJson, formats, { cancelRequested.get() }) { progress ->
                mutableProgressFlow.value = progress
                if (progress.status == BookStatus.RUNNING) {
                    val notice = notificationFactory.buildProgressNotification(progress.bookTitle, progress.currentPage, progress.totalPages, progress.messageAr)
                    notificationFactory.notifySafely(OcrNotificationFactory.NOTIFICATION_ID, notice)
                }
            }
            val threads = OrtSessionFactory.computeIntraOpThreads(configuredThreads = config.intraOpThreads)
            RunMetricsStore(filesDir).recordBookRun(outcome, config, System.currentTimeMillis() - startMs, threads)
            if (!timedOut.get()) notificationFactory.notifyOutcome(outcome, config)
        } finally {
            priorityTarget.updateAndGet { current -> if (current?.first == bookId) null else current }
            runCatching { deps.pdfRenderBridge.closeCachedRenderer() }
            releaseWakeLock()
            if (activeJob === currentCoroutineContext()[Job]) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }
    private fun createJobRunner(deps: OcrServiceDependencies, bookId: String): BookJobRunner {
        val coordinator = BookExportCoordinator(deps.bookStore, deps.pythonEngineClient, deps.pdfRenderBridge, deps.imageInputSource, cacheDir, deps.modelsDir, deps.arabicFontPath)
        val analyzer = PageAnalyzer { path, page, cfg -> deps.ortBridge.stageTimer.beginPage(); deps.pythonEngineClient.analyzePage(path, page, cfg) }
        val priorityProvider = { priorityTarget.get()?.takeIf { it.first == bookId }?.second }
        val timingLogger = OcrTimingLogger(filesDir)
        return BookJobRunner(StoreBookRepository(deps.bookStore), coordinator, analyzer, coordinator, priorityPageProvider = priorityProvider, onPageTiming = { p, r, a, t -> timingLogger.record(p, r, a, t, deps.ortBridge.stageTimer.snapshotAndReset(a)) })
    }
    private fun startForegroundCompat(notification: Notification) = ServiceCompat.startForeground(
        this, OcrNotificationFactory.NOTIFICATION_ID, notification,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
    )

    @Synchronized private fun acquireWakeLock() {
        releaseWakeLock()
        val lock = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG) ?: return
        lock.setReferenceCounted(false)
        lock.acquire(WAKE_LOCK_TIMEOUT_MS)
        wakeLock = lock
    }
    @Synchronized private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }
    companion object {
        const val ACTION_START_BOOK = "io.github.ahanafy41.waraqa.action.START_BOOK"
        const val ACTION_STOP_OCR = "io.github.ahanafy41.waraqa.action.STOP_OCR"
        const val EXTRA_BOOK_ID = "extra_book_id"
        const val EXTRA_EXPORT_FORMATS = "extra_export_formats"
        private const val WAKE_LOCK_TAG = "waraqa:ocr_job"
        private const val WAKE_LOCK_TIMEOUT_MS = 6L * 60L * 60L * 1000L
        private const val MSG_TIMEOUT_AR = "توقف مؤقت — اضغط استئناف"
        private val mutableProgressFlow = MutableStateFlow(JobProgress())
        private val priorityTarget = AtomicReference<Pair<String, Int>?>(null)
        val progressFlow: StateFlow<JobProgress> = mutableProgressFlow.asStateFlow()
        fun requestPagePriority(bookId: String, pageNumber: Int) {
            if (bookId.isNotBlank() && pageNumber >= 1) priorityTarget.set(bookId to pageNumber)
        }
        fun startBookJob(context: Context, bookId: String, autoExportFormats: List<ExportFormat> = emptyList()) {
            val intent = Intent(context, OcrForegroundService::class.java).apply {
                action = ACTION_START_BOOK
                putExtra(EXTRA_BOOK_ID, bookId)
                putStringArrayListExtra(EXTRA_EXPORT_FORMATS, ArrayList(autoExportFormats.map { it.wireKey }))
            }
            ContextCompat.startForegroundService(context, intent)
        }
        fun stopCurrentJob(context: Context) = runCatching { context.startService(Intent(context, OcrForegroundService::class.java).setAction(ACTION_STOP_OCR)) }.let { Unit }
    }
}
