package id.kharui.musemulti.data.route

import java.util.Base64

/**
 * Parser konfigurasi WireGuard yang ketat (whitelist) untuk KharuiMuse.
 *
 * Konfigurasi `.conf` berasal dari luar aplikasi (impor pengguna / penyedia
 * VPN), jadi diperlakukan sebagai input tidak tepercaya:
 * - Tepat satu `[Interface]` dan satu `[Peer]`.
 * - Hanya key yang di-whitelist yang diterima. Key skrip wg-quick
 *   (`PostUp`, `PreUp`, `PostDown`, `PreDown`, `Table`, `SaveConfig`, …)
 *   dan key tak dikenal apa pun ditolak, bukan diabaikan diam-diam.
 * - Key duplikat dan baris tidak valid ditolak.
 * - Semua nilai divalidasi (key, CIDR, DNS, endpoint, MTU, keepalive).
 *
 * Pesan [WgConfException] tidak pernah memuat nilai dari konfigurasi,
 * sehingga aman ditampilkan/dilog: private key tidak bocor lewat error.
 * Modul ini tidak melakukan logging apa pun.
 */

/** Konfigurasi WireGuard tidak valid / tidak diizinkan. Pesannya aman ditampilkan. */
class WgConfException(message: String) : IllegalArgumentException(message)

/**
 * Hasil parse konfigurasi WireGuard yang sudah tervalidasi.
 *
 * Mengandung secret ([privateKey], [presharedKey]): jangan log objek ini.
 * [toString] sengaja meredaksi kedua secret tersebut sebagai pengaman.
 *
 * @property address daftar CIDR alamat tunnel, mis. `10.0.0.2/32`.
 * @property dns daftar IP server DNS (boleh kosong bila tidak ada di config).
 * @property endpoint `host:port` ternormalisasi (`[ipv6]:port` untuk IPv6).
 * @property endpointHost host endpoint tanpa kurung siku.
 * @property persistentKeepalive detik, 0 bila tidak ditentukan di config.
 * @property fullTunnel `true` bila [allowedIps] memuat rute default
 *   `0.0.0.0/0` atau `::/0` (termasuk bentuk nol yang ekuivalen).
 */
data class ParsedWgConf(
    val privateKey: String,
    val address: List<String>,
    val dns: List<String>,
    val mtu: Int?,
    val listenPort: Int?,
    val publicKey: String,
    val presharedKey: String?,
    val endpointHost: String,
    val endpointPort: Int,
    val endpoint: String,
    val allowedIps: List<String>,
    val persistentKeepalive: Int,
    val fullTunnel: Boolean,
) {
    /** Redaksi secret: private/preshared key tidak pernah muncul di log. */
    override fun toString(): String =
        "ParsedWgConf(privateKey=<redacted>, address=$address, dns=$dns, mtu=$mtu, " +
            "listenPort=$listenPort, publicKey=$publicKey, " +
            "presharedKey=${if (presharedKey == null) "null" else "<redacted>"}, " +
            "endpoint=$endpoint, allowedIps=$allowedIps, " +
            "persistentKeepalive=$persistentKeepalive, fullTunnel=$fullTunnel)"
}

object WgConfParser {

    /** Batas ukuran config yang diterima; config WireGuard sah jauh di bawah ini. */
    private const val MAX_CONF_CHARS = 65_536

    private const val MAX_PROFILE_NAME_CHARS = 64

    // Whitelist key per section: nama lowercase -> nama kanonis.
    // IncludedApplications/ExcludedApplications diterima saat parse (config
    // dari aplikasi WireGuard Android lazim memuatnya) tetapi TIDAK diteruskan
    // apa adanya ke runtime: buildRuntimeConf selalu menggantinya dengan
    // paket aplikasi sendiri dan membuang ExcludedApplications.
    private val INTERFACE_KEYS = mapOf(
        "privatekey" to "PrivateKey",
        "address" to "Address",
        "dns" to "DNS",
        "mtu" to "MTU",
        "listenport" to "ListenPort",
        "includedapplications" to "IncludedApplications",
        "excludedapplications" to "ExcludedApplications",
    )

    private val PEER_KEYS = mapOf(
        "publickey" to "PublicKey",
        "presharedkey" to "PresharedKey",
        "endpoint" to "Endpoint",
        "allowedips" to "AllowedIPs",
        "persistentkeepalive" to "PersistentKeepalive",
    )

    private enum class Section { INTERFACE, PEER }

