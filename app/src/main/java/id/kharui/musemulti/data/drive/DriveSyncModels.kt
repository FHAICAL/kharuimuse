package id.kharui.musemulti.data.drive

import id.kharui.musemulti.data.route.WgConfParser
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.domain.model.VpnProfileSource
import id.kharui.musemulti.presentation.session.PrivacyIsolation
import org.json.JSONObject

/**
 * Model + rekonsiliasi sinkronisasi profil VPN dari Google Drive.
 *
 * Folder sumber adalah folder privat milik pengguna; pengguna menambah/
 * menghapus server dengan mengubah isi folder: satu file `.conf` per server,
 * sidecar JSON opsional dengan basename sama
 * (`{"name":..,"country":..,"timeZone":..,"language":..}`).
 * File lain (README, dsb.) diabaikan.
 *
 * Modul ini murni (tanpa Android/network) agar rekonsiliasi bisa diuji di
 * JVM: pemanggil mengunduh daftar file + isi yang berubah, lalu menerapkan
 * [DriveSyncOutcome]. Isi .conf tidak pernah masuk pesan/log di sini.
 */
object DriveSyncConfig {
    /**
     * Nama folder yang dicari di Drive akun Google masing-masing pengguna.
     * Tidak ada folder/akun bawaan: setiap pengguna menghubungkan akunnya
     * sendiri dan aplikasi mencari folder bernama persis ini di Drive-nya.
     */
    const val FOLDER_NAME = "KharuiMuse VPN"
    const val SCOPE = "https://www.googleapis.com/auth/drive.readonly"

    /** Batas ukuran file .conf yang diterima (config WireGuard jauh lebih kecil). */
    const val MAX_CONF_BYTES = 256 * 1024
    const val MAX_SIDECAR_BYTES = 64 * 1024
}

/** Metadata satu file di folder Drive (tanpa isi). */
data class DriveRemoteFile(
    val id: String,
    val name: String,
    val mimeType: String?,
    val modifiedTime: String?,
    val md5Checksum: String?,
    val sizeBytes: Long?,
    val trashed: Boolean,
) {
    val isConf: Boolean get() = name.lowercase().endsWith(".conf")
    val isSidecar: Boolean get() = name.lowercase().endsWith(".json")

    /** Nama file tanpa ekstensi, huruf kecil, untuk memasangkan sidecar. */
    val baseName: String
        get() = name.substringBeforeLast('.', name).trim().lowercase()
}

/** Metadata folder Drive untuk validasi sebelum sinkronisasi. */
data class DriveFolderMeta(
    val id: String,
    val name: String?,
    val trashed: Boolean,
    val shared: Boolean,
    val ownerEmails: List<String>,
    val modifiedTime: String? = null,
)

/** Isi sidecar JSON opsional di samping file .conf. */
data class DriveSidecar(
    val name: String? = null,
    val country: String? = null,
    val timeZone: String? = null,
    val language: String? = null,
)

/** Satu tindakan rekonsiliasi yang harus diterapkan pemanggil. */
sealed interface DriveSyncAction {
    data class Add(val meta: VpnProfileMeta, val confText: String) : DriveSyncAction

    /**
     * Perbarui profil Drive yang sudah ada. [confText] `null` berarti hanya
     * metadata (mis. sidecar berubah); config tersimpan tidak disentuh.
     * [reportAsUpdate] false untuk refresh penanda modifiedTime/md5 saja.
     */
    data class Update(
        val meta: VpnProfileMeta,
        val confText: String?,
        val reportAsUpdate: Boolean = true,
    ) : DriveSyncAction

    data class Delete(val meta: VpnProfileMeta) : DriveSyncAction
}

data class DriveSyncOutcome(
    val actions: List<DriveSyncAction>,
    val added: Int,
    val updated: Int,
    val deleted: Int,
    val unchanged: Int,
    /** Nama file .conf yang ditolak (invalid/terlalu besar/gagal unduh). */
    val invalidNames: List<String>,
    /** Profil terpilih+diinginkan yang config-nya berubah: perlu reconnect. */
    val activeConfUpdated: VpnProfileMeta?,
    /** Profil terpilih dihapus dari Drive. */
    val activeDeleted: Boolean,
) {
    fun summaryText(): String = buildString {
        append("Sinkron selesai: $added ditambah, $updated diperbarui, ")
        append("$deleted dihapus, $unchanged tidak berubah.")
        if (invalidNames.isNotEmpty()) {
            append(" Ditolak: ${invalidNames.joinToString(", ")}.")
        }
    }
}

