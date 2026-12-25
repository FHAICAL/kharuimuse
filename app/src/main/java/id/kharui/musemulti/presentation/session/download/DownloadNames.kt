package id.kharui.musemulti.presentation.session.download

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * Penentuan nama file unduhan yang aman.
 *
 * Murni Kotlin/JVM (tanpa dependensi Android) agar bisa diuji unit test JVM.
 * Urutan sumber nama di [fileName]:
 * 1. `filename*` (RFC 5987) pada Content-Disposition,
 * 2. `filename` pada Content-Disposition,
 * 3. segmen path terakhir URL (query/fragment dibuang),
 * 4. [fileName] fallbackBase.
 *
 * Hasil [fileName] selalu tidak kosong. Bila MIME dikenal, nama tidak
 * berakhiran `.bin`: ekstensi MIME ditambahkan bila nama belum berekstensi,
 * dan `.bin` diganti ekstensi MIME. Ekstensi asli yang sudah ada dipertahankan
 * walaupun berbeda dari MIME.
 */
object DownloadNames {

    /** Batas panjang nama file (karakter); ekstensi dipertahankan saat memotong. */
    private const val MAX_NAME_LENGTH = 200

    private val ILLEGAL_CHARS = setOf('<', '>', ':', '"', '/', '\\', '|', '?', '*')

    private val EXTENSION_REGEX = Regex("[A-Za-z0-9]{1,10}")

    // filename*=... (RFC 5987) harus dicari sebelum filename= biasa.
    private val FILENAME_STAR_REGEX =
        Regex("""(?i)filename\*\s*=\s*(?:"([^"]*)"|([^;]*))""")
    private val FILENAME_REGEX =
        Regex("""(?i)filename(?!\*)\s*=\s*(?:"((?:\\.|[^"\\])*)"|([^;]*))""")

    /**
     * Menentukan nama file akhir dari URL / Content-Disposition / MIME.
     * Semua parameter boleh null; [fallbackBase] dipakai bila tidak ada
     * sumber nama yang usable (ekstensi MIME tetap ditambahkan bila dikenal).
     */
    fun fileName(
        url: String?,
        contentDisposition: String?,
        mimeType: String?,
        fallbackBase: String = "kharuimuse-download",
    ): String {
        val mimeExtension = extensionForMime(mimeType)

        val candidate = nameFromContentDisposition(contentDisposition)
            ?: nameFromUrl(url)

        // Nama yang hanya berupa ekstensi (mis. ".png") tidak punya basis nama.
        var extensionOnly: String? = null
        var base = candidate?.let { sanitize(it) }.orEmpty()
        if (base.isNotEmpty() && !base.contains('.') &&
            candidate!!.trim().startsWith(".") &&
            EXTENSION_REGEX.matches(base) &&
            (base.lowercase() in MIME_EXTENSIONS.values ||
                base.lowercase() in EXTRA_KNOWN_EXTENSIONS)
        ) {
            extensionOnly = base.lowercase()
            base = ""
        }

        if (base.isEmpty()) {
            base = sanitize(fallbackBase).ifEmpty { "kharuimuse-download" }
            // fallbackBase bisa saja sudah berekstensi; jangan dobel di bawah.
            val ext = extensionOnly ?: mimeExtension
            return if (ext != null && extensionOf(base) == null) {
                truncatePreservingExtension("$base.$ext")
            } else {
                base
            }
        }

        val existingExtension = extensionOf(base)
        return when {
            existingExtension == null ->
                if (mimeExtension != null) {
                    truncatePreservingExtension("$base.$mimeExtension")
                } else {
                    base
                }
            // Hindari .bin bila MIME dikenal dan punya ekstensi yang lebih tepat.
            existingExtension.equals("bin", ignoreCase = true) &&
                mimeExtension != null &&
                !mimeExtension.equals("bin", ignoreCase = true) ->
                truncatePreservingExtension(
                    base.dropLast(existingExtension.length) + mimeExtension
                )
            else -> base
        }
    }

