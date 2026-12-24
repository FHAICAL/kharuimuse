package id.kharui.musemulti.data.ops

import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** Metadata kanal update resmi GitHub Release `build-terbaru`. */
data class UpdateMetadata(
    val versionCode: Int,
    val versionName: String,
    val apkFileName: String,
    val apkSize: Long,
    val sha256: String,
    val releaseNotes: String,
    val publishedAt: String,
) {
    val apkUrl: String get() = UpdateChecker.APK_URL
}

enum class UpdateAvailability { NEWER, CURRENT_OR_OLDER, SKIPPED }

object UpdatePolicy {
    const val MAX_APK_BYTES = 150L * 1024L * 1024L
    const val MIN_APK_BYTES = 1_000_000L

    fun availability(metadata: UpdateMetadata, installedVersionCode: Int, skippedVersionCode: Int): UpdateAvailability = when {
        metadata.versionCode <= installedVersionCode -> UpdateAvailability.CURRENT_OR_OLDER
        metadata.versionCode == skippedVersionCode -> UpdateAvailability.SKIPPED
        else -> UpdateAvailability.NEWER
    }

    fun isAllowedUpdateUrl(raw: String): Boolean {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1) return false
        return uri.host?.lowercase() in setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
        )
    }

    fun isValidSha256(value: String): Boolean = value.matches(Regex("[0-9a-fA-F]{64}"))

    fun archiveDecision(
        expectedPackage: String,
        installedVersionCode: Int,
        archivePackage: String?,
        archiveVersionCode: Long,
        installedSigners: Set<String>,
        archiveSigners: Set<String>,
    ): String? = when {
        archivePackage != expectedPackage -> "Paket APK update tidak cocok."
        archiveVersionCode <= installedVersionCode -> "Versi APK update tidak lebih baru."
        installedSigners.isEmpty() || archiveSigners != installedSigners ->
            "Tanda tangan APK update tidak sama dengan aplikasi terpasang."
        else -> null
    }
}

object UpdateChecker {
    const val METADATA_URL =
        "https://github.com/FHAICAL/kharuimuse/releases/download/build-terbaru/update.json"
    const val APK_URL =
        "https://github.com/FHAICAL/kharuimuse/releases/download/build-terbaru/KharuiMuse.apk"
    private const val TIMEOUT_MS = 15_000
    private const val MAX_METADATA_BYTES = 262_144

    fun parseMetadataJson(json: String): UpdateMetadata? {
        val root = try {
            MiniJson.parse(json) as? Map<*, *> ?: return null
        } catch (_: Exception) {
            return null
        }
        val versionCode = (root["versionCode"] as? Number)?.toInt() ?: return null
        val versionName = root.stringOrNull("versionName")?.trim().orEmpty()
        val apkFileName = root.stringOrNull("apkFileName")?.trim().orEmpty()
        val apkSize = (root["apkSize"] as? Number)?.toLong() ?: return null
        val sha256 = root.stringOrNull("sha256")?.trim()?.lowercase().orEmpty()
        val releaseNotes = root.stringOrNull("releaseNotes")?.trim().orEmpty()
        val publishedAt = root.stringOrNull("publishedAt")?.trim().orEmpty()
        if (versionCode <= 0 || versionName.isBlank() || versionName.length > 40) return null
        if (apkFileName != "KharuiMuse.apk") return null
        if (apkSize !in UpdatePolicy.MIN_APK_BYTES..UpdatePolicy.MAX_APK_BYTES) return null
        if (!UpdatePolicy.isValidSha256(sha256)) return null
        if (releaseNotes.length > 8_000 || publishedAt.length > 64) return null
        return UpdateMetadata(
            versionCode, versionName, apkFileName, apkSize, sha256, releaseNotes, publishedAt,
        )
    }

    /** Sinkron; jalankan dari IO. Null berarti jaringan/HTTP/metadata gagal. */
    fun fetchMetadata(): UpdateMetadata? {
        val body = runCatching { readHttps(METADATA_URL, MAX_METADATA_BYTES) }.getOrNull()
            ?: return null
        return parseMetadataJson(String(body, Charsets.UTF_8))
    }