    /**
     * Parse dan validasi [text] sebagai konfigurasi WireGuard satu peer.
     *
     * @throws WgConfException bila struktur/nilai tidak valid atau ada key
     *   di luar whitelist. Pesan error tidak memuat nilai konfigurasi.
     */
    fun parse(text: String): ParsedWgConf {
        if (text.length > MAX_CONF_CHARS) {
            throw WgConfException("Konfigurasi terlalu besar.")
        }
        val body = text.removePrefix("\uFEFF")
        if (body.contains('\u0000')) {
            throw WgConfException("Konfigurasi mengandung karakter tidak valid.")
        }

        var section: Section? = null
        var interfaceCount = 0
        var peerCount = 0
        val interfaceEntries = LinkedHashMap<String, String>()
        val peerEntries = LinkedHashMap<String, String>()

        body.split('\n').forEachIndexed { index, rawLine ->
            val lineNo = index + 1
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                return@forEachIndexed
            }

            if (line.startsWith("[")) {
                val name = parseSectionHeader(line)
                    ?: throw WgConfException("Header section tidak valid (baris $lineNo).")
                when (name.lowercase()) {
                    "interface" -> {
                        interfaceCount++
                        if (interfaceCount > 1) {
                            throw WgConfException("Konfigurasi harus tepat satu [Interface].")
                        }
                        section = Section.INTERFACE
                    }
                    "peer" -> {
                        peerCount++
                        if (peerCount > 1) {
                            throw WgConfException("Konfigurasi harus tepat satu [Peer].")
                        }
                        section = Section.PEER
                    }
                    else -> throw WgConfException(
                        "Section tidak diizinkan: ${safeName(name)} (baris $lineNo)."
                    )
                }
                return@forEachIndexed
            }

            val current = section
                ?: throw WgConfException("Baris di luar section (baris $lineNo).")
            val eq = line.indexOf('=')
            if (eq <= 0) {
                throw WgConfException("Baris tidak valid (baris $lineNo).")
            }
            val keyRaw = line.substring(0, eq).trim()
            val value = line.substring(eq + 1).trim()
            if (keyRaw.isEmpty() || value.isEmpty()) {
                throw WgConfException("Baris tidak valid (baris $lineNo).")
            }

            val whitelist = if (current == Section.INTERFACE) INTERFACE_KEYS else PEER_KEYS
            val canonical = whitelist[keyRaw.lowercase()]
                ?: throw WgConfException(
                    "Key tidak diizinkan di " +
                        (if (current == Section.INTERFACE) "[Interface]" else "[Peer]") +
                        ": ${safeName(keyRaw)} (baris $lineNo)."
                )
            val entries = if (current == Section.INTERFACE) interfaceEntries else peerEntries
            if (entries.put(canonical, value) != null) {
                throw WgConfException("Key duplikat: $canonical (baris $lineNo).")
            }
        }

        if (interfaceCount != 1) {
            throw WgConfException("Konfigurasi harus tepat satu [Interface].")
        }
        if (peerCount != 1) {
            throw WgConfException("Konfigurasi harus tepat satu [Peer].")
        }

        fun required(entries: Map<String, String>, key: String): String =
            entries[key] ?: throw WgConfException("Key wajib tidak ada: $key.")

        val privateKey = required(interfaceEntries, "PrivateKey")
        if (!isValidWireGuardKey(privateKey)) {
            throw WgConfException("PrivateKey tidak valid.")
        }
        val address = parseCidrList(required(interfaceEntries, "Address"), "Address")
        val dns = interfaceEntries["DNS"]?.let { parseIpList(it, "DNS") } ?: emptyList()
        val mtu = interfaceEntries["MTU"]?.let { parseIntInRange(it, "MTU", 576, 9000) }
        val listenPort = interfaceEntries["ListenPort"]
            ?.let { parseIntInRange(it, "ListenPort", 0, 65535) }
        // Divalidasi formatnya, lalu dibuang: runtime selalu memakai paket sendiri.
        interfaceEntries["IncludedApplications"]
            ?.let { parsePackageList(it, "IncludedApplications") }
        interfaceEntries["ExcludedApplications"]
            ?.let { parsePackageList(it, "ExcludedApplications") }

        val publicKey = required(peerEntries, "PublicKey")
        if (!isValidWireGuardKey(publicKey)) {
            throw WgConfException("PublicKey tidak valid.")
        }
        val presharedKey = peerEntries["PresharedKey"]?.also {
            if (!isValidWireGuardKey(it)) {
                throw WgConfException("PresharedKey tidak valid.")
            }
        }
        val (endpointHost, endpointPort) = parseEndpoint(required(peerEntries, "Endpoint"))
        val allowedIps = parseCidrList(required(peerEntries, "AllowedIPs"), "AllowedIPs")
        val persistentKeepalive = peerEntries["PersistentKeepalive"]
            ?.let { parseIntInRange(it, "PersistentKeepalive", 0, 65535) } ?: 0