/**
 * Validasi folder sebelum sinkronisasi. Mengembalikan pesan error siap
 * tampil, atau `null` bila folder boleh dipakai. Folder yang dibagikan
 * (shared) atau dimiliki akun lain bukan error di sini; pemanggil
 * menampilkannya sebagai peringatan karena .conf berisi private key.
 */
fun validateDriveFolder(meta: DriveFolderMeta): String? = when {
    meta.trashed ->
        "Folder “${DriveSyncConfig.FOLDER_NAME}” ada di sampah Google Drive. " +
            "Pulihkan folder itu dulu; profil lokal tidak diubah."
    meta.name != null && meta.name != DriveSyncConfig.FOLDER_NAME ->
        "Nama folder Drive berubah menjadi “${meta.name}”, bukan " +
            "“${DriveSyncConfig.FOLDER_NAME}”. Sinkronisasi dibatalkan agar tidak salah folder."
    else -> null
}

/** Hasil pemilihan folder "KharuiMuse VPN" di Drive akun terhubung. */
sealed interface DriveFolderSelection {
    /** Tidak ada folder bernama persis itu; pengguna perlu membuatnya. */
    data object None : DriveFolderSelection

    /** Tepat satu folder (atau folder tersimpan masih ada di hasil cari). */
    data class One(val folder: DriveFolderMeta) : DriveFolderSelection

    /** Lebih dari satu folder bernama sama; pengguna harus memilih. */
    data class Multiple(val folders: List<DriveFolderMeta>) : DriveFolderSelection
}

/**
 * Pilih folder dari hasil pencarian nama persis. Folder tersimpan yang
 * masih muncul di hasil pencarian selalu menang agar tidak berpindah
 * folder diam-diam.
 */
fun selectDriveFolder(
    candidates: List<DriveFolderMeta>,
    savedFolderId: String?,
): DriveFolderSelection {
    val usable = candidates.filter { !it.trashed && it.name == DriveSyncConfig.FOLDER_NAME }
    val saved = usable.firstOrNull { it.id == savedFolderId }
    return when {
        saved != null -> DriveFolderSelection.One(saved)
        usable.isEmpty() -> DriveFolderSelection.None
        usable.size == 1 -> DriveFolderSelection.One(usable.single())
        else -> DriveFolderSelection.Multiple(usable)
    }
}

/** Binding akun+folder yang mengikat profil Drive ke sumbernya. */
fun driveBindingId(accountEmail: String, folderId: String): String =
    "${accountEmail.lowercase()}|$folderId"

/** Parse metadata folder dari respons Drive API `files.get`. */
fun parseDriveFolder(json: String): DriveFolderMeta {
    val obj = JSONObject(json)
    val owners = mutableListOf<String>()
    val ownerArray = obj.optJSONArray("owners")
    if (ownerArray != null) {
        for (i in 0 until ownerArray.length()) {
            ownerArray.optJSONObject(i)?.optString("emailAddress")
                ?.takeIf { it.isNotBlank() }?.let { owners += it }
        }
    }
    return DriveFolderMeta(
        id = obj.optString("id"),
        name = obj.optString("name").ifBlank { null },
        trashed = obj.optBoolean("trashed", false),
        shared = obj.optBoolean("shared", false),
        ownerEmails = owners,
        modifiedTime = obj.optString("modifiedTime").ifBlank { null },
    )
}

