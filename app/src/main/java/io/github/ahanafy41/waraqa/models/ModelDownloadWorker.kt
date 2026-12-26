package io.github.ahanafy41.waraqa.models

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.ahanafy41.waraqa.R
import io.github.ahanafy41.waraqa.domain.ModelDescriptor
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private val transfer: HttpRangeTransfer = HttpRangeTransfer()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val manifest = ModelManifest.load(applicationContext)
            val targets = selectTargets(manifest, inputData.getStringArray(INPUT_MODEL_IDS)?.toList().orEmpty())
            if (targets.isEmpty()) return@withContext Result.failure(failureOutput(ERR_NO_MODELS))
            val modelsDir = ModelManifest.resolveModelsDir(applicationContext.filesDir).apply { mkdirs() }
            for (descriptor in targets) {
                val errorAr = downloadSingleModel(manifest, descriptor, modelsDir)
                if (errorAr != null) return@withContext Result.failure(failureOutput(errorAr))
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            Result.failure(failureOutput(ERR_SECURITY_BLOCKED))
        } catch (_: Exception) {
            Result.failure(failureOutput(ERR_NETWORK_FAILED))
        }
    }

    private suspend fun downloadSingleModel(manifest: ManifestData, descriptor: ModelDescriptor, modelsDir: File): String? {
        val targetFile = ModelManifest.resolveModelFile(modelsDir, descriptor)
        if (targetFile.isFile && FileHasher.matchesSha256(targetFile, descriptor.sha256)) return null
        if (!FileHasher.hasEnoughSpace(modelsDir, FileHasher.requiredDownloadBytes(descriptor.sizeBytes))) {
            return ERR_STORAGE_FULL
        }
        val partFile = PathSanitizer.requireInsideDir(modelsDir, File(modelsDir, "${descriptor.localFileName}.part"))
        setForeground(buildForegroundInfo(descriptor.roleLabelAr, 0))
        transfer.downloadToPartFile(
            url = ModelManifest.buildDownloadUrl(manifest, descriptor),
            partFile = partFile,
            expectedTotalBytes = descriptor.sizeBytes,
            isCancelled = { isStopped },
            onProgress = { downloaded, total -> reportProgress(descriptor, downloaded, total) },
        )
        return if (FileHasher.commitVerifiedPart(partFile, targetFile, descriptor.sha256)) null else ERR_CHECKSUM_MISMATCH
    }

    private fun reportProgress(descriptor: ModelDescriptor, downloaded: Long, total: Long) {
        val percent = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
        setProgressAsync(
            workDataOf(PROGRESS_MODEL_ID to descriptor.id, PROGRESS_BYTES to downloaded, PROGRESS_TOTAL_BYTES to total),
        )
        setForegroundAsync(buildForegroundInfo(descriptor.roleLabelAr, percent))
    }

    private fun selectTargets(manifest: ManifestData, requestedIds: List<String>): List<ModelDescriptor> {
        if (requestedIds.isEmpty()) return manifest.models
        val wantedSet = requestedIds.toSet()
        return manifest.models.filter { entry -> entry.id in wantedSet }
    }

    private fun buildForegroundInfo(modelLabelAr: String, percent: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.createNotificationChannel(NotificationChannel(CHANNEL_ID, CHANNEL_NAME_AR, NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_waraqa)
            .setContentTitle(NOTIF_TITLE_AR)
            .setContentText("$modelLabelAr ($percent%)")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, percent, percent == 0)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun failureOutput(messageAr: String): Data = workDataOf(OUTPUT_ERROR_AR to messageAr)

    companion object {
        const val INPUT_MODEL_IDS = "model_ids"
        const val PROGRESS_MODEL_ID = "progress_model_id"
        const val PROGRESS_BYTES = "progress_bytes"
        const val PROGRESS_TOTAL_BYTES = "progress_total_bytes"
        const val OUTPUT_ERROR_AR = "error_ar"
        const val UNIQUE_WORK_NAME = "waraqa_model_download"

        private const val CHANNEL_ID = "waraqa_model_downloads"
        private const val CHANNEL_NAME_AR = "تحميل نماذج القراءة"
        private const val NOTIF_TITLE_AR = "جاري تحميل النماذج"
        private const val NOTIFICATION_ID = 2041
        private const val ERR_NO_MODELS = "لم يتم العثور على نماذج صالحة للتحميل."
        private const val ERR_STORAGE_FULL = "المساحة التخزينية غير كافية لإكمال تحميل النموذج."
        private const val ERR_CHECKSUM_MISMATCH = "فشل التحقق من بصمة الملف SHA-256 وتم حذف الملف التالف."
        private const val ERR_SECURITY_BLOCKED = "تم رفض التحميل لأسباب أمنية (اتصال غير مشفر)."
        private const val ERR_NETWORK_FAILED = "تعذر تحميل النموذج. تحقق من الشبكة وحاول مجدداً."

        fun enqueueModels(context: Context, modelIds: List<String>): UUID {
            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf(INPUT_MODEL_IDS to modelIds.toTypedArray()))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
            return request.id
        }
    }
}
