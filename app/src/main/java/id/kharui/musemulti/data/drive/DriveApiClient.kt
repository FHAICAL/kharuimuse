package id.kharui.musemulti.data.drive

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Klasifikasi kegagalan Drive agar UI bisa memberi pesan yang tepat. */
enum class DriveErrorKind {
    /** Access token kedaluwarsa/ditolak; perlu authorize ulang. */
    AUTH_EXPIRED,

    /** Folder tidak ditemukan/tidak bisa diakses akun ini. */
    FOLDER_MISSING,

    /** Izin/scope/OAuth belum beres. */
    PERMISSION,

    /** File melebihi batas ukuran yang diterima. */
    TOO_LARGE,

    /** Jaringan/respons tidak valid. */
    NETWORK,
}

class DriveSyncException(
    val kind: DriveErrorKind,
    message: String,
) : Exception(message)

/**
 * Klien Drive API v3 minimal (read-only) untuk folder KharuiMuse VPN.
 * Access token hanya dipakai sebagai header dan tidak pernah disimpan/dilog.
 * Isi file yang diunduh tidak pernah masuk pesan error.
 */
class DriveApiClient(private val accessToken: String) {

    fun fetchFolder(folderId: String): DriveFolderMeta {
        val url = "$BASE/files/$folderId" +
            "?fields=id,name,mimeType,trashed,shared,modifiedTime,owners(emailAddress,displayName)"
        val json = getText(url, folderContext = true)
        return try {
            parseDriveFolder(json)
        } catch (e: Exception) {
            throw DriveSyncException(
                DriveErrorKind.NETWORK,
                "Respons Google Drive tidak bisa dibaca. Coba sinkronkan lagi.",
            )
        }
    }

    fun fetchAccountEmail(): String? = runCatching {
        parseDriveAccountEmail(getText("$BASE/about?fields=user(emailAddress,displayName)"))
    }.getOrNull()

    /**
     * Cari folder bernama persis "KharuiMuse VPN" di Drive akun terhubung.
     * Tidak ada folder bawaan; folder milik akun lain tidak pernah dipakai
     * diam-diam.
     */
    fun searchFolders(): List<DriveFolderMeta> {
        val query = URLEncoder.encode(
            "name = '${DriveSyncConfig.FOLDER_NAME}' and " +
                "mimeType = 'application/vnd.google-apps.folder' and trashed = false",
            "UTF-8",
        )
        val url = "$BASE/files?q=$query&pageSize=100&orderBy=modifiedTime desc" +
            "&fields=files(id,name,mimeType,trashed,shared,modifiedTime,owners(emailAddress,displayName))"
        return try {
            parseDriveFolderList(getText(url))
        } catch (e: DriveSyncException) {
            throw e
        } catch (e: Exception) {
            throw DriveSyncException(
                DriveErrorKind.NETWORK,
                "Pencarian folder Google Drive tidak bisa dibaca. Coba sinkronkan lagi.",
            )
        }
    }

    /** Semua file di folder (termasuk trashed, agar penghapusan terdeteksi). */
    fun listFolderFiles(folderId: String): List<DriveRemoteFile> {
        val query = URLEncoder.encode("'$folderId' in parents", "UTF-8")
        val all = mutableListOf<DriveRemoteFile>()
        var pageToken: String? = null
        var pages = 0
        do {
            val tokenParam = pageToken?.let {
                "&pageToken=" + URLEncoder.encode(it, "UTF-8")
            } ?: ""
            val url = "$BASE/files?q=$query&pageSize=100&orderBy=name" +
                "&fields=nextPageToken,files(id,name,mimeType,modifiedTime,md5Checksum,size,trashed)" +
                tokenParam
            val (files, next) = try {
                parseDriveFileList(getText(url))
            } catch (e: DriveSyncException) {
                throw e
            } catch (e: Exception) {
                throw DriveSyncException(
                    DriveErrorKind.NETWORK,
                    "Daftar file Google Drive tidak bisa dibaca. Coba sinkronkan lagi.",
                )
            }
            all += files
            pageToken = next
            pages++
        } while (pageToken != null && pages < MAX_PAGES)
        return all
    }

    /** Unduh isi file teks dengan batas ukuran keras. */
    fun downloadText(fileId: String, maxBytes: Int): String {
        val connection = open("$BASE/files/$fileId?alt=media")
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw errorFor(code, folderContext = false)
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (output.size() + read > maxBytes) {
                        throw DriveSyncException(
                            DriveErrorKind.TOO_LARGE,
                            "File di Google Drive melebihi batas ukuran yang diterima.",
                        )
                    }
                    output.write(buffer, 0, read)
                }
            }
            return output.toString(Charsets.UTF_8.name())
        } catch (e: DriveSyncException) {
            throw e
        } catch (e: IOException) {
            throw DriveSyncException(
                DriveErrorKind.NETWORK,
                "Gagal mengunduh file dari Google Drive. Periksa koneksi lalu coba lagi.",
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun getText(url: String, folderContext: Boolean = false): String {
        val connection = open(url)
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw errorFor(code, folderContext)
            return connection.inputStream.use { it.readBytes() }
                .toString(Charsets.UTF_8)
        } catch (e: DriveSyncException) {
            throw e
        } catch (e: IOException) {
            throw DriveSyncException(
                DriveErrorKind.NETWORK,
                "Tidak bisa menghubungi Google Drive. Periksa koneksi lalu coba lagi.",
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Accept", "application/json")
        }

    private fun errorFor(code: Int, folderContext: Boolean): DriveSyncException = when {
        code == 401 -> DriveSyncException(
            DriveErrorKind.AUTH_EXPIRED,
            "Akses Google Drive kedaluwarsa. Hubungkan ulang akun Google.",
        )
        code == 404 && folderContext -> DriveSyncException(
            DriveErrorKind.FOLDER_MISSING,
            "Folder “${DriveSyncConfig.FOLDER_NAME}” tidak ditemukan di Drive akun ini " +
                "atau tidak bisa diakses. Profil lokal tidak diubah.",
        )
        code == 403 || code == 404 -> DriveSyncException(
            DriveErrorKind.PERMISSION,
            "Google Drive menolak akses (HTTP $code). Pastikan Drive API aktif dan " +
                "izin drive.readonly diberikan untuk akun yang dipilih.",
        )
        else -> DriveSyncException(
            DriveErrorKind.NETWORK,
            "Google Drive mengembalikan HTTP $code. Coba sinkronkan lagi nanti.",
        )
    }

    private companion object {
        const val BASE = "https://www.googleapis.com/drive/v3"
        const val MAX_PAGES = 10
    }
}
