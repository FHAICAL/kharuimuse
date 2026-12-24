package id.kharui.musemulti.data.drive

import android.content.Intent
import id.kharui.musemulti.data.local.EventLogStore
import id.kharui.musemulti.data.local.SettingsDataSource
import id.kharui.musemulti.data.local.VpnProfileStore
import id.kharui.musemulti.data.route.RouteController
import id.kharui.musemulti.domain.model.VpnProfileSource
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Hasil satu kali sinkronisasi Drive, siap ditampilkan UI. */
sealed interface DriveSyncRunResult {
    data class Success(
        val summary: String,
        val warnings: List<String>,
        /** Reconnect profil aktif masih berjalan; hasil akhir via callback. */
        val activeReconnectPending: Boolean,
    ) : DriveSyncRunResult

    /** Folder bernama persis "KharuiMuse VPN" belum ada di Drive akun ini. */
    data object FolderNotFound : DriveSyncRunResult

    /** Lebih dari satu folder bernama sama; pengguna harus memilih. */
    data class NeedsFolderChoice(val folders: List<DriveFolderMeta>) : DriveSyncRunResult

    data class Failure(
        val message: String,
        val authExpired: Boolean = false,
    ) : DriveSyncRunResult
}

/**
 * Orkestrasi sinkronisasi profil VPN dari folder "KharuiMuse VPN" di Drive
 * akun Google yang terhubung.
 *
 * Setiap pengguna memakai akun/foldernya sendiri: aplikasi mencari folder
 * bernama persis itu, menyimpan folder ID terpilih secara lokal, dan
 * mengikat profil hasil sinkronisasi ke binding akun+folder. Profil manual
 * dan profil Drive binding lain tidak pernah disentuh.
 *
 * Panggil [sync] dari thread latar. Isi .conf hanya berpindah dari Drive ke
 * vault terenkripsi; tidak ditampilkan, dilog, atau masuk diagnostik/backup.
 */
