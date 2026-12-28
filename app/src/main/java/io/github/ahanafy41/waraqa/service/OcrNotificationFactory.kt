package io.github.ahanafy41.waraqa.service

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.*
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.ahanafy41.waraqa.R
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.ui.components.AudioCuePlayer

class OcrNotificationFactory(
    private val context: Context,
    private val audioCuePlayer: AudioCuePlayer? = null,
) {
    fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME_AR, NotificationManager.IMPORTANCE_LOW).apply {
            description = CHANNEL_DESC_AR
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun buildProgressNotification(bookTitle: String, currentPage: Int, totalPages: Int, detailAr: String = ""): Notification {
        val safeTitle = bookTitle.ifBlank { DEFAULT_BOOK_TITLE_AR }
        val heading = if (totalPages > 0) "صفحة $currentPage من $totalPages — $safeTitle" else "جارٍ تجهيز $safeTitle"
        val maxProgress = totalPages.coerceAtLeast(1)
        return baseBuilder(heading, detailAr.ifBlank { DEFAULT_RUNNING_BODY_AR })
            .setOngoing(true).setOnlyAlertOnce(true).setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(maxProgress, currentPage.coerceIn(0, maxProgress), totalPages <= 0)
            .addAction(0, STOP_LABEL_AR, createStopPendingIntent()).build()
    }

    fun buildCompletedNotification(bookTitle: String, totalPages: Int): Notification =
        baseBuilder("اكتمل تحويل ${bookTitle.ifBlank { DEFAULT_BOOK_TITLE_AR }}", "تمت قراءة $totalPages صفحة بنجاح.").setAutoCancel(true).build()
    fun buildPausedNotification(bookTitle: String, completedPages: Int, totalPages: Int): Notification =
        baseBuilder(PAUSED_TITLE_AR, "${bookTitle.ifBlank { DEFAULT_BOOK_TITLE_AR }} — محفوظ $completedPages من $totalPages صفحة.").setAutoCancel(true).build()
    fun buildErrorNotification(bookTitle: String, errorMessageAr: String): Notification =
        baseBuilder(ERROR_TITLE_AR, "${bookTitle.ifBlank { DEFAULT_BOOK_TITLE_AR }}: ${errorMessageAr.ifBlank { DEFAULT_ERROR_AR }}").setAutoCancel(true).build()

    fun notifyOutcome(outcome: JobProgress, config: OcrConfig) {
        val notice = when (outcome.status) {
            BookStatus.COMPLETED -> buildCompletedNotification(outcome.bookTitle, outcome.totalPages)
            BookStatus.PAUSED -> buildPausedNotification(outcome.bookTitle, outcome.currentPage, outcome.totalPages)
            else -> buildErrorNotification(outcome.bookTitle, outcome.messageAr)
        }
        notifySafely(RESULT_NOTIFICATION_ID, notice)
        if (outcome.status == BookStatus.COMPLETED || outcome.status == BookStatus.ERROR) {
            playCueIfAllowed(outcome.status, config)
        }
    }

    fun notifySafely(notificationId: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching { NotificationManagerCompat.from(context).notify(notificationId, notification) }
    }
    fun cancelResultNotification() = runCatching { NotificationManagerCompat.from(context).cancel(RESULT_NOTIFICATION_ID) }.let { Unit }

    private fun playCueIfAllowed(status: BookStatus, config: OcrConfig) {
        val ringerMode = context.getSystemService(AudioManager::class.java)?.ringerMode ?: return
        if (config.audioCuesEnabled && ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            if (status == BookStatus.COMPLETED) audioCuePlayer?.playSuccess() else audioCuePlayer?.playError()
        }
        val allowVibrate = ringerMode == AudioManager.RINGER_MODE_NORMAL || ringerMode == AudioManager.RINGER_MODE_VIBRATE
        if (config.hapticsEnabled && allowVibrate && ContextCompat.checkSelfPermission(context, Manifest.permission.VIBRATE) == PackageManager.PERMISSION_GRANTED) {
            vibrateOnce()
        }
    }

    private fun vibrateOnce() = runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
        vibrator?.vibrate(VibrationEffect.createOneShot(HAPTIC_DURATION_MS, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun baseBuilder(title: String, body: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_waraqa)
            .setContentTitle(title).setContentText(body).setPriority(NotificationCompat.PRIORITY_LOW)
            .apply { createLaunchPendingIntent()?.let(::setContentIntent) }

    private fun createLaunchPendingIntent(): PendingIntent? {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, REQUEST_CODE_OPEN, launchIntent, PENDING_INTENT_FLAGS)
    }

    private fun createStopPendingIntent(): PendingIntent =
        PendingIntent.getService(context, REQUEST_CODE_STOP, Intent(context, OcrForegroundService::class.java).setAction(OcrForegroundService.ACTION_STOP_OCR), PENDING_INTENT_FLAGS)

    companion object {
        const val CHANNEL_ID = "waraqa_ocr_progress"
        const val NOTIFICATION_ID = 1001
        const val RESULT_NOTIFICATION_ID = 1002
        private const val CHANNEL_NAME_AR = "تحويل وقراءة الكتب"
        private const val CHANNEL_DESC_AR = "متابعة تحويل وقراءة الكتب في الخلفية"
        private const val STOP_LABEL_AR = "إيقاف"
        private const val PAUSED_TITLE_AR = "توقف مؤقت — اضغط استئناف"
        private const val ERROR_TITLE_AR = "تعذّر إكمال التحويل"
        private const val DEFAULT_BOOK_TITLE_AR = "الكتاب"
        private const val DEFAULT_RUNNING_BODY_AR = "جارٍ التحويل في الخلفية..."
        private const val DEFAULT_ERROR_AR = "حدث خطأ غير متوقع أثناء التحويل."
        private const val HAPTIC_DURATION_MS = 45L
        private const val REQUEST_CODE_OPEN = 101
        private const val REQUEST_CODE_STOP = 102
        private const val PENDING_INTENT_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }
}
