package id.kharui.musemulti.data.route

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Integrasi Tes IP Risk memakai laporan publik iprisk.top.
 *
 * API resmi IPRisk memerlukan akun/plan, jadi KharuiMuse tidak memakai API
 * key dan tidak melakukan scraping berkala. Satu request HTML hanya dibuat
 * saat pengguna menekan tombol untuk IP publik yang sedang dipakai aplikasi.
 * Hasil terakhir di-cache per IP oleh [IpRiskCache].
 */
data class IpRiskReport(
    val ip: String,
    val score: Int,
    val verdict: String?,
    val checkedAtText: String?,
    val checkedAtEpochMs: Long?,
    val coverageSources: Int?,
    val ipType: String?,
    val country: String?,
    val city: String?,
    val isp: String?,
    val asn: String?,
    val proxyVpn: String?,
    val proxyType: String?,
    val datacenter: String?,
    val needsAttentionCount: Int?,
    val attentionSignals: List<String>,
    val passedChecksCount: Int?,
    val reportUrl: String,
    val fetchedAtEpochMs: Long,
) {
    /** Snapshot dianggap lama bila waktu checked lebih dari 24 jam lalu. */
    fun isStale(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        val checked = checkedAtEpochMs ?: return false
        return nowEpochMs - checked > STALE_AFTER_MS
    }

    /** Label ringkas mengikuti rentang publik IPRisk, tanpa klaim aman mutlak. */
    val healthLabel: String
        get() = when (score) {
            in 85..100 -> "Reputasi tinggi"
            in 70..84 -> "Umumnya bersih"
            in 55..69 -> "Perlu ditinjau"
            in 40..54 -> "Beberapa sinyal risiko"
            in 20..39 -> "Risiko tinggi"
            else -> "Risiko sangat tinggi"
        }

    companion object {
        const val STALE_AFTER_MS: Long = 24L * 60L * 60L * 1_000L
    }
}

sealed interface IpRiskTestResult {
    data class Success(
        val report: IpRiskReport,
        val routeLabel: String,
        val fromCache: Boolean,
        val refreshTooSoon: Boolean = false,
    ) : IpRiskTestResult

    data class Failure(
        val message: String,
        val reportUrl: String? = null,
    ) : IpRiskTestResult
}

/**
 * Cache memori hasil terakhir per IP.
 *
 * Ketukan biasa memakai hasil berumur <30 menit. Refresh manual tetap
 * dibatasi minimal 60 detik sejak request terakhir untuk IP yang sama.
 */
class IpRiskCache(
    private val ttlMs: Long = 30L * 60L * 1_000L,
    private val minRefreshMs: Long = 60L * 1_000L,
) {
    private val entries = mutableMapOf<String, IpRiskReport>()

    @Synchronized
    fun get(ip: String, forceRefresh: Boolean, nowEpochMs: Long): CachedIpRisk? {
        val report = entries[ip] ?: return null
        val age = nowEpochMs - report.fetchedAtEpochMs
        return when {
            age < 0L -> CachedIpRisk(report, refreshTooSoon = true)
            !forceRefresh && age < ttlMs -> CachedIpRisk(report, refreshTooSoon = false)
            forceRefresh && age < minRefreshMs -> CachedIpRisk(report, refreshTooSoon = true)
            else -> null
        }
    }

    @Synchronized
    fun put(report: IpRiskReport) {
        entries[report.ip] = report
    }

    data class CachedIpRisk(
        val report: IpRiskReport,
        val refreshTooSoon: Boolean,
    )
}

object IpRiskClient {
    private const val MAX_RESPONSE_BYTES = 2_000_000
    private const val MAX_REDIRECTS = 3

    fun reportUrl(ip: String): String = "https://iprisk.top/ip/$ip?lang=en"