        return ParsedWgConf(
            privateKey = privateKey,
            address = address,
            dns = dns,
            mtu = mtu,
            listenPort = listenPort,
            publicKey = publicKey,
            presharedKey = presharedKey,
            endpointHost = endpointHost,
            endpointPort = endpointPort,
            endpoint = formatEndpoint(endpointHost, endpointPort),
            allowedIps = allowedIps,
            persistentKeepalive = persistentKeepalive,
            fullTunnel = allowedIps.any { isDefaultRoute(it) },
        )
    }

    /**
     * Bangun konfigurasi runtime dari [parsed] yang hanya memuat key aman,
     * dengan `IncludedApplications` selalu [ownPackage] (VPN hanya untuk
     * aplikasi ini) dan tanpa `ExcludedApplications`.
     *
     * Semua field [parsed] divalidasi ulang sebelum ditulis, dan endpoint
     * direkonstruksi dari host/port — bukan menyalin string mentah — sehingga
     * [ParsedWgConf] yang dibuat manual pun tidak dapat menyuntikkan baris
     * konfigurasi tambahan (mis. key skrip) ke runtime.
     *
     * @throws WgConfException bila ada field tidak valid atau [ownPackage]
     *   bukan nama paket Android yang valid.
     */
    fun buildRuntimeConf(parsed: ParsedWgConf, ownPackage: String): String {
        if (!isValidPackageName(ownPackage)) {
            throw WgConfException("Nama paket aplikasi tidak valid.")
        }
        if (!isValidWireGuardKey(parsed.privateKey)) {
            throw WgConfException("PrivateKey tidak valid.")
        }
        if (!isValidWireGuardKey(parsed.publicKey)) {
            throw WgConfException("PublicKey tidak valid.")
        }
        if (parsed.presharedKey != null && !isValidWireGuardKey(parsed.presharedKey)) {
            throw WgConfException("PresharedKey tidak valid.")
        }
        if (parsed.address.isEmpty() || parsed.address.any { !isValidCidr(it) }) {
            throw WgConfException("Address tidak valid.")
        }
        if (parsed.dns.any { !isValidIp(it) }) {
            throw WgConfException("DNS tidak valid.")
        }
        if (parsed.mtu != null && parsed.mtu !in 576..9000) {
            throw WgConfException("MTU harus 576..9000.")
        }
        if (parsed.listenPort != null && parsed.listenPort !in 0..65535) {
            throw WgConfException("ListenPort harus 0..65535.")
        }
        if (parsed.allowedIps.isEmpty() || parsed.allowedIps.any { !isValidCidr(it) }) {
            throw WgConfException("AllowedIPs tidak valid.")
        }
        if (parsed.persistentKeepalive !in 0..65535) {
            throw WgConfException("PersistentKeepalive harus 0..65535.")
        }
        if (!isValidEndpointHost(parsed.endpointHost) || parsed.endpointPort !in 1..65535) {
            throw WgConfException("Endpoint tidak valid.")
        }

        return buildString {
            appendLine("[Interface]")
            appendLine("PrivateKey = ${parsed.privateKey}")
            appendLine("Address = ${parsed.address.joinToString(", ")}")
            if (parsed.dns.isNotEmpty()) {
                appendLine("DNS = ${parsed.dns.joinToString(", ")}")
            }
            parsed.mtu?.let { appendLine("MTU = $it") }
            parsed.listenPort?.let { appendLine("ListenPort = $it") }
            appendLine("IncludedApplications = $ownPackage")
            appendLine()
            appendLine("[Peer]")
            appendLine("PublicKey = ${parsed.publicKey}")
            parsed.presharedKey?.let { appendLine("PresharedKey = $it") }
            appendLine("Endpoint = ${formatEndpoint(parsed.endpointHost, parsed.endpointPort)}")
            appendLine("AllowedIPs = ${parsed.allowedIps.joinToString(", ")}")
            appendLine("PersistentKeepalive = ${parsed.persistentKeepalive}")
        }
    }

    /**
     * Bersihkan nama profil untuk ditampilkan dan dipakai sebagai nama
     * berkas/identifier: buang karakter kontrol dan pemisah path, rapatkan
     * spasi, batasi [MAX_PROFILE_NAME_CHARS] karakter. Bila [name] kosong
     * sesudah dibersihkan, [fallback] dipakai (juga dibersihkan); bila
     * keduanya kosong, hasilnya `"Profil VPN"`.
     */
    fun sanitizeProfileName(name: String?, fallback: String): String {
        val cleaned = cleanProfileName(name)
        if (cleaned.isNotEmpty()) return cleaned
        val cleanedFallback = cleanProfileName(fallback)
        return cleanedFallback.ifEmpty { "Profil VPN" }
    }

    private fun cleanProfileName(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val withoutDangerous = raw.filterNot { c ->
            c.code < 0x20 || c.code == 0x7F || c in "/\\:*?\"<>|"
        }
        return withoutDangerous
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .trim()
            .take(MAX_PROFILE_NAME_CHARS)
            .trimEnd(' ', '.')
    }

    // --- Validasi nilai -----------------------------------------------------

    /** Key WireGuard: base64 kanonis 44 karakter berakhir `=`, terdekode 32 byte. */
    private fun isValidWireGuardKey(value: String): Boolean {
        if (value.length != 44 || !value.endsWith("=")) return false
        if (value.dropLast(1).any { it !in BASE64_ALPHABET }) return false
        val decoded = try {
            Base64.getDecoder().decode(value)
        } catch (e: IllegalArgumentException) {
            return false
        }
        // Re-encode harus identik: menolak bentuk non-kanonis.
        return decoded.size == 32 && Base64.getEncoder().encodeToString(decoded) == value
    }

    private val BASE64_ALPHABET: Set<Char> =
        (('A'..'Z') + ('a'..'z') + ('0'..'9') + listOf('+', '/')).toSet()

    private fun parseCidrList(value: String, key: String): List<String> {
        val entries = splitList(value, key)
        if (entries.any { !isValidCidr(it) }) {
            throw WgConfException("$key harus daftar CIDR IPv4/IPv6 yang valid.")
        }
        return entries
    }

    private fun parseIpList(value: String, key: String): List<String> {
        val entries = splitList(value, key)
        if (entries.any { !isValidIp(it) }) {
            throw WgConfException("$key harus daftar alamat IP yang valid.")
        }
        return entries
    }

    private fun parsePackageList(value: String, key: String): List<String> {
        val entries = splitList(value, key)
        if (entries.any { !isValidPackageName(it) }) {
            throw WgConfException("$key harus daftar nama paket yang valid.")
        }
        return entries
    }

    private fun splitList(value: String, key: String): List<String> {
        val entries = value.split(',').map { it.trim() }
        if (entries.any { it.isEmpty() }) {
            throw WgConfException("$key mengandung entri kosong.")
        }
        if (entries.map { it.lowercase() }.toSet().size != entries.size) {
            throw WgConfException("$key mengandung entri duplikat.")
        }
        return entries
    }

    private fun parseIntInRange(value: String, key: String, min: Int, max: Int): Int {
        val parsed = parseUnsignedInt(value)
        if (parsed == null || parsed !in min..max) {
            throw WgConfException("$key harus bilangan $min..$max.")
        }
        return parsed
    }

    /** Hanya digit desimal (tanpa tanda/spasi); `null` bila bukan atau overflow. */
    private fun parseUnsignedInt(value: String): Int? {
        if (value.isEmpty() || value.any { it !in '0'..'9' }) return null
        return value.toIntOrNull()
    }

    /**
     * Parse endpoint `host:port` atau `[ipv6]:port`.
     * Host boleh hostname, IPv4, atau IPv6 dalam kurung siku.
     */
    private fun parseEndpoint(value: String): Pair<String, Int> {
        val host: String
        val portText: String
        if (value.startsWith("[")) {
            val close = value.indexOf(']')
            if (close <= 1 || close + 1 >= value.length || value[close + 1] != ':') {
                throw WgConfException("Endpoint tidak valid.")
            }
            host = value.substring(1, close)
            portText = value.substring(close + 2)
            if (!isValidIpv6(host)) {
                throw WgConfException("Endpoint tidak valid.")
            }
        } else {
            val colon = value.indexOf(':')
            if (colon <= 0 || colon != value.lastIndexOf(':')) {
                // Tanpa port, atau IPv6 tanpa kurung siku: tolak.
                throw WgConfException("Endpoint tidak valid.")
            }
            host = value.substring(0, colon)
            portText = value.substring(colon + 1)
            if (!isValidEndpointHost(host)) {
                throw WgConfException("Endpoint tidak valid.")
            }
        }
        val port = parseUnsignedInt(portText)
        if (port == null || port !in 1..65535) {
            throw WgConfException("Port endpoint harus 1..65535.")
        }
        return host to port
    }

    private fun formatEndpoint(host: String, port: Int): String =
        if (host.contains(':')) "[$host]:$port" else "$host:$port"

    /** Host endpoint: IPv6 literal, IPv4 literal, atau hostname. */
    private fun isValidEndpointHost(host: String): Boolean {
        if (host.isEmpty() || host.length > 253) return false
        if (host.contains(':')) return isValidIpv6(host)
        // Terlihat seperti IPv4 (hanya digit dan titik) -> wajib IPv4 sah,
        // supaya "999.1.1.1" tidak lolos sebagai hostname.
        if (host.all { it in '0'..'9' || it == '.' }) return isValidIpv4(host)
        return host.split('.').all { label ->
            label.length in 1..63 &&
                label.first().isAsciiLetterOrDigit() &&
                label.last().isAsciiLetterOrDigit() &&
                label.all { it.isAsciiLetterOrDigit() || it == '-' }
        }
    }

    private fun isValidPackageName(value: String): Boolean {
        val segments = value.split('.')
        if (segments.size < 2) return false
        return segments.all { segment ->
            segment.isNotEmpty() &&
                segment.first().isAsciiLetter() &&
                segment.all { it.isAsciiLetterOrDigit() || it == '_' }
        }
    }

    private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

    private fun Char.isAsciiLetterOrDigit(): Boolean =
        isAsciiLetter() || this in '0'..'9'

    // --- IP / CIDR ------------------------------------------------------------

    private fun isValidIp(value: String): Boolean =
        isValidIpv4(value) || isValidIpv6(value)

    private fun isValidCidr(value: String): Boolean {
        val slash = value.indexOf('/')
        if (slash <= 0 || slash != value.lastIndexOf('/')) return false
        val ip = value.substring(0, slash)
        val prefix = parseUnsignedInt(value.substring(slash + 1)) ?: return false
        return when {
            isValidIpv4(ip) -> prefix in 0..32
            isValidIpv6(ip) -> prefix in 0..128
            else -> false
        }
    }

    /** Rute default: prefix 0 pada alamat nol (`0.0.0.0/0`, `::/0`, ekuivalennya). */
    private fun isDefaultRoute(cidr: String): Boolean {
        val slash = cidr.indexOf('/')
        if (slash <= 0) return false
        if (parseUnsignedInt(cidr.substring(slash + 1)) != 0) return false
        val ip = cidr.substring(0, slash)
        return ip == "0.0.0.0" ||
            (isValidIpv6(ip) && ip.all { it == '0' || it == ':' || it == '.' })
    }

    private fun isValidIpv4(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.length in 1..3 &&
                part.all { it in '0'..'9' } &&
                // Tanpa leading zero: hindari tafsir oktal yang ambigu.
                (part.length == 1 || part.first() != '0') &&
                (part.toIntOrNull() ?: -1) in 0..255
        }
    }

    /**
     * Validasi IPv6 literal murni (tanpa DNS lookup, tanpa zone id `%eth0`).
     * Mendukung kompresi `::` (maksimal sekali) dan IPv4 tertanam di akhir.
     */
    private fun isValidIpv6(value: String): Boolean {
        if (value.isEmpty() || !value.contains(':')) return false
        if (value.any { it.isWhitespace() || it == '%' }) return false
        if (value.contains(":::")) return false

        // Hitung grup pada satu sisi; null bila tidak valid. IPv4 tertanam
        // hanya boleh sebagai grup terakhir dan dihitung dua grup.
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
            // "::" harus mengompresi minimal satu grup nol.
            head + tail < 8
        } else {
            countGroups(value, allowTrailingIpv4 = true) == 8
        }
    }

    private val HEX_DIGITS: Set<Char> =
        (('0'..'9') + ('a'..'f') + ('A'..'F')).toSet()

    // --- Pembantu parse --------------------------------------------------------

    /** Nama section di dalam `[...]`, atau `null` bila header tidak berbentuk sah. */
    private fun parseSectionHeader(line: String): String? {
        if (!line.endsWith("]") || line.length < 3) return null
        val name = line.substring(1, line.length - 1).trim()
        if (name.isEmpty() || name.any { !it.isAsciiLetter() }) return null
        return name
    }

    /**
     * Nama key/section yang aman disebut di pesan error. Nilai konfigurasi
     * tidak pernah dikutip; nama yang tidak berbentuk identifier diganti
     * placeholder supaya secret yang salah tempat tidak ikut terbawa.
     */
    private fun safeName(name: String): String =
        if (name.length in 1..32 &&
            name.first().isAsciiLetter() &&
            name.all { it.isAsciiLetterOrDigit() }
        ) {
            name
        } else {
            "<tidak valid>"
        }
}
