package io.github.ahanafy41.waraqa.service

import io.github.ahanafy41.waraqa.domain.BookMeta
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeoutOrNull

data class PrefetchedPage(val file: File, val renderMs: Long)

private class PendingPrefetch(
    val pageNumber: Int,
    val deferred: Deferred<Result<PrefetchedPage>>,
)

class PageRenderPrefetcher(
    private val renderer: PageImageRenderer,
    private val enabled: Boolean,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var pending: PendingPrefetch? = null

    suspend fun takeOrRender(bookMeta: BookMeta, pageNumber: Int): PrefetchedPage {
        val current = pending
        pending = null
        if (current != null && current.pageNumber == pageNumber) {
            current.deferred.await().getOrNull()?.let { return it }
        } else if (current != null) {
            discardPending(current)
        }
        return renderDirectly(bookMeta, pageNumber)
    }

    fun prefetchIfIdle(bookMeta: BookMeta, nextPage: Int?) {
        if (!enabled || nextPage == null || pending != null) return
        val task = scope.async { renderSafe(bookMeta, nextPage) }
        pending = PendingPrefetch(nextPage, task)
    }

    suspend fun closeAndCleanup() {
        try {
            val current = pending
            pending = null
            if (current != null) {
                discardPending(current)
            }
        } finally {
            scope.cancel()
        }
    }

    private fun renderDirectly(bookMeta: BookMeta, pageNumber: Int): PrefetchedPage {
        val start = clockMillis()
        val file = renderer.renderPage(bookMeta, pageNumber)
        return PrefetchedPage(file, (clockMillis() - start).coerceAtLeast(0L))
    }

    private fun renderSafe(bookMeta: BookMeta, pageNumber: Int): Result<PrefetchedPage> {
        var produced: File? = null
        return try {
            val start = clockMillis()
            produced = renderer.renderPage(bookMeta, pageNumber)
            Result.success(PrefetchedPage(produced, (clockMillis() - start).coerceAtLeast(0L)))
        } catch (cancelled: CancellationException) {
            deleteQuietly(produced)
            throw cancelled
        } catch (err: Throwable) {
            deleteQuietly(produced)
            Result.failure(err)
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private suspend fun discardPending(item: PendingPrefetch) {
        item.deferred.cancel()
        withTimeoutOrNull(CLEANUP_TIMEOUT_MS) { item.deferred.cancelAndJoin() }
        if (item.deferred.isCompleted && !item.deferred.isCancelled) {
            deleteQuietly(runCatching { item.deferred.getCompleted().getOrNull()?.file }.getOrNull())
        }
    }

    private fun deleteQuietly(file: File?) {
        if (file != null) runCatching { if (file.exists()) file.delete() }
    }

    companion object {
        private const val CLEANUP_TIMEOUT_MS = 3_000L
    }
}
