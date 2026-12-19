package id.kharui.musemulti.presentation.session.download

import android.content.Context
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.charset.StandardCharsets

/**
 * Riwayat unduhan terakhir, disimpan sebagai JSON `recent_downloads.json`
 * di filesDir (maksimal [MAX_ITEMS] item terbaru, urutan terbaru dulu).
 *
 * Keamanan & privasi:
 * - Yang disimpan HANYA metadata hasil unduhan (nama file, lokasi, URI hasil,
 *   MIME, waktu, slot). Cookie dan URL asal (termasuk query/token-nya) tidak
 *   pernah disimpan; query/fragment pada URI hasil pun dibuang defensif.
 * - Penulisan atomik: tulis file tmp unik per proses, fsync, lalu rename.
 * - Antar-proses aman: setiap slot sesi berjalan di proses sendiri
 *   (`:slotN`) tetapi berbagi filesDir yang sama, jadi akses diserialkan
 *   dengan mutex dalam proses + [FileLock] antar-proses (best-effort dengan
 *   timeout; bila lock tidak didapat, operasi tetap jalan karena rename
 *   atomik menjaga file tidak setengah tertulis).
 * - File rusak/tidak terbaca diperlakukan sebagai riwayat kosong, bukan
 *   error: riwayat bersifat non-kritis dan tidak boleh menggagalkan unduhan.
 *
 * Semua fungsi sinkron; panggil dari thread latar.
 */
class RecentDownloadsStore(context: Context) {

    /** Satu item riwayat unduhan. [uri] adalah URI hasil simpan, bukan URL asal. */
    data class RecentDownload(
        val fileName: String,
        val location: String,
        val uri: String?,
        val mime: String?,
        val atMs: Long,
        val slot: Int,
    )

    private val filesDir: File = context.applicationContext.filesDir

    /** Daftar riwayat, terbaru dulu, maksimal [MAX_ITEMS] item. */
    fun list(): List<RecentDownload> = withLock { readLocked() }

    /**
     * Mencatat [item] sebagai yang terbaru. Item lama dengan URI hasil yang
     * sama digantikan, lalu daftar dipotong ke [MAX_ITEMS] terbaru.
     * Item tanpa nama file yang usable diabaikan.
     */
    fun record(item: RecentDownload) {
        val cleanName = DownloadNames.sanitize(item.fileName)
        if (cleanName.isEmpty()) return
        val clean = item.copy(
            fileName = cleanName,
            location = item.location.trim().ifEmpty { DEFAULT_LOCATION },
            uri = item.uri?.substringBefore('?')?.substringBefore('#')
                ?.trim()?.takeIf { it.isNotEmpty() },
            mime = item.mime?.substringBefore(';')?.trim()?.lowercase()
                ?.takeIf { it.contains('/') },
        )
        withLock {
            val items = readLocked()
                .filterNot { clean.uri != null && it.uri == clean.uri }
                .toMutableList()
            items.add(clean)
            val trimmed = items
                .sortedByDescending { it.atMs }
                .take(MAX_ITEMS)
            writeLocked(trimmed)
        }
    }

    /** Menghapus seluruh riwayat. */
    fun clear() {
        withLock { writeLocked(emptyList()) }
    }

    // ------------------------------------------------------------------
    // Baca/tulis (pemanggil sudah memegang lock)
    // ------------------------------------------------------------------

