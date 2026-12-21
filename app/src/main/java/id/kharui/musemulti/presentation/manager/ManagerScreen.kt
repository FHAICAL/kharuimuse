package id.kharui.musemulti.presentation.manager

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.kharui.musemulti.BuildConfig
import id.kharui.musemulti.di.AppContainer
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.IsolationMode
import id.kharui.musemulti.domain.model.RouteStatus
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.data.ops.Diagnostics
import id.kharui.musemulti.data.ops.ReleaseInfo
import id.kharui.musemulti.data.ops.UpdateChecker
import id.kharui.musemulti.data.ops.UpdateWorker
import id.kharui.musemulti.data.route.IpRiskTestResult
import id.kharui.musemulti.data.route.WgConfParser
import id.kharui.musemulti.presentation.manager.components.AccountCard
import id.kharui.musemulti.presentation.manager.components.EmptyState
import id.kharui.musemulti.presentation.session.AccountEmail
import id.kharui.musemulti.presentation.session.PrivacyIsolation
import id.kharui.musemulti.presentation.session.download.RecentDownloadsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private data class PendingImport(
    val confText: String,
    val fileName: String,
    val endpoint: String,
    val replaceProfileId: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerScreen(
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

    var refreshTick by remember { mutableStateOf(0) }
    val profiles = remember(refreshTick) { container.vpnProfileStore.list() }
    val settings = remember(refreshTick) { container.settingsDataSource.load() }
    val downloads = remember(refreshTick) { container.recentDownloadsStore.list() }
    val selectedProfile = profiles.firstOrNull { it.id == settings.selectedProfileId }
        ?: profiles.firstOrNull()

    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
    var importName by remember { mutableStateOf("") }
    var importCountry by remember { mutableStateOf("Singapura") }
    var importTimeZone by remember { mutableStateOf("Asia/Singapore") }
    var importLanguage by remember { mutableStateOf("en-SG") }
    var reimportTarget by remember { mutableStateOf<VpnProfileMeta?>(null) }
    var renameProfile by remember { mutableStateOf<VpnProfileMeta?>(null) }
    var renameProfileInput by remember { mutableStateOf("") }
    var deleteProfile by remember { mutableStateOf<VpnProfileMeta?>(null) }
    var leakText by remember { mutableStateOf<String?>(null) }
    var ipRiskLoading by remember { mutableStateOf(false) }
    var ipRiskResult by remember { mutableStateOf<IpRiskTestResult?>(null) }
    var ipRiskReportUrl by remember { mutableStateOf<String?>(null) }
    var emailAccount by remember { mutableStateOf<Account?>(null) }
    var emailInput by remember { mutableStateOf("") }
    var emailEnabled by remember { mutableStateOf(false) }
    var diagnosticsText by remember { mutableStateOf<String?>(null) }
    var updateInfo by remember { mutableStateOf<ReleaseInfo?>(null) }
    var updateMessage by remember { mutableStateOf<String?>(null) }
    var pinDialogMode by remember { mutableStateOf<String?>(null) }
    var pinInput by remember { mutableStateOf("") }
    var backupMode by remember { mutableStateOf<String?>(null) }
    var backupPassphrase by remember { mutableStateOf("") }
    var pendingBackupPayload by remember { mutableStateOf<String?>(null) }

    fun refresh() { refreshTick++ }
    fun message(text: String) = viewModel.showMessage(text)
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
                pendingImport = PendingImport(text, fileName, parsed.endpoint, reimportTarget?.id)
                importName = reimportTarget?.name
                    ?: WgConfParser.sanitizeProfileName(fileName.removeSuffix(".conf"), "Profil VPN")
                importCountry = reimportTarget?.country ?: "Singapura"
                importTimeZone = reimportTarget?.timeZone ?: "Asia/Singapore"
                importLanguage = reimportTarget?.language ?: "en-SG"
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("KharuiMuse", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "Pengelola multi-akun Muse • v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = viewModel::onAddClicked,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Tambah Akun") },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                RouteCard(
                    routeStatus = routeState.status,
                    routeMessage = routeState.message,
                    profileName = routeState.profileName ?: selectedProfile?.name,
                    ipBefore = routeState.ipBefore,
                    ipNow = routeState.ipNow,
                    profiles = profiles,
                    selectedProfileId = selectedProfile?.id,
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
                    onRenameProfile = {
                        renameProfile = it
                        renameProfileInput = it.name
                    },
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
                    onLeakTest = {
                        leakText = "Memeriksa…"
                        routeController?.leakTest { leakText = it }
                    },
                    ipRiskLoading = ipRiskLoading,
                    ipRiskResult = ipRiskResult,
                    onIpRiskTest = { forceRefresh -> runIpRiskTest(forceRefresh) },
                    onOpenIpRiskReport = { url -> ipRiskReportUrl = url },
                )
            }

            item {
                PrivacyCard(
                    settings = settings,
                    selectedProfile = selectedProfile,
                    onSave = { isolation ->
                        container.settingsDataSource.update { it.copy(isolation = isolation) }
                        container.eventLogStore.append("privacy_updated")
                        refresh()
                        message("Privasi halaman diperbarui. Buka ulang sesi agar script baru berlaku penuh.")
                    },
                )
            }

            when (val list = state.list) {
                ManagerUiState.Loading -> item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                ManagerUiState.Empty -> item {
                    EmptyState(onAddClicked = viewModel::onAddClicked)
                }
                is ManagerUiState.Error -> item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                            Spacer(Modifier.height(8.dp))
                            Text(list.message)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = viewModel::onRetryLoad) { Text("Coba Lagi") }
                        }
                    }
                }
                is ManagerUiState.Content -> {
                    item {
                        Text("Akun (${list.accounts.size}/50)", style = MaterialTheme.typography.titleMedium)
                    }
                    items(list.accounts, key = { it.slot }) { account ->
                        AccountCard(
                            account = account,
                            onOpen = {
                                if (account.sleeping) {
                                    viewModel.onToggleSleepClicked(account)
                                }
                                if (viewModel.tryOpenAccount(account.slot)) onOpenAccount(account.slot)
                            },
                            onRename = viewModel::onRenameClicked,
                            onDelete = viewModel::onDeleteClicked,
                            onEmail = {
                                emailAccount = account
                                emailInput = container.emailStore.get(account.slot).orEmpty()
                                emailEnabled = account.slot in settings.emailAutofillSlots
                            },
                            onMove = viewModel::onMoveClicked,
                            onToggleSleep = viewModel::onToggleSleepClicked,
                        )
                    }
                }
            }

            item {
                DownloadsCard(
                    downloads = downloads,
                    onOpen = { download -> openDownload(context, download, share = false, ::message) },
                    onShare = { download -> openDownload(context, download, share = true, ::message) },
                    onClear = {
                        container.recentDownloadsStore.clear()
                        refresh()
                    },
                )
            }

            item {
                OperationsCard(
                    settings = settings,
                    appLockEnabled = container.appLockStore.isEnabled(),
                    biometricEnabled = container.appLockStore.isBiometricEnabled(),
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
                    onCheckUpdate = {
                        updateMessage = "Memeriksa build terbaru…"
                        scope.launch {
                            val release = withContext(Dispatchers.IO) { UpdateChecker.fetchLatestBuild() }
                            if (release == null) {
                                updateMessage = "Tidak bisa memeriksa pembaruan. Periksa koneksi lalu coba lagi."
                            } else {
                                updateInfo = release
                                container.settingsDataSource.update {
                                    it.copy(
                                        lastKnownUpdateDigest = release.assetDigest ?: it.lastKnownUpdateDigest,
                                        lastUpdateCheckAt = System.currentTimeMillis(),
                                    )
                                }
                                updateMessage = buildString {
                                    appendLine("Build terbaru: ${release.assetName ?: release.tagName}")
                                    appendLine("Ukuran: ${formatBytes(release.assetSize)}")
                                    appendLine("Diperbarui: ${release.assetUpdatedAt ?: release.publishedAt}")
                                    append("Unduh manual dari GitHub; aplikasi tidak menginstal diam-diam.")
                                }
                                refresh()
                            }
                        }
                    },
                    onSkipUpdate = {
                        val digest = updateInfo?.assetDigest ?: settings.lastKnownUpdateDigest
                        if (digest == null) {
                            message("Belum ada digest build untuk dilewati.")
                        } else {
                            container.settingsDataSource.update { it.copy(skippedUpdateDigest = digest) }
                            refresh()
                            message("Build ini akan dilewati pada notifikasi pembaruan.")
                        }
                    },
                    onOpenRelease = {
                        val url = updateInfo?.htmlUrl
                            ?: "https://github.com/FHAICAL/kharuimuse/releases/tag/build-terbaru"
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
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
                    onSetPin = { pinInput = ""; pinDialogMode = "set" },
                    onDisablePin = { pinInput = ""; pinDialogMode = "disable" },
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
            }

            item { Spacer(Modifier.height(8.dp)) }
        }
    }

    // Dialog akun lama
    when (val dialog = state.dialog) {
        is ManagerDialog.Add -> AlertDialog(
            onDismissRequest = viewModel::onDialogDismiss,
            title = { Text("Tambah Akun — Slot ${dialog.targetSlot}") },
            text = {
                OutlinedTextField(
                    value = dialog.input,
                    onValueChange = viewModel::onDialogInputChange,
                    label = { Text("Nama akun") },
                    placeholder = { Text("mis. Utama / Kerja / Cadangan") },
                    supportingText = { Text("Kosongkan untuk nama default “Akun ${dialog.targetSlot}”") },
                    singleLine = true,
                )
            },
            confirmButton = { TextButton(onClick = viewModel::onDialogConfirm) { Text("Tambah") } },
            dismissButton = { TextButton(onClick = viewModel::onDialogDismiss) { Text("Batal") } },
        )
        is ManagerDialog.Rename -> AlertDialog(
            onDismissRequest = viewModel::onDialogDismiss,
            title = { Text("Ganti Nama") },
            text = {
                OutlinedTextField(
                    value = dialog.input,
                    onValueChange = viewModel::onDialogInputChange,
                    label = { Text("Nama akun") },
                    singleLine = true,
                    isError = dialog.error != null,
                    supportingText = { dialog.error?.let { Text(it) } },
                )
            },
            confirmButton = { TextButton(onClick = viewModel::onDialogConfirm) { Text("Simpan") } },
            dismissButton = { TextButton(onClick = viewModel::onDialogDismiss) { Text("Batal") } },
        )
        is ManagerDialog.Delete -> AlertDialog(
            onDismissRequest = viewModel::onDialogDismiss,
            title = { Text("Hapus Akun?") },
            text = {
                Text(
                    "“${dialog.account.alias}” (slot ${dialog.account.slot}) akan dihapus dari daftar " +
                        "dan data sesinya dibersihkan saat slot dipakai lagi. Lanjut?",
                )
            },
            confirmButton = { TextButton(onClick = viewModel::onDialogConfirm) { Text("Hapus") } },
            dismissButton = { TextButton(onClick = viewModel::onDialogDismiss) { Text("Batal") } },
        )
        null -> Unit
    }

    pendingImport?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text(if (pending.replaceProfileId == null) "Impor profil VPN" else "Impor ulang profil VPN") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Endpoint: ${pending.endpoint}")
                    Text("Isi .conf akan disimpan terenkripsi dan tidak ditampilkan lagi.")
                    OutlinedTextField(importName, { importName = it }, label = { Text("Nama profil") }, singleLine = true)
                    OutlinedTextField(importCountry, { importCountry = it }, label = { Text("Negara") }, singleLine = true)
                    OutlinedTextField(importTimeZone, { importTimeZone = it }, label = { Text("Timezone halaman") }, singleLine = true)
                    OutlinedTextField(importLanguage, { importLanguage = it }, label = { Text("Bahasa halaman") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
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
                    )
                    runCatching { container.vpnProfileStore.add(meta, pending.confText) }
                        .onSuccess {
                            container.settingsDataSource.update { it.copy(selectedProfileId = meta.id) }
                            container.eventLogStore.append("vpn_profile_imported")
                            pendingImport = null
                            refresh()
                            message("Profil VPN tersimpan terenkripsi.")
                            if (settings.vpnDesiredOn) beginConnect(meta)
                        }
                        .onFailure { message(it.message ?: "Profil gagal disimpan.") }
                }) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Batal") } },
        )
    }

    renameProfile?.let { profile ->
        AlertDialog(
            onDismissRequest = { renameProfile = null },
            title = { Text("Ganti nama profil") },
            text = {
                OutlinedTextField(
                    renameProfileInput,
                    { renameProfileInput = it },
                    label = { Text("Nama profil") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    container.vpnProfileStore.updateMeta(
                        profile.copy(name = WgConfParser.sanitizeProfileName(renameProfileInput, profile.name)),
                    )
                    renameProfile = null
                    refresh()
                }) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { renameProfile = null }) { Text("Batal") } },
        )
    }

    deleteProfile?.let { profile ->
        AlertDialog(
            onDismissRequest = { deleteProfile = null },
            title = { Text("Hapus profil VPN?") },
            text = { Text("Profil “${profile.name}” dan config terenkripsinya akan dihapus.") },
            confirmButton = {
                TextButton(onClick = {
                    routeController?.onProfileDeleted(profile.id)
                    container.vpnProfileStore.delete(profile.id)
                    deleteProfile = null
                    refresh()
                    message("Profil VPN dihapus.")
                }) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { deleteProfile = null }) { Text("Batal") } },
        )
    }

    leakText?.let { text ->
        AlertDialog(
            onDismissRequest = { leakText = null },
            title = { Text("Tes kebocoran") },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { leakText = null }) { Text("Tutup") } },
        )
    }

    ipRiskReportUrl?.let { url ->
        IpRiskReportDialog(
            url = url,
            onDismiss = { ipRiskReportUrl = null },
        )
    }

    emailAccount?.let { account ->
        AlertDialog(
            onDismissRequest = { emailAccount = null },
            title = { Text("Email autofill — ${account.alias}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Hanya email yang disimpan terenkripsi. Password tidak pernah disimpan.")
                    OutlinedTextField(
                        emailInput,
                        { emailInput = it },
                        label = { Text("Email login") },
                        singleLine = true,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Aktifkan autofill", Modifier.weight(1f))
                        Switch(emailEnabled, { emailEnabled = it })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val normalized = AccountEmail.normalize(emailInput)
                    if (emailInput.isNotBlank() && normalized == null) {
                        message("Format email tidak valid.")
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
                    }
                }) { Text("Simpan") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        container.emailStore.delete(account.slot)
                        container.settingsDataSource.update {
                            it.copy(emailAutofillSlots = it.emailAutofillSlots - account.slot)
                        }
                        emailAccount = null
                        refresh()
                    }) { Text("Hapus") }
                    TextButton(onClick = { emailAccount = null }) { Text("Batal") }
                }
            },
        )
    }

    diagnosticsText?.let { text ->
        AlertDialog(
            onDismissRequest = { diagnosticsText = null },
            title = { Text("Diagnostik teredaksi") },
            text = {
                Text(
                    text,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Diagnostik KharuiMuse", text))
                    message("Diagnostik disalin.")
                }) { Text("Salin") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        saveDiagnosticsLauncher.launch("kharuimuse-diagnostik.txt")
                    }) { Text("Simpan") }
                    TextButton(onClick = { diagnosticsText = null }) { Text("Tutup") }
                }
            },
        )
    }

    updateMessage?.let { text ->
        AlertDialog(
            onDismissRequest = { updateMessage = null },
            title = { Text("Pembaruan") },
            text = { Text(text) },
            confirmButton = {
                TextButton(onClick = {
                    val url = updateInfo?.htmlUrl
                        ?: "https://github.com/FHAICAL/kharuimuse/releases/tag/build-terbaru"
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    updateMessage = null
                }) { Text("Buka GitHub") }
            },
            dismissButton = { TextButton(onClick = { updateMessage = null }) { Text("Tutup") } },
        )
    }

    pinDialogMode?.let { mode ->
        AlertDialog(
            onDismissRequest = { pinDialogMode = null },
            title = { Text(if (mode == "set") "Atur PIN aplikasi" else "Matikan kunci aplikasi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (mode == "set") {
                            "PIN 4–12 digit. PIN tidak disimpan plaintext."
                        } else {
                            "Masukkan PIN saat ini untuk mematikan kunci."
                        },
                    )
                    OutlinedTextField(
                        pinInput,
                        { pinInput = it.filter(Char::isDigit).take(12) },
                        label = { Text("PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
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
                    pinInput = ""
                    pinDialogMode = null
                    refresh()
                }) { Text(if (mode == "set") "Simpan" else "Matikan") }
            },
            dismissButton = { TextButton(onClick = { pinDialogMode = null }) { Text("Batal") } },
        )
    }

    backupMode?.let { mode ->
        AlertDialog(
            onDismissRequest = { backupMode = null; pendingBackupPayload = null },
            title = { Text(if (mode == "export") "Backup metadata" else "Pulihkan backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (mode == "export") {
                            "Backup terenkripsi passphrase. Isinya metadata akun, pengaturan, email autofill, dan metadata profil. Cookie dan isi .conf tidak ikut."
                        } else {
                            "Restore mengganti metadata akun dan pengaturan. Sesi login WebView tidak disentuh. Profil tanpa config lokal akan dilewati."
                        },
                    )
                    OutlinedTextField(
                        backupPassphrase,
                        { backupPassphrase = it },
                        label = { Text("Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (backupPassphrase.length < 8) {
                        message("Passphrase minimal 8 karakter.")
                        return@TextButton
                    }
                    if (mode == "export") {
                        backupMode = null
                        exportBackupLauncher.launch("kharuimuse-backup.json")
                    } else {
                        val payload = pendingBackupPayload
                        val passphrase = backupPassphrase.toCharArray()
                        backupMode = null
                        pendingBackupPayload = null
                        backupPassphrase = ""
                        if (payload == null) {
                            message("File backup belum dipilih.")
                        } else {
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.IO) {
                                        container.backupManager.restoreEncrypted(payload, passphrase)
                                    }
                                    viewModel.refreshAccounts()
                                    refresh()
                                    message(result)
                                } catch (e: Exception) {
                                    message(e.message ?: "Backup gagal dipulihkan.")
                                } finally {
                                    passphrase.fill('\u0000')
                                }
                            }
                        }
                    }
                }) { Text(if (mode == "export") "Pilih file" else "Pulihkan") }
            },
            dismissButton = {
                TextButton(onClick = { backupMode = null; pendingBackupPayload = null }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun RouteCard(
    routeStatus: RouteStatus,
    routeMessage: String,
    profileName: String?,
    ipBefore: String?,
    ipNow: String?,
    profiles: List<VpnProfileMeta>,
    selectedProfileId: String?,
    onToggle: (Boolean) -> Unit,
    onImport: () -> Unit,
    onSelectProfile: (VpnProfileMeta) -> Unit,
    onRenameProfile: (VpnProfileMeta) -> Unit,
    onReimportProfile: (VpnProfileMeta) -> Unit,
    onDeleteProfile: (VpnProfileMeta) -> Unit,
    onRetry: () -> Unit,
    onLeakTest: () -> Unit,
    ipRiskLoading: Boolean,
    ipRiskResult: IpRiskTestResult?,
    onIpRiskTest: (Boolean) -> Unit,
    onOpenIpRiskReport: (String) -> Unit,
) {
    val desiredOn = routeStatus != RouteStatus.DIRECT
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Jalur Internet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when (routeStatus) {
                            RouteStatus.DIRECT -> "Langsung — IP asli"
                            RouteStatus.CONNECTING -> "Menyambung — trafik diblokir"
                            RouteStatus.CONNECTED -> "Terhubung via VPN"
                            RouteStatus.FAILED -> "Gagal — trafik diblokir"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = desiredOn, onCheckedChange = onToggle)
            }
            Text(routeMessage, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Profil: ${profileName ?: "belum ada"} • IP: ${ipBefore ?: "?"} → ${ipNow ?: "?"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Satu VPN global untuk semua akun. Layanan cek IP melihat IP yang dipakai, bukan akun Muse.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f)) { Text("Impor .conf", maxLines = 1) }
                OutlinedButton(onClick = onLeakTest, modifier = Modifier.weight(1f)) { Text("Tes kebocoran", maxLines = 1) }
                if (routeStatus == RouteStatus.FAILED) {
                    Button(onClick = onRetry, modifier = Modifier.weight(1f)) { Text("Coba lagi", maxLines = 1) }
                }
            }
            Button(
                onClick = { onIpRiskTest(false) },
                enabled = !ipRiskLoading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (ipRiskLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.height(18.dp).width(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Menguji IP Risk…", maxLines = 1)
                } else {
                    Text("Tes IP Risk", maxLines = 1)
                }
            }
            Text(
                "Saat ditekan, IP publik yang sedang dipakai aplikasi dikirim ke iprisk.top " +
                    "untuk dinilai. Tes tidak berjalan otomatis.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (val result = ipRiskResult) {
                is IpRiskTestResult.Success -> IpRiskResultContent(
                    result = result,
                    loading = ipRiskLoading,
                    onRefresh = { onIpRiskTest(true) },
                    onOpenReport = { onOpenIpRiskReport(result.report.reportUrl) },
                )
                is IpRiskTestResult.Failure -> Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        result.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onIpRiskTest(true) },
                            enabled = !ipRiskLoading,
                            modifier = Modifier.weight(1f),
                        ) { Text("Coba lagi", maxLines = 1) }
                        if (result.reportUrl != null) {
                            OutlinedButton(
                                onClick = { onOpenIpRiskReport(result.reportUrl) },
                                modifier = Modifier.weight(1f),
                            ) { Text("Laporan lengkap", maxLines = 1) }
                        }
                    }
                }
                null -> Unit
            }
            profiles.forEach { profile ->
                var menu by remember(profile.id) { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            (if (profile.id == selectedProfileId) "● " else "○ ") + profile.name,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "${profile.country} • ${profile.endpoint} • ${profile.timeZone} • ${profile.language}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box {
                        TextButton(onClick = { menu = true }) { Text("Kelola") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Pilih profil") }, onClick = {
                                menu = false; onSelectProfile(profile)
                            })
                            DropdownMenuItem(text = { Text("Ganti nama") }, onClick = {
                                menu = false; onRenameProfile(profile)
                            })
                            DropdownMenuItem(text = { Text("Impor ulang .conf") }, onClick = {
                                menu = false; onReimportProfile(profile)
                            })
                            DropdownMenuItem(text = { Text("Hapus profil") }, onClick = {
                                menu = false; onDeleteProfile(profile)
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IpRiskResultContent(
    result: IpRiskTestResult.Success,
    loading: Boolean,
    onRefresh: () -> Unit,
    onOpenReport: () -> Unit,
) {
    val report = result.report
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        report.score.toString(),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "/100",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(report.healthLabel, style = MaterialTheme.typography.titleMedium)
                    report.verdict?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        "${result.routeLabel} • ${report.ip}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (result.fromCache) {
                        Text(
                            if (result.refreshTooSoon) {
                                "Hasil cache; refresh dibatasi 60 detik agar tidak membebani IPRisk."
                            } else {
                                "Hasil cache terakhir untuk IP ini."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            IpRiskField("Tipe IP", report.ipType)
            IpRiskField(
                "Lokasi",
                listOfNotNull(report.city, report.country)
                    .distinct()
                    .joinToString(", ")
                    .ifBlank { null },
            )
            IpRiskField("ISP", report.isp)
            IpRiskField("ASN", report.asn)
            IpRiskField("Proxy/VPN", report.proxyVpn)
            IpRiskField("Tipe proxy", report.proxyType)
            IpRiskField("Datacenter", report.datacenter)
            IpRiskField(
                "Sinyal perhatian",
                report.needsAttentionCount?.toString(),
            )
            IpRiskField(
                "Pemeriksaan lolos",
                report.passedChecksCount?.toString(),
            )
            IpRiskField(
                "Cakupan sumber",
                report.coverageSources?.let { "$it sumber" },
            )
            IpRiskField("Snapshot IPRisk", report.checkedAtText)

            if (report.attentionSignals.isNotEmpty()) {
                Text("Perlu perhatian", style = MaterialTheme.typography.titleSmall)
                report.attentionSignals.forEach { signal ->
                    Text("• $signal", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (report.isStale()) {
                Text(
                    "Peringatan: snapshot IPRisk sudah lebih dari 24 jam. " +
                        "Skor dapat berubah setelah laporan diperbarui.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                "Skor lebih tinggi berarti lebih sedikit sinyal risiko menurut IPRisk, " +
                    "bukan jaminan diterima Muse atau layanan lain. IP VPN/datacenter " +
                    "wajar mendapat skor lebih rendah.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpenReport,
                    modifier = Modifier.weight(1f),
                ) { Text("Laporan lengkap", maxLines = 1) }
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !loading,
                    modifier = Modifier.weight(1f),
                ) { Text("Refresh", maxLines = 1) }
            }
        }
    }
}

@Composable
private fun IpRiskField(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            label,
            modifier = Modifier.weight(0.42f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            modifier = Modifier.weight(0.58f),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun IpRiskReportDialog(url: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Card(
            Modifier.fillMaxWidth().padding(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Laporan IPRisk", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Dibuka di dalam KharuiMuse berdasarkan IP hasil tes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("Tutup") }
                }
                Box(Modifier.fillMaxWidth().height(560.dp)) {
                    AndroidView(
                        factory = { context ->
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean {
                                        val target = request?.url ?: return true
                                        return !(target.scheme == "https" && target.host == "iprisk.top")
                                    }
                                }
                                loadUrl(url)
                            }
                        },
                        update = { webView ->
                            if (webView.url != url) webView.loadUrl(url)
                        },
                        onRelease = { webView ->
                            webView.stopLoading()
                            webView.destroy()
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PrivacyCard(
    settings: id.kharui.musemulti.data.local.AppSettings,
    selectedProfile: VpnProfileMeta?,
    onSave: (id.kharui.musemulti.domain.model.IsolationSettings) -> Unit,
) {
    var timeZoneMode by remember(settings.isolation) { mutableStateOf(settings.isolation.timeZoneMode) }
    var languageMode by remember(settings.isolation) { mutableStateOf(settings.isolation.languageMode) }
    var customTimeZone by remember(settings.isolation) { mutableStateOf(settings.isolation.customTimeZone) }
    var customLanguage by remember(settings.isolation) { mutableStateOf(settings.isolation.customLanguage) }
    val effective = PrivacyIsolation.effective(
        settings.isolation,
        selectedProfile?.timeZone,
        selectedProfile?.language,
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Privasi halaman", style = MaterialTheme.typography.titleMedium)
            Text(
                "Efektif: timezone ${effective.timeZone ?: "sistem"} • bahasa ${effective.language ?: "sistem"} • GPS/WebRTC diblokir",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ModeRow("Timezone", timeZoneMode) { timeZoneMode = it }
            if (timeZoneMode == IsolationMode.CUSTOM) {
                OutlinedTextField(
                    customTimeZone,
                    { customTimeZone = it },
                    label = { Text("Timezone custom") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ModeRow("Bahasa", languageMode) { languageMode = it }
            if (languageMode == IsolationMode.CUSTOM) {
                OutlinedTextField(
                    customLanguage,
                    { customLanguage = it },
                    label = { Text("Bahasa custom") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Button(onClick = {
                onSave(
                    settings.isolation.copy(
                        timeZoneMode = timeZoneMode,
                        customTimeZone = PrivacyIsolation.sanitizeTimeZone(customTimeZone, "Asia/Singapore"),
                        languageMode = languageMode,
                        customLanguage = PrivacyIsolation.sanitizeLanguage(customLanguage, "en-SG"),
                    ),
                )
            }) { Text("Simpan privasi") }
        }
    }
}

@Composable
private fun ModeRow(label: String, mode: IsolationMode, onChange: (IsolationMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IsolationMode.entries.forEach { entry ->
                val buttonModifier = Modifier.weight(1f).height(48.dp)
                if (entry == mode) {
                    Button(
                        onClick = { onChange(entry) },
                        modifier = buttonModifier,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    ) { Text(entry.name, maxLines = 1) }
                } else {
                    OutlinedButton(
                        onClick = { onChange(entry) },
                        modifier = buttonModifier,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    ) { Text(entry.name, maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun DownloadsCard(
    downloads: List<RecentDownloadsStore.RecentDownload>,
    onOpen: (RecentDownloadsStore.RecentDownload) -> Unit,
    onShare: (RecentDownloadsStore.RecentDownload) -> Unit,
    onClear: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Unduhan terakhir", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (downloads.isNotEmpty()) TextButton(onClick = onClear) { Text("Bersihkan") }
            }
            if (downloads.isEmpty()) {
                Text("Belum ada unduhan.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            downloads.take(10).forEach { download ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(download.fileName, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${download.location} • slot ${download.slot}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onOpen(download) }) { Text("Buka") }
                    TextButton(onClick = { onShare(download) }) { Text("Bagikan") }
                }
            }
        }
    }
}

@Composable
private fun OperationsCard(
    settings: id.kharui.musemulti.data.local.AppSettings,
    appLockEnabled: Boolean,
    biometricEnabled: Boolean,
    onVpnNotifications: (Boolean) -> Unit,
    onUpdateAutoCheck: (Boolean) -> Unit,
    onUpdateNotifications: (Boolean) -> Unit,
    onCheckUpdate: () -> Unit,
    onSkipUpdate: () -> Unit,
    onOpenRelease: () -> Unit,
    onDiagnostics: () -> Unit,
    onSetPin: () -> Unit,
    onDisablePin: () -> Unit,
    onBiometric: (Boolean) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Pengaturan & keamanan", style = MaterialTheme.typography.titleMedium)
            SettingSwitch("Notifikasi event VPN", settings.vpnNotifications, onVpnNotifications)
            SettingSwitch("Cek pembaruan otomatis", settings.updateAutoCheck, onUpdateAutoCheck)
            SettingSwitch("Notifikasi pembaruan", settings.updateNotifications, onUpdateNotifications)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCheckUpdate, modifier = Modifier.weight(1f)) { Text("Cek update", maxLines = 1) }
                OutlinedButton(onClick = onSkipUpdate, modifier = Modifier.weight(1f)) { Text("Lewati build", maxLines = 1) }
                OutlinedButton(onClick = onOpenRelease, modifier = Modifier.weight(1f)) { Text("GitHub", maxLines = 1) }
            }
            OutlinedButton(onClick = onDiagnostics) { Text("Diagnostik teredaksi") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSetPin, modifier = Modifier.weight(1f)) {
                    Text(if (appLockEnabled) "Ganti PIN" else "Atur PIN")
                }
                if (appLockEnabled) OutlinedButton(onClick = onDisablePin, modifier = Modifier.weight(1f)) { Text("Matikan kunci", maxLines = 1) }
            }
            SettingSwitch("Buka kunci dengan biometrik", biometricEnabled, onBiometric)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onExportBackup, modifier = Modifier.weight(1f)) { Text("Backup", maxLines = 1) }
                OutlinedButton(onClick = onImportBackup, modifier = Modifier.weight(1f)) { Text("Pulihkan", maxLines = 1) }
            }
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun readUriText(context: Context, uri: Uri): String {
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw IllegalStateException("File tidak bisa dibuka.")
    require(bytes.size <= 2 * 1024 * 1024) { "File terlalu besar." }
    return bytes.toString(Charsets.UTF_8)
}

private fun writeUriText(context: Context, uri: Uri, text: String) {
    context.contentResolver.openOutputStream(uri, "wt")?.use {
        it.write(text.toByteArray(Charsets.UTF_8))
    } ?: throw IllegalStateException("File tujuan tidak bisa dibuka.")
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
}

private fun openDownload(
    context: Context,
    download: RecentDownloadsStore.RecentDownload,
    share: Boolean,
    message: (String) -> Unit,
) {
    val uri = download.uri?.let { Uri.parse(it) }
    if (uri == null) {
        message("File tidak lagi dapat dibuka dari riwayat.")
        return
    }
    val intent = if (share) {
        Intent(Intent.ACTION_SEND).apply {
            type = download.mime ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, download.mime ?: "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    runCatching {
        context.startActivity(
            if (share) Intent.createChooser(intent, "Bagikan file") else intent,
        )
    }.onFailure { message("Tidak ada aplikasi untuk membuka file ini.") }
}

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "tidak diketahui"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format("%.1f KB", bytes / 1024.0)
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}