    /**
     * Ambil dan parse satu laporan. Fungsi memblokir thread pemanggil;
     * panggil dari background executor.
     */
    fun fetch(ip: String, timeoutMs: Int = 15_000): IpRiskTestResult {
        val url = reportUrl(ip)
        var currentUrl = url
        repeat(MAX_REDIRECTS + 1) { attempt ->
            var connection: HttpURLConnection? = null
            try {
                connection = (URI(currentUrl).toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "KharuiMuse/2.2.2 (Android; IP Risk check)")
                    setRequestProperty("Accept", "text/html,application/xhtml+xml")
                    setRequestProperty("Accept-Language", "en")
                }
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                    val next = location?.let { URI(currentUrl).resolve(it).toURL() }
                    if (attempt >= MAX_REDIRECTS || next == null ||
                        next.protocol != "https" || next.host != "iprisk.top"
                    ) {
                        return IpRiskTestResult.Failure(
                            "IPRisk mengalihkan laporan ke alamat yang tidak didukung.",
                            url,
                        )
                    }
                    currentUrl = next.toString()
                    return@repeat
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    return IpRiskTestResult.Failure(httpErrorMessage(code), url)
                }
                val html = connection.inputStream.use { readLimited(it) }
                    ?: return IpRiskTestResult.Failure(
                        "Laporan IPRisk terlalu besar untuk diproses.",
                        url,
                    )
                val report = IpRiskParser.parse(
                    html = html,
                    requestedIp = ip,
                    reportUrl = url,
                    fetchedAtEpochMs = System.currentTimeMillis(),
                ) ?: return IpRiskTestResult.Failure(
                    "Format laporan IPRisk berubah atau skor belum tersedia. " +
                        "Buka laporan lengkap untuk memeriksa langsung.",
                    url,
                )
                return IpRiskTestResult.Success(report, routeLabel = "", fromCache = false)
            } catch (e: Exception) {
                return IpRiskTestResult.Failure(
                    "Tes IP Risk gagal terhubung. Periksa jaringan/VPN lalu coba lagi.",
                    url,
                )
            } finally {
                connection?.disconnect()
            }
        }
        return IpRiskTestResult.Failure("Tes IP Risk gagal mengikuti pengalihan laporan.", url)
    }

    private fun httpErrorMessage(code: Int): String = when (code) {
        403 -> "IPRisk menolak request otomatis (HTTP 403). Buka laporan lengkap atau coba lagi nanti."
        404 -> "IPRisk belum mempunyai laporan untuk IP ini (HTTP 404)."
        429 -> "IPRisk membatasi request (HTTP 429). Tunggu beberapa saat lalu coba lagi."
        in 500..599 -> "Server IPRisk sedang bermasalah (HTTP $code). Coba lagi nanti."
        else -> "IPRisk mengembalikan HTTP $code. Coba lagi nanti."
    }

    private fun readLimited(input: InputStream): String? {
        val buffer = ByteArray(16_384)
        val output = java.io.ByteArrayOutputStream()
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (output.size() + read > MAX_RESPONSE_BYTES) return null
            output.write(buffer, 0, read)
        }
        return output.toString(Charsets.UTF_8.name())
    }
}

/**
 * Parser defensif laporan HTML IPRisk.
 *
 * Prioritasnya field snapshot terstruktur (tabel/dl), lalu JSON-LD/meta/title,
 * dan terakhir pola teks. Parser tidak mengarang field yang tidak ditemukan.
 */
object IpRiskParser {

