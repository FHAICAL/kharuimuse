package id.kharui.musemulti.presentation.manager.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import id.kharui.musemulti.presentation.session.download.RecentDownloadsStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Helper UI manager: baca/tulis file pilihan pengguna dan format tampilan. */

internal fun readUriText(context: Context, uri: Uri): String {
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw IllegalStateException("File tidak bisa dibuka.")
    require(bytes.size <= 2 * 1024 * 1024) { "File terlalu besar." }
    return bytes.toString(Charsets.UTF_8)
}

internal fun writeUriText(context: Context, uri: Uri, text: String) {
    context.contentResolver.openOutputStream(uri, "wt")?.use {
        it.write(text.toByteArray(Charsets.UTF_8))
    } ?: throw IllegalStateException("File tujuan tidak bisa dibuka.")
}

internal fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}

/**
 * Ukuran file unduhan dari metadata provider URI hasil simpan, bila provider
 * menyediakannya. Hanya query metadata lokal; tidak membuka isi file dan
 * tidak memicu jaringan. Panggil dari thread latar.
 */
internal fun queryDownloadSize(context: Context, uriText: String?): Long? {
    val uri = uriText?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: return null
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
            }
    }.getOrNull()?.takeIf { it >= 0L }
}

internal fun openDownload(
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

internal fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "tidak diketahui"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

internal fun formatDateTime(epochMs: Long): String =
    SimpleDateFormat("d MMM yyyy HH:mm", Locale("id", "ID")).format(Date(epochMs))
