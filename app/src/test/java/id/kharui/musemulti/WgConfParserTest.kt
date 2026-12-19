package id.kharui.musemulti

import id.kharui.musemulti.data.route.ParsedWgConf
import id.kharui.musemulti.data.route.WgConfException
import id.kharui.musemulti.data.route.WgConfParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WgConfParserTest {

    // Key contoh berbentuk sah (base64 kanonis 32 byte), bukan key sungguhan.
    private val privateKey = "AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA="
    private val publicKey = "//////////////////////////////////////////8="
    private val presharedKey = "qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqo="

    private fun conf(
        address: String = "10.8.0.2/32, fd00::2/128",
        dnsLine: String? = "DNS = 1.1.1.1, 2606:4700:4700::1111",
        mtuLine: String? = "MTU = 1280",
        interfaceExtra: String = "",
        endpoint: String = "sg.example.com:51820",
        allowedIps: String = "0.0.0.0/0, ::/0",
        keepaliveLine: String? = "PersistentKeepalive = 25",
        peerExtra: String = "",
    ): String = buildString {
        appendLine("[Interface]")
        appendLine("PrivateKey = $privateKey")
        appendLine("Address = $address")
        dnsLine?.let { appendLine(it) }
        mtuLine?.let { appendLine(it) }
        if (interfaceExtra.isNotEmpty()) appendLine(interfaceExtra)
        appendLine()
        appendLine("[Peer]")
        appendLine("PublicKey = $publicKey")
        appendLine("PresharedKey = $presharedKey")
        appendLine("Endpoint = $endpoint")
        appendLine("AllowedIPs = $allowedIps")
        keepaliveLine?.let { appendLine(it) }
        if (peerExtra.isNotEmpty()) appendLine(peerExtra)
    }

    private fun assertParseFails(text: String): WgConfException {
        try {
            WgConfParser.parse(text)
        } catch (e: WgConfException) {
            return e
        }
        fail("Parse seharusnya gagal dengan WgConfException")
        throw AssertionError("tidak tercapai")
    }

    @Test
    fun `config valid terparse lengkap dan full tunnel`() {
        val parsed = WgConfParser.parse(conf())

        assertEquals(privateKey, parsed.privateKey)
        assertEquals(listOf("10.8.0.2/32", "fd00::2/128"), parsed.address)
        assertEquals(listOf("1.1.1.1", "2606:4700:4700::1111"), parsed.dns)
        assertEquals(1280, parsed.mtu)
        assertNull(parsed.listenPort)
        assertEquals(publicKey, parsed.publicKey)
        assertEquals(presharedKey, parsed.presharedKey)
        assertEquals("sg.example.com", parsed.endpointHost)
        assertEquals(51820, parsed.endpointPort)
        assertEquals("sg.example.com:51820", parsed.endpoint)
        assertEquals(listOf("0.0.0.0/0", "::/0"), parsed.allowedIps)
        assertEquals(25, parsed.persistentKeepalive)
        assertTrue(parsed.fullTunnel)
    }

    @Test
    fun `field opsional boleh absen`() {
        val parsed = WgConfParser.parse(
            conf(dnsLine = null, mtuLine = null, keepaliveLine = null)
        )
        assertTrue(parsed.dns.isEmpty())
        assertNull(parsed.mtu)
        assertEquals(0, parsed.persistentKeepalive)
    }

    @Test
    fun `endpoint ipv6 dalam kurung siku`() {
        val parsed = WgConfParser.parse(conf(endpoint = "[2001:db8::1]:51820"))
        assertEquals("2001:db8::1", parsed.endpointHost)
        assertEquals(51820, parsed.endpointPort)
        assertEquals("[2001:db8::1]:51820", parsed.endpoint)
    }

    @Test
    fun `key skrip dan key tak dikenal ditolak`() {
        assertParseFails(conf(interfaceExtra = "PostUp = iptables -A FORWARD -j ACCEPT"))
        assertParseFails(conf(interfaceExtra = "PreDown = echo halo"))
        assertParseFails(conf(interfaceExtra = "Table = off"))
        assertParseFails(conf(interfaceExtra = "SaveConfig = true"))
        assertParseFails(conf(peerExtra = "PostUp = echo halo"))
        assertParseFails(conf(peerExtra = "KunciAneh = nilai"))
    }

    @Test
    fun `pesan error tidak membocorkan private key`() {
        val e = assertParseFails(conf(interfaceExtra = "PostUp = echo halo"))
        assertFalse(e.message!!.contains(privateKey))
        assertFalse(e.message!!.contains(presharedKey))
    }

    @Test
    fun `toString parsed meredaksi secret`() {
        val text = WgConfParser.parse(conf()).toString()
        assertFalse(text.contains(privateKey))
        assertFalse(text.contains(presharedKey))
    }

    @Test
    fun `included applications diganti paket sendiri dan excluded dibuang`() {
        val parsed = WgConfParser.parse(
            conf(
                interfaceExtra = "IncludedApplications = com.other.app\n" +
                    "ExcludedApplications = com.excluded.app"
            )
        )
        val runtime = WgConfParser.buildRuntimeConf(parsed, "id.kharui.musemulti")

        assertTrue(runtime.contains("IncludedApplications = id.kharui.musemulti"))
        assertFalse(runtime.contains("com.other.app"))
        assertFalse(runtime.contains("ExcludedApplications"))
        assertFalse(runtime.contains("com.excluded.app"))
        assertFalse(runtime.contains("PostUp"))

        // Runtime hasil bangun harus lolos parser ketat yang sama.
        val reparsed = WgConfParser.parse(runtime)
        assertEquals(parsed.privateKey, reparsed.privateKey)
        assertEquals(parsed.endpoint, reparsed.endpoint)
        assertEquals(parsed.allowedIps, reparsed.allowedIps)
        assertEquals(parsed.persistentKeepalive, reparsed.persistentKeepalive)
        assertTrue(reparsed.fullTunnel)
    }

    @Test
    fun `buildRuntimeConf menolak field suntikan`() {
        val parsed = WgConfParser.parse(conf())
        val jahat: ParsedWgConf = parsed.copy(
            privateKey = "$privateKey\nPostUp = echo halo"
        )
        try {
            WgConfParser.buildRuntimeConf(jahat, "id.kharui.musemulti")
            fail("buildRuntimeConf seharusnya menolak private key suntikan")
        } catch (expected: WgConfException) {
            // diharapkan
        }
        try {
            WgConfParser.buildRuntimeConf(parsed, "bukan paket!")
            fail("buildRuntimeConf seharusnya menolak nama paket tidak valid")
        } catch (expected: WgConfException) {
            // diharapkan
        }
    }

    @Test
    fun `split tunnel terdeteksi bukan full tunnel`() {
        val parsed = WgConfParser.parse(
            conf(allowedIps = "10.0.0.0/8, 192.168.0.0/16")
        )
        assertFalse(parsed.fullTunnel)

        val hanyaIpv6 = WgConfParser.parse(conf(allowedIps = "::/0"))
        assertTrue(hanyaIpv6.fullTunnel)
    }

    @Test
    fun `endpoint tidak valid ditolak`() {
        assertParseFails(conf(endpoint = "sg.example.com:0"))
        assertParseFails(conf(endpoint = "sg.example.com:65536"))
        assertParseFails(conf(endpoint = "sg.example.com"))
        assertParseFails(conf(endpoint = "sg.example.com:abc"))
        assertParseFails(conf(endpoint = "999.1.1.1:51820"))
        assertParseFails(conf(endpoint = "host_buruk.example.com:51820"))
        assertParseFails(conf(endpoint = "2001:db8::1:51820")) // IPv6 tanpa kurung siku
        assertParseFails(conf(endpoint = ":51820"))
    }

    @Test
    fun `cidr tidak valid ditolak`() {
        assertParseFails(conf(address = "10.8.0.2/33"))
        assertParseFails(conf(address = "10.8.0.2")) // tanpa prefix
        assertParseFails(conf(address = "999.8.0.2/32"))
        assertParseFails(conf(address = "fd00::2/129"))
        assertParseFails(conf(allowedIps = "10.0.0.0/abc"))
        assertParseFails(conf(allowedIps = "bukan-ip/0"))
    }

    @Test
    fun `key mtu keepalive dan dns tidak valid ditolak`() {
        assertParseFails(conf().replace(privateKey, "terlalu-pendek"))
        assertParseFails(conf().replace(publicKey, "A".repeat(44))) // tidak berakhir =
        assertParseFails(conf(mtuLine = "MTU = 575"))
        assertParseFails(conf(mtuLine = "MTU = 9001"))
        assertParseFails(conf(keepaliveLine = "PersistentKeepalive = 65536"))
        assertParseFails(conf(keepaliveLine = "PersistentKeepalive = -1"))
        assertParseFails(conf(dnsLine = "DNS = dns.example.com")) // hostname, bukan IP
    }

    @Test
    fun `struktur harus tepat satu interface dan satu peer tanpa duplikat`() {
        assertParseFails(conf() + "\n[Peer]\nPublicKey = $publicKey\n")
        assertParseFails(conf().replace("[Peer]", "[Interface]"))
        assertParseFails(conf(interfaceExtra = "MTU = 1400")) // MTU sudah ada
        assertParseFails("PrivateKey = $privateKey\n") // di luar section
        assertParseFails(conf(peerExtra = "baris-tanpa-sama-dengan"))
        assertParseFails(conf().replace("[Peer]", "[Server]"))
    }

    @Test
    fun `sanitizeProfileName membersihkan nama`() {
        assertEquals(
            "Singapura Premium #1",
            WgConfParser.sanitizeProfileName("  Singapura / Premium: #1  ", "Cadangan")
        )
        assertEquals("etc", WgConfParser.sanitizeProfileName("../../etc", "Cadangan"))
        assertEquals("Cadangan", WgConfParser.sanitizeProfileName("   ", "Cadangan"))
        assertEquals("Cadangan", WgConfParser.sanitizeProfileName(null, "Cadangan"))
        assertEquals("Profil VPN", WgConfParser.sanitizeProfileName("", "  "))
        assertEquals(64, WgConfParser.sanitizeProfileName("a".repeat(200), "Cadangan").length)
    }
}
