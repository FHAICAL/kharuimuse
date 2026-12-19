package id.kharui.musemulti.data.ops

/**
 * Laporan diagnostik yang aman dibagikan.
 *
 * [report] hanya menerima versi + hitungan (bukan nama akun/email/IP), dan
 * setiap string bebas yang masuk tetap dilewatkan ke [redact] sebagai jaring
 * pengaman kedua sebelum ditampilkan/disalin pengguna.
 */
object Diagnostics {

    private const val REDACTED = "[REDACTED]"

    // Blok private key PEM utuh, termasuk label BEGIN/END-nya.
    private val PRIVATE_KEY_BLOCK = Regex(
        """-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*?-----END [A-Z0-9 ]*PRIVATE KEY-----""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    // Label private key yang berdiri sendiri (bloknya terpotong/tidak lengkap).
    private val PRIVATE_KEY_LABEL = Regex(
        """-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----""",
        RegexOption.IGNORE_CASE,
    )

    // Header Cookie / Set-Cookie sampai akhir baris.
    private val COOKIE_HEADER = Regex(
        """(?im)^([ \t]*(?:set-)?cookie[ \t]*:)[^\r\n]*""",
    )

    // Header Authorization (Bearer/Basic/dll) sampai akhir baris.
    private val AUTHORIZATION_HEADER = Regex(
        """(?im)^([ \t]*authorization[ \t]*:)[^\r\n]*""",
    )

    private val EMAIL = Regex(
        """[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""",
    )

    // Query (dan fragment) URL: skema+host+path dipertahankan, sisanya dibuang
    // karena di sanalah token sesi biasanya menempel.
    private val URL_QUERY = Regex(
        """(https?://[^\s?#]+)\?[^\s#]*(?:#[^\s]*)?""",
        RegexOption.IGNORE_CASE,
    )

    // Pasangan kunci=nilai yang jelas-jelas rahasia, di luar URL sekalipun.
    private val SECRET_PAIR = Regex(
        """(?i)\b(password|passwd|pwd|token|access_token|refresh_token|api[_-]?key|secret|session|cookie)([ \t]*[:=][ \t]*)[^\s&;,]+""",
    )

    // JWT (tiga segmen base64url dipisah titik).
    private val JWT = Regex(
        """\beyJ[A-Za-z0-9_\-]+\.[A-Za-z0-9_\-]+\.[A-Za-z0-9_\-]+\b""",
    )

    private val IPV4 = Regex(
        """\b(?:\d{1,3}\.){3}\d{1,3}\b""",
    )

    // IPv6 penuh/terkompresi. Bentuk tanpa "::" mensyaratkan minimal satu
    // huruf hex agar jam (12:30:45) tidak ikut teredaksi.
    private val IPV6 = Regex(
        """(?i)\b(?:(?=[0-9a-f:]*[a-f])(?:[0-9a-f]{1,4}:){2,7}[0-9a-f]{1,4}""" +
            """|(?:[0-9a-f]{1,4}:){1,7}:|:(?::[0-9a-f]{1,4}){1,7}|::1)\b""",
    )

    // Token/base64/hex panjang (>= 32 karakter) tanpa spasi.
    private val LONG_TOKEN = Regex(
        """(?<![A-Za-z0-9+/=_\-])[A-Za-z0-9+/_-]{32,}={0,2}(?![A-Za-z0-9+/=_\-])""",
    )

    /**
     * Menyensor email, query URL, token/base64 panjang (>= 32 karakter),
     * private key, header cookie/authorization, pasangan rahasia, dan alamat IP.
     * Teks biasa yang pendek dibiarkan apa adanya.
     */
    fun redact(text: String): String {
        var result = text
        result = PRIVATE_KEY_BLOCK.replace(result, REDACTED)
        result = PRIVATE_KEY_LABEL.replace(result, REDACTED)
        result = COOKIE_HEADER.replace(result) { "${it.groupValues[1]} $REDACTED" }
        result = AUTHORIZATION_HEADER.replace(result) { "${it.groupValues[1]} $REDACTED" }
        result = EMAIL.replace(result, REDACTED)
        result = URL_QUERY.replace(result) { "${it.groupValues[1]}?$REDACTED" }
        result = SECRET_PAIR.replace(result) {
            "${it.groupValues[1]}${it.groupValues[2]}$REDACTED"
        }
        result = JWT.replace(result, REDACTED)
        result = IPV4.replace(result, REDACTED)
        result = IPV6.replace(result, REDACTED)
        result = LONG_TOKEN.replace(result, REDACTED)
        return result
    }

    /**
     * Laporan teks polos untuk dibagikan saat troubleshooting.
     *
     * Sengaja tidak ada parameter nama akun/email/IP: yang dilaporkan hanya
     * versi, status rute, dan hitungan. [events] adalah baris kejadian bebas
     * (mis. "sesi slot 2 gagal dimuat") dan tetap diredaksi satu per satu.
     */
    fun report(
        appVersion: String,
        versionCode: Int,
        androidVersion: String,
        webViewVersion: String?,
        routeStatus: String,
        accountCount: Int,
        profileCount: Int,
        events: List<String>,
    ): String = buildString {
        appendLine("KharuiMuse diagnostics")
        appendLine("App version: ${redact(appVersion)} ($versionCode)")
        appendLine("Android version: ${redact(androidVersion)}")
        appendLine(
            "WebView version: " +
                (webViewVersion?.takeIf { it.isNotBlank() }?.let { redact(it) }
                    ?: "tidak diketahui"),
        )
        appendLine("Route status: ${redact(routeStatus)}")
        appendLine("Accounts: $accountCount")
        appendLine("Profiles: $profileCount")
        appendLine("Events:")
        if (events.isEmpty()) {
            appendLine("- (tidak ada)")
        } else {
            events.forEach { appendLine("- ${redact(it)}") }
        }
    }.trimEnd()
}