    fun parse(
        html: String,
        requestedIp: String,
        reportUrl: String,
        fetchedAtEpochMs: Long,
    ): IpRiskReport? {
        if (html.isBlank()) return null
        val fields = extractFields(html)
        val text = htmlToText(html)
        val title = extractTitle(html)
        val jsonLd = extractJsonLd(html)

        val snapshotIp = fields["ip address"] ?: fields["ip"]
        if (snapshotIp != null && !snapshotIp.equals(requestedIp, ignoreCase = true)) {
            return null
        }

        val score = firstInt(
            fields["reputation score"],
            fields["cleanliness score"],
            fields["score"],
            Regex("""(?i)IP Reputation Check:\s*(\d{1,3})\s*/\s*100""")
                .find(title)?.groupValues?.getOrNull(1),
            Regex("""(?i)"(?:reputationScore|cleanlinessScore|score)"\s*:\s*"?(\d{1,3})""")
                .find(jsonLd)?.groupValues?.getOrNull(1),
            Regex("""(?i)Reputation Score\s*(?:\||:)?\s*(\d{1,3})\s*/\s*100""")
                .find(text)?.groupValues?.getOrNull(1),
        )?.takeIf { it in 0..100 } ?: return null

        val checkedAtText = cleanValue(
            fields["last checked"]
                ?: fields["snapshot time"]
                ?: fields["checked"]
                ?: Regex("""(?i)(?:Checked|Snapshot time|Last Checked)\s*(?:\||:)?\s*(\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}(?::\d{2})?)""")
                    .find(text)?.groupValues?.getOrNull(1),
        )

        val needsAttentionCount = firstInt(
            Regex("""(?i)Needs attention\s*(?:\||:)?\s*(\d{1,3})""")
                .find(text)?.groupValues?.getOrNull(1),
        )
        val passedChecksCount = firstInt(
            Regex("""(?i)Key passed checks\s*(?:\||:)?\s*(\d{1,3})""")
                .find(text)?.groupValues?.getOrNull(1),
        )

        return IpRiskReport(
            ip = requestedIp,
            score = score,
            verdict = cleanValue(
                fields["cleanliness level"]
                    ?: fields["verdict"]
                    ?: executiveFinding(text),
            ),
            checkedAtText = checkedAtText,
            checkedAtEpochMs = parseCheckedAt(checkedAtText),
            coverageSources = firstInt(
                Regex("""(?i)Data coverage\s*(?:\||:)?\s*(\d{1,3})\s+data sources""")
                    .find(text)?.groupValues?.getOrNull(1),
                Regex("""(?i)Sources\s*(?:\||:)?\s*(\d{1,3})\s*/\s*\d{1,3}""")
                    .find(text)?.groupValues?.getOrNull(1),
                Regex("""(?i)(\d{1,3})\s+data sources""")
                    .find(text)?.groupValues?.getOrNull(1),
            ),
            ipType = cleanValue(fields["ip type"] ?: titleType(title)),
            country = cleanValue(fields["country"]),
            city = cleanValue(fields["city estimate"] ?: fields["city"]),
            isp = cleanValue(fields["isp"] ?: fields["network"]),
            asn = cleanValue(fields["asn"]),
            proxyVpn = cleanValue(fields["proxy/vpn"] ?: fields["proxy status"]),
            proxyType = cleanValue(fields["proxy type"]),
            datacenter = cleanValue(fields["datacenter ip"] ?: fields["datacenter"]),
            needsAttentionCount = needsAttentionCount,
            attentionSignals = extractAttentionSignals(text, needsAttentionCount),
            passedChecksCount = passedChecksCount,
            reportUrl = reportUrl,
            fetchedAtEpochMs = fetchedAtEpochMs,
        )
    }

    private fun extractFields(html: String): Map<String, String> {
        val fields = mutableMapOf<String, String>()

        Regex("""(?is)<tr\b[^>]*>(.*?)</tr>""").findAll(html).forEach { row ->
            val cells = Regex("""(?is)<t[hd]\b[^>]*>(.*?)</t[hd]>""")
                .findAll(row.groupValues[1])
                .map { cleanValue(stripTags(it.groupValues[1])) }
                .filterNotNull()
                .toList()
            if (cells.size >= 2) {
                fields[normalizeLabel(cells[0])] = cells[1]
            }
        }

        Regex("""(?is)<dt\b[^>]*>(.*?)</dt>\s*<dd\b[^>]*>(.*?)</dd>""")
            .findAll(html)
            .forEach { match ->
                val label = cleanValue(stripTags(match.groupValues[1]))
                val value = cleanValue(stripTags(match.groupValues[2]))
                if (label != null && value != null) {
                    fields[normalizeLabel(label)] = value
                }
            }
        return fields
    }

    private fun extractTitle(html: String): String =
        Regex("""(?is)<title\b[^>]*>(.*?)</title>""")
            .find(html)?.groupValues?.getOrNull(1)
            ?.let { decodeEntities(stripTags(it)).trim() }
            .orEmpty()

    private fun extractJsonLd(html: String): String =
        Regex("""(?is)<script\b[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""")
            .findAll(html)
            .joinToString("\n") { it.groupValues[1] }

    private fun titleType(title: String): String? =
        Regex("""(?i)/\s*100\s*[·|:-]\s*(.+?)(?:\s*\|\s*IPRisk)?$""")
            .find(title)?.groupValues?.getOrNull(1)

