package id.kharui.musemulti.data.ops

import id.kharui.musemulti.BuildConfig

import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * Informasi rilis build terbaru dari GitHub.
 *
 * Field asset bernilai null/0 bila rilis tidak membawa asset
 * `KharuiMuse.apk`. [assetDigest] mengikuti field `digest` GitHub
 * (mis. `sha256:...`) dan bisa null pada rilis lama.
 */
data class ReleaseInfo(
    val tagName: String,
    val name: String,
    val htmlUrl: String,
    val publishedAt: String,
    val assetName: String?,
    val assetSize: Long,
    val assetDigest: String?,
    val assetUpdatedAt: String?,
)

/**
 * Pemeriksa update: hanya MEMBACA metadata rilis `build-terbaru` dari
 * GitHub API. Tidak mengunduh dan tidak menginstal apa pun — keputusan
 * dan tindakan update sepenuhnya di tangan pengguna/UI.
 */
object UpdateChecker {

    val RELEASE_PAGE_URL: String = BuildConfig.UPDATE_RELEASE_URL
    private val LATEST_BUILD_URL =
        "https://api.github.com/repos/FHAICAL/kharuimuse/releases/tags/" +
            BuildConfig.UPDATE_RELEASE_TAG
    private val ASSET_NAME = BuildConfig.UPDATE_ASSET_NAME
    private const val TIMEOUT_MS = 10_000
    private const val MAX_BODY_BYTES = 1_048_576

    /**
     * Mem-parse JSON rilis GitHub. Mengembalikan null bila JSON tidak valid
     * atau tidak membawa `tag_name`.
     */
    fun parseReleaseJson(json: String): ReleaseInfo? {
        val root = try {
            MiniJson.parse(json) as? Map<*, *> ?: return null
        } catch (e: Exception) {
            return null
        }
        val tagName = root.stringOrNull("tag_name")?.takeIf { it.isNotBlank() }
            ?: return null
        val asset = (root["assets"] as? List<*>)
            ?.filterIsInstance<Map<*, *>>()
            ?.firstOrNull { it.stringOrNull("name") == ASSET_NAME }
        return ReleaseInfo(
            tagName = tagName,
            name = root.stringOrNull("name")?.takeIf { it.isNotBlank() } ?: tagName,
            htmlUrl = root.stringOrNull("html_url") ?: "",
            publishedAt = root.stringOrNull("published_at") ?: "",
            assetName = asset?.stringOrNull("name"),
            assetSize = (asset?.get("size") as? Number)?.toLong() ?: 0L,
            assetDigest = asset?.stringOrNull("digest"),
            assetUpdatedAt = asset?.stringOrNull("updated_at"),
        )
    }

    /**
     * Mengambil metadata rilis `build-terbaru` lewat HTTPS.
     *
     * Panggilan jaringan sinkron — jalankan dari dispatcher IO, bukan main
     * thread. Mengembalikan null pada kegagalan jaringan/HTTP/parse apa pun.
     */
    fun fetchLatestBuild(): ReleaseInfo? {
        var connection: HttpsURLConnection? = null
        return try {
            connection = (URL(LATEST_BUILD_URL).openConnection() as HttpsURLConnection)
                .apply {
                    requestMethod = "GET"
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "KharuiMuse-Android")
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                }
            if (connection.responseCode != HttpsURLConnection.HTTP_OK) {
                null
            } else {
                val body = connection.inputStream.use { input ->
                    val buffer = ByteArray(MAX_BODY_BYTES + 1)
                    var total = 0
                    while (total < buffer.size) {
                        val read = input.read(buffer, total, buffer.size - total)
                        if (read < 0) break
                        total += read
                    }
                    if (total > MAX_BODY_BYTES) {
                        null
                    } else {
                        String(buffer, 0, total, Charsets.UTF_8)
                    }
                }
                body?.let { parseReleaseJson(it) }
            }
        } catch (e: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun Map<*, *>.stringOrNull(key: String): String? = this[key] as? String
}

/**
 * Parser JSON minimal (objek/array/string/angka/boolean/null) agar parsing
 * rilis bisa diuji di JVM murni tanpa org.json Android. Bukan parser JSON
 * umum untuk data tak tepercaya berukuran besar — kedalaman dibatasi.
 */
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

        fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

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
                skipWhitespace()
                expect(':')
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
                                else -> throw IllegalArgumentException(
                                    "Escape JSON tidak valid: \\$escaped",
                                )
                            }
                        }
                        else -> append(c)
                    }
                }
            }
        }

        private fun parseUnicodeEscape(): Char {
            require(pos + 4 <= text.length) { "Escape unicode terpotong." }
            val hex = text.substring(pos, pos + 4)
            pos += 4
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
            while (pos < text.length &&
                (text[pos].isDigit() || text[pos] in ".eE+-")
            ) {
                pos++
            }
            require(pos > start) { "Nilai JSON tidak valid." }
            val raw = text.substring(start, pos)
            return raw.toLongOrNull()
                ?: raw.toDoubleOrNull()
                ?: throw IllegalArgumentException("Angka JSON tidak valid: $raw")
        }

        private fun expect(c: Char) {
            skipWhitespace()
            require(pos < text.length && text[pos] == c) { "Diharapkan '$c'." }
            pos++
        }

        private fun consume(c: Char): Boolean {
            skipWhitespace()
            if (pos < text.length && text[pos] == c) {
                pos++
                return true
            }
            return false
        }
    }
}
