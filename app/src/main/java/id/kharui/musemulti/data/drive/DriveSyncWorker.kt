package id.kharui.musemulti.data.drive

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import id.kharui.musemulti.data.local.EventLogStore
import id.kharui.musemulti.data.local.RouteStateStore
import id.kharui.musemulti.data.local.SettingsDataSource
import id.kharui.musemulti.data.local.VpnProfileStore
import id.kharui.musemulti.data.route.RouteController
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * Sinkronisasi Drive berkala (6 jam) bila toggle sinkron otomatis aktif.
 *
 * Background tidak pernah memunculkan prompt consent: bila Google meminta
 * persetujuan ulang, status ditandai "perlu hubungkan ulang" dan pengguna
 * menyelesaikannya dari menu Internet. Access token hanya di memori.
 */
class DriveSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = SettingsDataSource(applicationContext)
        val current = settings.load()
        if (!current.driveSyncEnabled || current.driveAccountEmail == null) {
            return Result.success()
        }

        val auth = DriveAuthManager(applicationContext)
        val token = suspendCoroutine<String?> { continuation ->
            auth.authorize(
                onToken = { continuation.resume(it) },
                onResolution = {
                    // Jangan prompt consent dari background.
                    settings.update { s -> s.copy(driveNeedsReconnect = true) }
                    continuation.resume(null)
                },
                onError = {
                    settings.update { s -> s.copy(driveNeedsReconnect = true) }
                    continuation.resume(null)
                },
            )
        } ?: return Result.success()

        val profiles = VpnProfileStore(applicationContext)
        val routeController = RouteController(
            applicationContext,
            settings,
            profiles,
            RouteStateStore(applicationContext),
            EventLogStore(applicationContext),
        )
        val manager = DriveSyncManager(
            settings = settings,
            profiles = profiles,
            events = EventLogStore(applicationContext),
            routeController = routeController,
        )
        return when (val result = manager.sync(token, waitForReconnect = true)) {
            is DriveSyncRunResult.Success -> Result.success()
            DriveSyncRunResult.FolderNotFound,
            is DriveSyncRunResult.NeedsFolderChoice,
            -> Result.success() // perlu tindakan pengguna di menu Internet
            is DriveSyncRunResult.Failure ->
                if (result.authExpired) Result.success() else Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "kharuimuse-drive-sync"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<DriveSyncWorker>(6, TimeUnit.HOURS)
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
