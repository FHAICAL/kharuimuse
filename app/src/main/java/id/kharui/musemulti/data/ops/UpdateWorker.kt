package id.kharui.musemulti.data.ops

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import id.kharui.musemulti.data.local.EventLogStore
import id.kharui.musemulti.data.local.SettingsDataSource
import java.util.concurrent.TimeUnit

class UpdateWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val settings = SettingsDataSource(applicationContext)
        val current = settings.load()
        if (!current.updateAutoCheck) return Result.success()
        val release = UpdateChecker.fetchLatestBuild() ?: return Result.retry()
        val digest = release.assetDigest
        settings.update {
            it.copy(
                lastKnownUpdateDigest = digest ?: it.lastKnownUpdateDigest,
                lastUpdateCheckAt = System.currentTimeMillis(),
            )
        }
        EventLogStore(applicationContext).append("update_checked")
        if (current.updateNotifications && digest != null &&
            digest != current.lastKnownUpdateDigest && digest != current.skippedUpdateDigest
        ) {
            AppNotifications.notifyUpdate(
                applicationContext,
                "Build terbaru tersedia di GitHub. Buka KharuiMuse untuk memeriksa.",
            )
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "kharuimuse-update-check"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
