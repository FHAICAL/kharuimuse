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

/**
 * Jembatan blob:/data:. Activity memasang gate rute/host sebelum unduhan;
 * bridge menolak bila rute blocked atau halaman bukan host yang diizinkan.
 */
class BlobDownloadBridge(
    context: Context,
    private val slot: Int,
    private val canDownload: () -> Boolean,
    private val onResult: (message: String) -> Unit,
) {
    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.IO)

    @JavascriptInterface
    fun save(filename: String?, mimeType: String?, base64: String) {
        if (!canDownload()) {
            scope.launch { withContext(Dispatchers.Main) { onResult("Unduhan diblokir sampai VPN terbukti terhubung.") } }
            return
        }
        scope.launch {
            val message = try {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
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
                "Unduhan selesai: ${saved.first}\nTersimpan di ${saved.third}"
            } catch (e: Exception) {
                "Unduhan gagal: ${e.message ?: "kesalahan tidak dikenal"}"
            }
            withContext(Dispatchers.Main) { onResult(message) }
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
        if (Build.VERSION.SDK_INT >= 29) {
            val (collection, relativePath, location) = when {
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
                else -> Triple(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "${Environment.DIRECTORY_DOWNLOADS}/KharuiMuse",
                    "Downloads/KharuiMuse",
                )
            }
            val unique = DownloadNames.uniqueName(name) { candidate ->
                appContext.contentResolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                    arrayOf(candidate, "$relativePath/"),
                    null,
                )?.use { it.moveToFirst() } == true
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, unique)
                if (!mime.isNullOrEmpty()) put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = appContext.contentResolver
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("MediaStore menolak file")
            try {
                resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: throw IllegalStateException("Tidak bisa membuka output file")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return Triple(unique, uri, location)
        }
        if (!hasLegacyStoragePermission()) {
            throw SecurityException("Izin penyimpanan belum diberikan, coba lagi setelah mengizinkan")
        }
        @Suppress("DEPRECATION")
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = File(base, "KharuiMuse").apply { mkdirs() }
        val unique = DownloadNames.uniqueName(name) { File(dir, it).exists() }
        val file = File(dir, unique)
        FileOutputStream(file).use { it.write(bytes) }
        return Triple(unique, Uri.fromFile(file), "Downloads/KharuiMuse")
    }
}
