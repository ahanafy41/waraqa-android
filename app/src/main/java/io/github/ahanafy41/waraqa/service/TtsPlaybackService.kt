package io.github.ahanafy41.waraqa.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.ahanafy41.waraqa.domain.TtsPlaybackState
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class TtsPlaybackService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isShuttingDown = AtomicBoolean(false)
    private lateinit var notificationFactory: TtsNotificationFactory
    private lateinit var wakeLockLease: WakeLockLease
    private lateinit var runtime: TtsPlaybackRuntime

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notificationFactory = TtsNotificationFactory(this).also { it.ensureChannel() }
        wakeLockLease = WakeLockLease(this, WAKE_LOCK_TAG)
        runtime = TtsPlaybackRuntime(
            context = this,
            depsProvider = { application as? OcrServiceDependencies },
            scope = serviceScope,
            onStateChanged = { next -> handleStateUpdated(next) },
            onAcquireWakeLock = { wakeLockLease.acquireOrRenewIf { !isShuttingDown.get() } },
            onReleaseWakeLock = { wakeLockLease.release() },
            onStopService = { err -> stopAndShutdown(err) },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStartIntent(intent)
            ACTION_TOGGLE_PLAY -> runtime.togglePlayPause()
            ACTION_PREV_PARAGRAPH -> runtime.skipBy(-1)
            ACTION_NEXT_PARAGRAPH -> runtime.skipBy(1)
            ACTION_UPDATE_CONFIG -> runtime.reloadLiveConfig()
            ACTION_STOP -> stopAndShutdown(null)
            else -> if (!mutableState.value.isPlaying) {
                stopAndShutdown(null)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (!mutableState.value.isPlaying) {
            stopAndShutdown(null)
        }
    }

    override fun onDestroy() {
        isShuttingDown.set(true)
        serviceScope.cancel()
        runtime.release()
        wakeLockLease.release()
        super.onDestroy()
    }

    private fun handleStartIntent(intent: Intent) {
        val bookId = intent.getStringExtra(EXTRA_BOOK_ID)?.takeIf { it.isNotBlank() }
            ?: return stopAndShutdown(null)
        val page = intent.getIntExtra(EXTRA_PAGE_NUMBER, 1).coerceAtLeast(1)
        val row = intent.getIntExtra(EXTRA_ROW_INDEX, 0).coerceAtLeast(0)
        isShuttingDown.set(false)
        val initial = mutableState.value.copy(
            bookId = bookId,
            pageNumber = page,
            rowIndex = row,
            isPlaying = true,
            errorMessage = null,
        )
        startForegroundCompat(initial)
        runtime.startBookPage(bookId, page, row)
    }

    private fun handleStateUpdated(next: TtsPlaybackState) {
        if (isShuttingDown.get()) {
            return
        }
        mutableState.value = next
        val notice = notificationFactory.buildPlaybackNotification(next, runtime.mediaSession.sessionToken)
        notificationFactory.notifySafely(notice)
    }

    private fun stopAndShutdown(errorMessage: String?) {
        isShuttingDown.set(true)
        runtime.stopSession()
        wakeLockLease.release()
        mutableState.value = if (errorMessage == null) {
            TtsPlaybackState()
        } else {
            mutableState.value.copy(isPlaying = false, errorMessage = errorMessage)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundCompat(state: TtsPlaybackState) {
        val notification = notificationFactory.buildPlaybackNotification(state, runtime.mediaSession.sessionToken)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        ServiceCompat.startForeground(this, TtsNotificationFactory.NOTIFICATION_ID, notification, fgsType)
    }

    companion object {
        const val ACTION_START = "io.github.ahanafy41.waraqa.tts.START"
        const val ACTION_TOGGLE_PLAY = "io.github.ahanafy41.waraqa.tts.TOGGLE_PLAY"
        const val ACTION_PREV_PARAGRAPH = "io.github.ahanafy41.waraqa.tts.PREV_PARAGRAPH"
        const val ACTION_NEXT_PARAGRAPH = "io.github.ahanafy41.waraqa.tts.NEXT_PARAGRAPH"
        const val ACTION_UPDATE_CONFIG = "io.github.ahanafy41.waraqa.tts.UPDATE_CONFIG"
        const val ACTION_STOP = "io.github.ahanafy41.waraqa.tts.STOP"
        private const val EXTRA_BOOK_ID = "book_id"
        private const val EXTRA_PAGE_NUMBER = "page_number"
        private const val EXTRA_ROW_INDEX = "row_index"
        private const val WAKE_LOCK_TAG = "waraqa:tts_playback"

        private val mutableState = MutableStateFlow(TtsPlaybackState())
        val playbackState: StateFlow<TtsPlaybackState> = mutableState.asStateFlow()

        fun startPlayback(context: Context, bookId: String, pageNumber: Int, rowIndex: Int) {
            val intent = Intent(context, TtsPlaybackService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_BOOK_ID, bookId)
                putExtra(EXTRA_PAGE_NUMBER, pageNumber)
                putExtra(EXTRA_ROW_INDEX, rowIndex)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun togglePlayPause(context: Context) = sendAction(context, ACTION_TOGGLE_PLAY)

        fun skipParagraph(context: Context, delta: Int) {
            val action = if (delta < 0) ACTION_PREV_PARAGRAPH else ACTION_NEXT_PARAGRAPH
            sendAction(context, action)
        }

        fun updateLiveConfig(context: Context) {
            if (mutableState.value.bookId != null) {
                sendAction(context, ACTION_UPDATE_CONFIG)
            }
        }

        fun stopPlayback(context: Context) = sendAction(context, ACTION_STOP)

        private fun sendAction(context: Context, actionName: String) {
            context.startService(Intent(context, TtsPlaybackService::class.java).apply { action = actionName })
        }
    }
}
