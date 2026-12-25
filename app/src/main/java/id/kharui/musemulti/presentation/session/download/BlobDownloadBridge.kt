package id.kharui.musemulti.presentation.session.download

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import id.kharui.musemulti.data.ops.AppNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Jembatan blob:/data:. Activity memasang gate rute/host sebelum unduhan;
 * bridge menolak bila rute blocked atau halaman bukan host yang diizinkan.
 */
class BlobDownloadBridge(
    context: Context,
    private val slot: Int,
    private val canDownload: () -> Boolean,
    private val onResult: (message: String) -> Unit,
    private val onDownloadRequest: (url: String, filename: String?) -> Unit = { _, _ -> },
) {
    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.IO)

    private data class ChunkedDownload(
        val filename: String?,
        val mimeType: String?,
        val totalSize: Long,
        val file: File,
    )

    private val chunkedDownloads = ConcurrentHashMap<String, ChunkedDownload>()

    @JavascriptInterface
    fun save(filename: String?, mimeType: String?, base64: String) {
        if (!canDownload()) {
            scope.launch { withContext(Dispatchers.Main) { onResult("Unduhan diblokir sampai VPN terbukti terhubung.") } }
            return
        }
        scope.launch {
            val message = try {
                saveBytes(filename, mimeType, Base64.decode(base64, Base64.DEFAULT))
            } catch (e: Exception) {
                "Unduhan gagal: ${e.message ?: "kesalahan tidak dikenal"}"
            }
            withContext(Dispatchers.Main) { onResult(message) }
        }
    }

    /**
     * Transfer blob besar harus dipotong: satu string base64 utuh untuk
     * video beberapa MB melewati batas transaksi JavascriptInterface dan
     * gagal diam-diam sebelum sampai ke aplikasi.
     */
    @JavascriptInterface
    fun begin(filename: String?, mimeType: String?, totalSize: Double): String {
        if (!canDownload()) return ""
        val id = UUID.randomUUID().toString()
        val dir = File(appContext.cacheDir, "download-parts").apply { mkdirs() }
        val file = File(dir, "$id.part")
        file.writeBytes(ByteArray(0))
        chunkedDownloads[id] = ChunkedDownload(filename, mimeType, totalSize.toLong(), file)
        return id
    }

    @JavascriptInterface
    fun chunk(id: String?, base64: String?): Boolean {
        val download = id?.let { chunkedDownloads[it] } ?: return false
        if (base64.isNullOrEmpty()) return true
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            synchronized(download) {
                FileOutputStream(download.file, true).use { it.write(bytes) }
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun finish(id: String?) {
        val download = id?.let { chunkedDownloads.remove(it) } ?: run {
            fail("sesi transfer unduhan tidak ditemukan")
            return
        }
        scope.launch {
            val message = try {
                val bytes = download.file.readBytes()
                if (download.totalSize > 0 && bytes.size.toLong() != download.totalSize) {
                    throw IllegalStateException(
                        "ukuran file tidak utuh (${bytes.size} dari ${download.totalSize} byte)",
                    )
                }
                saveBytes(download.filename, download.mimeType, bytes)
            } catch (e: Exception) {
                "Unduhan gagal: ${e.message ?: "kesalahan tidak dikenal"}"
            } finally {
                download.file.delete()
            }
            withContext(Dispatchers.Main) { onResult(message) }
        }
    }

    @JavascriptInterface
    fun abort(id: String?) {
        id?.let { chunkedDownloads.remove(it) }?.file?.delete()
    }

    private fun saveBytes(filename: String?, mimeType: String?, bytes: ByteArray): String {
        val requested = if (filename.isNullOrBlank() || filename == "unduhan") null else filename
        val name = DownloadNames.fileName(null, requested?.let { "attachment; filename=\"$it\"" }, mimeType)
        val saved = saveToMediaStore(name, mimeType, bytes)
        RecentDownloadsStore(appContext).record(
            RecentDownloadsStore.RecentDownload(
                fileName = saved.first,
                location = saved.third,
                uri = saved.second.toString(),
                mime = mimeType,
                atMs = System.currentTimeMillis(),
                slot = slot,
            ),
        )
        AppNotifications.notifyDownload(appContext, saved.first, saved.second, mimeType)
        return "Unduhan selesai: ${saved.first}\nTersimpan di ${saved.third}"
    }

    @JavascriptInterface
    fun log(message: String?) {
        val text = message?.trim().orEmpty()
        if (text.isEmpty()) return
        scope.launch { withContext(Dispatchers.Main) { onResult(text) } }
    }

    @JavascriptInterface
    fun requestDownload(url: String?, filename: String?) {
        val target = url?.trim().orEmpty()
        if (target.isEmpty()) return
        scope.launch {
            withContext(Dispatchers.Main) { onDownloadRequest(target, filename) }
        }
    }

    @JavascriptInterface
    fun fail(message: String?) {
        scope.launch {
            withContext(Dispatchers.Main) {
                onResult("Unduhan gagal: ${message ?: "kesalahan tidak dikenal"}")
            }
        }
    }

    fun hasLegacyStoragePermission(): Boolean {
        if (Build.VERSION.SDK_INT >= 29) return true
        return appContext.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun saveToMediaStore(name: String, mimeType: String?, bytes: ByteArray): Triple<String, Uri, String> {
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase()
        val subfolder = DownloadNames.subfolderFor(name, mime)
        if (Build.VERSION.SDK_INT >= 29) {
            val specific = when {
                mime?.startsWith("image/") == true -> Triple(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    "${Environment.DIRECTORY_PICTURES}/KharuiMuse",
                    "Pictures/KharuiMuse",
                )
                mime?.startsWith("video/") == true -> Triple(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    "${Environment.DIRECTORY_MOVIES}/KharuiMuse",
                    "Movies/KharuiMuse",
                )
                mime?.startsWith("audio/") == true -> Triple(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    "${Environment.DIRECTORY_MUSIC}/KharuiMuse",
                    "Music/KharuiMuse",
                )
                else -> null
            }
            val targets = listOfNotNull(
                Triple(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "${Environment.DIRECTORY_DOWNLOADS}/KharuiMuse/$subfolder",
                    "Download/KharuiMuse/$subfolder",
                ),
                specific,
                Triple(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "${Environment.DIRECTORY_DOWNLOADS}/KharuiMuse",
                    "Download/KharuiMuse",
                ),
            ).distinctBy { it.second }
            var lastError: Exception? = null
            for ((collection, relativePath, location) in targets) {
                try {
                    return saveToTarget(name, mime, bytes, collection, relativePath, location)
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw lastError ?: IllegalStateException("MediaStore menolak file")
        }
        if (!hasLegacyStoragePermission()) {
            throw SecurityException("Izin penyimpanan belum diberikan, coba lagi setelah mengizinkan")
        }
        @Suppress("DEPRECATION")
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = File(File(base, "KharuiMuse"), subfolder).apply { mkdirs() }
        val unique = DownloadNames.uniqueName(name) { File(dir, it).exists() }
        val file = File(dir, unique)
        FileOutputStream(file).use { it.write(bytes) }
        return Triple(unique, Uri.fromFile(file), "Download/KharuiMuse/$subfolder")
    }

    private fun saveToTarget(
        name: String,
        mime: String?,
        bytes: ByteArray,
        collection: Uri,
        relativePath: String,
        location: String,
    ): Triple<String, Uri, String> {
        val unique = DownloadNames.uniqueName(name) { candidate ->
            appContext.contentResolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND " +
                    "${MediaStore.MediaColumns.RELATIVE_PATH} IN (?, ?)",
                arrayOf(candidate, relativePath, "$relativePath/"),
                null,
            )?.use { it.moveToFirst() } == true
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, unique)
            put(MediaStore.MediaColumns.MIME_TYPE, mime ?: "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = appContext.contentResolver
        val uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("MediaStore menolak file di $location")
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IllegalStateException("Tidak bisa membuka output file")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            val updated = resolver.update(uri, values, null, null)
            if (updated <= 0) {
                throw IllegalStateException("Tidak bisa menyelesaikan penyimpanan file")
            }
            val visibleName = resolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
            if (visibleName.isNullOrBlank()) {
                throw IllegalStateException("File tersimpan tetapi tidak terbaca dari penyimpanan")
            }
            return Triple(visibleName, uri, location)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

}