/** Parse satu halaman respons Drive API `files.list`. */
fun parseDriveFileList(json: String): Pair<List<DriveRemoteFile>, String?> {
    val obj = JSONObject(json)
    val files = mutableListOf<DriveRemoteFile>()
    val array = obj.optJSONArray("files")
    if (array != null) {
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val id = item.optString("id")
            val name = item.optString("name")
            if (id.isBlank() || name.isBlank()) continue
            files += DriveRemoteFile(
                id = id,
                name = name,
                mimeType = item.optString("mimeType").ifBlank { null },
                modifiedTime = item.optString("modifiedTime").ifBlank { null },
                md5Checksum = item.optString("md5Checksum").ifBlank { null },
                sizeBytes = if (item.has("size") && !item.isNull("size")) {
                    item.optString("size").toLongOrNull()
                } else {
                    null
                },
                trashed = item.optBoolean("trashed", false),
            )
        }
    }
    return files to obj.optString("nextPageToken").ifBlank { null }
}

/** Parse halaman hasil pencarian folder dari Drive API `files.list`. */
fun parseDriveFolderList(json: String): List<DriveFolderMeta> {
    val array = JSONObject(json).optJSONArray("files") ?: return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("id").isBlank()) continue
            add(parseDriveFolder(item.toString()))
        }
    }
}

/** Email akun dari respons Drive API `about.get`, bila tersedia. */
fun parseDriveAccountEmail(json: String): String? =
    JSONObject(json).optJSONObject("user")?.optString("emailAddress")
        ?.takeIf { it.isNotBlank() }

/** Parse sidecar JSON; `null` bila JSON tidak valid. Field kosong = tidak ada. */
fun parseDriveSidecar(json: String): DriveSidecar? = runCatching {
    val obj = JSONObject(json)
    DriveSidecar(
        name = obj.optString("name").trim().ifBlank { null },
        country = obj.optString("country").trim().ifBlank { null },
        timeZone = obj.optString("timeZone").trim().ifBlank { null },
        language = obj.optString("language").trim().ifBlank { null },
    )
}.getOrNull()

/**
 * Apakah isi .conf [remote] perlu diunduh: profil baru, md5 berubah, atau
 * (tanpa md5) modifiedTime berubah.
 */
fun driveConfNeedsDownload(local: VpnProfileMeta?, remote: DriveRemoteFile): Boolean {
    if (local == null) return true
    if (remote.md5Checksum != null) return remote.md5Checksum != local.driveMd5Checksum
    return remote.modifiedTime != local.driveModifiedTime
}

/**
 * Rekonsiliasi profil lokal vs isi folder Drive.
 *
 * Aturan:
 * - Profil MANUAL tidak pernah disentuh, apa pun isi folder.
 * - .conf baru yang valid full-tunnel ditambah; yang berubah diperbarui
 *   setelah validasi; yang hilang/trashed dihapus (hanya profil DRIVE).
 * - .conf invalid/terlalu besar/gagal unduh ditolak TANPA menghapus atau
 *   mengubah profil lama yang valid, dan penanda md5/modified tidak
 *   diperbarui agar dicoba lagi pada sinkronisasi berikutnya.
 * - [downloadedConfs] berisi teks .conf yang baru/berubah (fileId -> teks);
 *   file yang perlu diunduh tetapi tidak ada di map dianggap gagal unduh.
 */
