package id.kharui.musemulti.presentation.session.download

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Pengunduh file di dalam aplikasi memakai [HttpURLConnection] (BUKAN
 * DownloadManager sistem), agar unduhan dari sesi WebView tetap terkendali:
 * cookie sesi diteruskan, progres bisa ditampilkan, dan hasil simpan
 * tercatat di [RecentDownloadsStore].
 *
 * Perilaku:
 * - Hanya skema http/https; redirect diikuti manual maksimal
 *   [MAX_REDIRECTS] kali dan setiap tujuan redirect divalidasi http/https.
 * - Header Cookie hanya dikirim ke host yang sama dengan URL awal dan tidak
 *   pernah diturunkan dari https ke http, agar cookie sesi tidak bocor ke
 *   host lain lewat redirect. Cookie dan query URL tidak pernah dicatat ke
 *   log maupun pesan error.
 * - Penyimpanan API 29+: MediaStore dengan RELATIVE_PATH + IS_PENDING —
 *   gambar ke `Pictures/KharuiMuse`, video ke `Movies/KharuiMuse`, audio ke
 *   `Music/KharuiMuse`, selain itu `Downloads/KharuiMuse`. Nama dibuat unik
 *   berdasarkan query MediaStore; nama aktual hasil insert (MediaStore bisa
 *   mengganti nama bila bentrok) yang dilaporkan.
 * - API 26–28: folder publik `Downloads/KharuiMuse` (butuh izin
 *   WRITE_EXTERNAL_STORAGE yang dideklarasikan maxSdkVersion 28).
 * - Output parsial selalu dihapus bila unduhan gagal atau dibatalkan.
 * - [download] bersifat blocking; panggil dari thread latar (mis.
 *   Dispatchers.IO). Kegagalan dilempar sebagai [DownloadException] dengan
 *   pesan Bahasa Indonesia yang aman ditampilkan ke pengguna.
 */
object InAppDownloader {

    /** Hasil unduhan yang berhasil disimpan. */
    data class DownloadResult(
        val fileName: String,
        val uri: Uri,
        val location: String,
        val mime: String?,
        val sizeBytes: Long,
    )

    /** Kegagalan unduhan; [message] aman ditampilkan (tanpa URL/cookie). */
    class DownloadException(message: String, cause: Throwable? = null) :
        IOException(message, cause)

    private const val MAX_REDIRECTS = 5
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val BUFFER_SIZE = 64 * 1024
    private const val SUBFOLDER = "KharuiMuse"

