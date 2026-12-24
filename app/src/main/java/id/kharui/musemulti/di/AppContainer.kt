package id.kharui.musemulti.di

import android.app.Application
import android.content.Context
import android.os.Build
import id.kharui.musemulti.data.local.AccountsRegistryDataSource
import id.kharui.musemulti.data.local.EmailStore
import id.kharui.musemulti.data.local.EventLogStore
import id.kharui.musemulti.data.local.RouteStateStore
import id.kharui.musemulti.data.local.SettingsDataSource
import id.kharui.musemulti.data.local.VpnProfileStore
import id.kharui.musemulti.data.ops.AppLockStore
import id.kharui.musemulti.data.ops.BackupManager
import id.kharui.musemulti.data.repository.AccountRepositoryImpl
import id.kharui.musemulti.data.drive.DriveAuthManager
import id.kharui.musemulti.data.route.RouteController
import id.kharui.musemulti.domain.repository.AccountRepository
import id.kharui.musemulti.domain.usecase.AddAccountUseCase
import id.kharui.musemulti.domain.usecase.DeleteAccountUseCase
import id.kharui.musemulti.domain.usecase.GetAccountsUseCase
import id.kharui.musemulti.domain.usecase.RenameAccountUseCase
import id.kharui.musemulti.presentation.session.download.RecentDownloadsStore

/**
 * DI manual. RouteController/GoBackend hanya dibuat di proses manager;
 * proses slot hanya membaca state dan tidak memegang private key VPN.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val isMainProcess: Boolean = processName() == appContext.packageName

    val registryDataSource = AccountsRegistryDataSource(appContext)
    val settingsDataSource = SettingsDataSource(appContext)
    val vpnProfileStore = VpnProfileStore(appContext)
    val emailStore = EmailStore(appContext)
    val routeStateStore = RouteStateStore(appContext)
    val eventLogStore = EventLogStore(appContext)
    val appLockStore = AppLockStore(appContext)
    val recentDownloadsStore = RecentDownloadsStore(appContext)
    val backupManager = BackupManager(
        registryDataSource,
        settingsDataSource,
        vpnProfileStore,
        emailStore,
    )

    val accountRepository: AccountRepository = AccountRepositoryImpl(registryDataSource)
    val getAccounts = GetAccountsUseCase(accountRepository)
    val addAccount = AddAccountUseCase(accountRepository)
    val renameAccount = RenameAccountUseCase(accountRepository)
    val deleteAccount = DeleteAccountUseCase(accountRepository)

    /** Otorisasi Google Drive hanya di proses manager; token hanya di memori. */
    val driveAuthManager: DriveAuthManager? = if (isMainProcess) {
        DriveAuthManager(appContext)
    } else {
        null
    }

    val routeController: RouteController? = if (isMainProcess) {
        RouteController(
            appContext,
            settingsDataSource,
            vpnProfileStore,
            routeStateStore,
            eventLogStore,
        )
    } else {
        null
    }

    private fun processName(): String? {
        if (Build.VERSION.SDK_INT >= 28) return Application.getProcessName()
        return runCatching {
            val pid = android.os.Process.myPid()
            val manager = appContext.getSystemService(Context.ACTIVITY_SERVICE)
                as? android.app.ActivityManager
            manager?.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        }.getOrNull()
    }
}