    private fun readLocked(): List<RecentDownload> {
        val file = File(filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        val text = try {
            file.readText(StandardCharsets.UTF_8)
        } catch (e: Exception) {
            return emptyList()
        }
        if (text.isBlank()) return emptyList()
        return try {
            val array = JSONArray(text)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val fileName = obj.optString(KEY_FILE_NAME, "")
                    if (fileName.isBlank()) continue
                    add(
                        RecentDownload(
                            fileName = fileName,
                            location = obj.optString(KEY_LOCATION, DEFAULT_LOCATION)
                                .ifBlank { DEFAULT_LOCATION },
                            uri = obj.optNullableString(KEY_URI),
                            mime = obj.optNullableString(KEY_MIME),
                            atMs = obj.optLong(KEY_AT_MS, 0L),
                            slot = obj.optInt(KEY_SLOT, 0),
                        )
                    )
                }
            }.sortedByDescending { it.atMs }.take(MAX_ITEMS)
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun writeLocked(items: List<RecentDownload>) {
        val array = JSONArray()
        for (item in items) {
            array.put(
                JSONObject()
                    .put(KEY_FILE_NAME, item.fileName)
                    .put(KEY_LOCATION, item.location)
                    .put(KEY_URI, item.uri ?: JSONObject.NULL)
                    .put(KEY_MIME, item.mime ?: JSONObject.NULL)
                    .put(KEY_AT_MS, item.atMs)
                    .put(KEY_SLOT, item.slot)
            )
        }
        val bytes = array.toString().toByteArray(StandardCharsets.UTF_8)
        val target = File(filesDir, FILE_NAME)
        // Nama tmp unik per proses agar proses slot lain tidak menimpa tmp kita
        // bila file lock sedang tidak bisa didapat.
        val tmp = File(filesDir, "$FILE_NAME.tmp.${Process.myPid()}")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            runCatching { out.fd.sync() }
        }
        if (!tmp.renameTo(target)) {
            // Rename seharusnya selalu berhasil dalam direktori yang sama;
            // fallback ini menjaga data tidak hilang diam-diam.
            target.delete()
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        }
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key, "").takeIf { it.isNotEmpty() }
    }

    // ------------------------------------------------------------------
    // Lock dalam proses + antar-proses
    // ------------------------------------------------------------------

    private fun <T> withLock(block: () -> T): T {
        synchronized(processLock) {
            var lockFile: RandomAccessFile? = null
            var lock: FileLock? = null
            try {
                lock = tryAcquireFileLock().also { pair -> lockFile = pair.second }.first
                return block()
            } finally {
                runCatching { lock?.release() }
                runCatching { lockFile?.close() }
            }
        }
    }

    /**
     * Mencoba mengambil [FileLock] eksklusif dengan timeout singkat.
     * Mengembalikan lock (boleh null bila tidak didapat/gagal) beserta file
     * yang harus ditutup pemanggil. Kegagalan lock tidak menggagalkan operasi.
     */
    private fun tryAcquireFileLock(): Pair<FileLock?, RandomAccessFile?> {
        val raf = try {
            RandomAccessFile(File(filesDir, LOCK_FILE_NAME), "rw")
        } catch (e: Exception) {
            return null to null
        }
        val deadline = System.currentTimeMillis() + LOCK_TIMEOUT_MS
        while (true) {
            val lock = try {
                raf.channel.tryLock()
            } catch (e: OverlappingFileLockException) {
                // Lock dipegang thread lain dalam proses ini; mutex proses
                // seharusnya mencegah ini, perlakukan sebagai "sedang dipakai".
                null
            } catch (e: Exception) {
                return null to raf
            }
            if (lock != null) return lock to raf
            if (System.currentTimeMillis() >= deadline) return null to raf
            try {
                Thread.sleep(LOCK_RETRY_MS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return null to raf
            }
        }
    }

    companion object {
        private const val FILE_NAME = "recent_downloads.json"
        private const val LOCK_FILE_NAME = "recent_downloads.lock"
        private const val DEFAULT_LOCATION = "Downloads/KharuiMuse"
        private const val MAX_ITEMS = 50
        private const val LOCK_TIMEOUT_MS = 2_000L
        private const val LOCK_RETRY_MS = 25L

        private const val KEY_FILE_NAME = "fileName"
        private const val KEY_LOCATION = "location"
        private const val KEY_URI = "uri"
        private const val KEY_MIME = "mime"
        private const val KEY_AT_MS = "atMs"
        private const val KEY_SLOT = "slot"

        /** Mutex bersama semua instance dalam satu proses. */
        private val processLock = Any()
    }
}

/** Alias agar pemanggil bisa memakai nama pendek tanpa kualifikasi store. */
typealias RecentDownload = RecentDownloadsStore.RecentDownload
