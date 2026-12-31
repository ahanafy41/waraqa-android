package io.github.ahanafy41.waraqa.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import io.github.ahanafy41.waraqa.MainActivity
import io.github.ahanafy41.waraqa.domain.TtsPlaybackState

class TtsNotificationFactory(private val context: Context) {
    private val notificationManager = context.getSystemService(NotificationManager::class.java)

    fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME_AR,
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = CHANNEL_DESC_AR
            setShowBadge(false)
        }
        notificationManager?.createNotificationChannel(channel)
    }

    fun buildPlaybackNotification(
        state: TtsPlaybackState,
        mediaToken: MediaSession.Token,
    ): Notification {
        val title = state.bookTitle.ifBlank { CHANNEL_NAME_AR }
        val subtitle = "صفحة ${state.pageNumber} من ${state.totalPages.coerceAtLeast(1)}"
        val toggleIcon = if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val toggleLabel = if (state.isPlaying) "إيقاف مؤقت" else "تشغيل"
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(createContentIntent())
            .setDeleteIntent(createStopPendingIntent())
            .setOngoing(state.isPlaying)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(buildAction(android.R.drawable.ic_media_previous, "الفقرة السابقة", TtsPlaybackService.ACTION_PREV_PARAGRAPH, REQ_PREV))
            .addAction(buildAction(toggleIcon, toggleLabel, TtsPlaybackService.ACTION_TOGGLE_PLAY, REQ_TOGGLE))
            .addAction(buildAction(android.R.drawable.ic_media_next, "الفقرة التالية", TtsPlaybackService.ACTION_NEXT_PARAGRAPH, REQ_NEXT))
            .addAction(buildAction(android.R.drawable.ic_menu_close_clear_cancel, "إغلاق", TtsPlaybackService.ACTION_STOP, REQ_STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(mediaToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    fun notifySafely(notification: Notification) {
        runCatching { notificationManager?.notify(NOTIFICATION_ID, notification) }
    }

    private fun buildAction(iconRes: Int, title: String, action: String, reqCode: Int): Notification.Action {
        val intent = Intent(context, TtsPlaybackService::class.java).apply { this.action = action }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val pending = PendingIntent.getService(context, reqCode, intent, flags)
        return Notification.Action.Builder(Icon.createWithResource(context, iconRes), title, pending).build()
    }

    private fun createContentIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getActivity(context, REQ_OPEN, intent, flags)
    }

    private fun createStopPendingIntent(): PendingIntent {
        val intent = Intent(context, TtsPlaybackService::class.java).apply {
            action = TtsPlaybackService.ACTION_STOP
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getService(context, REQ_DELETE, intent, flags)
    }

    companion object {
        const val CHANNEL_ID = "waraqa_tts_playback"
        const val NOTIFICATION_ID = 4201
        private const val CHANNEL_NAME_AR = "القراءة الصوتية"
        private const val CHANNEL_DESC_AR = "عناصر التحكم في القراءة الصوتية للكتب"
        private const val REQ_OPEN = 4210
        private const val REQ_PREV = 4211
        private const val REQ_TOGGLE = 4212
        private const val REQ_NEXT = 4213
        private const val REQ_STOP = 4214
        private const val REQ_DELETE = 4215
    }
}
