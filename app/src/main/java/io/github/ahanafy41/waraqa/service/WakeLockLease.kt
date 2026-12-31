package io.github.ahanafy41.waraqa.service

import android.content.Context
import android.os.PowerManager

class WakeLockLease(
    context: Context,
    private val tag: String,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val renewIntervalMs: Long = DEFAULT_RENEW_INTERVAL_MS,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val powerManager: PowerManager? =
        context.applicationContext.getSystemService(PowerManager::class.java)
    private val lockGuard = Any()
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastAcquireMs: Long = 0L

    fun acquireOrRenewIf(predicate: () -> Boolean): Boolean = synchronized(lockGuard) {
        if (!predicate()) {
            return@synchronized false
        }
        val now = clockMillis()
        val current = wakeLock
        val recentlyAcquired = current != null && current.isHeld && (now - lastAcquireMs) < renewIntervalMs
        if (recentlyAcquired) {
            return@synchronized true
        }
        val target = current ?: createWakeLock() ?: return@synchronized false
        target.acquire(timeoutMs)
        wakeLock = target
        lastAcquireMs = now
        true
    }

    fun release() = synchronized(lockGuard) {
        val current = wakeLock
        wakeLock = null
        lastAcquireMs = 0L
        if (current != null && current.isHeld) {
            runCatching { current.release() }
        }
    }

    private fun createWakeLock(): PowerManager.WakeLock? {
        val created = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag) ?: return null
        created.setReferenceCounted(false)
        return created
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 15L * 60L * 1000L
        const val DEFAULT_RENEW_INTERVAL_MS = 5L * 60L * 1000L
    }
}