    /**
     * Membersihkan satu nama file: membuang komponen path (termasuk traversal
     * `../`), karakter kontrol, dan karakter ilegal `<>:"/\|?*` (diganti `_`).
     * Titik/spasi di awal dan akhir dibuang, spasi berurutan diringkas, dan
     * panjang dibatasi [MAX_NAME_LENGTH] karakter dengan ekstensi dipertahankan.
     *
     * Mengembalikan string kosong bila tidak ada yang tersisa; pemanggil yang
     * butuh jaminan tidak kosong memakai [fileName].
     */
    fun sanitize(name: String?): String {
        if (name.isNullOrEmpty()) return ""

        // Buang path: ambil segmen setelah '/' atau '\' terakhir.
        var result = name.substringAfterLast('/').substringAfterLast('\\')

        val builder = StringBuilder(result.length)
        var lastWasSpace = false
        for (ch in result) {
            when {
                ch.code < 0x20 || ch.code == 0x7F || ch == '\uFFFD' -> Unit // buang kontrol
                ch in ILLEGAL_CHARS -> {
                    builder.append('_')
                    lastWasSpace = false
                }
                ch.isWhitespace() -> {
                    if (!lastWasSpace) builder.append(' ')
                    lastWasSpace = true
                }
                else -> {
                    builder.append(ch)
                    lastWasSpace = false
                }
            }
        }
        result = builder.toString().trim(' ', '.')
        if (result.isEmpty()) return ""
        return truncatePreservingExtension(result)
    }

    /**
     * Ekstensi file (tanpa titik, huruf kecil) untuk [mime], atau null bila
     * MIME tidak dikenal / generik (`application/octet-stream`, wildcard, kosong).
     * Parameter MIME seperti `; charset=utf-8` diabaikan.
     */
    fun extensionForMime(mime: String?): String? {
        val normalized = mime
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.contains('/') }
            ?: return null
        MIME_EXTENSIONS[normalized]?.let { return it }

