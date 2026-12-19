package id.kharui.musemulti.data.route

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Probe IP publik lewat HTTPS, untuk membuktikan IP keluar benar-benar
 * berubah sesudah tunnel aktif (dan kembali sesudah VPN dimatikan).
 *
 * Beberapa endpoint dicoba berurutan; hasil pertama yang berbentuk alamat IP
 * sah yang dipakai. Semua kegagalan (jaringan, HTTP bukan 200, isi bukan IP)
 * menghasilkan `null`, bukan exception — pemanggil menampilkan "IP tidak
 * diketahui" dan tidak menganggap tunnel terbukti hanya dari probe gagal.
 *
 * Tidak ada logging: IP pengguna tidak ditulis ke log.
 */
object IpProbe {

    // Urutan: IPv4 dulu (paling umum untuk perbandingan sebelum/sesudah),
    // lalu endpoint yang dapat mengembalikan IPv6.
    private val ENDPOINTS = listOf(
        "https://api.ipify.org",
        "https://api64.ipify.org",
        "https://icanhazip.com",
    )

    /** Respons IP sah sangat pendek; baca dibatasi supaya tidak menelan body besar. */
    private const val MAX_RESPONSE_BYTES = 128

    /**
     * Ambil IP publik saat ini, atau `null` bila semua endpoint gagal.
     *
     * [timeoutMs] adalah anggaran total untuk seluruh percobaan, bukan per
     * endpoint. Fungsi ini memblokir thread pemanggil (I/O jaringan):
     * panggil dari background thread / dispatcher IO, jangan dari main thread.
     */
    fun fetchPublicIp(timeoutMs: Int = 8000): String? {
        if (timeoutMs <= 0) return null
        val deadlineNanos = System.nanoTime() + timeoutMs.toLong() * 1_000_000L

        for (endpoint in ENDPOINTS) {
            val remainingMs = (deadlineNanos - System.nanoTime()) / 1_000_000L
            if (remainingMs <= 0) break
            val ip = fetchFrom(endpoint, remainingMs.toInt().coerceAtLeast(1))
            if (ip != null) return ip
        }
        return null
    }

    private fun fetchFrom(endpoint: String, timeoutMs: Int): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                // Redirect tidak diikuti: endpoint HTTPS yang dikenal harus
                // menjawab langsung; menghindari penurunan ke HTTP / host lain.
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "KharuiMuse")
                setRequestProperty("Accept", "text/plain")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return null
            }
            val body = connection.inputStream.use { readLimited(it) }
            body.trim().takeIf { isValidIp(it) }
        } catch (e: Exception) {
            // Kegagalan probe bukan kegagalan tunnel: coba endpoint berikutnya.
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun readLimited(input: InputStream): String {
        val buffer = ByteArray(MAX_RESPONSE_BYTES)
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return String(buffer, 0, total, Charsets.UTF_8)
    }

    // --- Validasi IP sederhana (tanpa DNS lookup) ---------------------------

    private fun isValidIp(value: String): Boolean =
        isValidIpv4(value) || isValidIpv6(value)

    private fun isValidIpv4(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.length in 1..3 &&
                part.all { it in '0'..'9' } &&
                (part.length == 1 || part.first() != '0') &&
                (part.toIntOrNull() ?: -1) in 0..255
        }
    }

    private fun isValidIpv6(value: String): Boolean {
        if (value.isEmpty() || !value.contains(':')) return false
        if (value.any { it.isWhitespace() || it == '%' }) return false
        if (value.contains(":::")) return false

        fun countGroups(part: String, allowTrailingIpv4: Boolean): Int? {
            if (part.isEmpty()) return 0
            val groups = part.split(':')
            var count = 0
            for ((i, group) in groups.withIndex()) {
                if (group.contains('.')) {
                    if (!allowTrailingIpv4 || i != groups.lastIndex) return null
                    if (!isValidIpv4(group)) return null
                    count += 2
                } else {
                    if (group.length !in 1..4) return null
                    if (group.any { it !in HEX_DIGITS }) return null
                    count += 1
                }
            }
            return count
        }

        val doubleColon = value.indexOf("::")
        return if (doubleColon >= 0) {
            if (value.indexOf("::", doubleColon + 2) >= 0) return false
            val head = countGroups(value.substring(0, doubleColon), allowTrailingIpv4 = false)
            val tail = countGroups(value.substring(doubleColon + 2), allowTrailingIpv4 = true)
            if (head == null || tail == null) return false
            head + tail < 8
        } else {
            countGroups(value, allowTrailingIpv4 = true) == 8
        }
    }

    private val HEX_DIGITS: Set<Char> =
        (('0'..'9') + ('a'..'f') + ('A'..'F')).toSet()
}
