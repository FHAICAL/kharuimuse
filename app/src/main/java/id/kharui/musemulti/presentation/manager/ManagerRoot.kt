package id.kharui.musemulti.presentation.manager

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import id.kharui.musemulti.BuildConfig
import id.kharui.musemulti.data.drive.DriveFolderMeta
import id.kharui.musemulti.data.drive.DriveSyncManager
import id.kharui.musemulti.data.drive.DriveSyncRunResult
import id.kharui.musemulti.data.drive.DriveSyncWorker
import id.kharui.musemulti.data.ops.Diagnostics
import id.kharui.musemulti.data.ops.UpdateAvailability
import id.kharui.musemulti.data.ops.UpdateInstaller
import id.kharui.musemulti.data.ops.UpdateMetadata
import id.kharui.musemulti.data.ops.UpdatePolicy
import id.kharui.musemulti.data.ops.UpdateChecker
import id.kharui.musemulti.data.ops.UpdateWorker
import id.kharui.musemulti.data.route.IpRiskTestResult
import id.kharui.musemulti.data.route.WgConfParser
import id.kharui.musemulti.di.AppContainer
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.presentation.manager.components.AccountManagerDialog
import id.kharui.musemulti.presentation.manager.components.BackupDialog
import id.kharui.musemulti.presentation.manager.components.DeleteProfileDialog
import id.kharui.musemulti.presentation.manager.components.DiagnosticsDialog
import id.kharui.musemulti.presentation.manager.components.DriveSyncActions
import id.kharui.musemulti.presentation.manager.components.DriveSyncUiState
import id.kharui.musemulti.presentation.manager.components.EmailAutofillDialog
import id.kharui.musemulti.presentation.manager.components.ImportProfileDialog
import id.kharui.musemulti.presentation.manager.components.IpRiskReportDialog
import id.kharui.musemulti.presentation.manager.components.LeakTestDialog
import id.kharui.musemulti.presentation.manager.components.MediaPermissionsDialog
import id.kharui.musemulti.presentation.manager.components.OperationsActions
import id.kharui.musemulti.presentation.manager.components.PendingImport
import id.kharui.musemulti.presentation.manager.components.PinDialog
import id.kharui.musemulti.presentation.manager.components.EditProfileDialog
import id.kharui.musemulti.presentation.manager.components.RouteActions
import id.kharui.musemulti.presentation.manager.components.UpdateDialog
import id.kharui.musemulti.presentation.manager.components.formatBytes
import id.kharui.musemulti.presentation.manager.components.openDownload
import id.kharui.musemulti.presentation.manager.components.queryDisplayName
import id.kharui.musemulti.presentation.manager.components.readUriText
import id.kharui.musemulti.presentation.manager.components.writeUriText
import id.kharui.musemulti.presentation.manager.screens.AccountsScreen
import id.kharui.musemulti.presentation.manager.screens.DownloadsScreen
import id.kharui.musemulti.presentation.manager.screens.HomeScreen
import id.kharui.musemulti.presentation.manager.screens.InternetScreen
import id.kharui.musemulti.presentation.manager.screens.PrivacyScreen
import id.kharui.musemulti.presentation.manager.screens.SettingsScreen
import id.kharui.musemulti.presentation.navigation.BottomDestination
import id.kharui.musemulti.presentation.navigation.Routes
import id.kharui.musemulti.presentation.navigation.bottomDestinationForRoute
import id.kharui.musemulti.presentation.navigation.isSubRoute
import id.kharui.musemulti.presentation.navigation.titleForRoute
import id.kharui.musemulti.presentation.session.AccountEmail
import id.kharui.musemulti.presentation.session.PrivacyIsolation
import id.kharui.musemulti.presentation.session.download.RecentDownloadsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Root coordinator layar manager.
 *
 * Semua state bersama, launcher ActivityResult, dan dialog tinggal DI SINI,
 * di luar NavHost, agar tidak hilang saat pengguna pindah menu: hasil tes
 * IP Risk/kebocoran, dialog yang sedang terbuka, dan proses impor/backup
 * tetap hidup. Layar per menu (screens/) murni menerima state + callback.
 *
 * Navigasi bawah memakai pola standar Material 3 (popUpTo start +
 * saveState/restoreState + launchSingleTop) sehingga scroll dan state
 * tersimpan tiap menu pulih saat kembali, tanpa menumpuk back stack.
 * Membuka sesi akun tetap effect peluncuran Activity native per slot,
 * bukan destinasi NavController (isolasi proses :slot1..:slot50).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerRoot(
    viewModel: ManagerViewModel,
    container: AppContainer,
    onOpenAccount: (slot: Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val routeController = container.routeController
    val fallbackRouteFlow = remember {
        kotlinx.coroutines.flow.MutableStateFlow(container.routeStateStore.load())
    }
    val routeState by (routeController?.state ?: fallbackRouteFlow)
        .collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val selectedDestination = bottomDestinationForRoute(currentRoute)

    var refreshTick by remember { mutableStateOf(0) }
    val profiles = remember(refreshTick) { container.vpnProfileStore.list() }
    val settings = remember(refreshTick) { container.settingsDataSource.load() }
    val downloads = remember(refreshTick) { container.recentDownloadsStore.list() }
    val selectedProfile = profiles.firstOrNull { it.id == settings.selectedProfileId }
        ?: profiles.firstOrNull()

    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
    var reimportTarget by remember { mutableStateOf<VpnProfileMeta?>(null) }
    var editProfile by remember { mutableStateOf<VpnProfileMeta?>(null) }
    var deleteProfile by remember { mutableStateOf<VpnProfileMeta?>(null) }
    var leakText by remember { mutableStateOf<String?>(null) }
    var ipRiskLoading by remember { mutableStateOf(false) }
    var ipRiskResult by remember { mutableStateOf<IpRiskTestResult?>(null) }
    var ipRiskReportUrl by remember { mutableStateOf<String?>(null) }
    var emailAccount by remember { mutableStateOf<Account?>(null) }
    var mediaAccount by remember { mutableStateOf<Account?>(null) }
    var diagnosticsText by remember { mutableStateOf<String?>(null) }
    var updateInfo by remember { mutableStateOf<UpdateMetadata?>(null) }
    var updateMessage by remember { mutableStateOf<String?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updateDownloadProgress by remember { mutableStateOf<Float?>(null) }
    var updateDownloadJob by remember { mutableStateOf<Job?>(null) }
    var updateDownloadCancelled by remember { mutableStateOf(false) }
    var pinDialogMode by remember { mutableStateOf<String?>(null) }
    var backupMode by remember { mutableStateOf<String?>(null) }
    var backupPassphrase by remember { mutableStateOf("") }
    var pendingBackupPayload by remember { mutableStateOf<String?>(null) }

    fun refresh() { refreshTick++ }

    // Unduhan dicatat proses sesi (:slotN), jadi daftar di manager harus
    // dibaca ulang setiap manager kembali ke foreground dan setiap menu
    // Unduhan dibuka. Tanpa ini daftar lama tetap tampil sampai ada aksi
    // lain yang kebetulan memicu refresh.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun message(text: String) = viewModel.showMessage(text)

    fun testSaveDownload() {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = "KharuiMuse-tes-unduhan.txt"
                    val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/KharuiMuse/Dokumen"
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                        if (Build.VERSION.SDK_INT >= 29) {
                            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                    val collection = if (Build.VERSION.SDK_INT >= 29) {
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI
                    } else {
                        MediaStore.Files.getContentUri("external")
                    }
                    val uri = context.contentResolver.insert(collection, values)
                        ?: error("MediaStore menolak file tes")
                    try {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write("Tes penyimpanan KharuiMuse\n".toByteArray())
                        } ?: error("Tidak bisa menulis file tes")
                        if (Build.VERSION.SDK_INT >= 29) {
                            values.clear()
                            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                            check(context.contentResolver.update(uri, values, null, null) > 0) {
                                "Tidak bisa menyelesaikan file tes"
                            }
                        }
                    } catch (e: Exception) {
                        context.contentResolver.delete(uri, null, null)
                        throw e
                    }
                    container.recentDownloadsStore.record(
                        RecentDownloadsStore.RecentDownload(
                            fileName = name,
                            location = "Download/KharuiMuse/Dokumen",
                            uri = uri.toString(),
                            mime = "text/plain",
                            atMs = System.currentTimeMillis(),
                            slot = 0,
                        ),
                    )
                    "File tes tersimpan di Download/KharuiMuse/Dokumen/$name"
                }
            }
            refresh()
            message(result.getOrElse { "Tes simpan gagal: ${it.message ?: "kesalahan tidak dikenal"}" })
        }
    }

    fun navigateTopLevel(destination: BottomDestination) {
        if (destination == BottomDestination.DOWNLOADS) refresh()
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openAccount(account: Account) {
        if (account.sleeping) {
            viewModel.onToggleSleepClicked(account)
        }
        if (viewModel.tryOpenAccount(account.slot)) onOpenAccount(account.slot)
    }

    fun runIpRiskTest(forceRefresh: Boolean = false) {
        if (ipRiskLoading) return
        val controller = routeController
        if (controller == null) {
            ipRiskResult = IpRiskTestResult.Failure(
                "Tes IP Risk hanya tersedia di proses utama KharuiMuse.",
            )
            return
        }
        ipRiskLoading = true
        controller.ipRiskTest(forceRefresh) { result ->
            ipRiskLoading = false
            ipRiskResult = result
        }
    }

    fun runLeakTest() {
        leakText = "Memeriksa…"
        routeController?.leakTest { leakText = it }
    }

    fun checkForUpdate(manual: Boolean) {
        if (updateDownloadProgress != null) return
        if (manual) {
            updateStatus = "Memeriksa pembaruan…"
            updateMessage = "Memeriksa pembaruan dari GitHub…"
        }
        scope.launch {
            val metadata = withContext(Dispatchers.IO) { UpdateChecker.fetchMetadata() }
            val current = container.settingsDataSource.load()
            if (metadata == null) {
                val text = "Tidak bisa memeriksa pembaruan. Periksa koneksi lalu coba lagi."
                updateStatus = text
                if (manual) updateMessage = text
                container.settingsDataSource.update {
                    it.copy(lastUpdateCheckAt = System.currentTimeMillis(), lastUpdateStatus = text)
                }
                refresh()
                return@launch
            }
            updateInfo = metadata
            val availability = UpdatePolicy.availability(
                metadata,
                BuildConfig.VERSION_CODE,
                current.skippedUpdateVersionCode,
            )
            val status = when (availability) {
                UpdateAvailability.NEWER -> "Versi ${metadata.versionName} tersedia."
                UpdateAvailability.SKIPPED -> "Versi ${metadata.versionName} dilewati."
                UpdateAvailability.CURRENT_OR_OLDER -> "Sudah versi terbaru (${BuildConfig.VERSION_NAME})."
            }
            updateStatus = status
            container.settingsDataSource.update {
                it.copy(
                    lastKnownUpdateVersionCode = metadata.versionCode,
                    lastKnownUpdateVersionName = metadata.versionName,
                    lastUpdateCheckAt = System.currentTimeMillis(),
                    lastUpdateStatus = status,
                )
            }
            if (manual || availability == UpdateAvailability.NEWER) {
                updateMessage = buildString {
                    if (availability == UpdateAvailability.NEWER) {
                        appendLine("Versi baru ${metadata.versionName} (${metadata.versionCode}) tersedia.")
                    } else {
                        appendLine(status)
                    }
                    appendLine("Versi terpasang: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    appendLine("Ukuran unduhan: ${formatBytes(metadata.apkSize)}")
                    if (metadata.publishedAt.isNotBlank()) {
                        appendLine("Diterbitkan: ${metadata.publishedAt}")
                    }
                    if (metadata.releaseNotes.isNotBlank()) {
                        appendLine()
                        appendLine(metadata.releaseNotes)
                    }
                    appendLine()
                    append(
                        "APK akan diverifikasi ukuran, SHA-256, paket, versi, dan tanda tangannya. " +
                            "Android tetap meminta konfirmasi pemasangan dan mungkin meminta izin " +
                            "memasang aplikasi dari KharuiMuse.",
                    )
                }
            }
            refresh()
        }
    }

    fun downloadAndInstallUpdate() {
        val metadata = updateInfo ?: run {
            checkForUpdate(manual = true)
            return
        }
        if (UpdatePolicy.availability(
                metadata,
                BuildConfig.VERSION_CODE,
                container.settingsDataSource.load().skippedUpdateVersionCode,
            ) != UpdateAvailability.NEWER
        ) {
            updateMessage = "Versi ini tidak lebih baru atau sudah dilewati."
            return
        }
        if (!UpdateInstaller.canRequestInstall(context)) {
            updateMessage =
                "Android belum mengizinkan KharuiMuse memasang aplikasi. " +
                    "Aktifkan izin “Instal aplikasi yang tidak dikenal” untuk KharuiMuse, " +
                    "lalu kembali dan ketuk Unduh & pasang lagi."
            runCatching { context.startActivity(UpdateInstaller.installPermissionIntent(context)) }
                .onFailure { message("Pengaturan izin pemasangan tidak dapat dibuka.") }
            return
        }
        if (updateDownloadProgress != null) return
        updateDownloadCancelled = false
        updateDownloadProgress = 0f
        updateStatus = "Mengunduh KharuiMuse ${metadata.versionName}…"
        updateDownloadJob = scope.launch {
            val target = UpdateInstaller.updateFile(context)
            val error = withContext(Dispatchers.IO) {
                UpdateChecker.downloadApk(
                    metadata = metadata,
                    target = target,
                    isCancelled = { updateDownloadCancelled },
                    onProgress = { downloaded ->
                        scope.launch {
                            updateDownloadProgress =
                                (downloaded.toFloat() / metadata.apkSize.toFloat()).coerceIn(0f, 1f)
                        }
                    },
                )
            }
            if (error != null) {
                target.delete()
                updateDownloadProgress = null
                updateStatus = error
                updateMessage = error
                refresh()
                return@launch
            }
            updateStatus = "Memverifikasi APK update…"
            val verifyError = withContext(Dispatchers.IO) {
                UpdateInstaller.verifyArchive(context, target, metadata)
            }
            updateDownloadProgress = null
            if (verifyError != null) {
                target.delete()
                updateStatus = verifyError
                updateMessage = "$verifyError Installer tidak dibuka."
                refresh()
                return@launch
            }
            updateStatus = "APK terverifikasi. Membuka installer Android…"
            updateMessage = null
            runCatching {
                context.startActivity(UpdateInstaller.installerIntent(context, target))
            }.onFailure {
                updateStatus = "Installer Android tidak dapat dibuka."
                updateMessage = "Installer Android tidak dapat dibuka. APK terverifikasi tetap tersimpan sementara."
            }
            refresh()
        }
    }

    fun maybeAutoCheckUpdate() {
        val current = container.settingsDataSource.load()
        if (!current.updateAutoCheck) return
        val throttleMs = 6L * 60L * 60L * 1000L
        if (System.currentTimeMillis() - current.lastUpdateCheckAt < throttleMs) return
        checkForUpdate(manual = false)
    }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        routeController?.onConsentResult(result.resultCode == Activity.RESULT_OK)
        refresh()
    }

    fun beginConnect(profile: VpnProfileMeta) {
        val intent = routeController?.beginConnect(profile)
        if (intent != null) consentLauncher.launch(intent)
        refresh()
    }

    LaunchedEffect(Unit) {
        routeController?.resumePending()?.let { consentLauncher.launch(it) }
        viewModel.refreshAccounts()
        maybeAutoCheckUpdate()
    }

    // Data lokal (profil/pengaturan/unduhan) dibaca ulang tiap pindah menu
    // agar perubahan dari sesi akun langsung terlihat. Ini baca file lokal,
    // bukan request jaringan.
    LaunchedEffect(currentRoute) {
        if (currentRoute != null) refresh()
    }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.onSnackbarShown()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) message("Izin notifikasi ditolak. Fitur tetap bisa dipakai tanpa notifikasi.")
    }
    fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val importConfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) { readUriText(context, uri) }
                val parsed = withContext(Dispatchers.Default) { WgConfParser.parse(text) }
                if (!parsed.fullTunnel) {
                    message("Profil ditolak: bukan full-tunnel. AllowedIPs harus memuat 0.0.0.0/0 atau ::/0.")
                    return@launch
                }
                val fileName = queryDisplayName(context, uri) ?: "Profil VPN"
                pendingImport = PendingImport(
                    confText = text,
                    fileName = fileName,
                    endpoint = parsed.endpoint,
                    replaceProfileId = reimportTarget?.id,
                    suggestedName = reimportTarget?.name
                        ?: WgConfParser.sanitizeProfileName(
                            fileName.removeSuffix(".conf"),
                            "Profil VPN",
                        ),
                    suggestedCountry = reimportTarget?.country ?: "Singapura",
                    suggestedTimeZone = reimportTarget?.timeZone ?: "Asia/Singapore",
                    suggestedLanguage = reimportTarget?.language ?: "en-SG",
                )
                reimportTarget = null
            } catch (e: Exception) {
                message(e.message ?: "File .conf tidak valid.")
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val passphrase = backupPassphrase.toCharArray()
        scope.launch {
            try {
                val payload = withContext(Dispatchers.IO) {
                    container.backupManager.exportEncrypted(passphrase)
                }
                withContext(Dispatchers.IO) { writeUriText(context, uri, payload) }
                message("Backup metadata terenkripsi tersimpan. Cookie dan isi .conf tidak ikut.")
            } catch (e: Exception) {
                message(e.message ?: "Backup gagal dibuat.")
            } finally {
                passphrase.fill('\u0000')
                backupPassphrase = ""
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                pendingBackupPayload = withContext(Dispatchers.IO) { readUriText(context, uri) }
                backupMode = "restore"
            } catch (e: Exception) {
                message(e.message ?: "File backup tidak bisa dibaca.")
            }
        }
    }

    val saveDiagnosticsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val text = diagnosticsText
        if (uri != null && text != null) {
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { writeUriText(context, uri, text) } }
                    .onSuccess { message("Diagnostik tersimpan.") }
                    .onFailure { message("Diagnostik gagal disimpan.") }
            }
        }
    }

    // ---- Sinkronisasi Google Drive (state di root, bertahan pindah menu) ----

    var driveSyncing by remember { mutableStateOf(false) }
    var driveError by remember { mutableStateOf<String?>(null) }
    var driveWarnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var driveFolderNotFound by remember { mutableStateOf(false) }
    var driveFolderChoices by remember { mutableStateOf<List<DriveFolderMeta>>(emptyList()) }
    val driveSyncManager = remember {
        DriveSyncManager(
            settings = container.settingsDataSource,
            profiles = container.vpnProfileStore,
            events = container.eventLogStore,
            routeController = routeController,
        )
    }
    var launchDriveAuthResolution: ((PendingIntent) -> Unit)? = null

    fun markDriveNeedsReconnect() {
        container.settingsDataSource.update { it.copy(driveNeedsReconnect = true) }
        refresh()
    }

    fun authorizeDrive(interactive: Boolean, onToken: (String) -> Unit) {
        val auth = container.driveAuthManager
        if (auth == null) {
            driveError = "Sinkronisasi Google Drive hanya tersedia di proses utama KharuiMuse."
            return
        }
        auth.authorize(
            onToken = onToken,
            onResolution = { pending ->
                if (interactive) {
                    launchDriveAuthResolution?.invoke(pending)
                } else {
                    // Background/auto-sync tidak pernah memunculkan prompt consent.
                    markDriveNeedsReconnect()
                }
            },
            onError = { error ->
                if (interactive) driveError = error else markDriveNeedsReconnect()
            },
        )
    }

    fun runDriveSync(
        token: String,
        chosenFolderId: String? = null,
        allowReauth: Boolean = true,
        switchFromEmail: String? = null,
    ) {
        if (driveSyncing) return
        driveSyncing = true
        driveError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                driveSyncManager.sync(
                    accessToken = token,
                    chosenFolderId = chosenFolderId,
                    onVpnConsent = { intent -> consentLauncher.launch(intent) },
                    onActiveReconnectResult = { success ->
                        message(
                            if (success) {
                                "Profil aktif tersambung ulang dengan config baru dari Google Drive."
                            } else {
                                "Config baru profil aktif gagal; config sebelumnya dipulihkan " +
                                    "dan disambungkan ulang. Trafik tetap fail-closed bila belum terbukti."
                            },
                        )
                        refresh()
                    },
                )
            }
            driveSyncing = false
            when (result) {
                is DriveSyncRunResult.Success -> {
                    driveWarnings = result.warnings
                    driveFolderNotFound = false
                    driveFolderChoices = emptyList()
                    val connectedEmail =
                        container.settingsDataSource.load().driveAccountEmail
                    if (switchFromEmail != null &&
                        connectedEmail.equals(switchFromEmail, ignoreCase = true)
                    ) {
                        driveWarnings = driveWarnings +
                            "Google mengembalikan akun yang sama tanpa pemilih akun. " +
                            "Untuk benar-benar ganti akun, cabut akses KharuiMuse di " +
                            "pengaturan akun Google (myaccount.google.com/permissions), " +
                            "lalu tekan Ganti akun lagi."
                    }
                    message(
                        result.summary +
                            if (result.activeReconnectPending) {
                                " Menyambung ulang profil aktif…"
                            } else {
                                ""
                            },
                    )
                    refresh()
                }
                DriveSyncRunResult.FolderNotFound -> {
                    driveFolderNotFound = true
                    driveFolderChoices = emptyList()
                    refresh()
                }
                is DriveSyncRunResult.NeedsFolderChoice -> {
                    driveFolderChoices = result.folders
                    driveFolderNotFound = false
                    refresh()
                }
                is DriveSyncRunResult.Failure -> {
                    if (result.authExpired && allowReauth) {
                        container.driveAuthManager?.clearToken()
                        authorizeDrive(interactive = true) { newToken ->
                            runDriveSync(newToken, chosenFolderId, allowReauth = false)
                        }
                    } else {
                        driveError = result.message
                        refresh()
                    }
                }
            }
        }
    }

    val driveAuthLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val auth = container.driveAuthManager
        if (result.resultCode == Activity.RESULT_OK && auth != null) {
            runCatching { auth.handleResolutionResult(result.data) }
                .onSuccess { token -> runDriveSync(token) }
                .onFailure { driveError = it.message ?: "Otorisasi Google gagal." }
        } else {
            driveError = "Persetujuan Google dibatalkan. Akun belum terhubung."
        }
    }
    launchDriveAuthResolution = { pending ->
        driveAuthLauncher.launch(
            IntentSenderRequest.Builder(pending.intentSender).build(),
        )
    }

    fun maybeAutoDriveSync() {
        val current = container.settingsDataSource.load()
        if (!current.driveSyncEnabled || current.driveAccountEmail == null || driveSyncing) {
            return
        }
        if (System.currentTimeMillis() - current.driveLastSyncAt < DRIVE_AUTO_SYNC_MIN_INTERVAL_MS) {
            return
        }
        val token = container.driveAuthManager?.cachedToken()
        if (token != null) {
            runDriveSync(token, allowReauth = false)
        } else {
            authorizeDrive(interactive = false) { runDriveSync(it, allowReauth = false) }
        }
    }

    // Sinkron otomatis saat aplikasi dibuka dan saat menu Internet dibuka
    // (dithrottle; tanpa prompt consent).
    LaunchedEffect(Unit) { maybeAutoDriveSync() }
    LaunchedEffect(currentRoute) {
        if (currentRoute == Routes.INTERNET) maybeAutoDriveSync()
    }

    val driveSyncActions = DriveSyncActions(
        onConnect = {
            authorizeDrive(interactive = true) { runDriveSync(it) }
        },
        onSyncNow = {
            val token = container.driveAuthManager?.cachedToken()
            if (token != null) {
                runDriveSync(token)
            } else {
                authorizeDrive(interactive = true) { runDriveSync(it) }
            }
        },
        onSwitchAccount = {
            val previousEmail = container.settingsDataSource.load().driveAccountEmail
            container.driveAuthManager?.clearToken()
            authorizeDrive(interactive = true) { token ->
                runDriveSync(token, switchFromEmail = previousEmail)
            }
        },
        onDisconnect = {
            container.driveAuthManager?.clearToken()
            container.settingsDataSource.update {
                it.copy(
                    driveSyncEnabled = false,
                    driveAccountEmail = null,
                    driveFolderId = null,
                    driveBindingId = null,
                    driveNeedsReconnect = false,
                )
            }
            DriveSyncWorker.cancel(context)
            driveError = null
            driveWarnings = emptyList()
            driveFolderNotFound = false
            driveFolderChoices = emptyList()
            refresh()
            message("Google Drive diputuskan. Profil yang sudah tersinkron tetap ada.")
        },
        onAutoSyncToggle = { enabled ->
            container.settingsDataSource.update { it.copy(driveSyncEnabled = enabled) }
            if (enabled) {
                DriveSyncWorker.schedule(context)
                refresh()
                maybeAutoDriveSync()
            } else {
                DriveSyncWorker.cancel(context)
                refresh()
            }
        },
        onChooseFolder = { folder ->
            driveFolderChoices = emptyList()
            container.settingsDataSource.update { it.copy(driveFolderId = folder.id) }
            val token = container.driveAuthManager?.cachedToken()
            if (token != null) {
                runDriveSync(token, chosenFolderId = folder.id)
            } else {
                authorizeDrive(interactive = true) {
                    runDriveSync(it, chosenFolderId = folder.id)
                }
            }
        },
        onDismissFolderChoice = { driveFolderChoices = emptyList() },
    )

    val routeActions = RouteActions(
        onToggle = { enabled ->
            if (enabled) {
                val profile = selectedProfile
                if (profile == null) {
                    message("Impor file WireGuard .conf dulu.")
                    importConfLauncher.launch(arrayOf("*/*"))
                } else beginConnect(profile)
            } else {
                routeController?.disconnect()
                refresh()
            }
        },
        onImport = {
            reimportTarget = null
            importConfLauncher.launch(arrayOf("*/*"))
        },
        onSelectProfile = { profile ->
            container.settingsDataSource.update { it.copy(selectedProfileId = profile.id) }
            refresh()
            if (settings.vpnDesiredOn) beginConnect(profile)
        },
        onEditProfile = { editProfile = it },
        onReimportProfile = {
            reimportTarget = it
            importConfLauncher.launch(arrayOf("*/*"))
        },
        onDeleteProfile = { deleteProfile = it },
        onRetry = {
            val intent = routeController?.retry()
            if (intent != null) consentLauncher.launch(intent)
            refresh()
        },
        onLeakTest = { runLeakTest() },
        onIpRiskTest = { forceRefresh -> runIpRiskTest(forceRefresh) },
        onOpenIpRiskReport = { url -> ipRiskReportUrl = url },
    )

    val operationsActions = OperationsActions(
        onVpnNotifications = { enabled ->
            if (enabled) requestNotificationsIfNeeded()
            container.settingsDataSource.update { it.copy(vpnNotifications = enabled) }
            refresh()
        },
        onUpdateAutoCheck = { enabled ->
            container.settingsDataSource.update { it.copy(updateAutoCheck = enabled) }
            if (enabled) UpdateWorker.schedule(context) else UpdateWorker.cancel(context)
            refresh()
        },
        onUpdateNotifications = { enabled ->
            if (enabled) requestNotificationsIfNeeded()
            container.settingsDataSource.update { it.copy(updateNotifications = enabled) }
            refresh()
        },
        onCheckUpdate = { checkForUpdate(manual = true) },
        onSkipUpdate = {
            val versionCode = updateInfo?.versionCode
                ?: settings.lastKnownUpdateVersionCode.takeIf { it > BuildConfig.VERSION_CODE }
            if (versionCode == null || versionCode <= 0) {
                message("Belum ada versi update untuk dilewati.")
            } else {
                container.settingsDataSource.update {
                    it.copy(
                        skippedUpdateVersionCode = versionCode,
                        lastUpdateStatus = "Versi berkode $versionCode dilewati.",
                    )
                }
                updateStatus = "Versi berkode $versionCode dilewati."
                updateMessage = null
                refresh()
                message("Versi ini akan dilewati.")
            }
        },
        onUnskipUpdate = {
            container.settingsDataSource.update {
                it.copy(skippedUpdateVersionCode = 0, lastUpdateStatus = null)
            }
            updateStatus = null
            refresh()
            message("Versi tidak lagi dilewati.")
            checkForUpdate(manual = false)
        },
        onDownloadUpdate = { downloadAndInstallUpdate() },
        onCancelUpdateDownload = {
            updateDownloadCancelled = true
            updateStatus = "Membatalkan unduhan…"
        },
        onDiagnostics = {
            val accountsCount = (state.list as? ManagerUiState.Content)?.accounts?.size ?: 0
            diagnosticsText = Diagnostics.report(
                appVersion = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                androidVersion = Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString(),
                webViewVersion = runCatching {
                    WebView.getCurrentWebViewPackage()?.versionName
                }.getOrNull(),
                routeStatus = routeState.status.name,
                accountCount = accountsCount,
                profileCount = profiles.size,
                events = container.eventLogStore.list(),
            )
        },
        onSetPin = { pinDialogMode = "set" },
        onDisablePin = { pinDialogMode = "disable" },
        onBiometric = { enabled ->
            if (!container.appLockStore.isEnabled()) {
                message("Atur PIN dulu sebelum mengaktifkan biometrik.")
            } else {
                container.appLockStore.setBiometricEnabled(enabled)
                refresh()
            }
        },
        onExportBackup = { backupPassphrase = ""; backupMode = "export" },
        onImportBackup = { importBackupLauncher.launch(arrayOf("*/*")) },
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.primary,
                    actionIconContentColor = MaterialTheme.colorScheme.primary,
                ),
                title = {
                    Column {
                        Text(
                            titleForRoute(currentRoute),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            "KharuiMuse • v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    if (isSubRoute(currentRoute)) {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Kembali",
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                BottomDestination.values().forEach { destination ->
                    NavigationBarItem(
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        selected = destination == selectedDestination,
                        onClick = { navigateTopLevel(destination) },
                        icon = {
                            Icon(
                                destinationIcon(destination),
                                contentDescription = destination.label,
                            )
                        },
                        label = { Text(destination.label, maxLines = 1) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (currentRoute == Routes.ACCOUNTS) {
                ExtendedFloatingActionButton(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    onClick = viewModel::onAddClicked,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Tambah Akun") },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            NavHost(navController = navController, startDestination = Routes.START) {
                composable(Routes.HOME) {
                    val accounts =
                        (state.list as? ManagerUiState.Content)?.accounts.orEmpty()
                    HomeScreen(
                        summary = summarizeHome(accounts, routeState, selectedProfile),
                        listState = state.list,
                        onOpenAccounts = { navigateTopLevel(BottomDestination.ACCOUNTS) },
                        onOpenInternet = { navigateTopLevel(BottomDestination.INTERNET) },
                        onLeakTest = {
                            runLeakTest()
                            navigateTopLevel(BottomDestination.INTERNET)
                        },
                        onIpRiskTest = {
                            runIpRiskTest(false)
                            navigateTopLevel(BottomDestination.INTERNET)
                        },
                        onOpenAccount = { openAccount(it) },
                        onRetryLoad = viewModel::onRetryLoad,
                    )
                }
                composable(Routes.ACCOUNTS) {
                    AccountsScreen(
                        listState = state.list,
                        onOpen = { openAccount(it) },
                        onRename = viewModel::onRenameClicked,
                        onDelete = viewModel::onDeleteClicked,
                        onEmail = { emailAccount = it },
                        onMediaPermissions = { mediaAccount = it },
                        onMove = viewModel::onMoveClicked,
                        onToggleSleep = viewModel::onToggleSleepClicked,
                        onAdd = viewModel::onAddClicked,
                        onRetryLoad = viewModel::onRetryLoad,
                    )
                }
                composable(Routes.INTERNET) {
                    InternetScreen(
                        routeStatus = routeState.status,
                        routeMessage = routeState.message,
                        profileName = routeState.profileName ?: selectedProfile?.name,
                        ipBefore = routeState.ipBefore,
                        ipNow = routeState.ipNow,
                        profiles = profiles,
                        selectedProfileId = selectedProfile?.id,
                        ipRiskLoading = ipRiskLoading,
                        ipRiskResult = ipRiskResult,
                        actions = routeActions,
                        driveSyncState = DriveSyncUiState(
                            accountEmail = settings.driveAccountEmail,
                            folderId = settings.driveFolderId,
                            lastSyncAt = settings.driveLastSyncAt,
                            lastSummary = settings.driveLastSyncSummary,
                            autoSyncEnabled = settings.driveSyncEnabled,
                            needsReconnect = settings.driveNeedsReconnect,
                            syncing = driveSyncing,
                            error = driveError,
                            warnings = driveWarnings,
                            folderNotFound = driveFolderNotFound,
                            folderChoices = driveFolderChoices,
                        ),
                        driveSyncActions = driveSyncActions,
                        onOpenPrivacy = { navController.navigate(Routes.PRIVACY) },
                    )
                }
                composable(Routes.DOWNLOADS) {
                    DownloadsScreen(
                        downloads = downloads,
                        onOpen = { download ->
                            openDownload(context, download, share = false, ::message)
                        },
                        onShare = { download ->
                            openDownload(context, download, share = true, ::message)
                        },
                        onClear = {
                            container.recentDownloadsStore.clear()
                            refresh()
                            message("Riwayat unduhan dibersihkan.")
                        },
                        onTestSave = { testSaveDownload() },
                    )
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        settings = settings,
                        selectedProfile = selectedProfile,
                        appLockEnabled = container.appLockStore.isEnabled(),
                        biometricEnabled = container.appLockStore.isBiometricEnabled(),
                        operationsActions = operationsActions,
                        updateStatus = updateStatus,
                        updateDownloadProgress = updateDownloadProgress,
                        updateAvailable = updateInfo?.let {
                            UpdatePolicy.availability(
                                it,
                                BuildConfig.VERSION_CODE,
                                settings.skippedUpdateVersionCode,
                            ) == UpdateAvailability.NEWER
                        } == true,
                        onOpenPrivacy = { navController.navigate(Routes.PRIVACY) },
                    )
                }
                composable(Routes.PRIVACY) {
                    PrivacyScreen(
                        settings = settings,
                        selectedProfile = selectedProfile,
                        onSave = { isolation ->
                            container.settingsDataSource.update { it.copy(isolation = isolation) }
                            container.eventLogStore.append("privacy_updated")
                            refresh()
                            message(
                                "Privasi halaman diperbarui. Buka ulang sesi agar " +
                                    "script baru berlaku penuh.",
                            )
                        },
                    )
                }
            }
        }
    }

    // ---- Dialog bersama (di luar NavHost agar bertahan saat pindah menu) ----

    AccountManagerDialog(
        dialog = state.dialog,
        onInputChange = viewModel::onDialogInputChange,
        onConfirm = viewModel::onDialogConfirm,
        onDismiss = viewModel::onDialogDismiss,
    )

    pendingImport?.let { pending ->
        ImportProfileDialog(
            pending = pending,
            onConfirm = { importName, importCountry, importTimeZone, importLanguage ->
                val existing = profiles.firstOrNull { it.id == pending.replaceProfileId }
                val meta = VpnProfileMeta(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    name = WgConfParser.sanitizeProfileName(importName, "Profil VPN"),
                    country = importCountry.trim(),
                    timeZone = PrivacyIsolation.sanitizeTimeZone(importTimeZone, "Asia/Singapore"),
                    language = PrivacyIsolation.sanitizeLanguage(importLanguage, "en-SG"),
                    endpoint = pending.endpoint,
                    createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                    lastUsedAt = existing?.lastUsedAt ?: 0L,
                    source = existing?.source ?: id.kharui.musemulti.domain.model.VpnProfileSource.MANUAL,
                    driveFileId = existing?.driveFileId,
                    driveModifiedTime = existing?.driveModifiedTime,
                    driveMd5Checksum = existing?.driveMd5Checksum,
                    driveBindingId = existing?.driveBindingId,
                )
                runCatching { container.vpnProfileStore.add(meta, pending.confText) }
                    .onSuccess {
                        container.settingsDataSource.update {
                            it.copy(selectedProfileId = meta.id)
                        }
                        container.eventLogStore.append("vpn_profile_imported")
                        pendingImport = null
                        refresh()
                        message("Profil VPN tersimpan terenkripsi.")
                        if (settings.vpnDesiredOn) beginConnect(meta)
                    }
                    .onFailure { message(it.message ?: "Profil gagal disimpan.") }
                    .isSuccess
            },
            onDismiss = { pendingImport = null },
        )
    }

    editProfile?.let { profile ->
        EditProfileDialog(
            profile = profile,
            onConfirm = { name, country, timeZone, language ->
                container.vpnProfileStore.updateMeta(
                    profile.copy(
                        name = WgConfParser.sanitizeProfileName(name, profile.name),
                        country = country.trim(),
                        timeZone = PrivacyIsolation.sanitizeTimeZone(timeZone, profile.timeZone),
                        language = PrivacyIsolation.sanitizeLanguage(language, profile.language),
                    ),
                )
                editProfile = null
                refresh()
                message("Metadata profil VPN diperbarui.")
            },
            onDismiss = { editProfile = null },
        )
    }

    deleteProfile?.let { profile ->
        DeleteProfileDialog(
            profile = profile,
            isActive = profile.id == settings.selectedProfileId ||
                profile.id == routeState.profileId,
            onConfirm = {
                routeController?.onProfileDeleted(profile.id)
                container.vpnProfileStore.delete(profile.id)
                deleteProfile = null
                refresh()
                message("Profil VPN dihapus.")
            },
            onDismiss = { deleteProfile = null },
        )
    }

    leakText?.let { text ->
        LeakTestDialog(text = text, onDismiss = { leakText = null })
    }

    ipRiskReportUrl?.let { url ->
        IpRiskReportDialog(url = url, onDismiss = { ipRiskReportUrl = null })
    }

    val emailInitial = remember(emailAccount) {
        emailAccount?.let { account ->
            container.emailStore.get(account.slot).orEmpty() to
                (account.slot in settings.emailAutofillSlots)
        }
    }
    emailAccount?.let { account ->
        EmailAutofillDialog(
            account = account,
            initialEmail = emailInitial?.first.orEmpty(),
            initialEnabled = emailInitial?.second ?: false,
            onConfirm = { emailInput, emailEnabled ->
                val normalized = AccountEmail.normalize(emailInput)
                if (emailInput.isNotBlank() && normalized == null) {
                    message("Format email tidak valid.")
                    false
                } else {
                    if (normalized == null) container.emailStore.delete(account.slot)
                    else container.emailStore.set(account.slot, normalized)
                    container.settingsDataSource.update { current ->
                        current.copy(
                            emailAutofillSlots = if (emailEnabled && normalized != null) {
                                current.emailAutofillSlots + account.slot
                            } else {
                                current.emailAutofillSlots - account.slot
                            },
                        )
                    }
                    emailAccount = null
                    refresh()
                    message("Pengaturan email autofill disimpan.")
                    true
                }
            },
            onDelete = {
                container.emailStore.delete(account.slot)
                container.settingsDataSource.update {
                    it.copy(emailAutofillSlots = it.emailAutofillSlots - account.slot)
                }
                emailAccount = null
                refresh()
            },
            onDismiss = { emailAccount = null },
        )
    }

    mediaAccount?.let { account ->
        MediaPermissionsDialog(
            account = account,
            entries = mediaDecisionsForSlot(settings.mediaDecisions, account.slot),
            onSetDecision = { entry, decision ->
                container.settingsDataSource.setMediaDecision(
                    entry.slot,
                    entry.host,
                    entry.kind,
                    decision,
                )
                refresh()
                message("Keputusan izin media diperbarui.")
            },
            onRevoke = { entry ->
                container.settingsDataSource.setMediaDecision(
                    entry.slot,
                    entry.host,
                    entry.kind,
                    null,
                )
                refresh()
                message("Keputusan izin media dicabut. Halaman akan bertanya lagi.")
            },
            onDismiss = { mediaAccount = null },
        )
    }

    diagnosticsText?.let { text ->
        DiagnosticsDialog(
            text = text,
            onCopy = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("Diagnostik KharuiMuse", text))
                message("Diagnostik disalin.")
            },
            onSave = { saveDiagnosticsLauncher.launch("kharuimuse-diagnostik.txt") },
            onDismiss = { diagnosticsText = null },
        )
    }

    updateMessage?.let { text ->
        UpdateDialog(
            text = text,
            canDownload = updateInfo?.let {
                UpdatePolicy.availability(
                    it,
                    BuildConfig.VERSION_CODE,
                    settings.skippedUpdateVersionCode,
                ) == UpdateAvailability.NEWER
            } == true,
            downloadProgress = updateDownloadProgress,
            onDownload = { downloadAndInstallUpdate() },
            onSkip = { operationsActions.onSkipUpdate() },
            onCancelDownload = { operationsActions.onCancelUpdateDownload() },
            onDismiss = { updateMessage = null },
        )
    }

    pinDialogMode?.let { mode ->
        PinDialog(
            mode = mode,
            onConfirm = { pinInput ->
                runCatching {
                    if (mode == "set") {
                        container.appLockStore.setPin(pinInput)
                        message("Kunci aplikasi aktif.")
                    } else {
                        require(container.appLockStore.verifyPin(pinInput)) { "PIN salah." }
                        container.appLockStore.disable()
                        message("Kunci aplikasi dimatikan.")
                    }
                }.onFailure { message(it.message ?: "PIN tidak valid.") }
                pinDialogMode = null
                refresh()
            },
            onDismiss = { pinDialogMode = null },
        )
    }

    backupMode?.let { mode ->
        BackupDialog(
            mode = mode,
            onConfirm = { passphrase ->
                if (mode == "export") {
                    backupPassphrase = passphrase
                    backupMode = null
                    exportBackupLauncher.launch("kharuimuse-backup.json")
                } else {
                    val payload = pendingBackupPayload
                    val passphraseChars = passphrase.toCharArray()
                    backupMode = null
                    pendingBackupPayload = null
                    if (payload == null) {
                        passphraseChars.fill('\u0000')
                        message("File backup belum dipilih.")
                    } else {
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) {
                                    container.backupManager.restoreEncrypted(
                                        payload,
                                        passphraseChars,
                                    )
                                }
                                viewModel.refreshAccounts()
                                refresh()
                                message(result)
                            } catch (e: Exception) {
                                message(e.message ?: "Backup gagal dipulihkan.")
                            } finally {
                                passphraseChars.fill('\u0000')
                            }
                        }
                    }
                }
            },
            onDismiss = { backupMode = null; pendingBackupPayload = null },
        )
    }
}

private const val DRIVE_AUTO_SYNC_MIN_INTERVAL_MS = 15 * 60 * 1000L

private fun destinationIcon(destination: BottomDestination): ImageVector = when (destination) {
    BottomDestination.HOME -> Icons.Filled.Home
    BottomDestination.ACCOUNTS -> Icons.Filled.Group
    BottomDestination.INTERNET -> Icons.Filled.VpnLock
    BottomDestination.DOWNLOADS -> Icons.Filled.Download
    BottomDestination.SETTINGS -> Icons.Filled.Settings
}