class DriveSyncManager(
    private val settings: SettingsDataSource,
    private val profiles: VpnProfileStore,
    private val events: EventLogStore,
    private val routeController: RouteController?,
) {

    /**
     * Jalankan sinkronisasi dengan [accessToken] yang masih berlaku.
     *
     * [chosenFolderId] diisi setelah pengguna memilih di antara beberapa
     * folder bernama sama. [onVpnConsent] dipanggil bila reconnect profil
     * aktif membutuhkan consent VPN Android (hanya UI foreground yang bisa
     * meluncurkannya). [onActiveReconnectResult] melaporkan hasil akhir
     * reconnect/rollback profil aktif (true = config baru terbukti).
     * [waitForReconnect] untuk worker background: tunggu hasil reconnect
     * sebelum kembali.
     */
    fun sync(
        accessToken: String,
        chosenFolderId: String? = null,
        onVpnConsent: ((Intent) -> Unit)? = null,
        onActiveReconnectResult: ((Boolean) -> Unit)? = null,
        waitForReconnect: Boolean = false,
    ): DriveSyncRunResult {
        val api = DriveApiClient(accessToken)
        return try {
            syncInternal(api, chosenFolderId, onVpnConsent, onActiveReconnectResult, waitForReconnect)
        } catch (e: DriveSyncException) {
            if (e.kind == DriveErrorKind.AUTH_EXPIRED) {
                settings.update { it.copy(driveNeedsReconnect = true) }
            }
            DriveSyncRunResult.Failure(
                message = e.message ?: "Sinkronisasi Google Drive gagal.",
                authExpired = e.kind == DriveErrorKind.AUTH_EXPIRED,
            )
        } catch (e: Exception) {
            DriveSyncRunResult.Failure(
                e.message ?: "Sinkronisasi Google Drive gagal. Profil lokal tidak diubah.",
            )
        }
    }

    private fun syncInternal(
        api: DriveApiClient,
        chosenFolderId: String?,
        onVpnConsent: ((Intent) -> Unit)?,
        onActiveReconnectResult: ((Boolean) -> Unit)?,
        waitForReconnect: Boolean,
    ): DriveSyncRunResult {
        val accountEmail = api.fetchAccountEmail()
            ?: return DriveSyncRunResult.Failure(
                "Tidak bisa membaca akun Google yang terhubung. Hubungkan ulang lalu coba lagi.",
            )

        val current = settings.load()
        val savedFolderId = chosenFolderId
            ?: current.driveFolderId?.takeIf {
                current.driveAccountEmail.equals(accountEmail, ignoreCase = true)
            }

        val folder = resolveFolder(api, savedFolderId)
            ?: return if (lastSelection is DriveFolderSelection.Multiple) {
                DriveSyncRunResult.NeedsFolderChoice(
                    (lastSelection as DriveFolderSelection.Multiple).folders,
                )
            } else {
                DriveSyncRunResult.FolderNotFound
            }

        validateDriveFolder(folder)?.let { error ->
            return DriveSyncRunResult.Failure(error)
        }

        val warnings = mutableListOf<String>()
        if (folder.shared) {
            warnings += "Folder “${DriveSyncConfig.FOLDER_NAME}” dibagikan ke orang lain. " +
                "File .conf berisi private key; jangan bagikan folder ini."
        }
        if (folder.ownerEmails.isNotEmpty() &&
            folder.ownerEmails.none { it.equals(accountEmail, ignoreCase = true) }
        ) {
            warnings += "Folder ini dimiliki akun lain (${folder.ownerEmails.first()}). " +
                "Pastikan kamu memang mempercayai isi folder tersebut."
        }

        val bindingId = driveBindingId(accountEmail, folder.id)
        val remoteFiles = api.listFolderFiles(folder.id)
        val localProfiles = profiles.list()

        // Unduh sidecar (kecil) dan .conf yang baru/berubah saja.
        val sidecars = mutableMapOf<String, DriveSidecar>()
        for (file in remoteFiles.filter { it.isSidecar && !it.trashed }) {
            if ((file.sizeBytes ?: 0L) > DriveSyncConfig.MAX_SIDECAR_BYTES) continue
            val text = runCatching {
                api.downloadText(file.id, DriveSyncConfig.MAX_SIDECAR_BYTES)
            }.getOrNull() ?: continue
            parseDriveSidecar(text)?.let { sidecars[file.baseName] = it }
        }

        val localDriveByFileId = localProfiles
            .filter {
                it.source == VpnProfileSource.DRIVE && it.driveFileId != null &&
                    it.driveBindingId == bindingId
            }
            .associateBy { it.driveFileId!! }
        val downloadedConfs = mutableMapOf<String, String>()
        for (file in remoteFiles.filter { it.isConf && !it.trashed }) {
            val existing = localDriveByFileId[file.id]
            if (!driveConfNeedsDownload(existing, file)) continue
            if ((file.sizeBytes ?: 0L) > DriveSyncConfig.MAX_CONF_BYTES) continue
            runCatching { api.downloadText(file.id, DriveSyncConfig.MAX_CONF_BYTES) }
                .getOrNull()?.let { downloadedConfs[file.id] = it }
        }

        val outcome = reconcileDriveProfiles(
            local = localProfiles,
            remote = remoteFiles,
            downloadedConfs = downloadedConfs,
            sidecars = sidecars,
            selectedProfileId = current.selectedProfileId,
            vpnDesiredOn = current.vpnDesiredOn,
            bindingId = bindingId,
            now = System.currentTimeMillis(),
            newId = { UUID.randomUUID().toString() },
        )

        var reconnectPending = false
        val reconnectLatch = if (waitForReconnect) CountDownLatch(1) else null
        var reconnectResult: Boolean? = null

        for (action in outcome.actions) {
            when (action) {
                is DriveSyncAction.Add -> profiles.add(action.meta, action.confText)
                is DriveSyncAction.Update -> {
                    val confText = action.confText
                    val isActiveUpdate = confText != null &&
                        outcome.activeConfUpdated?.id == action.meta.id
                    if (confText == null) {
                        profiles.updateMeta(action.meta)
                    } else if (isActiveUpdate && routeController != null) {
                        // Profil aktif berubah: simpan config baru terenkripsi,
                        // reconnect + buktikan IP berubah, rollback config
                        // sebelumnya (di memori) bila gagal.
                        val previousMeta = localProfiles.first { it.id == action.meta.id }
                        val previousConf = runCatching {
                            profiles.readConf(action.meta.id)
                        }.getOrNull()
                        profiles.add(action.meta, confText)
                        if (previousConf != null) {
                            reconnectPending = true
                            val consent = routeController.applyUpdatedActiveProfile(
                                profile = action.meta,
                                previousConf = previousConf,
                                previousMeta = previousMeta,
                            ) { success ->
                                reconnectResult = success
                                reconnectLatch?.countDown()
                                onActiveReconnectResult?.invoke(success)
                            }
                            if (consent != null) {
                                if (onVpnConsent != null) {
                                    onVpnConsent(consent)
                                } else {
                                    warnings += "Reconnect profil aktif menunggu izin VPN " +
                                        "Android. Buka KharuiMuse untuk menyelesaikannya; " +
                                        "trafik tetap diblokir (fail-closed)."
                                }
                            }
                        }
                    } else {
                        profiles.add(action.meta, confText)
                    }
                }
                is DriveSyncAction.Delete -> {
                    // Profil aktif dihapus: hentikan tunnel dan pertahankan
                    // fail-closed; jangan diam-diam kembali ke IP asli.
                    routeController?.onProfileDeleted(action.meta.id)
                    profiles.delete(action.meta.id)
                }
            }
        }

        if (outcome.activeDeleted) {
            warnings += "Profil VPN aktif dihapus dari Google Drive. Tunnel dihentikan " +
                "dan trafik diblokir (fail-closed). Pilih profil lain atau matikan VPN."
        }

        val summary = outcome.summaryText()
        settings.update {
            it.copy(
                driveAccountEmail = accountEmail,
                driveFolderId = folder.id,
                driveBindingId = bindingId,
                driveLastSyncAt = System.currentTimeMillis(),
                driveLastSyncSummary = summary,
                driveNeedsReconnect = false,
            )
        }
        events.append("drive_sync")

        if (reconnectLatch != null && reconnectPending) {
            reconnectLatch.await(RECONNECT_WAIT_SECONDS, TimeUnit.SECONDS)
            if (reconnectResult == false) {
                warnings += "Config baru profil aktif gagal terbukti; config sebelumnya " +
                    "dipulihkan dan disambungkan ulang."
            }
        }

        return DriveSyncRunResult.Success(
            summary = summary,
            warnings = warnings,
            activeReconnectPending = reconnectPending && reconnectResult == null,
        )
    }

    @Volatile
    private var lastSelection: DriveFolderSelection? = null

    /**
     * Tentukan folder yang dipakai: folder tersimpan yang masih valid, atau
     * hasil pencarian nama persis. Mengembalikan null bila tidak ada folder
     * atau pengguna harus memilih (lihat [lastSelection]).
     */
    private fun resolveFolder(api: DriveApiClient, savedFolderId: String?): DriveFolderMeta? {
        if (savedFolderId != null) {
            val saved = try {
                api.fetchFolder(savedFolderId)
            } catch (e: DriveSyncException) {
                if (e.kind == DriveErrorKind.FOLDER_MISSING) {
                    null // folder tersimpan hilang; cari lagi berdasarkan nama
                } else {
                    throw e
                }
            }
            if (saved != null && !saved.trashed &&
                saved.name == DriveSyncConfig.FOLDER_NAME
            ) {
                lastSelection = DriveFolderSelection.One(saved)
                return saved
            }
        }
        val selection = selectDriveFolder(api.searchFolders(), savedFolderId)
        lastSelection = selection
        return (selection as? DriveFolderSelection.One)?.folder
    }

    private companion object {
        const val RECONNECT_WAIT_SECONDS = 90L
    }
}
