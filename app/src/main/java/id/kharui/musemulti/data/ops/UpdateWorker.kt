package id.kharui.musemulti.data.ops

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import id.kharui.musemulti.BuildConfig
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
        val metadata = UpdateChecker.fetchMetadata() ?: return Result.retry()
        val availability = UpdatePolicy.availability(
            metadata,
            BuildConfig.VERSION_CODE,
            current.skippedUpdateVersionCode,
        )
        val status = when (availability) {
            UpdateAvailability.NEWER -> "Versi ${metadata.versionName} tersedia."
            UpdateAvailability.SKIPPED -> "Versi ${metadata.versionName} dilewati."
            UpdateAvailability.CURRENT_OR_OLDER -> "Sudah versi terbaru."
        }
        settings.update {
            it.copy(
                lastKnownUpdateVersionCode = metadata.versionCode,
                lastKnownUpdateVersionName = metadata.versionName,
                lastUpdateCheckAt = System.currentTimeMillis(),
                lastUpdateStatus = status,
            )
        }
        EventLogStore(applicationContext).append("update_checked")
        if (current.updateNotifications &&
            availability == UpdateAvailability.NEWER &&
            metadata.versionCode != current.lastKnownUpdateVersionCode
        ) {
            AppNotifications.notifyUpdate(
                applicationContext,
                "KharuiMuse ${metadata.versionName} tersedia. Ketuk untuk mengunduh dan memasang.",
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
