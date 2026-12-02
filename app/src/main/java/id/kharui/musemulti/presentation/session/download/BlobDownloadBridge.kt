package id.kharui.musemulti.presentation.session.download

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Jembatan JavaScript "KharuiDL" untuk unduhan blob:/data:.
 *
 * Dipanggil dari thread latar oleh WebView; penyimpanan file dilakukan di
 * Dispatchers.IO, dan hasil (sukses/gagal) dilaporkan kembali lewat
 * [onResult] — pemanggil bertanggung jawab menampilkannya di thread UI
 * (Toast/Snackbar). Context yang disimpan adalah applicationContext agar
 * bridge tidak membocorkan Activity.
 *
 * Penyimpanan:
 * - API 29+: MediaStore Downloads (tanpa izin).
 * - API 26–28: folder Downloads publik lama; butuh WRITE_EXTERNAL_STORAGE
 *   (dideklarasikan maxSdkVersion 28 di manifest). Bila izin belum ada, save
 *   gagal dengan pesan yang jelas — sama seperti versi lama, izin diminta
 *   oleh Activity sebelum retry (lihat AccountSessionActivity).
 */
class BlobDownloadBridge(
    context: Context,
    private val onResult: (message: String) -> Unit,
) {

    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.IO)

    @JavascriptInterface
    fun save(filename: String?, mimeType: String?, base64: String) {
        scope.launch {
            val message = try {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                val name = sanitizeFilename(filename, mimeType)
                saveToDownloads(name, mimeType, bytes)
                "Unduhan selesai: $name"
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

    /** Izin tulis lama hanya relevan di API 26–28. */
    fun hasLegacyStoragePermission(): Boolean {
        if (Build.VERSION.SDK_INT >= 29) return true
        return appContext.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

    internal fun sanitizeFilename(name: String?, mimeType: String?): String {
        var result = name?.trim().orEmpty()
        if (result.isEmpty() || result == "unduhan") {
            val ext = mimeType
                ?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
                ?.let { ".$it" }
                ?: ""
            result = "unduhan_${System.currentTimeMillis()}$ext"
        }
        return result.replace(Regex("[\\\\/:*?\"<>|]"), "_")
    }

    private fun saveToDownloads(name: String, mimeType: String?, bytes: ByteArray) {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                if (!mimeType.isNullOrEmpty()) put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = appContext.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore menolak file")
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IllegalStateException("Tidak bisa membuka output file")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            if (!hasLegacyStoragePermission()) {
                throw SecurityException("Izin penyimpanan belum diberikan, coba lagi setelah mengizinkan")
            }
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            FileOutputStream(File(dir, name)).use { it.write(bytes) }
        }
    }
}