    /**
     * Unduh APK ke [target] sambil menghitung SHA-256. Mengembalikan null
     * bila sukses, atau pesan error. File parsial selalu dihapus saat gagal.
     * [isCancelled] diperiksa berkala; [onProgress] menerima byte terunduh.
     */
    fun downloadApk(
        metadata: UpdateMetadata,
        target: File,
        isCancelled: () -> Boolean,
        onProgress: (Long) -> Unit,
    ): String? {
        if (!UpdatePolicy.isAllowedUpdateUrl(metadata.apkUrl)) return "URL update tidak diizinkan."
        target.parentFile?.mkdirs()
        val partial = File(target.parentFile, target.name + ".part")
        partial.delete()
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            openHttps(metadata.apkUrl).use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (isCancelled()) return fail(partial, "Unduhan dibatalkan.")
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > metadata.apkSize || total > UpdatePolicy.MAX_APK_BYTES) {
                            return fail(partial, "Ukuran APK melebihi metadata update.")
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        onProgress(total)
                    }
                }
            }
            if (total != metadata.apkSize) {
                return fail(partial, "Unduhan tidak lengkap: ukuran file tidak cocok.")
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualSha.equals(metadata.sha256, ignoreCase = true)) {
                return fail(partial, "Checksum SHA-256 APK tidak cocok.")
            }
            target.delete()
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
            null
        } catch (e: Exception) {
            fail(partial, "Unduhan gagal: ${e.message ?: "koneksi terputus"}.")
        }
    }

    private fun fail(partial: File, message: String): String {
        partial.delete()
        return message
    }

    private fun readHttps(url: String, maxBytes: Int): ByteArray =
        openHttps(url).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                require(total <= maxBytes) { "Respons terlalu besar." }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }

    /** HTTPS dengan redirect manual; setiap hop host-nya divalidasi. */
    private fun openHttps(startUrl: String): java.io.InputStream {
        var current = startUrl
        repeat(6) {
            require(UpdatePolicy.isAllowedUpdateUrl(current)) { "Host update tidak diizinkan." }
            val connection = (URL(current).openConnection() as HttpsURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json, application/octet-stream")
                setRequestProperty("User-Agent", "KharuiMuse-Android")
            }
            val code = connection.responseCode
            if (code in 301..308) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                require(!location.isNullOrBlank()) { "Redirect update tidak valid." }
                current = URI(current).resolve(location).toString()
            } else {
                require(code == HttpsURLConnection.HTTP_OK) { "HTTP $code dari GitHub." }
                return connection.inputStream
            }
        }
        error("Terlalu banyak redirect update.")
    }

    private fun Map<*, *>.stringOrNull(key: String): String? = this[key] as? String
}

/** Parser JSON minimal agar metadata dapat diuji di JVM murni. */
private object MiniJson {
    private const val MAX_DEPTH = 64

    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.parseValue(0)
        parser.skipWhitespace()
        require(parser.atEnd()) { "Sisa karakter setelah JSON." }
        return value
    }

    private class Parser(private val text: String) {
        private var pos = 0
        fun atEnd(): Boolean = pos >= text.length
        fun skipWhitespace() { while (pos < text.length && text[pos].isWhitespace()) pos++ }

        fun parseValue(depth: Int): Any? {
            require(depth <= MAX_DEPTH) { "JSON terlalu dalam." }
            skipWhitespace()
            require(pos < text.length) { "JSON terpotong." }
            return when (text[pos]) {
                '{' -> parseObject(depth)
                '[' -> parseArray(depth)
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> parseNumber()
            }
        }

        private fun parseObject(depth: Int): Map<String, Any?> {
            expect('{')
            val result = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (consume('}')) return result
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace(); expect(':')
                result[key] = parseValue(depth + 1)
                skipWhitespace()
                if (consume('}')) return result
                expect(',')
            }
        }

        private fun parseArray(depth: Int): List<Any?> {
            expect('[')
            val result = ArrayList<Any?>()
            skipWhitespace()
            if (consume(']')) return result
            while (true) {
                result.add(parseValue(depth + 1))
                skipWhitespace()
                if (consume(']')) return result
                expect(',')
            }
        }

        private fun parseString(): String {
            expect('"')
            return buildString {
                while (true) {
                    require(pos < text.length) { "String JSON tidak ditutup." }
                    when (val c = text[pos++]) {
                        '"' -> return@buildString
                        '\\' -> {
                            require(pos < text.length) { "Escape JSON terpotong." }
                            when (val escaped = text[pos++]) {
                                '"' -> append('"')
                                '\\' -> append('\\')
                                '/' -> append('/')
                                'b' -> append('\b')
                                'f' -> append('\u000C')
                                'n' -> append('\n')
                                'r' -> append('\r')
                                't' -> append('\t')
                                'u' -> append(parseUnicodeEscape())
                                else -> throw IllegalArgumentException("Escape JSON tidak valid.")
                            }
                        }
                        else -> append(c)
                    }
                }
            }
        }

        private fun parseUnicodeEscape(): Char {
            require(pos + 4 <= text.length) { "Escape unicode terpotong." }
            val hex = text.substring(pos, pos + 4); pos += 4
            return hex.toIntOrNull(16)?.toChar()
                ?: throw IllegalArgumentException("Escape unicode tidak valid.")
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            require(text.startsWith(literal, pos)) { "Literal JSON tidak valid." }
            pos += literal.length
            return value
        }

        private fun parseNumber(): Number {
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            while (pos < text.length && (text[pos].isDigit() || text[pos] in ".eE+-")) pos++
            require(pos > start) { "Nilai JSON tidak valid." }
            val raw = text.substring(start, pos)
            return raw.toLongOrNull() ?: raw.toDoubleOrNull()
                ?: throw IllegalArgumentException("Angka JSON tidak valid.")
        }

        private fun expect(c: Char) {
            skipWhitespace()
            require(pos < text.length && text[pos] == c) { "Diharapkan '$c'." }
            pos++
        }

        private fun consume(c: Char): Boolean {
            skipWhitespace()
            if (pos < text.length && text[pos] == c) { pos++; return true }
            return false
        }
    }
}