    private fun executiveFinding(text: String): String? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val index = lines.indexOfFirst {
            it.contains("Executive finding", ignoreCase = true)
        }
        if (index < 0) return null
        return lines.drop(index + 1).firstOrNull { line ->
            line.length in 3..90 &&
                !line.startsWith("Signals ", ignoreCase = true) &&
                !line.startsWith("Checked", ignoreCase = true)
        }
    }

    private fun extractAttentionSignals(text: String, expectedCount: Int?): List<String> {
        if (expectedCount == 0) return emptyList()
        val start = text.indexOf("Needs attention", ignoreCase = true)
        if (start < 0) return emptyList()
        val endCandidates = listOf(
            text.indexOf("Key passed checks", start, ignoreCase = true),
            text.indexOf("Score composition", start, ignoreCase = true),
        ).filter { it > start }
        val segment = text.substring(start, endCandidates.minOrNull() ?: text.length)

        val labels = listOf(
            "IPsum threat intelligence",
            "Threat-feed consensus",
            "Scamalytics Score",
            "proxycheck Risk",
            "Residential Proxy",
            "Proxy Detection",
            "VPN Detection",
            "Tor Detection",
            "Port Exposure",
            "Abuse History",
            "Spamhaus DROP",
            "Feodo Tracker",
            "Subnet Quality",
            "Bot Detection",
            "BGP Route",
            "Blocklist.de",
            "Fraud Score",
            "IP Type",
            "DShield",
            "Blacklist",
        )
        data class Hit(val label: String, val index: Int)
        val hits = labels.flatMap { label ->
            Regex(Regex.escape(label), RegexOption.IGNORE_CASE)
                .findAll(segment)
                .map { Hit(label, it.range.first) }
                .toList()
        }.sortedBy { it.index }
            .distinctBy { it.index }

        val signals = hits.mapIndexedNotNull { index, hit ->
            val detailStart = hit.index + hit.label.length
            val detailEnd = hits.getOrNull(index + 1)?.index ?: segment.length
            val detail = segment.substring(detailStart, detailEnd)
                .replace(Regex("""\s+"""), " ")
                .replace(Regex("""\s*\d+\s*/\s*\d+\s*$"""), "")
                .trim(' ', '|', ':', '-', '⚠', '️')
            when {
                detail.isBlank() -> hit.label
                detail.length > 140 -> "${hit.label}: ${detail.take(137)}…"
                else -> "${hit.label}: $detail"
            }
        }.distinct()
        return if (expectedCount != null && expectedCount > 0) {
            signals.take(expectedCount)
        } else {
            signals.take(8)
        }
    }

    private fun parseCheckedAt(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val normalized = value.trim().replace('T', ' ').removeSuffix("Z").trim()
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd",
            "dd MMM yyyy HH:mm:ss",
            "dd MMM yyyy HH:mm",
            "MMM dd, yyyy HH:mm:ss",
            "MMM dd, yyyy HH:mm",
        )
        for (pattern in patterns) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    // IPRisk tidak selalu mencantumkan zona; UTC dipakai hanya
                    // untuk peringatan snapshot lama, teks aslinya tetap tampil.
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                return format.parse(normalized)?.time
            } catch (_: Exception) {
                // Coba pola berikutnya.
            }
        }
        return null
    }

    private fun htmlToText(html: String): String {
        var text = html
        text = Regex("""(?is)<script\b[^>]*>.*?</script>""").replace(text, "\n")
        text = Regex("""(?is)<style\b[^>]*>.*?</style>""").replace(text, "\n")
        text = Regex("""(?i)<br\s*/?>""").replace(text, "\n")
        text = Regex("""(?i)</(?:p|div|li|tr|h[1-6]|section|article|header|footer)>""")
            .replace(text, "\n")
        text = Regex("""(?i)</t[hd]>""").replace(text, " | ")
        text = stripTags(text)
        text = decodeEntities(text)
        return text.lines()
            .map { it.replace(Regex("""[ \t]+"""), " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun stripTags(value: String): String =
        Regex("""(?s)<[^>]+>""").replace(value, " ")

    private fun decodeEntities(value: String): String {
        var result = value
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&#39;", "'")
            .replace("&apos;", "'", ignoreCase = true)
            .replace("&middot;", "·", ignoreCase = true)
        result = Regex("""&#(\d+);""").replace(result) { match ->
            match.groupValues[1].toIntOrNull()
                ?.takeIf { it in 0..0x10FFFF }
                ?.let { String(Character.toChars(it)) }
                ?: match.value
        }
        result = Regex("""&#x([0-9a-fA-F]+);""").replace(result) { match ->
            match.groupValues[1].toIntOrNull(16)
                ?.takeIf { it in 0..0x10FFFF }
                ?.let { String(Character.toChars(it)) }
                ?: match.value
        }
        return result
    }

    private fun normalizeLabel(value: String): String =
        value.lowercase(Locale.US)
            .replace(Regex("""\s+"""), " ")
            .trim(' ', ':', '|')

    private fun cleanValue(value: String?): String? =
        value?.let { decodeEntities(it) }
            ?.replace(Regex("""\s+"""), " ")
            ?.trim(' ', '|')
            ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

    private fun firstInt(vararg values: String?): Int? =
        values.firstNotNullOfOrNull { value ->
            value?.let { Regex("""\d{1,3}""").find(it)?.value?.toIntOrNull() }
        }
}