        // Cadangan terbatas: subtipe gambar/video yang berupa token sederhana
        // umumnya sama dengan ekstensinya (mis. image/jxl -> jxl,
        // video/x-flv -> flv). Tipe lain tidak ditebak agar tidak menghasilkan
        // ekstensi ngawur dari vendor MIME.
        val type = normalized.substringBefore('/')
        var subtype = normalized.substringAfter('/').substringBefore('+')
        if (subtype.startsWith("x-")) subtype = subtype.removePrefix("x-")
        if ((type == "image" || type == "video") && EXTENSION_REGEX.matches(subtype)) {
            return subtype
        }
        return null
    }

    /**
     * Subfolder di dalam Download/KharuiMuse berdasarkan MIME, dengan
     * ekstensi nama file sebagai cadangan bila MIME generik/kosong.
     */
    fun subfolderFor(fileName: String, mimeType: String?): String {
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase()
        val extension = extensionOf(fileName)?.lowercase()
        return when {
            mime?.startsWith("image/") == true || extension in IMAGE_EXTENSIONS -> "Gambar"
            mime?.startsWith("video/") == true || extension in VIDEO_EXTENSIONS -> "Video"
            mime?.startsWith("audio/") == true || extension in AUDIO_EXTENSIONS -> "Audio"
            mime in DOCUMENT_MIMES || mime?.startsWith("text/") == true ||
                extension in DOCUMENT_EXTENSIONS -> "Dokumen"
            else -> "Lainnya"
        }
    }

    /**
     * Mengembalikan [name] bila belum dipakai menurut [exists], atau varian
     * `nama (1).ext`, `nama (2).ext`, dan seterusnya. [name] diasumsikan
     * sudah bersih (hasil [fileName]/[sanitize]).
     */
    fun uniqueName(name: String, exists: (String) -> Boolean): String {
        val clean = sanitize(name).ifEmpty { "kharuimuse-download" }
        if (!exists(clean)) return clean

        val extension = extensionOf(clean)
        val base = if (extension != null) {
            clean.dropLast(extension.length + 1)
        } else {
            clean
        }
        val suffixExtension = if (extension != null) ".$extension" else ""

        for (i in 1..9999) {
            val suffix = " ($i)$suffixExtension"
            val maxBase = (MAX_NAME_LENGTH - suffix.length).coerceAtLeast(1)
            val candidate = base.take(maxBase).trimEnd(' ', '.') + suffix
            if (!exists(candidate)) return candidate
        }
        // Praktis tidak tercapai; penanda waktu agar tetap unik.
        val suffix = " (${System.currentTimeMillis()})$suffixExtension"
        val maxBase = (MAX_NAME_LENGTH - suffix.length).coerceAtLeast(1)
        return base.take(maxBase).trimEnd(' ', '.') + suffix
    }

    // ------------------------------------------------------------------
    // Sumber nama
    // ------------------------------------------------------------------

    private fun nameFromContentDisposition(contentDisposition: String?): String? {
        if (contentDisposition.isNullOrBlank()) return null

        FILENAME_STAR_REGEX.find(contentDisposition)?.let { match ->
            val raw = (match.groupValues[1].ifEmpty { match.groupValues[2] }).trim()
            decodeRfc5987(raw)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        FILENAME_REGEX.find(contentDisposition)?.let { match ->
            val quoted = match.groupValues[1]
            val raw = if (quoted.isNotEmpty()) {
                // Lepas escape quoted-string: \" -> ", \\ -> \.
                quoted.replace(Regex("""\\(.)"""), "$1")
            } else {
                match.groupValues[2].trim()
            }
            if (raw.isNotBlank()) {
                return percentDecode(raw, StandardCharsets.UTF_8)
            }
        }
        return null
    }

    private fun nameFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        // Buang fragment lalu query; query bisa berisi token dan bukan nama file.
        val path = url.trim().substringBefore('#').substringBefore('?')
        val segment = path.substringAfterLast('/')
        if (segment.isBlank()) return null
        return percentDecode(segment, StandardCharsets.UTF_8)
            .takeIf { it.isNotBlank() }
    }

    /**
     * Decode nilai RFC 5987 `charset'bahasa'nilai%20terenkode`.
     * Charset tidak dikenal diganti UTF-8. Mengembalikan null bila kosong.
     */
    private fun decodeRfc5987(value: String): String? {
        if (value.isBlank()) return null
        val firstQuote = value.indexOf('\'')
        val secondQuote = if (firstQuote >= 0) value.indexOf('\'', firstQuote + 1) else -1
        if (firstQuote < 0 || secondQuote < 0) {
            return percentDecode(value, StandardCharsets.UTF_8)
        }
        val charsetName = value.substring(0, firstQuote).trim()
        val charset = try {
            if (charsetName.isEmpty()) StandardCharsets.UTF_8 else Charset.forName(charsetName)
        } catch (e: Exception) {
            StandardCharsets.UTF_8
        }
        val encoded = value.substring(secondQuote + 1)
        return percentDecode(encoded, charset)
    }

    /**
     * Percent-decode yang aman: hanya urutan `%XX` valid yang didecode,
     * `%` yang tidak valid dibiarkan apa adanya, dan `+` TIDAK diubah menjadi
     * spasi (ini path/nama file, bukan form encoding). Byte hasil decode
     * dibaca dengan [charset]; byte rusak menjadi U+FFFD yang kemudian
     * dibuang oleh [sanitize].
     */
    private fun percentDecode(value: String, charset: Charset): String {
        if (!value.contains('%')) return value
        val bytes = ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '%' && i + 2 < value.length) {
                val hi = Character.digit(value[i + 1], 16)
                val lo = Character.digit(value[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    bytes.write(hi * 16 + lo)
                    i += 3
                    continue
                }
            }
            val codePoint = Character.codePointAt(value, i)
            bytes.write(String(Character.toChars(codePoint)).toByteArray(StandardCharsets.UTF_8))
            i += Character.charCount(codePoint)
        }
        return String(bytes.toByteArray(), charset)
    }

    // ------------------------------------------------------------------
    // Ekstensi & pemotongan
    // ------------------------------------------------------------------

    /** Ekstensi (tanpa titik) bila [name] berakhiran `.ext` yang masuk akal. */
    private fun extensionOf(name: String): String? {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return null
        val ext = name.substring(dot + 1)
        return ext.takeIf { EXTENSION_REGEX.matches(it) }
    }

    private fun truncatePreservingExtension(name: String): String {
        if (name.length <= MAX_NAME_LENGTH) return name
        val extension = extensionOf(name)
        return if (extension != null) {
            val suffix = ".$extension"
            name.dropLast(suffix.length)
                .take(MAX_NAME_LENGTH - suffix.length)
                .trimEnd(' ', '.') + suffix
        } else {
            name.take(MAX_NAME_LENGTH).trimEnd(' ', '.')
        }
    }

    private val IMAGE_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "avif", "heic", "heif", "tif", "tiff", "ico",
    )
    private val VIDEO_EXTENSIONS = setOf(
        "mp4", "webm", "mkv", "mov", "avi", "3gp", "m4v", "mpg", "mpeg", "ogv",
    )
    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "wav", "ogg", "m4a", "aac", "flac", "opus", "mid", "midi", "amr",
    )
    private val DOCUMENT_EXTENSIONS = setOf(
        "pdf", "txt", "md", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "odt", "ods", "odp", "csv", "rtf", "epub", "mobi", "html", "htm", "json", "xml",
    )
    private val DOCUMENT_MIMES = setOf(
        "application/pdf", "application/rtf", "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-powerpoint",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.oasis.opendocument.text",
        "application/vnd.oasis.opendocument.spreadsheet",
        "application/vnd.oasis.opendocument.presentation",
        "application/epub+zip", "application/x-mobipocket-ebook",
        "application/json", "application/xml",
    )

    /** Ekstensi dikenal tambahan untuk deteksi nama yang hanya berupa ekstensi. */
    private val EXTRA_KNOWN_EXTENSIONS = setOf(
        "jpeg", "tif", "mpeg", "htm", "bin", "webp", "mp4", "mp3", "wav",
    )

    private val MIME_EXTENSIONS: Map<String, String> = mapOf(
        // Gambar
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "image/jpg" to "jpg",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "image/bmp" to "bmp",
        "image/x-ms-bmp" to "bmp",
        "image/svg+xml" to "svg",
        "image/avif" to "avif",
        "image/heic" to "heic",
        "image/heif" to "heif",
        "image/tiff" to "tiff",
        "image/x-icon" to "ico",
        "image/vnd.microsoft.icon" to "ico",
        // Video
        "video/mp4" to "mp4",
        "video/webm" to "webm",
        "video/x-matroska" to "mkv",
        "video/quicktime" to "mov",
        "video/x-msvideo" to "avi",
        "video/3gpp" to "3gp",
        "video/x-m4v" to "m4v",
        "video/mpeg" to "mpg",
        "video/ogg" to "ogv",
        // Audio
        "audio/mpeg" to "mp3",
        "audio/mp3" to "mp3",
        "audio/wav" to "wav",
        "audio/x-wav" to "wav",
        "audio/wave" to "wav",
        "audio/ogg" to "ogg",
        "audio/mp4" to "m4a",
        "audio/x-m4a" to "m4a",
        "audio/aac" to "aac",
        "audio/flac" to "flac",
        "audio/x-flac" to "flac",
        "audio/opus" to "opus",
        "audio/midi" to "mid",
        "audio/x-midi" to "mid",
        "audio/amr" to "amr",
        // Dokumen & teks
        "application/pdf" to "pdf",
        "text/plain" to "txt",
        "text/html" to "html",
        "text/css" to "css",
        "text/csv" to "csv",
        "text/markdown" to "md",
        "application/json" to "json",
        "application/xml" to "xml",
        "text/xml" to "xml",
        "application/rtf" to "rtf",
        "text/rtf" to "rtf",
        "application/msword" to "doc",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
        "application/vnd.ms-excel" to "xls",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
        "application/vnd.ms-powerpoint" to "ppt",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
        "application/vnd.oasis.opendocument.text" to "odt",
        "application/vnd.oasis.opendocument.spreadsheet" to "ods",
        "application/vnd.oasis.opendocument.presentation" to "odp",
        "application/epub+zip" to "epub",
        "application/x-mobipocket-ebook" to "mobi",
        // Arsip & paket
        "application/zip" to "zip",
        "application/x-zip-compressed" to "zip",
        "application/x-rar-compressed" to "rar",
        "application/vnd.rar" to "rar",
        "application/x-7z-compressed" to "7z",
        "application/x-tar" to "tar",
        "application/gzip" to "gz",
        "application/x-gzip" to "gz",
        "application/vnd.android.package-archive" to "apk",
        // Font
        "font/woff" to "woff",
        "font/woff2" to "woff2",
        "font/ttf" to "ttf",
        "font/otf" to "otf",
        "application/font-woff" to "woff",
        "application/font-woff2" to "woff2",
        // Sengaja TIDAK dipetakan: application/octet-stream dan tipe generik
        // lain mengembalikan null agar nama tidak berakhiran .bin.
    )
}