    /**
     * Mengunduh [url] dan menyimpannya ke penyimpanan publik.
     *
     * [contentDisposition] dan [mimeType] adalah petunjuk dari WebView;
     * header respons akhir (setelah redirect) lebih diutamakan bila ada.
     * [cookieHeader] diteruskan hanya ke host URL awal. [slot] dicatat di
     * riwayat. [onProgress] dipanggil dengan (terunduh, total?) — total null
     * bila server tidak mengirim Content-Length. [isCancelled] dicek selama
     * streaming; bila true unduhan dibatalkan dan output parsial dihapus.
     *
     * @throws DownloadException dengan pesan Bahasa Indonesia bila gagal.
     */
    fun download(
        context: Context,
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        cookieHeader: String?,
        slot: Int,
        onProgress: ((downloaded: Long, total: Long?) -> Unit)? = null,
        isCancelled: () -> Boolean = { false },
    ): DownloadResult {
        val appContext = context.applicationContext
        val startUrl = parseHttpUrl(url)
        if (isCancelled()) throw DownloadException("Unduhan dibatalkan.")

        var connection: HttpURLConnection? = null
        var output: PendingOutput? = null
        try {
            val response = openFollowingRedirects(startUrl, userAgent, cookieHeader)
            connection = response.connection
            if (isCancelled()) throw DownloadException("Unduhan dibatalkan.")

            val effectiveMimeHint = pickMime(response.mimeType, mimeType)
            val displayName = DownloadNames.fileName(
                url = response.finalUrl.toString(),
                contentDisposition = response.contentDisposition ?: contentDisposition,
                mimeType = effectiveMimeHint,
            )
            val finalMime = resolveMime(effectiveMimeHint, displayName)

            output = createOutput(appContext, displayName, finalMime)
            val sizeBytes = output.stream.use { stream ->
                copyBody(response.connection, stream, response.totalBytes, onProgress, isCancelled)
            }
            val actualName = output.finalize()
            val result = DownloadResult(
                fileName = actualName,
                uri = output.uri,
                location = output.location,
                mime = finalMime,
                sizeBytes = sizeBytes,
            )

            // Riwayat bersifat pendukung: gagal mencatat tidak menggagalkan unduhan.
            runCatching {
                RecentDownloadsStore(appContext).record(
                    RecentDownloadsStore.RecentDownload(
                        fileName = result.fileName,
                        location = result.location,
                        uri = result.uri.toString(),
                        mime = result.mime,
                        atMs = System.currentTimeMillis(),
                        slot = slot,
                    )
                )
            }
            return result
        } catch (e: DownloadException) {
            output?.abort()
            throw e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            output?.abort()
            throw DownloadException("Unduhan dibatalkan.", e)
        } catch (e: Exception) {
            output?.abort()
            throw mapError(e)
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    // ------------------------------------------------------------------
    // HTTP
    // ------------------------------------------------------------------

    private class Response(
        val connection: HttpURLConnection,
        val finalUrl: URL,
        val contentDisposition: String?,
        val mimeType: String?,
        val totalBytes: Long?,
    )

    private fun parseHttpUrl(raw: String): URL {
        val parsed = try {
            URL(raw.trim())
        } catch (e: Exception) {
            throw DownloadException("Alamat unduhan tidak valid atau tidak didukung.", e)
        }
        val scheme = parsed.protocol.lowercase()
        if ((scheme != "http" && scheme != "https") ||
            parsed.host.isNullOrBlank() ||
            parsed.userInfo != null
        ) {
            throw DownloadException("Alamat unduhan tidak valid atau tidak didukung.")
        }
        return parsed
    }

    private fun openFollowingRedirects(
        startUrl: URL,
        userAgent: String?,
        cookieHeader: String?,
    ): Response {
        var current = startUrl
        var redirects = 0
        while (true) {
            val connection = (current.openConnection() as? HttpURLConnection)
                ?: throw DownloadException("Alamat unduhan tidak valid atau tidak didukung.")
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.requestMethod = "GET"
                connection.useCaches = false
                connection.setRequestProperty("Accept", "*/*")
                // Identity agar Content-Length akurat untuk progres dan
                // ukuran hasil bisa diverifikasi.
                connection.setRequestProperty("Accept-Encoding", "identity")
                userAgent?.sanitizeHeaderValue()?.takeIf { it.isNotEmpty() }?.let {
                    connection.setRequestProperty("User-Agent", it)
                }
                if (maySendCookie(startUrl, current)) {
                    cookieHeader?.sanitizeHeaderValue()?.takeIf { it.isNotEmpty() }?.let {
                        connection.setRequestProperty("Cookie", it)
                    }
                }

                val status = connection.responseCode
                if (status in REDIRECT_STATUSES) {
                    val location = connection.getHeaderField("Location")
                        ?: throw DownloadException(
                            "Server mengalihkan unduhan tanpa alamat tujuan."
                        )
                    if (redirects >= MAX_REDIRECTS) {
                        throw DownloadException(
                            "Terlalu banyak pengalihan dari server, unduhan dihentikan."
                        )
                    }
                    val next = try {
                        URL(current, location)
                    } catch (e: Exception) {
                        throw DownloadException(
                            "Server mengalihkan unduhan ke alamat yang tidak valid.", e
                        )
                    }
                    // Tujuan redirect wajib http/https juga (parseHttpUrl melempar
                    // DownloadException dengan pesan aman bila tidak).
                    current = parseHttpUrl(next.toString())
                    redirects++
                    connection.disconnect()
                    continue
                }
                if (status !in 200..299) {
                    throw DownloadException(
                        "Server menolak unduhan (HTTP $status). " +
                            "Coba lagi atau periksa apakah sesi masih masuk."
                    )
                }
                return Response(
                    connection = connection,
                    finalUrl = current,
                    contentDisposition = connection.getHeaderField("Content-Disposition"),
                    mimeType = normalizeMime(connection.contentType),
                    totalBytes = connection.contentLengthLong.takeIf { it >= 0 },
                )
            } catch (e: DownloadException) {
                runCatching { connection.disconnect() }
                throw e
            } catch (e: Exception) {
                runCatching { connection.disconnect() }
                throw e
            }
        }
    }

    /** Cookie hanya untuk host awal yang sama dan tanpa penurunan https→http. */
    private fun maySendCookie(startUrl: URL, current: URL): Boolean {
        if (!startUrl.host.equals(current.host, ignoreCase = true)) return false
        if (startUrl.protocol.equals("https", ignoreCase = true) &&
            current.protocol.equals("http", ignoreCase = true)
        ) {
            return false
        }
        return true
    }

    /** Membuang CR/LF agar nilai header tidak bisa menyuntikkan header lain. */
    private fun String.sanitizeHeaderValue(): String =
        replace("\r", "").replace("\n", "").trim()

    private fun copyBody(
        connection: HttpURLConnection,
        output: OutputStream,
        totalBytes: Long?,
        onProgress: ((downloaded: Long, total: Long?) -> Unit)?,
        isCancelled: () -> Boolean,
    ): Long {
        val buffer = ByteArray(BUFFER_SIZE)
        var downloaded = 0L
        reportProgress(onProgress, downloaded, totalBytes)
        connection.inputStream.use { input ->
            while (true) {
                if (isCancelled()) throw DownloadException("Unduhan dibatalkan.")
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                output.write(buffer, 0, read)
                downloaded += read
                reportProgress(onProgress, downloaded, totalBytes)
            }
        }
        output.flush()
        if (totalBytes != null && downloaded != totalBytes) {
            throw DownloadException(
                "Unduhan tidak lengkap karena koneksi terputus. Coba lagi."
            )
        }
        return downloaded
    }

    private fun reportProgress(
        onProgress: ((downloaded: Long, total: Long?) -> Unit)?,
        downloaded: Long,
        total: Long?,
    ) {
        // Callback UI yang bermasalah tidak boleh menggagalkan unduhan.
        runCatching { onProgress?.invoke(downloaded, total) }
    }

    // ------------------------------------------------------------------
    // MIME
    // ------------------------------------------------------------------

    private fun normalizeMime(mime: String?): String? =
        mime?.substringBefore(';')?.trim()?.lowercase()
            ?.takeIf { it.contains('/') }

    /**
     * MIME respons diutamakan, kecuali generik `application/octet-stream`
     * yang kalah dari petunjuk WebView yang lebih spesifik.
     */
    private fun pickMime(responseMime: String?, hintedMime: String?): String? {
        val hint = normalizeMime(hintedMime)
        return when {
            responseMime != null && responseMime != "application/octet-stream" -> responseMime
            hint != null -> hint
            else -> responseMime
        }
    }

    /** Melengkapi MIME generik/kosong dari ekstensi nama file bila dikenal. */
    private fun resolveMime(mime: String?, displayName: String): String? {
        val extension = displayName.substringAfterLast('.', "")
            .lowercase()
            .takeIf { it.isNotEmpty() && it != displayName.lowercase() }
        val inferred = extension?.let {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(it)
        }?.let { normalizeMime(it) }
        return when {
            mime != null && mime != "application/octet-stream" -> mime
            inferred != null -> inferred
            else -> mime
        }
    }

    // ------------------------------------------------------------------
    // Penyimpanan
    // ------------------------------------------------------------------

    /**
     * Output yang sedang ditulis. [finalize] dipanggil setelah stream
     * ditutup dan mengembalikan nama file aktual; [abort] menghapus output
     * parsial dan aman dipanggil berulang.
     */
    private class PendingOutput(
        val uri: Uri,
        val location: String,
        val stream: OutputStream,
        val finalize: () -> String,
        val abort: () -> Unit,
    )

    private fun createOutput(
        context: Context,
        displayName: String,
        mime: String?,
    ): PendingOutput {
        return if (Build.VERSION.SDK_INT >= 29) {
            createMediaStoreOutput(context, displayName, mime)
        } else {
            createLegacyOutput(context, displayName, mime)
        }
    }

    private class MediaTarget(val collection: Uri, val relativePath: String)

    private fun mediaTargetFor(mime: String?): MediaTarget = when {
        mime?.startsWith("image/") == true -> MediaTarget(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            "${Environment.DIRECTORY_PICTURES}/$SUBFOLDER",
        )
        mime?.startsWith("video/") == true -> MediaTarget(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            "${Environment.DIRECTORY_MOVIES}/$SUBFOLDER",
        )
        mime?.startsWith("audio/") == true -> MediaTarget(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            "${Environment.DIRECTORY_MUSIC}/$SUBFOLDER",
        )
        else -> MediaTarget(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER",
        )
    }

    private fun createMediaStoreOutput(
        context: Context,
        displayName: String,
        mime: String?,
    ): PendingOutput {
        val target = mediaTargetFor(mime)
        insertIntoCollection(context, target, displayName, mime)?.let { return it }

        // Koleksi media tertentu bisa menolak tipe tertentu (mis. SVG);
        // jatuhkan ke Downloads agar file tetap tersimpan.
        val downloadsTarget = MediaTarget(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER",
        )
        if (target.collection != downloadsTarget.collection) {
            insertIntoCollection(context, downloadsTarget, displayName, mime)?.let { return it }
        }
        throw DownloadException("Tidak bisa menyimpan file ke penyimpanan perangkat.")
    }

    /** Mengembalikan null hanya bila insert ditolak (agar bisa fallback koleksi). */
    private fun insertIntoCollection(
        context: Context,
        target: MediaTarget,
        displayName: String,
        mime: String?,
    ): PendingOutput? {
        val resolver = context.contentResolver
        val uniqueName = DownloadNames.uniqueName(displayName) { candidate ->
            existsInCollection(context, target, candidate)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, uniqueName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime ?: "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, target.relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = try {
            resolver.insert(target.collection, values)
        } catch (e: Exception) {
            null
        } ?: return null

        val stream = try {
            resolver.openOutputStream(uri, "w")
        } catch (e: Exception) {
            null
        }
        if (stream == null) {
            runCatching { resolver.delete(uri, null, null) }
            throw DownloadException("Tidak bisa menyimpan file ke penyimpanan perangkat.")
        }

        return PendingOutput(
            uri = uri,
            location = target.relativePath,
            stream = stream,
            finalize = {
                val publish = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                val updated = resolver.update(uri, publish, null, null)
                if (updated <= 0) {
                    throw DownloadException(
                        "Tidak bisa menyelesaikan penyimpanan file ke perangkat."
                    )
                }
                queryDisplayName(context, uri) ?: uniqueName
            },
            abort = { runCatching { resolver.delete(uri, null, null) } },
        )
    }

    private fun existsInCollection(
        context: Context,
        target: MediaTarget,
        displayName: String,
    ): Boolean = runCatching {
        // RELATIVE_PATH tersimpan dengan atau tanpa '/' di akhir tergantung OEM.
        context.contentResolver.query(
            target.collection,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND " +
                "${MediaStore.MediaColumns.RELATIVE_PATH} IN (?, ?)",
            arrayOf(displayName, target.relativePath, target.relativePath + "/"),
            null,
        )?.use { cursor -> cursor.count > 0 } ?: false
    }.getOrDefault(false)

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getString(0)?.takeIf { it.isNotBlank() }
            } else {
                null
            }
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun createLegacyOutput(
        context: Context,
        displayName: String,
        mime: String?,
    ): PendingOutput {
        if (context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw DownloadException(
                "Izin penyimpanan belum diberikan. Izinkan akses penyimpanan lalu coba lagi."
            )
        }
        val downloadsDir =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = File(downloadsDir, SUBFOLDER)
        if (!dir.exists() && !dir.mkdirs()) {
            throw DownloadException("Tidak bisa membuat folder unduhan di penyimpanan.")
        }

        // Klaim nama unik dengan membuat file kosong lebih dulu agar proses
        // slot lain tidak memakai nama yang sama; file parsial dihapus bila gagal.
        var file: File? = null
        var attempts = 0
        while (file == null && attempts < 20) {
            val candidateName = DownloadNames.uniqueName(displayName) { candidate ->
                File(dir, candidate).exists()
            }
            val candidate = File(dir, candidateName)
            if (candidate.createNewFile()) {
                file = candidate
            }
            attempts++
        }
        val targetFile = file
            ?: throw DownloadException("Tidak bisa menyimpan file ke penyimpanan perangkat.")

        val stream = try {
            FileOutputStream(targetFile)
        } catch (e: Exception) {
            runCatching { targetFile.delete() }
            throw DownloadException("Tidak bisa menyimpan file ke penyimpanan perangkat.", e)
        }

        return PendingOutput(
            uri = Uri.fromFile(targetFile),
            location = "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER",
            stream = stream,
            finalize = {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(targetFile.absolutePath),
                    arrayOf(mime),
                    null,
                )
                targetFile.name
            },
            abort = { runCatching { targetFile.delete() } },
        )
    }

    // ------------------------------------------------------------------
    // Error
    // ------------------------------------------------------------------

    /**
     * Memetakan kegagalan teknis ke pesan Bahasa Indonesia yang aman.
     * Pesan asli exception TIDAK diteruskan karena bisa memuat URL/query.
     */
    private fun mapError(e: Exception): DownloadException = when (e) {
        is UnknownHostException -> DownloadException(
            "Tidak bisa terhubung ke server. Periksa koneksi internet lalu coba lagi.", e
        )
        is SocketTimeoutException -> DownloadException(
            "Koneksi ke server terlalu lama (timeout). Coba lagi.", e
        )
        is SSLException -> DownloadException(
            "Koneksi aman (SSL) ke server gagal. Coba lagi nanti.", e
        )
        is ConnectException -> DownloadException(
            "Tidak bisa terhubung ke server. Periksa koneksi internet lalu coba lagi.", e
        )
        is SecurityException -> DownloadException(
            "Izin penyimpanan belum diberikan. Izinkan akses penyimpanan lalu coba lagi.", e
        )
        is IOException -> {
            if (e.message?.contains("Cleartext", ignoreCase = true) == true) {
                DownloadException(
                    "Koneksi HTTP tidak aman diblokir oleh sistem. " +
                        "Gunakan alamat HTTPS untuk mengunduh.", e
                )
            } else {
                DownloadException(
                    "Unduhan gagal karena masalah jaringan atau penyimpanan. Coba lagi.", e
                )
            }
        }
        else -> DownloadException("Unduhan gagal. Coba lagi.", e)
    }

    private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
}

/** Alias agar pemanggil bisa memakai nama pendek tanpa kualifikasi objek. */
typealias DownloadResult = InAppDownloader.DownloadResult