fun reconcileDriveProfiles(
    local: List<VpnProfileMeta>,
    remote: List<DriveRemoteFile>,
    downloadedConfs: Map<String, String>,
    sidecars: Map<String, DriveSidecar>,
    selectedProfileId: String?,
    vpnDesiredOn: Boolean,
    bindingId: String,
    now: Long,
    newId: () -> String,
): DriveSyncOutcome {
    val remoteConfs = remote.filter { it.isConf && !it.trashed }
    // Hanya profil DRIVE dari binding akun+folder aktif yang direkonsiliasi.
    // Profil manual dan profil Drive binding lain tidak pernah disentuh,
    // jadi mengganti akun/folder tidak mencampur atau menghapus profil.
    val localDriveByFileId = local
        .filter {
            it.source == VpnProfileSource.DRIVE && it.driveFileId != null &&
                it.driveBindingId == bindingId
        }
        .associateBy { it.driveFileId!! }

    val actions = mutableListOf<DriveSyncAction>()
    val invalidNames = mutableListOf<String>()
    var added = 0
    var updated = 0
    var unchanged = 0
    var activeConfUpdated: VpnProfileMeta? = null

    for (file in remoteConfs) {
        val existing = localDriveByFileId[file.id]
        val sidecar = sidecars[file.baseName]
        val needsDownload = driveConfNeedsDownload(existing, file)
        val confText = downloadedConfs[file.id]

        if (needsDownload) {
            val validConf = confText?.takeIf {
                it.toByteArray(Charsets.UTF_8).size <= DriveSyncConfig.MAX_CONF_BYTES
            }
            val parsed = validConf?.let { runCatching { WgConfParser.parse(it) }.getOrNull() }
            if (validConf == null || parsed == null || !parsed.fullTunnel) {
                // Tolak tanpa menyentuh profil lama yang valid.
                invalidNames += file.name
                continue
            }
            val meta = buildMeta(
                existing = existing,
                file = file,
                sidecar = sidecar,
                endpoint = parsed.endpoint,
                bindingId = bindingId,
                now = now,
                newId = newId,
            )
            if (existing == null) {
                actions += DriveSyncAction.Add(meta, validConf)
                added++
            } else {
                actions += DriveSyncAction.Update(meta, validConf)
                updated++
                if (vpnDesiredOn && existing.id == selectedProfileId) {
                    activeConfUpdated = meta
                }
            }
        } else if (existing != null) {
            // Isi .conf sama; metadata sidecar/penanda mungkin berubah.
            val meta = buildMeta(
                existing = existing,
                file = file,
                sidecar = sidecar,
                endpoint = existing.endpoint,
                bindingId = bindingId,
                now = now,
                newId = newId,
            )
            val visibleChange = meta.name != existing.name ||
                meta.country != existing.country ||
                meta.timeZone != existing.timeZone ||
                meta.language != existing.language
            val markerChange = meta.driveModifiedTime != existing.driveModifiedTime ||
                meta.driveMd5Checksum != existing.driveMd5Checksum
            when {
                visibleChange -> {
                    actions += DriveSyncAction.Update(meta, confText = null)
                    updated++
                }
                markerChange -> {
                    actions += DriveSyncAction.Update(
                        meta,
                        confText = null,
                        reportAsUpdate = false,
                    )
                    unchanged++
                }
                else -> unchanged++
            }
        }
    }

    val remoteConfIds = remoteConfs.map { it.id }.toSet()
    var deleted = 0
    var activeDeleted = false
    for (profile in local) {
        if (profile.source != VpnProfileSource.DRIVE) continue
        if (profile.driveBindingId != bindingId) continue
        val fileId = profile.driveFileId
        if (fileId == null || fileId !in remoteConfIds) {
            actions += DriveSyncAction.Delete(profile)
            deleted++
            if (profile.id == selectedProfileId) activeDeleted = true
        }
    }

    return DriveSyncOutcome(
        actions = actions,
        added = added,
        updated = updated,
        deleted = deleted,
        unchanged = unchanged,
        invalidNames = invalidNames,
        activeConfUpdated = activeConfUpdated,
        activeDeleted = activeDeleted,
    )
}

private fun buildMeta(
    existing: VpnProfileMeta?,
    file: DriveRemoteFile,
    sidecar: DriveSidecar?,
    endpoint: String,
    bindingId: String,
    now: Long,
    newId: () -> String,
): VpnProfileMeta = VpnProfileMeta(
    id = existing?.id ?: newId(),
    name = WgConfParser.sanitizeProfileName(
        sidecar?.name ?: file.name.substringBeforeLast('.', file.name),
        existing?.name ?: "Profil VPN",
    ),
    country = sidecar?.country ?: existing?.country ?: "",
    timeZone = PrivacyIsolation.sanitizeTimeZone(
        sidecar?.timeZone ?: existing?.timeZone,
        "Asia/Singapore",
    ),
    language = PrivacyIsolation.sanitizeLanguage(
        sidecar?.language ?: existing?.language,
        "en-SG",
    ),
    endpoint = endpoint,
    createdAt = existing?.createdAt ?: now,
    lastUsedAt = existing?.lastUsedAt ?: 0L,
    source = VpnProfileSource.DRIVE,
    driveFileId = file.id,
    driveModifiedTime = file.modifiedTime,
    driveMd5Checksum = file.md5Checksum,
    driveBindingId = bindingId,
)
